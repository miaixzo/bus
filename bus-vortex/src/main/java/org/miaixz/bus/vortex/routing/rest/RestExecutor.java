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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.PooledDataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.http.codec.multipart.FormFieldPart;
import org.springframework.http.codec.multipart.Part;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;

import org.miaixz.bus.auth.guard.ForwardDecision;
import org.miaixz.bus.auth.guard.ForwardDecision.Payload;
import org.miaixz.bus.auth.guard.GuardEvaluator.Mode;
import org.miaixz.bus.auth.guard.SignValidator;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.Algorithm;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.NonNull;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.core.xyz.UrlKit;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.registry.MetadataCodec;
import org.miaixz.bus.cortex.registry.ServiceRoutes;
import org.miaixz.bus.crypto.Builder;
import org.miaixz.bus.errors.ComponentFailure;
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
        final String method = request.method().name();
        final String path = request.path();
        final String ip = context.getX_request_ip();

        URI deployment = ServiceRoutes.resolve(context.getAssets());
        String baseUrl = deployment.toASCIIString();
        Logger.info(
                true,
                "Vortex",
                "Base URL: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_BASEURL, {}",
                ip,
                method,
                path,
                baseUrl);

        Assets assets = context.getAssets();
        URI targetUri = buildTargetUri(
                assets,
                context,
                baseUrl,
                Boolean.TRUE.equals(request.exchange().getAttribute(Context.JSON_ARRAY_BODY_ATTRIBUTE)));
        Logger.info(
                true,
                "Vortex",
                "Target URI: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_URI, {}",
                ip,
                method,
                path,
                targetUri);

        HttpMethod downstreamMethod = HttpMethod.valueOf(context.getHttpMethod().value());
        var legacyProof = context.getForwardProof();
        var decision = context.takeForwardDecision();
        var cortex = MetadataCodec.nested(MetadataCodec.root(assets.getMetadata()), MetadataCodec.ROOT);
        var decisionMetadata = MetadataCodec.nested(cortex, "forwardDecision");
        Payload payload = Payload.HTTP_BODY_V1;
        if (cortex.containsKey("forwardDecision")) {
            var version = decisionMetadata.get("version");
            if (decision == null || !(decisionMetadata.get("mode") instanceof String mode)
                    || !Mode.REQUIRED.name().equalsIgnoreCase(mode) || !(version instanceof Number number)
                    || !String.valueOf(Normal._1).equals(number.toString())
                    || !(decisionMetadata.get("payload") instanceof String format)) {
                return Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
            }
            try {
                payload = Payload.of(format);
            } catch (IllegalArgumentException unsupported) {
                return Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
            }
        }
        if (cortex.containsKey("forward") && legacyProof == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        }
        boolean signed = legacyProof != null || decision != null;
        if (signed && (legacyProof != null && decision != null || !secureTarget(deployment, targetUri))) {
            return Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        }
        String serviceToken = context.outboundIdentity(targetUri);
        WebClient.RequestBodySpec bodySpec = signed ? Egress.Http.requestOnce(downstreamMethod, targetUri)
                : Egress.Http.request(downstreamMethod, targetUri);
        Logger.info(
                true,
                "Vortex",
                "HTTP method: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_METHOD, {}",
                ip,
                method,
                path,
                context.getHttpMethod());

        bodySpec.headers(headers -> {
            headers.addAll(request.headers().asHttpHeaders());
            context.getHeaders().forEach((name, value) -> {
                if (StringKit.isNotBlank(name) && value != null) {
                    headers.remove(name);
                    headers.add(name, value);
                }
            });
            headers.remove(Http.Auth.FORWARD_PROOF_HEADER);
            headers.remove(Http.Auth.SERVICE_TOKEN_HEADER);
            if (signed || serviceToken != null)
                headers.remove(Http.Header.HOST);
            if (serviceToken != null)
                headers.set(Http.Auth.SERVICE_TOKEN_HEADER, serviceToken);
            headers.clearContentHeaders();
        });
        Logger.debug(
                true,
                "Vortex",
                "Request header snapshot: protocol=http, clientIp={}, method={}, path={}, targetUri={}",
                ip,
                method,
                path,
                targetUri);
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

        if (payload == Payload.MULTIPART_PARTS_V1) {
            if (context.getHttpMethod() != Http.Method.POST) {
                return Mono.error(new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED));
            }
            if (!(decisionMetadata.get("textPart") instanceof String textPart)
                    || !(decisionMetadata.get("filePart") instanceof String filePart) || StringKit.isBlank(textPart)
                    || StringKit.isBlank(filePart) || textPart.equals(filePart)) {
                return Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
            }
            return forwardMultipart(request, bodySpec, deployment, targetUri, decision, textPart, filePart).flatMap(
                    authorized -> send(
                            authorized,
                            assets,
                            targetUri,
                            ip,
                            method,
                            path,
                            context.getX_request_id(),
                            true));
        }

        byte[] forwardedBody = null;
        if (signed && context.getHttpMethod() == Http.Method.POST) {
            MediaType mediaType = request.headers().contentType().orElse(null);
            if (mediaType == null
                    || !(MediaType.APPLICATION_FORM_URLENCODED.isCompatibleWith(mediaType)
                            || org.miaixz.bus.core.net.MediaType.isJson(mediaType.toString()))
                    || Boolean.TRUE.equals(request.exchange().getAttribute(Context.JSON_ARRAY_BODY_ATTRIBUTE))
                    || Boolean.TRUE.equals(request.exchange().getAttribute(Context.RAW_BODY_PASSTHROUGH_ATTRIBUTE))) {
                return Mono.error(new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE));
            }
            byte[] body = encodeJsonRequest(context, context.forwardJsonRequestBody());
            if (body.length > SignValidator.FORWARD_BODY_LIMIT)
                return Mono.error(new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE));
            forwardedBody = body;
            bodySpec.headers(headers -> headers.remove(Http.Header.CONTENT_ENCODING))
                    .contentType(MediaType.APPLICATION_JSON).contentLength(body.length).bodyValue(body);
        } else if (context.getHttpMethod() != Http.Method.GET) {
            if (signed)
                return Mono.error(new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED));
            MediaType mediaType = request.headers().contentType().orElse(null);
            if (mediaType != null) {
                if (Boolean.TRUE.equals(request.exchange().getAttribute(Context.RAW_BODY_PASSTHROUGH_ATTRIBUTE))) {
                    bodySpec.contentType(mediaType);
                    request.headers().contentLength().ifPresent(bodySpec::contentLength);
                    bodySpec.body(
                            BodyInserters.fromDataBuffers(
                                    request.exchange().getRequest().getBody()
                                            .doOnDiscard(PooledDataBuffer.class, Octets::release)));
                } else if (MediaType.MULTIPART_FORM_DATA.isCompatibleWith(mediaType)) {
                    handleMultipartBody(bodySpec, context, ip, method, path);
                } else if (org.miaixz.bus.core.net.MediaType.isJson(mediaType.toString())) {
                    handleJsonRequestBody(bodySpec, request, context, ip, method, path);
                } else if (MediaType.APPLICATION_FORM_URLENCODED.isCompatibleWith(mediaType)) {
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
            if (signed && (request.headers().contentLength().orElse((long) Normal._0) > Normal._0
                    || request.headers().asHttpHeaders().containsHeader(Http.Header.TRANSFER_ENCODING))) {
                return Mono.error(new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED));
            }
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

        if (!signed)
            return send(bodySpec, assets, targetUri, ip, method, path, context.getX_request_id(), false);

        byte[] body = forwardedBody;
        Mono<String> proof = decision == null
                ? Mono.fromCallable(() -> legacyProof.apply(targetUri, body == null ? null : body.clone()))
                : Mono.defer(
                        () -> decision.apply(
                                new Context.PreparedRequest(deployment, targetUri,
                                        ForwardDecision.RequestRoute
                                                .of(
                                                        downstreamMethod.name(),
                                                        targetUri.getRawPath(),
                                                        deployment.getRawPath(),
                                                        targetUri.getRawQuery(),
                                                        body == null ? null : MediaType.APPLICATION_JSON_VALUE,
                                                        Payload.HTTP_BODY_V1)
                                                .withBody(body == null ? Normal.EMPTY_BYTE_ARRAY : body))));
        return proof.filter(StringKit::isNotBlank)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))).flatMap(
                        value -> send(
                                bodySpec.header(Http.Auth.FORWARD_PROOF_HEADER, value),
                                assets,
                                targetUri,
                                ip,
                                method,
                                path,
                                context.getX_request_id(),
                                true));
    }

    /**
     * Authorizes the two validated multipart parts and reuses the framework multipart reader's stored file content.
     *
     * @param request    incoming multipart request
     * @param downstream prepared downstream request specification
     * @param deployment registered instance deployment
     * @param target     exact URI to which the multipart body will be sent
     * @param signer     bound business authorization callback
     * @param textName   configured textual field name
     * @param fileName   configured file field name
     * @return request specification carrying the authorized multipart body and proof
     */
    private Mono<WebClient.RequestBodySpec> forwardMultipart(
            ServerRequest request,
            WebClient.RequestBodySpec downstream,
            URI deployment,
            URI target,
            FunctionX<Context.PreparedRequest, Mono<String>> signer,
            String textName,
            String fileName) {
        if (request.headers().contentType().filter(MediaType.MULTIPART_FORM_DATA::isCompatibleWith).isEmpty()) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE));
        }
        return request.multipartData().flatMap(parts -> {
            List<Part> textFields = parts.get(textName);
            List<Part> files = parts.get(fileName);
            if (parts.size() != Normal._2 || textFields == null || textFields.size() != Normal._1
                    || !(textFields.getFirst() instanceof FormFieldPart field) || files == null
                    || files.size() != Normal._1 || !(files.getFirst() instanceof FilePart file)) {
                return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST));
            }
            byte[] text = field.value().getBytes(Charset.UTF_8);
            MediaType textType = new MediaType(MediaType.TEXT_PLAIN, Charset.UTF_8);
            MediaType fileType = file.headers().getContentType() == null ? MediaType.APPLICATION_OCTET_STREAM
                    : file.headers().getContentType();
            var textPart = new ForwardDecision.Part(textName, false, null, textType.toString(), text.length,
                    ForwardDecision.digest(text));
            long limit = Holder.getMaxMultipartRequestSize();
            if (text.length > limit) {
                return Mono.error(new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE));
            }
            return fileDigest(file, fileType, limit - text.length).flatMap(filePart -> {
                var coordinates = ForwardDecision.RequestRoute
                        .of(
                                Http.Method.POST.value(),
                                target.getRawPath(),
                                deployment.getRawPath(),
                                target.getRawQuery(),
                                MediaType.MULTIPART_FORM_DATA_VALUE,
                                Payload.MULTIPART_PARTS_V1)
                        .withDigest(ForwardDecision.multipartDigest(List.of(textPart, filePart)));
                return signer.apply(new Context.PreparedRequest(deployment, target, coordinates))
                        .filter(StringKit::isNotBlank)
                        .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE)))
                        .map(proof -> {
                            var outgoing = new MultipartBodyBuilder();
                            outgoing.part(textName, text, textType);
                            outgoing.asyncPart(fileName, file.content(), DataBuffer.class).filename(file.filename())
                                    .contentType(fileType);
                            downstream.headers(headers -> headers.remove(Http.Header.CONTENT_ENCODING));
                            downstream.header(Http.Auth.FORWARD_PROOF_HEADER, proof)
                                    .contentType(MediaType.MULTIPART_FORM_DATA)
                                    .body(BodyInserters.fromMultipartData(outgoing.build()));
                            return downstream;
                        });
            });
        });
    }

    /**
     * Computes a bounded SHA-256 digest without collecting the uploaded file into memory.
     *
     * @param file  stored request part
     * @param type  outgoing file content type
     * @param limit maximum file content bytes for this request
     * @return signed file coordinates
     */
    private Mono<ForwardDecision.Part> fileDigest(FilePart file, MediaType type, long limit) {
        return Mono.defer(() -> {
            var digest = Builder.createMessageDigest(Algorithm.SHA256.getValue(), null);
            var seen = new AtomicLong();
            return file.content().doOnNext(buffer -> {
                try (var values = buffer.readableByteBuffers()) {
                    if (seen.addAndGet(buffer.readableByteCount()) > limit)
                        throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE);
                    while (values.hasNext())
                        digest.update(values.next());
                } finally {
                    Octets.release(buffer);
                }
            }).doOnDiscard(PooledDataBuffer.class, Octets::release).then(
                    Mono.fromSupplier(
                            () -> new ForwardDecision.Part(file.name(), true, file.filename(), type.toString(),
                                    seen.get(), HexFormat.of().formatHex(digest.digest()))));
        });
    }

    /**
     * Checks the selected HTTPS deployment and its application path before requesting or sending a proof.
     *
     * @param deployment registered base of the selected service instance
     * @param target     actual downstream request URI
     * @return whether the target is inside the selected HTTPS deployment
     */
    private static boolean secureTarget(URI deployment, URI target) {
        String basePath = deployment.getRawPath();
        String path = target.getRawPath();
        return Protocol.HTTPS.name.equalsIgnoreCase(target.getScheme()) && target.getHost() != null
                && target.getUserInfo() == null && target.getFragment() == null && target.normalize().equals(target)
                && ServiceRoutes.origin(deployment).equals(ServiceRoutes.origin(target))
                && (path.equals(basePath) || path.startsWith(basePath + Symbol.SLASH));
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
     * @param single    whether this operation consumes a one-use proof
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
            MediaType mediaType = request.headers().contentType().orElse(MediaType.APPLICATION_JSON);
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

            bodySpec.contentType(MediaType.APPLICATION_JSON).contentLength(body.length).bodyValue(body);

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
     * Serializes the outgoing JSON once, using the same representation for signing and forwarding.
     *
     * @param context   request context with the legacy parameter fallback
     * @param exactBody merged JSON request object, when parsed from a JSON body
     * @return downstream HTTP body bytes
     */
    private byte[] encodeJsonRequest(Context context, JsonValue.ObjectValue exactBody) {
        return exactBody == null
                ? fixJsonEncoding(JsonKit.toJsonString(context.getParameters())).getBytes(Charset.UTF_8)
                : JsonKit.writeValue(exactBody);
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
            MultiValueMap<String, String> multiValueMap = new LinkedMultiValueMap<>(params.size());
            params.forEach((k, v) -> multiValueMap.add(k, String.valueOf(v)));
            bodySpec.contentType(MediaType.APPLICATION_FORM_URLENCODED).bodyValue(multiValueMap);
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
     * Handles a multipart/form-data request body.
     *
     * @param bodySpec The request body specification.
     * @param context  The request context.
     * @param ip       The client IP for logging.
     * @param method   The HTTP method for logging.
     * @param path     The request path for logging.
     */
    private void handleMultipartBody(
            WebClient.RequestBodySpec bodySpec,
            Context context,
            String ip,
            String method,
            String path) {
        Map<String, Part> fileParts = context.getFileParts();
        Map<String, Object> params = context.getParameters();
        if (!fileParts.isEmpty() || !params.isEmpty()) {
            MultiValueMap<String, Object> multipartData = new LinkedMultiValueMap<>();
            fileParts.forEach(multipartData::add);
            params.forEach((k, v) -> multipartData.add(k, String.valueOf(v)));
            bodySpec.body(BodyInserters.fromMultipartData(multipartData));
            Logger.info(
                    true,
                    "Vortex",
                    "Multipart content configured: protocol=http, clientIp={}, method={}, path={}, event=HTTP_ROUTER_MULTIPART, fileCount={}, parameterCount={}",
                    ip,
                    method,
                    path,
                    fileParts.size(),
                    params.size());
        }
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
        String routeUrl = stripQueryAndFragment(assets.getUrl());
        String routeBaseUrl = routeUri.isAbsolute() ? routeUrl : joinPath(baseUrl, routeUrl);
        String rawQuery = buildForwardQuery(context, routeUri.getRawQuery(), array);
        return UrlKit
                .toURI(StringKit.isBlank(rawQuery) ? routeBaseUrl : routeBaseUrl + Symbol.QUESTION_MARK + rawQuery);
    }

    /**
     * Builds the downstream REST query string after removing gateway control parameters.
     *
     * @param context       request context
     * @param assetRawQuery query configured on the route URL, if any
     * @param array         whether to forward verified parameters instead of the untrusted original array query
     * @return raw query string
     */
    private String buildForwardQuery(Context context, String assetRawQuery, boolean array) {
        List<String> parts = new ArrayList<>();
        if (StringKit.isNotBlank(assetRawQuery)) {
            parts.add(assetRawQuery);
        }
        Map<String, String> query = context.getQuery();
        if (!array && !query.isEmpty()) {
            query.forEach((key, value) -> addQueryPair(parts, key, value));
        }

        if (context.getHttpMethod() == Http.Method.GET || array) {
            Map<String, Object> parameters = context.getParameters();
            if (!parameters.isEmpty()) {
                parameters.forEach((key, value) -> {
                    parts.removeIf(part -> part.startsWith(key + Symbol.EQUAL));
                    addQueryPair(parts, key, String.valueOf(value));
                });
            }
        }

        return String.join(Symbol.AND, parts);
    }

    /**
     * Adds one query pair using UrlKit encoding rules.
     *
     * @param parts query parts
     * @param key   parameter key
     * @param value parameter value
     */
    private void addQueryPair(List<String> parts, String key, String value) {
        if (Args.isForwardingControlParameter(key)) {
            return;
        }
        parts.add(UrlKit.toQuery(Map.of(key, StringKit.toStringOrEmpty(value)), Charset.UTF_8));
    }

    /**
     * Appends a path to a base URL with one separator.
     *
     * @param baseUrl base URL
     * @param path    path suffix
     * @return joined URL
     */
    private String joinPath(String baseUrl, String path) {
        if (StringKit.isBlank(path)) {
            return baseUrl;
        }
        boolean baseEnds = baseUrl.endsWith(Symbol.SLASH);
        boolean pathStarts = path.startsWith(Symbol.SLASH);
        if (baseEnds && pathStarts) {
            return baseUrl + path.substring(1);
        }
        if (!baseEnds && !pathStarts) {
            return baseUrl + Symbol.SLASH + path;
        }
        return baseUrl + path;
    }

    /**
     * Removes query and fragment from one URL.
     *
     * @param url source URL
     * @return URL without query and fragment
     */
    private String stripQueryAndFragment(String url) {
        int queryIndex = url.indexOf(Symbol.C_QUESTION_MARK);
        int fragmentIndex = url.indexOf(Symbol.C_HASH);
        int end = url.length();
        if (queryIndex >= 0) {
            end = Math.min(end, queryIndex);
        }
        if (fragmentIndex >= 0) {
            end = Math.min(end, fragmentIndex);
        }
        return url.substring(0, end);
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
     * @param single    whether the request consumes a one-use proof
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
        var guarded = single ? Egress.Http.guardOnce(response, Normal._0)
                : Egress.Http.guard(
                        response,
                        Normal._0,
                        Egress.Http.retryAttempts(assets, httpMethod),
                        "rest-streaming",
                        method,
                        targetUri);
        return guarded.flatMap(responseEntity -> buildStreamingResponse(responseEntity, delivery, ip, method, path))
                .doOnSubscribe(
                        subscription -> Logger.info(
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
     * @param single    whether the request consumes a one-use proof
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
        var guarded = single ? Egress.Http.guardOnce(response, Normal._0)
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
                subscription -> Logger.info(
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
     * Drains a downstream body that cannot be forwarded and releases every received pooled buffer.
     *
     * @param bodyFlux downstream response buffers
     * @return completion after the connection is reusable
     */
    private Mono<Void> discardResponseBody(Flux<DataBuffer> bodyFlux) {
        return Octets.discard(bodyFlux);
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
     * Copies downstream response headers to the gateway response.
     *
     * @param responseBuilder response builder
     * @param source          downstream response headers
     */
    private void copyResponseHeaders(ServerResponse.BodyBuilder responseBuilder, HttpHeaders source) {
        responseBuilder.headers(headers -> {
            headers.addAll(source);
            headers.remove(HttpHeaders.HOST);
            headers.remove(HttpHeaders.TRANSFER_ENCODING);
            headers.remove(HttpHeaders.CONTENT_LENGTH);
            headers.remove(Http.Auth.FORWARD_PROOF_HEADER);
        });
    }

}
