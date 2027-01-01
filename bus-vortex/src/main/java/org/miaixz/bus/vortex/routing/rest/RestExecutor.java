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
package org.miaixz.bus.vortex.routing.rest;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.PooledDataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.http.codec.multipart.Part;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;

import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.center.function.ConsumerX;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.NonNull;
import org.miaixz.bus.core.lang.mutable.MutableObject;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.core.xyz.UrlKit;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.registry.MetadataCodec;
import org.miaixz.bus.cortex.registry.ServiceRoutes;
import org.miaixz.bus.errors.ClassifiedException;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.*;
import org.miaixz.bus.vortex.routing.Coordinator;
import org.miaixz.bus.vortex.routing.FlowEnforcer;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The core executor for executing RESTful HTTP requests to downstream services.
 * <p>
 * This executor encapsulates all the logic for using Spring's {@link WebClient} to act as a reverse proxy. It builds
 * the downstream request based on the provided {@link Assets} and {@link Context}, sends it, and then transforms the
 * successful downstream response back into a {@link ServerResponse} for the original client. Upstream HTTP errors such
 * as 415 are handled by {@code bus-errors} with the verified status and approved response headers.
 * <p>
 * The route asset explicitly selects bounded atomic relay, realtime streaming or protected file download. Atomic
 * responses retain a bounded logical-byte lease through the network write; streaming modes preserve downstream
 * backpressure and never aggregate the body. Atomic responses without Content-Length reserve their maximum permitted
 * size before source subscription and release unused capacity after aggregation.
 * <p>
 * Generic type parameters: {@code Executor<ServerRequest, ServerResponse>}
 *
 * @author Kimi Liu
 */
public class RestExecutor extends Coordinator<ServerRequest, ServerResponse> {

    /**
     * Reports failures whose rest-request response or lifecycle is owned by this adapter.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("vortex", "rest-request");

    /**
     * Creates the REST executor used to relay requests to the selected route.
     */
    public RestExecutor() {
        // No initialization required.
    }

    /**
     * Executes the HTTP request using the provided context and ServerRequest.
     * <p>
     * This method is required by the {@link Executor} interface. For REST executors, the {@code input} parameter is
     * typed as {@link ServerRequest} for compile-time type safety.
     *
     * @param context The request context
     * @param request The ServerRequest object (strongly typed)
     * @return A Mono emitting the ServerResponse, or error if validation fails
     */
    @NonNull
    @Override
    public Mono<ServerResponse> execute(Context context, ServerRequest request) {
        Assets selected = context.getAssets();
        return Mono.defer(() -> {
            var route = context.route();
            if (route == null || !canSwitch(selected, request, context)) {
                var response = exchange(context, request, selected, null);
                return route == null ? response : response.doOnError(failure -> route.failed(selected, failure));
            }

            var prepared = new AtomicBoolean();
            return exchange(context, request, selected, prepared)
                    .onErrorResume(WebClientRequestException.class, failure -> {
                        if (prepared.get() || !Egress.Http.refused(failure))
                            return Mono.error(failure);
                        route.failed(selected, failure);
                        Assets next = route.alternative();
                        if (next == null)
                            return Mono.error(failure);
                        Logger.info(
                                true,
                                "Vortex",
                                "Switching listener before HTTP send: requestId={}",
                                context.getX_request_id());
                        return exchange(context, request, next, prepared).doOnError(error -> route.failed(next, error));
                    }).onErrorMap(WebClientRequestException.class, failure -> {
                        // Preserve local policy failures raised inside the connector's pre-write callback.
                        Throwable cause = failure.getCause();
                        return cause instanceof RouteFailure || cause instanceof ResponseStatusException
                                || cause instanceof ClassifiedException ? cause : failure;
                    });
        });
    }

    /**
     * Builds a buffered response from a response body that has already been judged safe to materialize.
     *
     * @param responseEntity downstream response entity
     * @param ip             client IP for logging
     * @param method         incoming HTTP method
     * @param path           incoming request path
     * @return buffered response
     */
    private Mono<ServerResponse> buildBufferedResponse(
            ResponseEntity<Flux<DataBuffer>> responseEntity,
            String ip,
            String method,
            String path) {
        Logger.info(
                false,
                "Vortex",
                "Downstream response header names: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_RECV_HEADERS, {}",
                ip,
                method,
                path,
                responseEntity.getHeaders().headerNames());

        ServerResponse.BodyBuilder responseBuilder = ServerResponse.status(responseEntity.getStatusCode());
        copyResponseHeaders(responseBuilder, responseEntity.getHeaders());
        if (responseEntity.getHeaders().getContentLength() >= 0) {
            responseBuilder.contentLength(responseEntity.getHeaders().getContentLength());
        }

        Flux<DataBuffer> bodyFlux = responseEntity.getBody();
        boolean bodyForbidden = HttpMethod.HEAD.matches(method) || responseEntity.getStatusCode().is1xxInformational()
                || responseEntity.getStatusCode().value() == 204 || responseEntity.getStatusCode().value() == 304;
        if (bodyFlux == null) {
            return buildEmptyBufferedResponse(responseBuilder, ip, method, path);
        }
        if (bodyForbidden) {
            return discardResponseBody(bodyFlux).then(buildEmptyBufferedResponse(responseBuilder, ip, method, path));
        }

        long declaredLength = responseEntity.getHeaders().getContentLength();
        if (declaredLength > Math.toIntExact(Holder.get().getMaxBufferedResponseSize())) {
            return discardResponseBody(bodyFlux).then(
                    Mono.error(
                            new DataBufferLimitException("Atomic response exceeds buffered limit of "
                                    + Math.toIntExact(Holder.get().getMaxBufferedResponseSize()) + " bytes")));
        }

        return collectBufferedBody(bodyFlux, declaredLength).flatMap(body -> Mono.deferContextual(contextView -> {
            Context context = contextView.getOrDefault(Context.class, null);
            if (context == null) {
                body.close();
                return Mono.error(new IllegalStateException("Vortex request context is missing"));
            }
            int bodyLength = body.length();
            if (declaredLength >= 0 && bodyLength != declaredLength) {
                body.close();
                return Mono.error(
                        new DataBufferLimitException("Atomic response length mismatch: declared=" + declaredLength
                                + ", actual=" + bodyLength));
            }
            if (bodyLength > 0) {
                Logger.info(
                        false,
                        "Vortex",
                        "Received buffered content: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_RECV_CONTENT_BUFFERED, bytes={}",
                        ip,
                        method,
                        path,
                        bodyLength);
                return Octets.own(
                        responseBuilder.contentLength(bodyLength)
                                .body(BodyInserters.fromDataBuffers(Octets.chunks(body))),
                        body);
            }
            body.close();
            return buildEmptyBufferedResponse(responseBuilder, ip, method, path);
        })).switchIfEmpty(Mono.defer(() -> buildEmptyBufferedResponse(responseBuilder, ip, method, path)));
    }

    /**
     * Builds an empty buffered response.
     *
     * @param responseBuilder response builder
     * @param ip              client IP for logging
     * @param method          incoming HTTP method
     * @param path            incoming request path
     * @return empty response
     */
    private Mono<ServerResponse> buildEmptyBufferedResponse(
            ServerResponse.BodyBuilder responseBuilder,
            String ip,
            String method,
            String path) {
        Logger.warn(
                false,
                "Vortex",
                "Received buffered content is empty: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_RECV_CONTENT_BUFFERED",
                ip,
                method,
                path);
        return responseBuilder.build();
    }

    /**
     * Builds a streaming response without materializing the downstream body.
     *
     * @param responseEntity downstream response entity
     * @param ip             client IP for logging
     * @param method         incoming HTTP method
     * @param path           incoming request path
     * @param delivery       realtime-stream or download delivery mode
     * @return streaming response
     */
    private Mono<ServerResponse> buildStreamingResponse(
            ResponseEntity<Flux<DataBuffer>> responseEntity,
            Delivery delivery,
            String ip,
            String method,
            String path) {
        ServerResponse.BodyBuilder responseBuilder = ServerResponse.status(responseEntity.getStatusCode());
        Logger.debug(
                false,
                "Vortex",
                "Downstream response header names: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_RECV_HEADERS, mode={}, {}",
                ip,
                method,
                path,
                delivery,
                responseEntity.getHeaders().headerNames());

        copyResponseHeaders(responseBuilder, responseEntity.getHeaders());

        if (responseEntity.getHeaders().getContentLength() >= 0) {
            responseBuilder.contentLength(responseEntity.getHeaders().getContentLength());
        }

        Flux<DataBuffer> bodyFlux = responseEntity.getBody() == null ? Flux.empty()
                : responseEntity.getBody().doOnNext(
                        dataBuffer -> Logger.debug(
                                false,
                                "Vortex",
                                "Received data chunk, size: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_RECV_STREAM_CHUNK, mode={}, {} bytes",
                                ip,
                                method,
                                path,
                                delivery,
                                dataBuffer.readableByteCount()))
                        .doOnDiscard(PooledDataBuffer.class, Octets::release);

        bodyFlux = FlowEnforcer.relay(bodyFlux, delivery);

        return responseBuilder.body(BodyInserters.fromDataBuffers(bodyFlux));
    }

    /**
     * Builds the target URI for the downstream request.
     *
     * @param assets  The configured assets for the target executor.
     * @param context The request context.
     * @param baseUrl The already resolved downstream base URL for a relative route.
     * @param array   whether the original body is a JSON array whose verified context belongs in the query
     * @return The constructed target URI string, including query parameters.
     */
    private URI buildTargetUri(Assets assets, Context context, String baseUrl, boolean array) {
        URI routeUri = UrlKit.toURI(assets.getUrl());
        String routeUrl = ServiceRoutes.stripQueryAndFragment(assets.getUrl());
        String routeBaseUrl = routeUri.isAbsolute() ? routeUrl : ServiceRoutes.joinPath(baseUrl, routeUrl);
        if (StringKit.isNotBlank(routeUri.getRawQuery())) {
            routeBaseUrl += Symbol.QUESTION_MARK + routeUri.getRawQuery();
        }
        return context.forwardUri(routeBaseUrl, context.getHttpMethod() == Http.Method.GET || array);
    }

    /**
     * Restricts connection fallback to registered buffered operations with materialized inputs. Ordinary safe methods
     * retain their existing retry budget. Streams and multipart parts never get a second subscriber.
     *
     * @param asset   admitted operation
     * @param request inbound HTTP request
     * @param context authorized request state
     * @return whether another socket may be tried before this request starts writing
     */
    private boolean canSwitch(Assets asset, ServerRequest request, Context context) {
        return asset.getInstances() != null && asset.getInstances().size() == 1
                && !Egress.Http.isRetrySafe(context.getHttpMethod().name())
                && Delivery.of(asset.getStream()) == Delivery.BUFFERED
                && !Boolean.TRUE.equals(request.exchange().getAttribute(Context.RAW_BODY_PASSTHROUGH_ATTRIBUTE))
                && !Boolean.TRUE.equals(request.exchange().getAttribute(Context.JSON_ARRAY_BODY_ATTRIBUTE))
                && request.headers().contentType()
                        .filter(org.springframework.http.MediaType.MULTIPART_FORM_DATA::isCompatibleWith).isEmpty();
    }

    /**
     * Collects a downstream response body while enforcing the buffered-response size limit.
     *
     * @param bodyFlux       downstream response buffers
     * @param declaredLength validated downstream Content-Length, or {@code -1} when absent
     * @return buffered body with an attached response-byte lease
     */
    private Mono<Octets.BufferedBody> collectBufferedBody(Flux<DataBuffer> bodyFlux, long declaredLength) {
        return Octets.readForRelay(
                bodyFlux,
                Math.toIntExact(Holder.get().getMaxBufferedResponseSize()),
                Holder.responseBufferBudget(),
                declaredLength);
    }

    /**
     * Copies downstream response headers to the gateway response.
     *
     * @param responseBuilder response builder
     * @param source          downstream response headers
     */
    private void copyResponseHeaders(ServerResponse.BodyBuilder responseBuilder, HttpHeaders source) {
        responseBuilder.headers(headers -> {
            headers.addAll(source);
            headers.remove(Http.Header.HOST);
            headers.remove(Http.Header.TRANSFER_ENCODING);
            headers.remove(Http.Header.CONTENT_LENGTH);
            headers.remove(Http.Auth.FORWARD_PROOF_HEADER);
        });
    }

    /**
     * Drains a downstream body that cannot be forwarded and releases every received pooled buffer.
     *
     * @param bodyFlux downstream response buffers
     * @return completion after the connection is reusable
     */
    private Mono<Void> discardResponseBody(Flux<DataBuffer> bodyFlux) {
        return Octets.discard(bodyFlux);
    }

    /**
     * Serializes the outgoing JSON while preserving the normalized request values.
     *
     * @param context   request context with the normalized parameter fallback
     * @param exactBody merged JSON request object, when parsed from a JSON body
     * @return downstream HTTP body bytes
     */
    private byte[] encodeJsonRequest(Context context, JsonValue.ObjectValue exactBody) {
        return exactBody == null
                ? fixJsonEncoding(JsonKit.toJsonString(context.getParameters())).getBytes(Charset.UTF_8)
                : JsonKit.writeValue(exactBody);
    }

    /**
     * Prepares a transport attempt using only the verified operation and its original request data.
     *
     * @param context  admitted exchange
     * @param request  original HTTP request
     * @param assets   candidate bound to one listener
     * @param prepared shared preparation gate, or null for the ordinary transport
     * @return response from the selected connection
     */
    private Mono<ServerResponse> exchange(
            Context context,
            ServerRequest request,
            Assets assets,
            AtomicBoolean prepared) {
        final String method = request.method().name();
        final String path = request.path();
        final String ip = context.getX_request_ip();

        URI deployment = ServiceRoutes.resolve(assets);
        String baseUrl = deployment.toASCIIString();
        URI targetUri = buildTargetUri(
                assets,
                context,
                baseUrl,
                Boolean.TRUE.equals(request.exchange().getAttribute(Context.JSON_ARRAY_BODY_ATTRIBUTE)) || Boolean.TRUE
                        .equals(request.exchange().getAttribute(Context.RAW_BODY_PASSTHROUGH_ATTRIBUTE)));
        Logger.info(
                true,
                "Vortex",
                "Route selected: protocol=http, method={}, appId={}, requestId={}, event=HTTP_ROUTER_URI",
                method,
                assets.getApp_id(),
                context.getX_request_id());

        HttpMethod downstreamMethod = HttpMethod.valueOf(context.getHttpMethod().value());
        if (RetiredForwarding.declared(assets)) {
            return Mono.error(new ResponseStatusException(HttpStatusCode.valueOf(Http.Status.SERVICE_UNAVAILABLE)));
        }
        boolean single = prepared != null
                || context.isAuthenticated() && !Egress.Http.isRetrySafe(downstreamMethod.name());
        WebClient.RequestBodySpec bodySpec;
        if (prepared != null) {
            bodySpec = Egress.Http.requestOnce(downstreamMethod, targetUri, prepared).httpRequest(outgoing -> {
                if (!targetUri.equals(outgoing.getURI()) || !deployment.equals(ServiceRoutes.resolve(assets)))
                    throw RouteFailure.unavailable();
                identity(outgoing.getHeaders(), context.outboundIdentity(targetUri, assets));
            });
        } else {
            bodySpec = single ? Egress.Http.requestOnce(downstreamMethod, targetUri)
                    : Egress.Http.request(downstreamMethod, targetUri);
        }
        Logger.info(
                true,
                "Vortex",
                "HTTP method: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_METHOD, {}",
                ip,
                method,
                path,
                context.getHttpMethod());

        bodySpec.headers(headers -> {
            Egress.Http.headers(request.headers().asHttpHeaders(), context.getHeaders(), headers);
            headers.remove(Http.Auth.SERVICE_TOKEN_HEADER);
            if (prepared == null)
                identity(headers, context.outboundIdentity(targetUri));
            headers.clearContentHeaders();
        });
        Logger.debug(
                true,
                "Vortex",
                "Request header names: protocol=http, clientIp={}, method={}, path={}, headerNames={}",
                ip,
                method,
                path,
                context.getHeaders().keySet());
        Logger.debug(
                true,
                "Vortex",
                "Request parameter names: protocol=http, clientIp={}, method={}, path={}, parameterNames={}",
                ip,
                method,
                path,
                context.getParameters().keySet());
        Logger.info(
                true,
                "Vortex",
                "Headers configured: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_HEADERS",
                ip,
                method,
                path);

        if (context.getHttpMethod() != Http.Method.GET) {
            org.springframework.http.MediaType mediaType = request.headers().contentType().orElse(null);
            if (mediaType != null) {
                if (Boolean.TRUE.equals(request.exchange().getAttribute(Context.RAW_BODY_PASSTHROUGH_ATTRIBUTE))) {
                    bodySpec.contentType(mediaType);
                    request.headers().contentLength().ifPresent(bodySpec::contentLength);
                    bodySpec.body(
                            BodyInserters.fromDataBuffers(
                                    request.exchange().getRequest().getBody()
                                            .doOnDiscard(PooledDataBuffer.class, Octets::release)));
                } else if (org.springframework.http.MediaType.MULTIPART_FORM_DATA.isCompatibleWith(mediaType)) {
                    handleMultipartBody(bodySpec, request, context, ip, method, path);
                } else if (MediaType.isJson(mediaType.toString())) {
                    handleJsonRequestBody(bodySpec, request, context, ip, method, path);
                } else if (org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED.isCompatibleWith(mediaType)) {
                    handleFormRequestBody(bodySpec, context, ip, method, path);
                } else {
                    Logger.info(
                            true,
                            "Vortex",
                            "Unsupported media type: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_UNSUPPORTED, {}",
                            ip,
                            method,
                            path,
                            mediaType);
                    handleFormRequestBody(bodySpec, context, ip, method, path);
                }
            } else {
                Logger.info(
                        true,
                        "Vortex",
                        "No Content-Type header, defaulting to form data: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_DEFAULT",
                        ip,
                        method,
                        path);
                handleFormRequestBody(bodySpec, context, ip, method, path);
            }
        } else {
            Logger.info(
                    true,
                    "Vortex",
                    "GET request, no content processing: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_GET",
                    ip,
                    method,
                    path);
        }

        Logger.info(
                true,
                "Vortex",
                "Sending request: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_SEND",
                ip,
                method,
                path);

        return send(bodySpec, assets, targetUri, ip, method, path, context.getX_request_id(), single);
    }

    /**
     * Handles the execution for an ATOMIC request using buffered downstream response passthrough.
     * <p>
     * A downstream response with Content-Length acquires that exact logical capacity. A response without it acquires
     * the configured buffered-response maximum before source subscription. Both are materialized into bounded segments
     * before the {@link ServerResponse} is returned, and ownership remains active through the gateway network write,
     * including cancellation.
     * </p>
     *
     * @param bodySpec  the downstream request specification
     * @param assets    resolved route asset used by retry policy
     * @param targetUri downstream target URI used by retry diagnostics
     * @param ip        the client IP for logging
     * @param method    the incoming request method for logging
     * @param path      the incoming request path for logging
     * @param requestId server-generated identifier for cancellation diagnostics
     * @param single    whether the request must be sent at most once
     * @return a buffered {@link ServerResponse}
     */
    private Mono<ServerResponse> executeBuffering(
            WebClient.RequestBodySpec bodySpec,
            Assets assets,
            URI targetUri,
            String ip,
            String method,
            String path,
            String requestId,
            boolean single) {
        HttpMethod httpMethod = HttpMethod.valueOf(method);
        Mono<ResponseEntity<Flux<DataBuffer>>> response = bodySpec.retrieve()
                .onStatus(status -> status.isError(), ReactiveErrorHandler::upstreamFailure)
                .toEntityFlux(DataBuffer.class);
        var guarded = single ? Egress.Http.guard(response, Normal._0)
                : Egress.Http.guard(
                        response,
                        Normal._0,
                        Egress.Http.retryAttempts(assets, httpMethod),
                        "rest-atomic",
                        method,
                        targetUri);
        return guarded.flatMap(responseEntity -> {
            Logger.info(
                    false,
                    "Vortex",
                    "Received downstream status: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_RECV_BUFFERED, {}",
                    ip,
                    method,
                    path,
                    responseEntity.getStatusCode());

            return buildBufferedResponse(responseEntity, ip, method, path);
        }).doOnSubscribe(
                (ConsumerX<Object>) ignored -> Logger.info(
                        true,
                        "Vortex",
                        "Request subscribed (Buffering).: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_SUBSCRIBE",
                        ip,
                        method,
                        path))
                .doOnSuccess(
                        serverResponse -> Logger.info(
                                false,
                                "Vortex",
                                "Successfully built ServerResponse with status: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_SUCCESS, {} (Buffering)",
                                ip,
                                method,
                                path,
                                serverResponse.statusCode()))
                .doOnCancel(() -> FAILURES.failed(Errors.Type.CANCELLED, 0, null, requestId));
    }

    /**
     * Handles a realtime-streaming or download response without materializing its body.
     * <p>
     * The response entity exposes a downstream {@link DataBuffer} stream that is written with a raw data-buffer body
     * inserter so long-lived streams and large files are not materialized in memory. The mode-specific lease remains
     * owned until response termination.
     * </p>
     *
     * @param bodySpec  downstream request specification
     * @param assets    resolved route asset used by retry policy
     * @param targetUri downstream target URI used by retry diagnostics
     * @param delivery  realtime-stream or download delivery mode
     * @param ip        client IP for logging
     * @param method    incoming HTTP method
     * @param path      incoming request path
     * @param requestId server-generated identifier for cancellation diagnostics
     * @param single    whether the request must be sent at most once
     * @return proxied streaming response
     */
    private Mono<ServerResponse> executeStreaming(
            WebClient.RequestBodySpec bodySpec,
            Assets assets,
            URI targetUri,
            Delivery delivery,
            String ip,
            String method,
            String path,
            String requestId,
            boolean single) {
        HttpMethod httpMethod = HttpMethod.valueOf(method);
        Mono<ResponseEntity<Flux<DataBuffer>>> response = bodySpec.retrieve()
                .onStatus(status -> status.isError(), ReactiveErrorHandler::upstreamFailure)
                .toEntityFlux(DataBuffer.class);
        var guarded = single ? Egress.Http.guard(response, Normal._0)
                : Egress.Http.guard(
                        response,
                        Normal._0,
                        Egress.Http.retryAttempts(assets, httpMethod),
                        "rest-streaming",
                        method,
                        targetUri);
        return guarded.flatMap(responseEntity -> buildStreamingResponse(responseEntity, delivery, ip, method, path))
                .doOnSubscribe(
                        (ConsumerX<Object>) ignored -> Logger.info(
                                true,
                                "Vortex",
                                "Request subscribed (Streaming).: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_SUBSCRIBE",
                                ip,
                                method,
                                path))
                .doOnSuccess(
                        serverResponse -> Logger.info(
                                false,
                                "Vortex",
                                "Successfully built ServerResponse with status: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_SUCCESS, {} (Streaming)",
                                ip,
                                method,
                                path,
                                serverResponse.statusCode()))
                .doOnCancel(() -> FAILURES.failed(Errors.Type.CANCELLED, 0, null, requestId));
    }

    /**
     * Handles a form-urlencoded request body.
     *
     * @param bodySpec The request body specification.
     * @param context  The request context.
     * @param ip       The client IP for logging.
     * @param method   The HTTP method for logging.
     * @param path     The request path for logging.
     */
    private void handleFormRequestBody(
            WebClient.RequestBodySpec bodySpec,
            Context context,
            String ip,
            String method,
            String path) {
        Map<String, Object> params = context.getParameters();
        if (!params.isEmpty()) {
            var form = new MutableObject<BodyInserters.FormInserter<String>>();
            context.forEachParameter((name, value) -> {
                if (form.get() == null) {
                    form.set(BodyInserters.fromFormData(name, value));
                } else {
                    form.get().with(name, value);
                }
            });
            bodySpec.contentType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED);
            if (form.get() != null) {
                bodySpec.body(form.get());
            }
            Logger.info(
                    true,
                    "Vortex",
                    "Form content configured: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_FORM, parameterCount={}, fieldNames={}",
                    ip,
                    method,
                    path,
                    params.size(),
                    params.keySet());
        } else {
            Logger.info(
                    true,
                    "Vortex",
                    "No form parameters to configure: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_FORM",
                    ip,
                    method,
                    path);
        }
    }

    /**
     * Handles a JSON request body.
     *
     * @param bodySpec The request body specification.
     * @param request  The current server request.
     * @param context  The request context.
     * @param ip       The client IP for logging.
     * @param method   The HTTP method for logging.
     * @param path     The request path for logging.
     */
    private void handleJsonRequestBody(
            WebClient.RequestBodySpec bodySpec,
            ServerRequest request,
            Context context,
            String ip,
            String method,
            String path) {
        if (Boolean.TRUE.equals(request.exchange().getAttribute(Context.JSON_ARRAY_BODY_ATTRIBUTE))) {
            org.springframework.http.MediaType mediaType = request.headers().contentType()
                    .orElse(org.springframework.http.MediaType.APPLICATION_JSON);
            bodySpec.contentType(mediaType);
            request.headers().contentLength().ifPresent(length -> bodySpec.contentLength(length));
            bodySpec.body(BodyInserters.fromDataBuffers(request.exchange().getRequest().getBody()));
            Logger.info(
                    true,
                    "Vortex",
                    "JSON array content configured: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_JSON_ARRAY",
                    ip,
                    method,
                    path);
            return;
        }

        JsonValue.ObjectValue exactBody = context.forwardJsonRequestBody();
        if (exactBody != null || !context.getParameters().isEmpty()) {
            byte[] body = encodeJsonRequest(context, exactBody);
            Logger.debug(
                    true,
                    "Vortex",
                    "JSON prepared: protocol=http, clientIp={}, method={}, path={}, event=HTTP_BEFORE_SEND, bytes={}",
                    ip,
                    method,
                    path,
                    body.length);

            bodySpec.contentType(org.springframework.http.MediaType.APPLICATION_JSON).contentLength(body.length)
                    .bodyValue(body);

            Logger.info(
                    true,
                    "Vortex",
                    "JSON content configured: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_JSON, parameterCount={}",
                    ip,
                    method,
                    path,
                    exactBody == null ? context.getParameters().size() : exactBody.values().size());
        } else {
            Logger.info(
                    true,
                    "Vortex",
                    "No JSON parameters to configure: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_JSON",
                    ip,
                    method,
                    path);
        }
    }

    /**
     * Writes the qualified multipart values using the cached input for ordering. WebFlux writes each attachment
     * directly from its original part without aggregating it in the gateway.
     *
     * @param bodySpec downstream request body
     * @param request  incoming request with cached multipart data
     * @param context  qualified request context
     * @param ip       client IP for logging
     * @param method   HTTP method for logging
     * @param path     request path for logging
     */
    private void handleMultipartBody(
            WebClient.RequestBodySpec bodySpec,
            ServerRequest request,
            Context context,
            String ip,
            String method,
            String path) {
        var attachments = context.getFilePartValues();
        Map<String, Object> params = context.getParameters();
        if (!attachments.isEmpty() || !params.isEmpty()) {
            Mono<? extends Map<String, List<Part>>> order = attachments.keySet().stream().anyMatch(params::containsKey)
                    ? request.exchange().getMultipartData()
                    : Mono.just(Map.of());
            bodySpec.body((output, hints) -> order.flatMap(original -> {
                var multipart = new MultipartBodyBuilder();
                context.forEachMultipart(original, (name, value) -> {
                    var part = multipart.part(name, value);
                    // Spring omits an explicitly empty filename, which would turn a file into a form field.
                    if (value instanceof FilePart file && StringKit.isBlank(file.filename())) {
                        part.headers(headers -> headers.setContentDisposition(file.headers().getContentDisposition()));
                    }
                });
                return BodyInserters.fromMultipartData(multipart.build()).insert(output, hints);
            }));
            Logger.info(
                    true,
                    "Vortex",
                    "Multipart content configured: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_MULTIPART, attachmentFields={}, parameterCount={}",
                    ip,
                    method,
                    path,
                    attachments.size(),
                    params.size());
        }
    }

    /**
     * Supplies only the gateway-issued identity for the final HTTP destination.
     *
     * @param headers outgoing request headers
     * @param token   service credential, or null when disabled
     */
    private void identity(HttpHeaders headers, String token) {
        if (token != null) {
            headers.remove(Http.Header.HOST);
            headers.set(Http.Auth.SERVICE_TOKEN_HEADER, token);
        }
    }

    /**
     * Executes the prepared request through Egress with the configured response delivery mode.
     *
     * @param bodySpec  prepared downstream request
     * @param assets    selected route
     * @param targetUri final downstream URI
     * @param ip        client IP
     * @param method    incoming HTTP method
     * @param path      incoming request path
     * @param requestId gateway request identifier
     * @param single    whether the operation must be sent at most once
     * @return proxied response
     */
    private Mono<ServerResponse> send(
            WebClient.RequestBodySpec bodySpec,
            Assets assets,
            URI targetUri,
            String ip,
            String method,
            String path,
            String requestId,
            boolean single) {
        Delivery delivery = Delivery.of(assets.getStream());
        boolean isStreaming = delivery != Delivery.BUFFERED;

        if (isStreaming) {
            Logger.info(
                    true,
                    "Vortex",
                    "Using STREAMING mode (stream=2, exchangeToMono): protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_STRATEGY",
                    ip,
                    method,
                    path);
            return executeStreaming(bodySpec, assets, targetUri, delivery, ip, method, path, requestId, single);
        } else {
            Logger.info(
                    true,
                    "Vortex",
                    "Using ATOMIC mode (stream=1, buffered passthrough): protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_STRATEGY",
                    ip,
                    method,
                    path);
            return executeBuffering(bodySpec, assets, targetUri, ip, method, path, requestId, single);
        }
    }

    /**
     * Represents the retired forwarding options so their presence can be rejected before Egress.
     *
     * @param forwardDecision former forwarding decision option
     * @param forward         former forwarding option
     */
    private record RetiredForwarding(JsonValue forwardDecision, JsonValue forward) {

        /**
         * Checks whether the reserved platform metadata still declares either retired option.
         *
         * @param asset qualified REST route
         * @return whether the route declares a retired option
         */
        private static boolean declared(Assets asset) {
            if (StringKit.isBlank(asset.getMetadata())) {
                return false;
            }
            JsonValue decoded = JsonKit.readValue(asset.getMetadata().getBytes(Charset.UTF_8), 64, true);
            if (decoded instanceof JsonValue.ObjectValue root
                    && root.values().get(MetadataCodec.ROOT) instanceof JsonValue.ObjectValue platform) {
                RetiredForwarding options = Egress.configuration(platform, RetiredForwarding.class);
                return options.forwardDecision() != null || options.forward() != null;
            }
            return false;
        }

    }

}
