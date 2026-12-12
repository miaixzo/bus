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
package org.miaixz.bus.vortex.strategy.vetting;

import java.net.URI;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.Order;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.Port;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.core.xyz.UrlKit;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Holder;
import org.miaixz.bus.vortex.strategy.VettingStrategy;

import reactor.core.publisher.Mono;

/**
 * Performs MCP Streamable HTTP vetting before the MCP route asset is resolved.
 * <p>
 * This strategy owns MCP protocol checks and Origin validation. {@code McpQualifierStrategy} handles route resolution,
 * authorization, and forwarding cleanup, and delegates cryptographic signature verification to
 * {@code SignatureVerifier}.
 *
 * @author Kimi Liu
 */
@org.springframework.core.annotation.Order(Order.SECOND)
public class McpVettingStrategy extends VettingStrategy {

    /**
     * Creates an MCP vetting strategy.
     */
    public McpVettingStrategy() {
        // No initialization required.
    }

    /**
     * Reports whether the gateway chain uses this stage.
     *
     * @param family requested gateway family
     * @return whether this stage serves the requested family
     */
    @Override
    public boolean supports(Family family) {
        return family == Family.MCP;
    }

    /**
     * Applies MCP protocol validation.
     *
     * @param exchange current exchange
     * @param chain    remaining strategy chain
     * @return validation completion signal
     */
    @Override
    public Mono<Void> apply(ServerWebExchange exchange, Chain chain) {
        return Mono.deferContextual(contextView -> {
            final Context context = contextView.get(Context.class);
            return validateAndEnrichMcpRequest(exchange, context)
                    .map(validatedExchange -> sanitizeForwardHeaders(validatedExchange, context)).flatMap(chain::apply);
        });
    }

    /**
     * Validates Streamable HTTP method/header rules and trusted Origin configuration.
     *
     * @param exchange current exchange
     * @param context  request context
     * @return exchange to continue with
     */
    protected Mono<ServerWebExchange> validateAndEnrichMcpRequest(ServerWebExchange exchange, Context context) {
        return Mono.fromRunnable(() -> {
            ServerHttpRequest request = exchange.getRequest();
            Http.Method method = context.getHttpMethod();
            if (method != Http.Method.POST && method != Http.Method.GET && method != Http.Method.DELETE) {
                HttpHeaders headers = new HttpHeaders();
                headers.setAllow(Set.of(HttpMethod.GET, HttpMethod.POST, HttpMethod.DELETE));
                throw withHeaders(HttpStatus.METHOD_NOT_ALLOWED, "Unsupported MCP method", headers);
            }
            if (method == Http.Method.POST) {
                MediaType contentType = request.getHeaders().getContentType();
                if (contentType == null || !org.miaixz.bus.core.net.MediaType.isJson(contentType.toString())) {
                    HttpHeaders headers = new HttpHeaders();
                    headers.setAccept(List.of(MediaType.APPLICATION_JSON));
                    throw withHeaders(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MCP POST requires JSON", headers);
                }
                if (!accepts(request, MediaType.APPLICATION_JSON) || !accepts(request, MediaType.TEXT_EVENT_STREAM)) {
                    throw new ResponseStatusException(HttpStatus.NOT_ACCEPTABLE,
                            "MCP POST Accept must include application/json and text/event-stream");
                }
            } else if (method == Http.Method.GET) {
                if (!accepts(request, MediaType.TEXT_EVENT_STREAM)) {
                    throw new ResponseStatusException(HttpStatus.NOT_ACCEPTABLE,
                            "MCP GET Accept must include text/event-stream");
                }
            } else if (StringKit.isBlank(request.getHeaders().getFirst(Args.MCP_SESSION_ID))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MCP DELETE requires Mcp-Session-Id");
            }
            validateTrustedOrigin(request);
            Logger.info(
                    true,
                    "Vortex",
                    "MCP request vetted: strategy=mcp-vetting, clientIp={}, method={}, path={}, protocolVersion={}",
                    context.getX_request_ip(),
                    method,
                    request.getPath().value(),
                    request.getHeaders().getFirst(Args.MCP_PROTOCOL_VERSION));
        }).thenReturn(exchange);
    }

    /**
     * Attaches MCP response headers while retaining the reason used by the existing Vortex error response.
     *
     * @param status  HTTP status for the validation error
     * @param reason  original Vortex error description
     * @param headers protocol response headers
     * @return status exception carrying the supplied headers
     */
    private static ResponseStatusException withHeaders(HttpStatus status, String reason, HttpHeaders headers) {
        return new ResponseStatusException(status, reason) {

            /**
             * Returns the protocol headers for the validation error.
             *
             * @return response headers
             */
            @Override
            public HttpHeaders getHeaders() {
                return headers;
            }

        };
    }

    /**
     * Checks whether the request Accept header allows the expected response media type.
     *
     * @param request  current request
     * @param expected expected media type
     * @return {@code true} when the expected media type is accepted
     */
    private boolean accepts(ServerHttpRequest request, MediaType expected) {
        List<MediaType> accepted = request.getHeaders().getAccept();
        return accepted.stream().anyMatch(mediaType -> mediaType.isCompatibleWith(expected));
    }

    /**
     * Validates the MCP Origin header against configured trusted origins or the request host.
     *
     * @param request current request
     */
    private void validateTrustedOrigin(ServerHttpRequest request) {
        String origin = request.getHeaders().getFirst(HttpHeaders.ORIGIN);
        if (StringKit.isBlank(origin)) {
            return;
        }
        URI actual;
        try {
            actual = UrlKit.toURI(origin);
        } catch (RuntimeException invalid) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Malformed MCP Origin");
        }
        if (!httpOrigin(actual)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Malformed MCP Origin");
        }
        List<String> trusted = Holder.getMcpTrustedOrigins();
        boolean accepted = trusted.isEmpty() ? sameOrigin(request.getURI(), actual)
                : trusted.stream().anyMatch(candidate -> trustedOriginMatches(candidate, actual));
        if (!accepted) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Untrusted MCP Origin");
        }
    }

    /**
     * Checks a configured trusted origin against the request Origin.
     *
     * @param candidate explicitly configured origin
     * @param actual    parsed request Origin
     * @return whether the configured origin matches
     */
    private boolean trustedOriginMatches(String candidate, URI actual) {
        if (StringKit.isBlank(candidate)) {
            return false;
        }
        try {
            URI configured = UrlKit.toURI(candidate.trim());
            return httpOrigin(configured) && sameOrigin(configured, actual);
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    /**
     * Validates the scheme and authority of an HTTP origin.
     *
     * @param origin parsed origin URI
     * @return whether it has HTTP origin form
     */
    private static boolean httpOrigin(URI origin) {
        return origin != null
                && (Protocol.HTTP.name.equalsIgnoreCase(origin.getScheme())
                        || Protocol.HTTPS.name.equalsIgnoreCase(origin.getScheme()))
                && origin.getHost() != null && origin.getUserInfo() == null && origin.getRawQuery() == null
                && origin.getRawFragment() == null && (StringKit.isBlank(origin.getRawPath())
                        || org.miaixz.bus.core.lang.Symbol.SLASH.equals(origin.getRawPath()));
    }

    /**
     * Compares HTTP origins using scheme, host and effective port.
     *
     * @param expected trusted or current request URI
     * @param actual   parsed request Origin
     * @return whether the URIs share an origin
     */
    private static boolean sameOrigin(URI expected, URI actual) {
        return actual.getScheme().equalsIgnoreCase(expected.getScheme())
                && actual.getHost().equalsIgnoreCase(expected.getHost()) && port(expected) == port(actual);
    }

    /**
     * Resolves the default HTTP or HTTPS port when an origin omits its port.
     *
     * @param uri parsed HTTP URI
     * @return effective port
     */
    private static int port(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return Protocol.HTTPS.name.equalsIgnoreCase(uri.getScheme()) ? Port._443.getPort() : Port._80.getPort();
    }

}
