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
package org.miaixz.bus.vortex;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.BeanKit;
import org.miaixz.bus.vortex.strategy.RequestStrategy;
import org.miaixz.bus.vortex.strategy.qualifier.McpQualifierStrategy;
import org.miaixz.bus.vortex.strategy.qualifier.RestQualifierStrategy;
import org.miaixz.bus.vortex.strategy.vetting.McpVettingStrategy;
import org.miaixz.bus.vortex.strategy.vetting.RestVettingStrategy;

/**
 * A central repository for constants defining the gateway's public API contract and for binding configuration
 * properties.
 * <p>
 * This class holds constants for request parameters and HTTP headers that form the "language" of the gateway. It also
 * contains nested static classes that serve as models for type-safe configuration binding from application properties
 * (e.g., YAML or .properties files) using {@code @ConfigurationProperties}.
 *
 * @author Kimi Liu
 * @see RestQualifierStrategy
 * @see McpQualifierStrategy
 * @see RestVettingStrategy
 * @see McpVettingStrategy
 * @see RequestStrategy
 */
public class Args {

    /**
     * The mandatory parameter name for the logical API method to be invoked.
     */
    public static final String METHOD = Http.Param.METHOD;

    /**
     * The parameter name for specifying the desired response format.
     */
    public static final String FORMAT = Http.Param.FORMAT;

    /**
     * The parameter name for specifying the requested API version.
     */
    public static final String VERSION = Http.Param.VERSION;

    /**
     * The parameter name for the request signature.
     */
    public static final String SIGN = Http.Param.SIGN;

    /**
     * The parameter name for the request timestamp.
     */
    public static final String TIMESTAMP = Http.Param.TIMESTAMP;

    /**
     * The parameter name for selecting the application-specific route scope.
     */
    public static final String APP_ID = "x_app_id";

    /**
     * The parameter name for selecting the numeric or legacy textual registry type scope.
     */
    public static final String TYPE = "x_type";

    /**
     * The HTTP header name for identifying the client channel (e.g., "web", "app", "mobile").
     */
    public static final String X_REMOTE_CHANNEL = "x_remote_channel";

    /**
     * MCP protocol-version header name.
     */
    public static final String MCP_PROTOCOL_VERSION = "MCP-Protocol-Version";

    /**
     * MCP session-id header name.
     */
    public static final String MCP_SESSION_ID = "Mcp-Session-Id";

    /**
     * MCP last-event-id header name.
     */
    public static final String LAST_EVENT_ID = "Last-Event-ID";

    /**
     * A constant for a default API version, e.g., "1.0".
     */
    public static final String DEFAULT_VERSION = "1.0";

    /**
     * Gateway-only credential names. The standard Authorization header is relayed to the selected upstream.
     */
    private static final Set<String> PRIVATE_CREDENTIAL_HEADERS = Stream
            .of(
                    Http.Auth.ACCESS_TOKEN_HEADER_KEYS,
                    Http.Auth.API_KEY_HEADER_KEYS,
                    Set.of(Http.Auth.FORWARD_PROOF_HEADER))
            .flatMap(Collection::stream).filter(name -> !Http.Header.AUTHORIZATION.equalsIgnoreCase(name))
            .map(Args::normalizeName).collect(Collectors.toUnmodifiableSet());

    /**
     * Top-level request fields owned by the framework's verified identity projection.
     */
    private static final Set<String> AUTHORIZATION_PARAMETERS = BeanKit.getBeanDesc(Authorize.class).getProps().stream()
            .filter(
                    property -> property.getField() != null
                            && property.getField().getDeclaringClass() == Authorize.class)
            .map(property -> normalizeName(property.getField().getName())).collect(Collectors.toUnmodifiableSet());

    /**
     * Creates an empty gateway argument contract holder.
     */
    public Args() {
        // No initialization required.
    }

    /**
     * Checks whether a request parameter is a gateway control parameter that must not be forwarded downstream.
     * <p>
     * Matching is case-insensitive because clients may send these gateway fields with different key casing.
     *
     * @param name request parameter name
     * @return {@code true} when the parameter should be removed before forwarding
     */
    public static boolean isForwardingControlParameter(String name) {
        return name != null && (METHOD.equalsIgnoreCase(name) || VERSION.equalsIgnoreCase(name)
                || SIGN.equalsIgnoreCase(name) || FORMAT.equalsIgnoreCase(name));
    }

    /**
     * Identifies a client credential header reserved for the gateway.
     *
     * @param name client header name
     * @return whether the gateway omits this header from the upstream request
     */
    public static boolean isPrivateCredentialHeader(String name) {
        return name != null && PRIVATE_CREDENTIAL_HEADERS.contains(normalizeName(name));
    }

    /**
     * Identifies a parameter supplied by the verified identity projection.
     *
     * @param name request parameter name
     * @return whether only the authorization provider can supply this field
     */
    public static boolean isAuthorizationParameter(String name) {
        return name != null && AUTHORIZATION_PARAMETERS.contains(normalizeName(name));
    }

    /**
     * Normalizes case and separators in transport field names.
     *
     * @param name field name
     * @return comparable field name
     */
    private static String normalizeName(String name) {
        return name.toLowerCase(Locale.ROOT).replace(Symbol.C_UNDERLINE, Symbol.C_MINUS);
    }

    /**
     * Persisted route authorization policies shared by the qualification and transport stages.
     */
    public enum Policy {

        /**
         * Allows access without a caller credential.
         */
        ANONYMOUS(0),

        /**
         * Requires a valid caller credential.
         */
        CREDENTIAL(1),

        /**
         * Requires authorization for the selected resource.
         */
        PERMISSION(2),

        /**
         * Identifies a permission-protected resource stored under the legacy policy code.
         */
        LEGACY_PERMISSION(3);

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
     * A configuration properties model for rate limiting settings, typically bound from application properties under a
     * prefix like {@code bus.vortex.limit}.
     *
     * @author Kimi Liu
     */
    @Getter
    @Setter
    @SuperBuilder
    public static class Limit {

        /**
         * Enables configured quotas by default. Explicitly disabling this switch bypasses resource quotas only.
         */
        @Builder.Default
        private boolean enabled = true;

        /**
         * Creates a configuration that enforces registered resource quotas.
         */
        public Limit() {
            this.enabled = true;
        }

    }

}
