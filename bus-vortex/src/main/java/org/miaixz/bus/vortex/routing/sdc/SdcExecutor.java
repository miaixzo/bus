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
package org.miaixz.bus.vortex.routing.sdc;

import java.net.URI;
import java.util.ArrayList;
import java.util.Map;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.PooledDataBuffer;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;

import org.miaixz.bus.core.basic.entity.Message;
import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.core.xyz.UrlKit;
import org.miaixz.bus.cortex.registry.ServiceRoutes;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Delivery;
import org.miaixz.bus.vortex.Egress;
import org.miaixz.bus.vortex.Holder;
import org.miaixz.bus.vortex.Octets;
import org.miaixz.bus.vortex.routing.Coordinator;
import org.miaixz.bus.vortex.routing.FlowEnforcer;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Relays qualified service discovery and configuration requests through the shared HTTP transport.
 *
 * @author Kimi Liu
 */
public class SdcExecutor extends Coordinator<ServerRequest, ServerResponse> {

    /**
     * Records failures that occur during the SDC relay.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("vortex", "sdc-request");

    /**
     * Creates the relay for qualified service discovery and configuration requests.
     */
    public SdcExecutor() {
        // No initialization required.
    }

    /**
     * Forwards the qualified method, business query parameters and any body marked for passthrough to the bound
     * upstream.
     *
     * @param context qualified route and outbound identity
     * @param request incoming SDC request
     * @return downstream response
     */
    @Override
    public Mono<ServerResponse> execute(Context context, ServerRequest request) {
        var assets = context.getAssets();
        URI target = target(ServiceRoutes.endpoint(assets), request);
        HttpMethod method = request.method();
        boolean hasBody = Boolean.TRUE.equals(request.exchange().getAttribute(Context.RAW_BODY_PASSTHROUGH_ATTRIBUTE));
        var outgoing = Egress.Http.request(method, target);
        outgoing.headers(headers -> {
            Egress.Http.headers(request.headers().asHttpHeaders(), context.getHeaders(), headers);
            headers.clearContentHeaders();
        });
        if (hasBody) {
            request.headers().contentType().ifPresent(outgoing::contentType);
            request.headers().contentLength().ifPresent(outgoing::contentLength);
            outgoing.body(
                    BodyInserters.fromDataBuffers(
                            request.exchange().getRequest().getBody()
                                    .doOnDiscard(PooledDataBuffer.class, Octets::release)));
        }

        var response = outgoing.retrieve().onStatus(status -> status.isError(), upstream -> {
            if (hasBody && HttpMethod.POST.equals(method)
                    && HttpStatusCode.valueOf(Http.Status.SERVICE_UNAVAILABLE).equals(upstream.statusCode())
                    && upstream.headers().contentLength().orElse(0) <= errorLimit() && upstream.headers().contentType()
                            .filter(MediaType.APPLICATION_JSON::isCompatibleWith).isPresent()) {
                return Mono.empty();
            }
            return ReactiveErrorHandler.upstreamFailure(upstream);
        }).toEntityFlux(DataBuffer.class);
        int retries = hasBody ? 0 : Egress.Http.retryAttempts(assets, method);
        return Egress.Http.guard(response, 0, retries, "sdc-request", method.name(), target)
                .flatMap(entity -> relay(entity, method, Delivery.of(assets.getStream())))
                .doOnCancel(() -> FAILURES.failed(Errors.Type.CANCELLED, 0, null, context.getX_request_id()));
    }

    /**
     * Adds all occurrences of business query parameters and excludes gateway control parameters.
     *
     * @param endpoint validated upstream endpoint
     * @param request  incoming SDC request
     * @return downstream URI with the encoded query
     */
    private URI target(URI endpoint, ServerRequest request) {
        Context.rejectFixedClaims(endpoint.toASCIIString());
        var query = new ArrayList<String>();
        if (StringKit.isNotBlank(endpoint.getRawQuery())) {
            query.add(endpoint.getRawQuery());
        }
        request.queryParams().forEach((name, values) -> {
            if (!Args.isForwardingControlParameter(name) && !Args.isAuthorizationParameter(name)) {
                values.forEach(
                        value -> query
                                .add(UrlKit.toQuery(Map.of(name, StringKit.toStringOrEmpty(value)), Charset.UTF_8)));
            }
        });
        String base = endpoint.getScheme() + "://" + endpoint.getRawAuthority() + endpoint.getRawPath();
        return URI.create(query.isEmpty() ? base : base + "?" + String.join("&", query));
    }

    /**
     * Limits inspection of a registration error to a small envelope within the configured response budget.
     *
     * @return maximum number of bytes to inspect
     */
    private static int errorLimit() {
        return (int) Math.min(Normal._4096, Holder.get().getMaxBufferedResponseSize());
    }

    /**
     * Retains a numeric registration error code without exposing upstream descriptions, payloads or exception details.
     * Missing or malformed envelopes fall back to the standard service unavailable response.
     *
     * @param upstream unavailable registry response with a JSON body
     * @return bounded public error response for the registration client
     */
    private Mono<ServerResponse> unavailable(ResponseEntity<Flux<DataBuffer>> upstream) {
        return Octets.readForParsing(
                upstream.getBody(),
                errorLimit(),
                Holder.responseBufferBudget(),
                upstream.getHeaders().getContentLength()).map(buffer -> {
                    try (buffer) {
                        if (JsonKit.readValue(buffer.bytes(), Normal._8, true) instanceof JsonValue.ObjectValue envelope
                                && envelope.values().get(Consts.CODE) instanceof JsonValue.StringValue code
                                && code.value().matches("[1-9][0-9]{0,17}")) {
                            return code.value();
                        }
                        return ErrorCode._503.getKey();
                    }
                }).defaultIfEmpty(ErrorCode._503.getKey()).onErrorReturn(ErrorCode._503.getKey()).flatMap(
                        code -> ReactiveErrorHandler.render(
                                HttpStatusCode.valueOf(Http.Status.SERVICE_UNAVAILABLE),
                                Errors.Type.DEPENDENCY_UNAVAILABLE,
                                null,
                                Errors.Entry.of(code, ErrorCode._503.getValue()),
                                error -> ServerResponse.status(HttpStatusCode.valueOf(Http.Status.SERVICE_UNAVAILABLE))
                                        .contentType(MediaType.APPLICATION_JSON).bodyValue(
                                                JsonKit.toJsonString(
                                                        Message.failure(error.getKey(), error.getValue())))));
    }

    /**
     * Relays the upstream response with the shared streaming or buffered response limits.
     *
     * @param upstream downstream response and its data-buffer stream
     * @param method   original HTTP method
     * @param delivery configured response delivery mode
     * @return downstream status, headers and bounded response body
     */
    private Mono<ServerResponse> relay(
            ResponseEntity<Flux<DataBuffer>> upstream,
            HttpMethod method,
            Delivery delivery) {
        var status = upstream.getStatusCode();
        if (HttpStatusCode.valueOf(Http.Status.SERVICE_UNAVAILABLE).equals(status)) {
            return unavailable(upstream);
        }
        var response = ServerResponse.status(status).headers(headers -> {
            headers.addAll(upstream.getHeaders());
            headers.remove(Http.Header.HOST);
            headers.remove(Http.Header.TRANSFER_ENCODING);
            headers.remove(Http.Header.CONTENT_LENGTH);
        });
        long declaredLength = upstream.getHeaders().getContentLength();
        if (declaredLength >= 0) {
            response.contentLength(declaredLength);
        }
        var body = upstream.getBody();
        if (body == null || HttpMethod.HEAD.equals(method) || status.is1xxInformational()
                || status.isSameCodeAs(HttpStatusCode.valueOf(Http.Status.NO_CONTENT))
                || status.isSameCodeAs(HttpStatusCode.valueOf(Http.Status.NOT_MODIFIED))) {
            return Octets.discard(body).then(response.build());
        }
        if (delivery != Delivery.BUFFERED) {
            return response.body(BodyInserters.fromDataBuffers(FlowEnforcer.relay(body, delivery)));
        }

        int limit = Math.toIntExact(Holder.get().getMaxBufferedResponseSize());
        if (declaredLength > limit) {
            return Octets.discard(body)
                    .then(Mono.error(new DataBufferLimitException("SDC response exceeds buffered limit")));
        }
        return Octets.readForRelay(body, limit, Holder.responseBufferBudget(), declaredLength).flatMap(buffered -> {
            int length = buffered.length();
            if (declaredLength >= 0 && length != declaredLength) {
                buffered.close();
                return Mono.error(new DataBufferLimitException("SDC response length does not match Content-Length"));
            }
            if (length == 0) {
                buffered.close();
                return response.build();
            }
            return Octets.own(
                    response.contentLength(length).body(BodyInserters.fromDataBuffers(Octets.chunks(buffered))),
                    buffered);
        });
    }

}
