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
package org.miaixz.bus.spring.web.accessor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ReactiveHttpInputMessage;
import org.springframework.http.codec.multipart.FormFieldPart;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.auth.guard.access.AccessClaims;
import org.miaixz.bus.core.center.function.BiFunctionX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.xyz.MapKit;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.provider.AbstractJsonProvider;
import org.miaixz.bus.spring.context.resolver.ContextResolver.Request;
import org.miaixz.bus.spring.web.binding.RequestBinding;
import org.miaixz.bus.spring.web.converter.ReactiveJsonReader;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Reads bounded WebFlux documents and text fields without consuming file contents.
 *
 * @author Kimi Liu
 */
public final class ReactiveRequestAccessor {

    /**
     * Maximum nesting for JSON objects and arrays.
     */
    private final int depth;

    /**
     * Reader shared with the WebFlux JSON binding implementation.
     */
    private final BiFunctionX<ReactiveHttpInputMessage, Map<String, Object>, Mono<byte[]>> reader;

    /**
     * Configures document limits for the active application.
     *
     * @param depth maximum JSON depth
     * @param limit maximum number of buffered bytes
     */
    public ReactiveRequestAccessor(int depth, int limit) {
        this.depth = depth;
        this.reader = ReactiveJsonReader.bodyReader(limit);
    }

    /**
     * Collects ordinary request fields while preserving query precedence and repeated values.
     *
     * @param exchange active dispatch
     * @param readBody whether the endpoint permits document capture
     * @param strict   whether field selection requires a valid document
     * @return request view and original bytes for replay
     */
    public Mono<Snapshot> read(ServerWebExchange exchange, boolean readBody, boolean strict) {
        var request = exchange.getRequest();
        var content = request.getHeaders().getContentType();
        Map<String, List<String>> parameters = new LinkedHashMap<>();
        request.getQueryParams().forEach((key, values) -> parameters.put(key, new ArrayList<>(values)));
        Map<String, String> multipart = new LinkedHashMap<>();
        Mono<byte[]> body = Mono.just(Normal.EMPTY_BYTE_ARRAY);
        if (readBody && content != null) {
            MediaType media = new MediaType(content.getType(), content.getSubtype());
            if (RequestBinding.jsonBody(request.getMethod().name(), content.toString())) {
                body = reader.apply(request, MapKit.empty()).defaultIfEmpty(Normal.EMPTY_BYTE_ARRAY);
            } else if (MediaType.equalsIgnoreParameters(media, MediaType.APPLICATION_FORM_URLENCODED_TYPE)) {
                body = exchange.getFormData()
                        .doOnNext(
                                form -> form.forEach(
                                        (name, values) -> parameters.computeIfAbsent(name, key -> new ArrayList<>())
                                                .addAll(values)))
                        .thenReturn(Normal.EMPTY_BYTE_ARRAY);
            } else if (MediaType.equalsIgnoreParameters(media, MediaType.MULTIPART_FORM_DATA_TYPE)) {
                body = exchange.getMultipartData().doOnNext(parts -> parts.forEach((name, values) -> {
                    for (var part : values) {
                        if (part instanceof FormFieldPart field) {
                            multipart.putIfAbsent(name, field.value());
                            parameters.computeIfAbsent(name, key -> new ArrayList<>()).add(field.value());
                        } else if (AccessClaims.canonical(name) != null) {
                            throw RouteFailure.badRequest(null);
                        }
                    }
                })).thenReturn(Normal.EMPTY_BYTE_ARRAY);
            }
        }
        return body.publishOn(Schedulers.boundedElastic()).map(bytes -> {
            Map<String, Object> json = new LinkedHashMap<>();
            if (bytes.length > 0) {
                try {
                    AbstractJsonProvider.readMembers(bytes, depth, key -> true)
                            .forEach((key, value) -> json.put(key, JsonKit.toJavaValue(value)));
                } catch (RuntimeException invalid) {
                    if (strict) {
                        throw RouteFailure.badRequest(invalid);
                    }
                    json.clear();
                }
            }
            Map<String, String> cookies = new LinkedHashMap<>();
            request.getCookies().toSingleValueMap().forEach((key, cookie) -> cookies.put(key, cookie.getValue()));
            Map<String, List<String>> headers = new LinkedHashMap<>();
            request.getHeaders().forEach(headers::put);
            var view = new Request(request.getMethod().name(), request.getPath().pathWithinApplication().value(),
                    headers, parameters, cookies, json, multipart,
                    () -> Map.copyOf(
                            exchange.getAttributeOrDefault(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of())),
                    () -> exchange.getAttribute(
                            HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod method
                                    ? method.getBeanType()
                                    : null,
                    exchange::getAttribute);
            return new Snapshot(view, bytes.length == 0 ? null : bytes);
        });
    }

    /**
     * Separates the request view from the bytes used only by the request decorator.
     *
     * @param request request data
     * @param body    buffered bytes or null for an unconsumed stream
     */
    public record Snapshot(Request request, byte[] body) {
    }

}
