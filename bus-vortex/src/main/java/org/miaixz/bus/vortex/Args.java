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
 * This class holds constants for request parameter names, HTTP header names, and URI path prefixes that form the
 * "language" of the gateway. It also contains nested static classes that serve as models for type-safe configuration
 * binding from application properties (e.g., YAML or .properties files) using {@code @ConfigurationProperties}.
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
     * The base URI path for standard RESTful API requests.
     */
    public static final String REST_PATH_PREFIX = Symbol.SLASH + "router" + Symbol.SLASH + "rest";

    /**
     * The fixed gateway path for service discovery and configuration.
     */
    public static final String SDC_PATH_PREFIX = Symbol.SLASH + "router" + Symbol.SLASH + "sdc";

    /**
     * The base URI path for requests to be forwarded to a Message Queue.
     */
    public static final String MQ_PATH_PREFIX = Symbol.SLASH + "router" + Symbol.SLASH + "mq";

    /**
     * The base URI path for requests to the MCP.
     */
    public static final String MCP_PATH_PREFIX = Symbol.SLASH + "router" + Symbol.SLASH + "mcp";

    /**
     * The base URI path for WebSocket connections.
     */
    public static final String WS_PATH_PREFIX = Symbol.SLASH + "router" + Symbol.SLASH + "ws";

    /**
     * The base URI path for Large Language Model (LLM) proxy requests.
     */
    public static final String LLM_PATH_PREFIX = Symbol.SLASH + "router" + Symbol.SLASH + "llm";

    /**
     * The base URI path for custom (CST) requests.
     */
    public static final String CST_PATH_PREFIX = Symbol.SLASH + "router" + Symbol.SLASH + "cst";

    /**
     * A constant for a default API version, e.g., "1.0".
     */
    public static final String DEFAULT_VERSION = "1.0";

    /**
     * Gateway route identifier for REST forwarding over HTTP.
     */
    public static final int ROUTE_REST = 1;

    /**
     * Gateway route identifier for message queue forwarding.
     */
    public static final int ROUTE_MQ = 2;

    /**
     * Gateway route identifier for MCP requests.
     */
    public static final int ROUTE_MCP = 3;

    /**
     * Asset protocol identifier for native gRPC over HTTP/2.
     */
    public static final int ROUTE_GRPC = 4;

    /**
     * Gateway route identifier for WebSocket forwarding.
     */
    public static final int ROUTE_WS = 5;

    /**
     * Gateway route identifier for LLM proxy requests.
     */
    public static final int ROUTE_LLM = 6;

    /**
     * Gateway route identifier for public slug forwarding.
     */
    public static final int ROUTE_SLUG = 7;

    /**
     * Gateway route identifier for service discovery and configuration (SDC) over HTTP.
     */
    public static final int ROUTE_SDC = 8;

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
     * Checks if the given path is a RESTful API proxy request path.
     *
     * @param path The URL path string to check.
     * @return {@code true} if the path starts with the REST prefix, {@code false} otherwise.
     */
    public static boolean isRestRequest(String path) {
        return isPathPrefix(path, REST_PATH_PREFIX);
    }

    /**
     * Checks if the given path is a Model Context Protocol (MCP) proxy request path.
     *
     * @param path The URL path string to check.
     * @return {@code true} if the path starts with the MCP prefix, {@code false} otherwise.
     */
    public static boolean isMcpRequest(String path) {
        return isPathPrefix(path, MCP_PATH_PREFIX);
    }

    /**
     * Checks if the given path is a Message Queue (MQ) proxy request path.
     *
     * @param path The URL path string to check.
     * @return {@code true} if the path starts with the MQ prefix, {@code false} otherwise.
     */
    public static boolean isMqRequest(String path) {
        return isPathPrefix(path, MQ_PATH_PREFIX);
    }

    /**
     * Checks if the given path is a WebSocket connection request path.
     *
     * @param path The URL path string to check.
     * @return {@code true} if the path starts with the WebSocket prefix, {@code false} otherwise.
     */
    public static boolean isWsRequest(String path) {
        return isPathPrefix(path, WS_PATH_PREFIX);
    }

    /**
     * Checks if the given path is a custom (CST) request path.
     *
     * @param path The URL path string to check.
     * @return {@code true} if the path starts with the CST prefix, {@code false} otherwise.
     */
    public static boolean isCstRequest(String path) {
        return isPathPrefix(path, CST_PATH_PREFIX);
    }

    /**
     * Checks if the given path is an LLM (Large Language Model) proxy request path.
     *
     * @param path The URL path string to check.
     * @return {@code true} if the path starts with the LLM prefix, {@code false} otherwise.
     */
    public static boolean isLlmRequest(String path) {
        return isPathPrefix(path, LLM_PATH_PREFIX);
    }

    /**
     * Checks whether the request path belongs to the built-in SDC route.
     *
     * @param path request path
     * @return whether the request selects SDC
     */
    public static boolean isSdcRequest(String path) {
        return isPathPrefix(path, SDC_PATH_PREFIX);
    }

    /**
     * Checks whether the path matches a built-in HTTP gateway route prefix.
     *
     * @param path request path
     * @return whether a built-in route matches
     */
    public static boolean isKnownRequest(String path) {
        return isRestRequest(path) || isMcpRequest(path) || isMqRequest(path) || isWsRequest(path) || isCstRequest(path)
                || isLlmRequest(path) || isSdcRequest(path);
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
     * Checks whether the path equals one public route prefix or starts with that prefix on a path-segment boundary.
     *
     * @param path   request path
     * @param prefix public route prefix
     * @return {@code true} when the request belongs to the prefix
     */
    private static boolean isPathPrefix(String path, String prefix) {
        return path != null && (path.equals(prefix) || path.startsWith(prefix + Symbol.SLASH));
    }

    /**
     * A configuration properties model for rate limiting settings, typically bound from application properties under a
     * prefix like {@code vortex.limit}.
     *
     * @author Kimi Liu
     */
    @Getter
    @Setter
    @SuperBuilder
    public static class Limit {

        /**
         * Whether rate limiting is globally enabled.
         */
        private boolean enabled;

        /**
         * Creates an empty rate-limit configuration.
         */
        public Limit() {
            // No initialization required.
        }

    }

}
