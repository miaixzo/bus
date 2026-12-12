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

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Strategy;
import org.miaixz.bus.vortex.magic.GrpcCall;

import reactor.core.publisher.Mono;
import reactor.netty.http.server.HttpServerRequest;

/**
 * Checks native gRPC transport requirements and rejects duplicate credential metadata before route qualification.
 *
 * @author Kimi Liu
 */
@Order(org.miaixz.bus.core.Order.SECOND)
public final class GrpcVettingStrategy implements Strategy {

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
     * Requires HTTP/2, POST and a supported native media type, and checks credential metadata without reading DATA.
     *
     * @param exchange current server exchange
     * @param chain    remaining strategy and WebFlux filter chain
     * @return completion of the remaining chain or a protocol or metadata failure
     */
    @Override
    public Mono<Void> apply(ServerWebExchange exchange, Chain chain) {
        HttpServerRequest nativeRequest = ServerHttpRequestDecorator.getNativeRequest(exchange.getRequest());
        if (nativeRequest.version().majorVersion() != Normal._2) {
            return Mono.error(new ResponseStatusException(HttpStatus.UPGRADE_REQUIRED));
        }
        if (!HttpMethod.POST.equals(exchange.getRequest().getMethod())) {
            return Mono.error(new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED));
        }
        HttpHeaders headers = exchange.getRequest().getHeaders();
        if (!GrpcCall.isGrpcContentType(GrpcCall.singleHeader(headers, HttpHeaders.CONTENT_TYPE))) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST));
        }
        GrpcCall.singleHeader(headers, HttpHeaders.AUTHORIZATION);
        if (nativeRequest.requestHeaders().getAll(Http.Auth.SERVICE_TOKEN_HEADER).size() > Normal._1) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        }
        return chain.apply(exchange);
    }

}
