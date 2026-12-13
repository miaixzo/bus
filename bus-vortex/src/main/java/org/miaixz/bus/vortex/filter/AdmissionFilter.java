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
package org.miaixz.bus.vortex.filter;

import java.time.Duration;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;

import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.vortex.Holder;
import org.miaixz.bus.vortex.guard.AdmissionGate;
import org.miaixz.bus.vortex.handler.ErrorsHandler;
import org.miaixz.bus.vortex.magic.GrpcCall;
import org.miaixz.bus.vortex.nimble.DefaultMonitor;

import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

/**
 * Enforces the process-wide limit for complete reactive request lifecycles.
 * <p>
 * A request permit is acquired before the remaining filter chain is subscribed and is retained until completion,
 * failure or cancellation of the response write. Emergency memory pressure and capacity exhaustion produce HTTP 503
 * with a retry hint for HTTP requests and {@code RESOURCE_EXHAUSTED} for native gRPC calls.
 *
 * @author Kimi Liu
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AdmissionFilter extends AbstractFilter {

    /**
     * Shared gateway boundary for direct admission rejection.
     */
    private final ErrorBoundary boundary;

    /**
     * Creates the stateless process-wide admission filter.
     */
    public AdmissionFilter() {
        this(ErrorBoundary.standard());
    }

    /**
     * Creates an admission filter using the listener's common error boundary.
     *
     * @param boundary classifier and observer for admission rejections
     */
    public AdmissionFilter(ErrorBoundary boundary) {
        this.boundary = java.util.Objects.requireNonNull(boundary, "boundary");
    }

    /**
     * Admits the exchange and binds its permit to the complete downstream lifecycle.
     *
     * @param exchange current server exchange
     * @param chain    remaining WebFilter chain
     * @return completion of either the admitted chain or the rejection response
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return Mono.defer(() -> {
            long start = System.nanoTime();
            return Mono.defer(() -> admit(exchange, chain)).doFinally(signal -> {
                var status = exchange.getResponse().getStatusCode();
                boolean success = signal == SignalType.ON_COMPLETE && (status == null || !status.isError())
                        && (!GrpcCall.isCandidate(exchange) || GrpcCall.succeeded(exchange));
                DefaultMonitor.INSTANCE.request(Duration.ofNanos(System.nanoTime() - start), success);
            });
        });
    }

    /**
     * Acquires the request permit or returns the overload response without invoking the remaining filters.
     *
     * @param exchange current server exchange
     * @param chain    downstream filters and handler
     * @return completion of the response write
     */
    private Mono<Void> admit(ServerWebExchange exchange, WebFilterChain chain) {
        if (Holder.memoryPressure().rejectAll()) {
            return ErrorsHandler.rejectOverload(exchange, boundary);
        }
        AdmissionGate.Lease lease = Holder.admissionGate().tryAcquireRequest();
        if (lease == null) {
            return ErrorsHandler.rejectOverload(exchange, boundary);
        }
        try {
            return chain.filter(exchange).doFinally(signal -> lease.close());
        } catch (Throwable error) {
            lease.close();
            return Mono.error(error);
        }
    }

}
