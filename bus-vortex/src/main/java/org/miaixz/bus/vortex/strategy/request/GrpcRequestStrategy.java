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
package org.miaixz.bus.vortex.strategy.request;

import java.net.Inet4Address;
import java.time.Duration;
import java.util.concurrent.Semaphore;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.vortex.Channel;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Strategy;
import org.miaixz.bus.vortex.guard.AdmissionGate;
import org.miaixz.bus.vortex.magic.GrpcCall;
import org.miaixz.bus.vortex.nimble.DefaultMonitor;
import org.miaixz.bus.vortex.registry.GrpcRegistry;

import reactor.core.publisher.Mono;

/**
 * Initializes the shared request context and per-exchange state for native gRPC. Matches on the inbound authority and
 * raw RPC path, captures the socket peer address, and leaves DATA streaming.
 *
 * @author Kimi Liu
 */
@Order(org.miaixz.bus.core.Order.FIRST)
public final class GrpcRequestStrategy implements Strategy {

    /**
     * Concurrent native call permits for this listener.
     */
    private final Semaphore calls;
    /**
     * Upper bound for the lifetime of a native call.
     */
    private final Duration maximum;

    /**
     * Creates the native request strategy.
     *
     * @param maxCalls maximum concurrent native calls
     * @param maximum  maximum duration from request setup through response writing
     */
    public GrpcRequestStrategy(int maxCalls, Duration maximum) {
        this.calls = new Semaphore(maxCalls);
        this.maximum = maximum;
    }

    /**
     * Reports whether the gateway chain uses this stage.
     *
     * @param family requested gateway family
     * @return whether this stage serves the requested family
     */
    @Override
    public boolean supports(Family family) {
        return family == Family.GRPC;
    }

    /**
     * Applies the call budget to the remaining strategy chain and response write. The permit is released on completion,
     * failure or cancellation.
     *
     * @param exchange current server exchange
     * @param chain    remaining strategy and WebFlux filter chain
     * @return completion of the request lifecycle or an error for invalid metadata, overload or deadline expiry
     */
    @Override
    public Mono<Void> apply(ServerWebExchange exchange, Chain chain) {
        return Mono.deferContextual(view -> {
            Context context = view.get(Context.class);
            var request = exchange.getRequest();
            GrpcCall call;
            try {
                if (request.getURI().getRawQuery() != null) {
                    throw new IllegalArgumentException("Unexpected gRPC query");
                }
                var key = GrpcRegistry.requestKey(
                        GrpcCall.singleHeader(request.getHeaders(), HttpHeaders.HOST),
                        request.getURI().getRawPath());
                call = GrpcCall.start(
                        exchange,
                        key,
                        GrpcCall.singleHeader(request.getHeaders(), Http.Header.GRPC_TIMEOUT),
                        maximum);
            } catch (IllegalArgumentException invalid) {
                return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid gRPC request", invalid));
            }
            context.setChannel(Channel.OTHER);
            context.setX_request_channel(context.getChannel().getValue());
            context.setX_request_domain(call.key().authority());
            var peer = request.getRemoteAddress();
            if (peer != null && peer.getAddress() != null) {
                if (peer.getAddress() instanceof Inet4Address ipv4) {
                    context.setX_request_ipv4(ipv4.getHostAddress());
                } else {
                    context.setX_request_ipv6(peer.getAddress().getHostAddress());
                }
            }
            return AdmissionGate.withPermit(calls, () -> chain.apply(exchange)).timeout(call.remaining())
                    .doFinally(signal -> DefaultMonitor.INSTANCE.request(call.elapsed(), call.succeeded()));
        });
    }

}
