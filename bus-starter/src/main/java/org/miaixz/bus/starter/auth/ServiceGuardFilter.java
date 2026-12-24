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

import org.springframework.http.server.PathContainer.PathSegment;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.util.ServletRequestPathUtils;

import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.service.inbound.InboundDecision;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.errors.transport.servlet.ServletErrorHandler;

import reactor.core.publisher.Mono;

/**
 * Namespaces the two transport adapters without requiring either web stack at class initialization.
 *
 * @author Kimi Liu
 */
public final class ServiceGuardFilter {

    /**
     * Prevents construction of the adapter namespace.
     */
    private ServiceGuardFilter() {
        // No initialization required.
    }

    /**
     * Verifies service credentials at the Servlet boundary before context binding.
     */
    public static final class MvcGuardFilter extends OncePerRequestFilter {

        /**
         * Shared service identity evaluator.
         */
        private final GuardEvaluator identity;

        /**
         * Creates the Servlet adapter.
         *
         * @param identity service identity evaluator
         */
        public MvcGuardFilter(GuardEvaluator identity) {
            this.identity = identity;
        }

        /**
         * Evaluates service identity before admitting the request.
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
            if (decision.status() != InboundDecision.Status.ACCEPTED) {
                ServletErrorHandler.reject(request, response, decision.httpStatus());
                return;
            }
            request.setAttribute(InboundDecision.ATTRIBUTE, decision);
            chain.doFilter(new HttpServletRequestWrapper(request) {

                /**
                 * Returns a visible request header.
                 *
                 * @param name requested header
                 * @return value or null when the header is reserved for service identity
                 */
                @Override
                public String getHeader(String name) {
                    return hiddenHeader(name) ? null : super.getHeader(name);
                }

                /**
                 * Returns all visible values of a request header.
                 *
                 * @param name requested header
                 * @return values with service identity credentials omitted
                 */
                @Override
                public Enumeration<String> getHeaders(String name) {
                    return hiddenHeader(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
                }

                /**
                 * Returns visible header names.
                 *
                 * @return header names excluding those reserved for service identity
                 */
                @Override
                public Enumeration<String> getHeaderNames() {
                    return Collections.enumeration(
                            Collections.list(super.getHeaderNames()).stream().filter(name -> !hiddenHeader(name))
                                    .toList());
                }

            }, response);
        }

        /**
         * Identifies header material that is private to the service authentication boundary.
         *
         * @param name header being read
         * @return whether this filter removes the header from the admitted request
         */
        private boolean hiddenHeader(String name) {
            return identity.reservesHeader(null, name);
        }

    }

    /**
     * Verifies service credentials at the reactive boundary before context binding.
     */
    public static final class ReactiveGuardFilter implements WebFilter {

        /**
         * Shared service identity evaluator.
         */
        private final GuardEvaluator identity;

        /**
         * Application error boundary for service rejections.
         */
        private final ReactiveErrorHandler errors;

        /**
         * Creates the reactive adapter.
         *
         * @param identity service identity evaluator
         * @param errors   application error boundary
         */
        public ReactiveGuardFilter(GuardEvaluator identity, ReactiveErrorHandler errors) {
            this.identity = identity;
            this.errors = errors;
        }

        /**
         * Publishes the verified decision and removes reserved headers before continuing the chain.
         *
         * @param exchange incoming exchange
         * @param chain    remaining filters
         * @return completion of the downstream chain or the rejection response
         */
        @Override
        public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
            var request = exchange.getRequest();
            String path = request.getPath().pathWithinApplication().elements().stream()
                    .map(part -> part instanceof PathSegment segment ? segment.valueToMatch() : part.value())
                    .collect(Collectors.joining());
            var decision = identity.acceptHeaders(path, null, request.getHeaders()::getOrEmpty);
            if (decision.status() != InboundDecision.Status.ACCEPTED) {
                return errors.reject(exchange, decision.httpStatus());
            }
            exchange.getAttributes().put(InboundDecision.ATTRIBUTE, decision);
            var sanitized = request.mutate()
                    .headers(headers -> identity.clearHeaders(null, headers.headerNames(), headers::remove)).build();
            return chain.filter(exchange.mutate().request(sanitized).build());
        }

    }

}
