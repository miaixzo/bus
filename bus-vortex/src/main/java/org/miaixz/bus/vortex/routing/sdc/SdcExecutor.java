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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;

import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.core.xyz.UrlKit;
import org.miaixz.bus.cortex.registry.ServiceRoutes;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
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
        var proof = context.getForwardProof();
        if (proof != null && (hasBody || !HttpMethod.GET.equals(method))) {
            return Mono.error(new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED));
        }

        var outgoing = Egress.Http.request(method, target);
        outgoing.headers(headers -> {
            headers.addAll(request.headers().asHttpHeaders());
            context.getHeaders().forEach((name, value) -> {
                if (StringKit.isNotBlank(name) && value != null) {
                    headers.set(name, value);
                }
            });
            headers.remove(Http.Auth.FORWARD_PROOF_HEADER);
            headers.clearContentHeaders();
            if (proof != null) {
                headers.set(Http.Auth.FORWARD_PROOF_HEADER, proof.apply(target, null));
            }
        });
        if (hasBody) {
            request.headers().contentType().ifPresent(outgoing::contentType);
            request.headers().contentLength().ifPresent(outgoing::contentLength);
            outgoing.body(
                    BodyInserters.fromDataBuffers(
                            request.exchange().getRequest().getBody()
                                    .doOnDiscard(PooledDataBuffer.class, Octets::release)));
        }

        var response = outgoing.retrieve().onStatus(status -> status.isError(), ReactiveErrorHandler::upstreamFailure)
                .toEntityFlux(DataBuffer.class);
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
        var query = new ArrayList<String>();
        if (StringKit.isNotBlank(endpoint.getRawQuery())) {
            query.add(endpoint.getRawQuery());
        }
        request.queryParams().forEach((name, values) -> {
            if (!Args.isForwardingControlParameter(name)) {
                values.forEach(
                        value -> query
                                .add(UrlKit.toQuery(Map.of(name, StringKit.toStringOrEmpty(value)), Charset.UTF_8)));
            }
        });
        String base = endpoint.getScheme() + "://" + endpoint.getRawAuthority() + endpoint.getRawPath();
        return URI.create(query.isEmpty() ? base : base + "?" + String.join("&", query));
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
        var response = ServerResponse.status(status).headers(headers -> {
            headers.addAll(upstream.getHeaders());
            headers.remove(HttpHeaders.HOST);
            headers.remove(HttpHeaders.TRANSFER_ENCODING);
            headers.remove(HttpHeaders.CONTENT_LENGTH);
        });
        long declaredLength = upstream.getHeaders().getContentLength();
        if (declaredLength >= 0) {
            response.contentLength(declaredLength);
        }
        var body = upstream.getBody();
        if (body == null || HttpMethod.HEAD.equals(method) || status.is1xxInformational() || status.value() == 204
                || status.value() == 304) {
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
