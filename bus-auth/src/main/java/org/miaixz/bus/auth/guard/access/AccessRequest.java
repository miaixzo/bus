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

import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.miaixz.bus.auth.Timeout;
import org.miaixz.bus.auth.guard.GuardEvaluator.Verified;
import org.miaixz.bus.core.center.function.PredicateX;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.extra.json.JsonValue.ObjectValue;

/**
 * Immutable facts for one authentication operation.
 *
 * @param requestId  correlation identifier
 * @param target     registry selection
 * @param channel    resolved channel
 * @param credential frozen candidate ignored on anonymous routes
 * @param caller     verified service caller, if any
 * @param timeout    shared issuer deadline
 * @param input      sanitized business input
 *
 * @author Kimi Liu
 */
public record AccessRequest(String requestId, Target target, Integer channel, Http.Auth.Credential credential,
        Verified caller, Timeout timeout, Input input) {

    /**
     * Requires a registry selection, input snapshot and bounded deadline.
     *
     * @param requestId  correlation identifier
     * @param target     registry selection
     * @param channel    resolved channel
     * @param credential frozen candidate ignored on anonymous routes
     * @param caller     verified service caller, if any
     * @param timeout    shared issuer deadline
     * @param input      sanitized business input
     */
    public AccessRequest {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(input, "input");
    }

    /**
     * Identifies the precise operation approved by the issuer.
     *
     * @param appId     owning application
     * @param assetId   registered asset
     * @param protocol  protocol number
     * @param operation registered method or full RPC path
     * @param version   registered version
     * @param verb      registered HTTP verb
     * @param scope     registered action scope
     * @param policy    registered policy, null for an invalid code
     * @param tenantId  optional tenant constraint of the asset
     */
    public record Target(String appId, String assetId, Integer protocol, String operation, String version, Integer verb,
            String scope, Policy policy, String tenantId) {

        /**
         * Checks that the issuer can identify an exact operation.
         *
         * @return whether the route has stable resource coordinates
         */
        public boolean complete() {
            return protocol != null && verb != null && StringKit.isAllNotBlank(appId, assetId, operation, version);
        }

        /**
         * Omits potentially sensitive route coordinates from diagnostics.
         *
         * @return policy summary
         */
        @Override
        public String toString() {
            return "Target[policy=" + policy + "]";
        }

    }

    /**
     * Bounded operation details using immutable JSON nodes for nested data.
     *
     * @param domain     effective request domain
     * @param ipv4       client IPv4 address
     * @param ipv6       client IPv6 address
     * @param httpVerb   actual HTTP verb
     * @param query      business query preserving repeated values
     * @param body       exact JSON object when present
     * @param parameters effective form or route parameters
     * @param files      attachment field names only
     */
    public record Input(String domain, String ipv4, String ipv6, Integer httpVerb, ObjectValue query, ObjectValue body,
            ObjectValue parameters, List<String> files) {

        /**
         * Detaches the list of attachment names.
         *
         * @param domain     effective request domain
         * @param ipv4       client IPv4 address
         * @param ipv6       client IPv6 address
         * @param httpVerb   actual HTTP verb
         * @param query      business query preserving repeated values
         * @param body       exact JSON object when present
         * @param parameters effective form or route parameters
         * @param files      attachment field names only
         */
        public Input {
            files = List.copyOf(files);
        }

        /**
         * Hides request content and network coordinates.
         *
         * @return redacted marker
         */
        @Override
        public String toString() {
            return "Input[redacted]";
        }

    }

    /**
     * Omits credentials and user data from diagnostics.
     *
     * @return policy summary
     */
    @Override
    public String toString() {
        return "AccessRequest[policy=" + target.policy() + "]";
    }

    /**
     * Persisted route authorization policies shared by the qualification and transport stages.
     */
    public enum Policy {

        /**
         * Allows access without a caller credential.
         */
        ANONYMOUS(Normal._0),

        /**
         * Requires a valid caller credential.
         */
        CREDENTIAL(Normal._1),

        /**
         * Requires authorization for the selected resource.
         */
        PERMISSION(Normal._2),

        /**
         * Identifies a permission-protected resource stored under the legacy policy code.
         */
        LEGACY_PERMISSION(Normal._3);

        /**
         * Policy code stored in the route asset.
         */
        private final int code;

        /**
         * Associates an authorization policy with its persisted route value.
         *
         * @param code policy code stored in the route asset
         */
        Policy(int code) {
            this.code = code;
        }

        /**
         * Returns the value sent to the issuer.
         *
         * @return persisted policy code
         */
        public int code() {
            return code;
        }

        /**
         * Resolves a declared API policy.
         *
         * @param code persisted API policy
         * @return known policy, or null for an invalid value
         */
        public static Policy of(Integer code) {
            for (Policy policy : values()) {
                if (policy.matches(code)) {
                    return policy;
                }
            }
            return null;
        }

        /**
         * Checks a persisted policy without converting missing values into anonymous access.
         *
         * @param code persisted API policy
         * @return whether this policy owns the code
         */
        public boolean matches(Integer code) {
            return code != null && this.code == code;
        }

        /**
         * Determines whether the application must authorize access to the selected resource.
         *
         * @param code persisted policy code
         * @return whether the policy requires a resource permission check
         */
        public static boolean requiresPermission(Integer code) {
            return PERMISSION.matches(code) || LEGACY_PERMISSION.matches(code);
        }

    }

    /**
     * Extracts the single header supported by the specified client channels.
     *
     * @param headers  original multi-value headers
     * @param supports predicate matching the client channels to inspect
     * @return the original name and value or an empty map
     * @throws IllegalArgumentException if the channel is ambiguous
     */
    public static Map<String, String> single(Map<String, ? extends List<String>> headers, PredicateX<String> supports) {
        Assert.notNull(headers, "Headers must not be null");
        Map<String, String> selected = Map.of();
        for (var entry : headers.entrySet()) {
            if (supports.test(entry.getKey())) {
                var values = entry.getValue();
                if (!selected.isEmpty() || values == null || values.size() != Normal._1 || values.getFirst() == null
                        || StringKit.contains(values.getFirst(), Symbol.C_COMMA)) {
                    throw new IllegalArgumentException("Ambiguous credential headers");
                }
                selected = Map.of(entry.getKey(), values.getFirst());
            }
        }
        return selected;
    }

}
