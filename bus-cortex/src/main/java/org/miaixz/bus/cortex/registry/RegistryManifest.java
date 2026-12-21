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
package org.miaixz.bus.cortex.registry;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.EnumValue.Format;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.lang.exception.NotFoundException;
import org.miaixz.bus.core.xyz.ResourceKit;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.extra.json.JsonValue.ObjectValue;

/**
 * Reads packaged registration documents into the same Registry model used by the service endpoint.
 *
 * @author Kimi Liu
 */
public final class RegistryManifest {

    /**
     * Maximum size of a complete manifest in bytes.
     */
    public static final int MAXIMUM_BYTES = 256 * 1024;

    /**
     * Maximum number of nested JSON object and array levels.
     */
    private static final int MAXIMUM_DEPTH = 32;

    /**
     * Prevents construction of the manifest reader.
     */
    private RegistryManifest() {
        // No initialization required.
    }

    /**
     * Reads a UTF-8 registry document and resolves any deployment placeholder in its identity.
     *
     * @param path     resource path
     * @param variable resolves a deployment variable named by a placeholder
     * @return registry document preserving definition order and values
     * @throws IOException if the input cannot be read or the manifest is invalid
     */
    public static Registry read(String path, FunctionX<String, String> variable) throws IOException {
        if (path == null || path.isBlank()) {
            throw new IOException("Registry manifest path is required");
        }
        try (var input = ResourceKit.getStream(path)) {
            return parse(input, variable);
        } catch (InternalException | NotFoundException failure) {
            throw new IOException("Could not open registry manifest", failure);
        }
    }

    /**
     * Parses one bounded registration resource.
     *
     * @param input    open resource stream
     * @param variable deployment variable resolver
     * @return validated manifest
     * @throws IOException if the document is invalid or unreadable
     */
    private static Registry parse(InputStream input, FunctionX<String, String> variable) throws IOException {
        byte[] bytes = input.readNBytes(MAXIMUM_BYTES + 1);
        if (bytes.length > MAXIMUM_BYTES) {
            throw new IOException("Registry manifest exceeds " + MAXIMUM_BYTES + " bytes");
        }
        JsonValue document;
        try {
            document = JsonKit.readValue(bytes, MAXIMUM_DEPTH, true);
        } catch (InternalException failure) {
            throw new IOException("Invalid registry manifest JSON", failure);
        }
        if (!(document instanceof ObjectValue root)) {
            throw new IOException("Registry manifest must be a JSON object");
        }
        var fields = root.values();
        if (!(fields.get(Registry.Fields.app_id) instanceof JsonValue.StringValue code)) {
            throw new IOException("Registry manifest " + Registry.Fields.app_id + " must be a string");
        }
        String identity = code.value();
        String appId = identity.startsWith("${") && identity.endsWith("}")
                ? variable.apply(identity.substring(2, identity.length() - 1))
                : identity;
        if (!validCoordinate(appId)) {
            throw new IOException("Registry manifest " + Registry.Fields.app_id + " is invalid or unresolved");
        }
        var routes = definitions(fields.get(Registry.Fields.routes), Registry.Fields.routes);
        var configs = definitions(fields.get(Registry.Fields.configs), Registry.Fields.configs);
        var instance = fields.get(Registry.Fields.instance);
        if (instance instanceof ObjectValue template) {
            return Registry.builder().app_id(appId).routes(routes).configs(configs)
                    .instance(JsonKit.toJavaValue(template)).build();
        }
        throw new IOException("Registry manifest " + Registry.Fields.instance + " must be an object");
    }

    /**
     * Reads a definition array while retaining its original JSON objects.
     *
     * @param value manifest field value
     * @param field manifest field name used in errors
     * @return ordered definition objects or an empty list when the section is absent
     * @throws IOException if the field is present and contains an invalid definition
     */
    private static List<Object> definitions(JsonValue value, String field) throws IOException {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof JsonValue.ArrayValue array)) {
            throw new IOException("Registry manifest " + field + " must be an array");
        }
        var definitions = new ArrayList<Object>(array.values().size());
        for (JsonValue entry : array.values()) {
            if (!(entry instanceof ObjectValue definition)) {
                throw new IOException("Registry manifest " + field + " entries must be objects");
            }
            definitions.add(JsonKit.toJavaValue(definition));
        }
        return List.copyOf(definitions);
    }

    /**
     * Checks the identifier used for a registered application or instance coordinate.
     *
     * @param value coordinate to check
     * @return whether the coordinate matches the registry identifier grammar
     */
    public static boolean validCoordinate(String value) {
        return value != null && value.matches("[A-Za-z0-9._-]{1,128}");
    }

    /**
     * Checks the format of a configured registry reader credential.
     *
     * @param value credential to check
     * @return whether the credential matches the wire format and length limit
     */
    public static boolean validCredential(String value) {
        return value != null && value.matches("[A-Za-z0-9._~-]{32,256}");
    }

    /**
     * Resolves configuration nodes using the protocol field names supplied by the caller.
     *
     * @param data                registry response data
     * @param app                 expected application code
     * @param applicationField    response field containing the identity
     * @param configurationsField response field containing the configuration nodes
     * @param layout              fields used by each configuration node
     * @return effective properties indexed by configuration node code
     * @throws IllegalStateException if the identity or response structure is invalid, or node codes repeat
     */
    public static Map<String, Map<String, Object>> configuration(
            Map<?, ?> data,
            String app,
            String applicationField,
            String configurationsField,
            NodeFields layout) {
        if (!app.equals(data.get(applicationField)) || !(data.get(configurationsField) instanceof List<?> nodes)) {
            throw new IllegalStateException("Invalid registry configuration response");
        }
        var groups = new LinkedHashMap<String, Map<String, Object>>();
        for (Object node : nodes) {
            if (!(node instanceof Map<?, ?> definition) || !(definition.get(layout.code()) instanceof String code)
                    || !code.matches("[A-Za-z0-9._-]{1,255}")
                    || !(definition.get(layout.format()) instanceof String format)
                    || !(definition.get(layout.content()) instanceof Map<?, ?> content) || groups.containsKey(code)) {
                throw new IllegalStateException("Invalid or duplicate registry configuration node");
            }
            try {
                Format.valueOf(format);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalStateException("Invalid registry configuration format", invalid);
            }
            var properties = new LinkedHashMap<String, Object>();
            for (var entry : content.entrySet()) {
                if (!(entry.getKey() instanceof String name) || !(entry.getValue() instanceof Map<?, ?> property)) {
                    throw new IllegalStateException("Invalid registry configuration property");
                }
                if (property.containsKey(layout.value()) || property.containsKey(layout.fallback())) {
                    Object selected = property.containsKey(layout.value()) ? property.get(layout.value())
                            : property.get(layout.fallback());
                    properties.put(name, selected);
                }
            }
            groups.put(code, Collections.unmodifiableMap(properties));
        }
        return Collections.unmodifiableMap(groups);
    }

    /**
     * Names the fields used by a project's configuration nodes.
     *
     * @param code     node identifier
     * @param format   node format
     * @param content  node properties
     * @param value    effective property value
     * @param fallback property value used when no effective value was supplied
     */
    public record NodeFields(String code, String format, String content, String value, String fallback) {

    }

    /**
     * Confirms that the registry acknowledged the submitted definition nodes.
     *
     * @param actual   acknowledged JSON array
     * @param expected submitted nodes in declaration order
     * @param section  registry section name
     * @throws IllegalStateException when the registration acknowledgement is incomplete
     */
    public static void requireDefinitions(Object actual, List<?> expected, String section) {
        if (!(actual instanceof List<?>) || !JsonKit.toValue(expected).equals(JsonKit.toValue(actual))) {
            throw new IllegalStateException("Incomplete registry registration for " + section);
        }
    }

}
