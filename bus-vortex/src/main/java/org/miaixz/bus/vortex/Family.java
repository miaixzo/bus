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

import org.miaixz.bus.core.lang.Symbol;

/**
 * Defines the gateway families and their route protocol identifiers and fixed request paths.
 *
 * @author Kimi Liu
 */
public enum Family {

    /**
     * REST requests forwarded over HTTP.
     */
    REST(1, "rest"),

    /**
     * Custom URL-based requests that use REST assets and a dedicated strategy chain.
     */
    CST(null, "cst"),

    /**
     * Model Context Protocol requests.
     */
    MCP(3, "mcp"),

    /**
     * Requests that publish messages to a broker.
     */
    MQ(2, "mq"),

    /**
     * Native gRPC calls over HTTP/2.
     */
    GRPC(4, null),

    /**
     * WebSocket upgrade requests handled by the gateway proxy.
     */
    WS(5, "ws"),

    /**
     * Requests proxied to a large language model provider.
     */
    LLM(6, "llm"),

    /**
     * Public slug requests selected through registered routes.
     */
    SLUG(7, null),

    /**
     * Service discovery and configuration requests.
     */
    SDC(8, "sdc");

    /**
     * Route protocol identifier used for matching, or {@code null} when the family has no protocol identifier.
     */
    private final Integer code;

    /**
     * Fixed request path prefix, or {@code null} for gRPC and public slug forwarding.
     */
    private final String path;

    /**
     * Defines how a gateway family identifies its protocol and fixed HTTP entry point.
     *
     * @param code route protocol identifier, or {@code null} for the dedicated CST chain
     * @param path route segment under the common parent, or {@code null} for requests matched separately
     */
    Family(Integer code, String path) {
        this.code = code;
        this.path = path == null ? null : Symbol.SLASH + "router" + Symbol.SLASH + path;
    }

    /**
     * Returns the route protocol identifier carried by registry assets.
     *
     * @return protocol identifier, or {@code null} for the dedicated CST chain
     */
    public Integer code() {
        return code;
    }

    /**
     * Returns the fixed HTTP path used by the family.
     *
     * @return fixed request path prefix, or {@code null} when the route is identified separately
     */
    public String path() {
        return path;
    }

    /**
     * Finds a built-in family by its declared protocol code.
     *
     * @param protocol declared strategy protocol
     * @return matching family, or {@code null} for an absent or application-defined protocol
     */
    public static Family of(Integer protocol) {
        for (Family family : values()) {
            if (family.matches(protocol)) {
                return family;
            }
        }
        return null;
    }

    /**
     * Resolves the fixed entry point shared by chain selection and asset lookup.
     *
     * @param requestPath request path within the application
     * @return the matching family, or {@code null} for paths outside the fixed entries
     */
    public static Family resolve(String requestPath) {
        for (Family family : values()) {
            if (family.matchesPath(requestPath)) {
                return family;
            }
        }
        return null;
    }

    /**
     * Checks the resource protocol accepted by this entry point. CST has its own request chain and uses REST assets.
     *
     * @param protocol protocol declared by the resource
     * @return whether this entry point can dispatch the resource
     */
    public boolean accepts(Integer protocol) {
        return this == CST ? REST.matches(protocol) : matches(protocol);
    }

    /**
     * Matches the fixed entry point and its child paths on a path-segment boundary.
     *
     * @param requestPath request path within the application
     * @return whether the path belongs to this family's fixed entry point
     */
    public boolean matchesPath(String requestPath) {
        return path != null && requestPath != null
                && (requestPath.equals(path) || requestPath.startsWith(path + Symbol.SLASH));
    }

    /**
     * Checks whether a declared protocol belongs to this family.
     *
     * @param declared advertised strategy protocol
     * @return whether the declaration matches this family
     */
    public boolean matches(Integer declared) {
        return code != null && code.equals(declared);
    }

}
