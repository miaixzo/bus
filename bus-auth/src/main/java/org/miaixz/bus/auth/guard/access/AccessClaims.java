/*
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
 ~                                                                           ~
 ~ Copyright (c) 2015-2026 miaixz.org and other contributors.                ~
 ~                                                                           ~
 ~ Licensed under the Apache License, Version 2.0 (the "License");           ~
 ~ you may not use this file except in compliance with the License.          ~
 ~ You may obtain a copy of the License at                                   ~
 ~                                                                           ~
 ~      https://www.apache.org/licenses/LICENSE-2.0                          ~
 ~                                                                           ~
 ~ Unless required by applicable law or agreed to in writing, software       ~
 ~ distributed under the License is distributed on an "AS IS" BASIS,         ~
 ~ WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  ~
 ~ See the License for the specific language governing permissions and       ~
 ~ limitations under the License.                                            ~
 ~                                                                           ~
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
*/
package org.miaixz.bus.auth.guard.access;

import java.util.Map;
import java.util.Set;

import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.basic.entity.Authorize.Fields;
import org.miaixz.bus.core.bean.desc.PropDesc;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.BeanKit;
import org.miaixz.bus.core.xyz.MapKit;
import org.miaixz.bus.core.xyz.ModifierKit;
import org.miaixz.bus.core.xyz.StringKit;

/**
 * Defines the explicit boundary between authorization attributes and business parameters.
 *
 * @author Kimi Liu
 */
public final class AccessClaims {

    /**
     * Explicit transport contract. Newly declared properties are reserved until approved for forwarding.
     */
    private static final Set<String> TRANSFERABLE = Set.of(
            Fields.x_tenant_id,
            Fields.x_tenant_name,
            Fields.x_space_id,
            Fields.x_space_name,
            Fields.x_user_id,
            Fields.x_user_email,
            Fields.x_user_code,
            Fields.x_user_nick,
            Fields.x_user_name,
            Fields.x_user_avatar,
            Fields.x_role_id,
            Fields.x_duty_id,
            Fields.x_device_id,
            Fields.x_app_id,
            Fields.x_api_id);

    /**
     * Canonical names indexed independently of separator and case.
     */
    private static final Map<String, String> NAMES;

    /**
     * Cached Bus property descriptors shared by projection and reconstruction.
     */
    private static final Map<String, PropDesc> PROPERTIES;

    static {
        Map<String, String> names = MapKit.newHashMap();
        Map<String, PropDesc> properties = MapKit.newHashMap();
        BeanKit.descForEach(Authorize.class, property -> {
            var field = property.getField();
            if (field == null || field.getDeclaringClass() != Authorize.class || ModifierKit.isStatic(field)) {
                return;
            }
            String name = property.getRawFieldName();
            Assert.isTrue(names.putIfAbsent(key(name), name) == null, "Ambiguous authorization field: {}", name);
            if (TRANSFERABLE.contains(name)) {
                Assert.isTrue(
                        field.getType() == String.class && property.isReadable(false) && property.isWritable(false),
                        "Invalid authorization field: {}",
                        name);
                properties.put(name, property);
            }
        });
        Assert.isTrue(properties.keySet().equals(TRANSFERABLE), "Incomplete authorization field metadata");
        NAMES = Map.copyOf(names);
        PROPERTIES = Map.copyOf(properties);
    }

    /**
     * Prevents instantiation of the field contract.
     */
    private AccessClaims() {
        // No initialization required.
    }

    /**
     * Produces the same comparison key for snake case, camel case and hyphenated names.
     *
     * @param name non-null transport field
     * @return locale-independent key for the reserved field index
     */
    private static String key(String name) {
        return StringKit.removeAll(StringKit.toLowerCase(name), Symbol.C_UNDERLINE, Symbol.C_MINUS);
    }

    /**
     * Resolves a reserved spelling without accepting it as trusted input.
     *
     * @param name external field name
     * @return canonical name or null for a business field
     */
    public static String canonical(String name) {
        return StringKit.isEmpty(name) ? null : NAMES.get(key(name));
    }

    /**
     * Checks whether the field can be carried on the wire using its exact spelling.
     *
     * @param name field spelling
     * @return whether the field can participate in a trusted projection
     */
    public static boolean transferable(String name) {
        return name != null && TRANSFERABLE.contains(name);
    }

    /**
     * Validates the minimum coordinates of an authenticated user.
     *
     * @param user candidate identity
     * @return whether both user and tenant are present
     */
    public static boolean complete(Authorize user) {
        return user != null && StringKit.isAllNotBlank(user.getX_user_id(), user.getX_tenant_id());
    }

    /**
     * Copies only declared transferable fields, excluding raw issuer data and inherited query attributes.
     *
     * @param user verified subject
     * @return detached non-null fields
     */
    public static Map<String, String> project(Authorize user) {
        if (user == null) {
            return MapKit.empty();
        }
        Map<String, String> fields = MapKit.newHashMap(PROPERTIES.size());
        PROPERTIES.forEach((name, property) -> fields.put(name, (String) property.getValue(user, false)));
        return Map.copyOf(MapKit.removeNullValue(fields));
    }

    /**
     * Materializes a fresh identity after the caller has verified the source and cardinality.
     *
     * @param fields canonical projection
     * @return detached identity or null for an empty projection
     */
    public static Authorize subject(Map<String, String> fields) {
        if (MapKit.isEmpty(fields)) {
            return null;
        }
        var user = new Authorize();
        PROPERTIES.forEach((name, property) -> property.setValue(user, fields.get(name)));
        return user;
    }

}
