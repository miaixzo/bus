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
package org.miaixz.bus.starter.auth;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.stream.Collectors;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer.PathSegment;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.WebUtils;

import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.SignValidator;
import org.miaixz.bus.auth.guard.inbound.InboundDecision;
import org.miaixz.bus.core.lang.exception.RelevantException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.spring.web.wrapper.CachedBodyRequestWrapper;

/**
 * Applies the common service identity decision at the Servlet boundary.
 * <p>
 * Admitted requests expose any verified identity through {@link InboundDecision#ATTRIBUTE}. The request wrapper hides
 * reserved service identity headers from the remaining filter chain.
 *
 * @author Kimi Liu
 */
public class ServiceGuardFilter extends OncePerRequestFilter {

    /**
     * Identity component shared with the outbound adapter.
     */
    private final GuardEvaluator identity;

    /**
     * Creates the Servlet service identity filter.
     *
     * @param identity shared service identity evaluator
     */
    public ServiceGuardFilter(GuardEvaluator identity) {
        this.identity = identity;
    }

    /**
     * Evaluates service identity once and caches the original body when needed for forward proof verification.
     *
     * @param request  current Servlet request
     * @param response current Servlet response
     * @param chain    remaining filter chain
     * @throws ServletException if downstream request processing fails
     * @throws IOException      if reading the request or writing the response fails
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = ServletRequestPathUtils.parseAndCache(request).pathWithinApplication().elements().stream()
                .map(part -> part instanceof PathSegment segment ? segment.valueToMatch() : part.value())
                .collect(Collectors.joining());
        var decision = identity.acceptHeaders(path, null, name -> Collections.list(request.getHeaders(name)));
        int status = switch (decision.status()) {
            case ACCEPTED -> Http.Status.OK;
            case REJECTED -> Http.Status.UNAUTHORIZED;
            case FORBIDDEN -> Http.Status.FORBIDDEN;
            case UNAVAILABLE -> Http.Status.SERVICE_UNAVAILABLE;
        };
        if (status != Http.Status.OK) {
            reject(response, status);
            return;
        }

        String method = request.getMethod();
        boolean read = Http.Method.GET.matches(method) || Http.Method.HEAD.matches(method);
        HttpServletRequest admitted = request;
        boolean json = isJson(request.getContentType());
        boolean hasBody = request.getContentLengthLong() > 0 || request.getHeader(Http.Header.TRANSFER_ENCODING) != null
                || !read && request.getContentLengthLong() < 0 && request.getContentType() != null;
        boolean forwardProof = json && (!read || hasBody) && request.getHeader(Http.Auth.FORWARD_PROOF_HEADER) != null;
        if (forwardProof && WebUtils.getNativeRequest(request, CachedBodyRequestWrapper.class) == null) {
            if (request.getContentLengthLong() > SignValidator.FORWARD_BODY_LIMIT) {
                reject(response, HttpStatus.CONTENT_TOO_LARGE.value());
                return;
            }
            try {
                admitted = new CachedBodyRequestWrapper(request, SignValidator.FORWARD_BODY_LIMIT);
            } catch (RelevantException oversized) {
                reject(response, HttpStatus.CONTENT_TOO_LARGE.value());
                return;
            }
        }
        request.setAttribute(InboundDecision.ATTRIBUTE, decision);
        chain.doFilter(new HttpServletRequestWrapper(admitted) {

            /**
             * Returns a visible request header.
             *
             * @param name requested header
             * @return value or null when the header is reserved for service identity
             */
            @Override
            public String getHeader(String name) {
                return identity.reservesHeader(null, name) ? null : super.getHeader(name);
            }

            /**
             * Returns all visible values of a request header.
             *
             * @param name requested header
             * @return values with service identity credentials omitted
             */
            @Override
            public Enumeration<String> getHeaders(String name) {
                return identity.reservesHeader(null, name) ? Collections.emptyEnumeration() : super.getHeaders(name);
            }

            /**
             * Returns visible header names.
             *
             * @return header names excluding those reserved for service identity
             */
            @Override
            public Enumeration<String> getHeaderNames() {
                return Collections.enumeration(
                        Collections.list(super.getHeaderNames()).stream()
                                .filter(name -> !identity.reservesHeader(null, name)).toList());
            }

        }, response);
    }

    /**
     * Recognizes the {@code application/json} media type with optional parameters.
     *
     * @param contentType request content type, possibly {@code null}
     * @return whether the content type is valid and has the JSON type and subtype
     */
    private static boolean isJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            return org.springframework.http.MediaType.APPLICATION_JSON
                    .equalsTypeAndSubtype(org.springframework.http.MediaType.parseMediaType(contentType));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /**
     * Writes the rejection status as an uncached JSON response.
     *
     * @param response current Servlet response
     * @param status   HTTP status code to send
     * @throws IOException if the response body cannot be written
     */
    private static void reject(HttpServletResponse response, int status) throws IOException {
        response.setStatus(status);
        response.setHeader(Http.Header.CACHE_CONTROL, Http.Cache.NO_STORE);
        response.setContentType(MediaType.APPLICATION_JSON);
        response.getWriter().write("{\"code\":\"" + status + "\"}");
    }

}
