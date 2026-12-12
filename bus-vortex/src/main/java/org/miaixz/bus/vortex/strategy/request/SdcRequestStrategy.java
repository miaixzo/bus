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

import java.util.LinkedHashMap;

import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.Order;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.strategy.RequestStrategy;

import reactor.core.publisher.Mono;

/**
 * Preserves SDC query selectors and leaves request bodies available for the downstream executor.
 *
 * @author Kimi Liu
 */
@org.springframework.core.annotation.Order(Order.FIRST)
public class SdcRequestStrategy extends RequestStrategy {

    /**
     * Identifies this stage as part of the SDC strategy chain.
     *
     * @return the SDC route identifier
     */
    @Override
    public Integer protocol() {
        return Family.SDC.code();
    }

    /**
     * Makes the first value for each query name available to the gateway, including valueless selectors. The downstream
     * relay reads all query occurrences and the body from the original request.
     *
     * @param exchange incoming SDC exchange
     * @param chain    remaining strategies in the SDC chain
     * @return completion of the remaining strategy chain
     */
    @Override
    public Mono<Void> apply(ServerWebExchange exchange, Chain chain) {
        return Mono.deferContextual(view -> {
            Context context = view.get(Context.class);
            var request = exchange.getRequest();
            long contentLength = request.getHeaders().getContentLength();
            boolean body = contentLength > 0 || request.getHeaders().getFirst(Http.Header.TRANSFER_ENCODING) != null
                    || contentLength < 0 && request.getHeaders().getContentType() != null
                            && context.getHttpMethod().permitsBody();
            var query = new LinkedHashMap<String, String>();
            request.getQueryParams().forEach((name, values) -> {
                String value = values.isEmpty() ? null : values.getFirst();
                query.put(name, value == null ? Normal.EMPTY : value);
            });
            ServerWebExchange prepared = prepare(exchange, context, false);
            context.setQuery(query);
            context.getParameters().putAll(context.getQuery());
            if (body) {
                prepared.getAttributes().put(Context.RAW_BODY_PASSTHROUGH_ATTRIBUTE, Boolean.TRUE);
            }
            return chain.apply(prepared);
        });
    }

    /**
     * Uses the connected peer for per-IP rate limiting.
     *
     * @param request current request
     * @return connected peer address
     */
    @Override
    protected String getClientIp(ServerHttpRequest request) {
        var peer = request.getRemoteAddress();
        return peer == null ? Normal.UNKNOWN : peer.getHostString();
    }

}
