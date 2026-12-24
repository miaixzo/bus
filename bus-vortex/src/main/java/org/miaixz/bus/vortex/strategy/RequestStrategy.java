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
package org.miaixz.bus.vortex.strategy;

import static org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED;
import static org.springframework.http.MediaType.MULTIPART_FORM_DATA;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.codec.FormHttpMessageReader;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.http.codec.multipart.FormFieldPart;
import org.springframework.http.codec.multipart.Part;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebExchangeDecorator;

import org.miaixz.bus.core.Order;
import org.miaixz.bus.core.center.map.multiple.ListValueMap;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Holder;
import org.miaixz.bus.vortex.Octets;
import org.miaixz.bus.vortex.magic.ErrorCode;

import reactor.core.publisher.Mono;

/**
 * Basic request strategy for routes without protocol-specific request parsing.
 * <p>
 * This class initializes request metadata and provides protected parsing operations for protocol request strategies.
 * Protocol-specific classes decide whether to parse and cache the body or pass the request through untouched.
 *
 * @author Kimi Liu
 */
@org.springframework.core.annotation.Order(Order.FIRST)
public class RequestStrategy extends AbstractStrategy {

    /**
     * Creates a request strategy.
     */
    public RequestStrategy() {
        // No initialization required.
    }

    /**
     * Selects the declared protocol of a specialized strategy or the protocols that use the generic stage.
     *
     * @param family requested gateway family
     * @return whether this stage participates in the chain
     */
    @Override
    public boolean supports(Family family) {
        return supports(family, protocol());
    }

    /**
     * Initializes common request metadata and continues without parsing the body.
     *
     * @param exchange The current server exchange.
     * @param chain    The next strategy in the chain.
     * @return A {@code Mono<Void>} that signals the completion of this strategy.
     */
    @Override
    public Mono<Void> apply(ServerWebExchange exchange, Chain chain) {
        return Mono.deferContextual(contextView -> {
            final Context context = contextView.get(Context.class);
            return chain.apply(prepare(exchange, context, false));
        });
    }

    /**
     * Initializes context request metadata and optionally supplies a default content type.
     *
     * @param exchange           current exchange
     * @param context            request context
     * @param defaultContentType whether missing content type should be defaulted for body parsing
     * @return prepared exchange
     */
    protected ServerWebExchange prepare(ServerWebExchange exchange, Context context, boolean defaultContentType) {
        context.setX_request_ipv4(this.getClientIp(exchange.getRequest()));
        context.setQuery(exchange.getRequest().getQueryParams());

        ServerWebExchange mutate = defaultContentType ? setContentType(exchange) : exchange;
        ServerHttpRequest request = mutate.getRequest();
        Logger.debug(
                true,
                "Vortex",
                "Request headers captured: strategy=request, clientIp={}, path={}, headerCount={}, contentType={}",
                context.getX_request_ip(),
                request.getURI().getPath(),
                request.getHeaders().size(),
                request.getHeaders().getContentType());
        Logger.debug(
                true,
                "Vortex",
                "Request header snapshot: strategy=request, clientIp={}, path={}",
                context.getX_request_ip(),
                request.getURI().getPath());
        Logger.debug(
                true,
                "Vortex",
                "Request header names: strategy=request, clientIp={}, headerNames={}",
                context.getX_request_ip(),
                request.getHeaders().headerNames());
        return mutate;
    }

    /**
     * Parses a REST-like request into {@link Context#getParameters()}.
     *
     * @param exchange current exchange
     * @param chain    remaining chain
     * @param context  request context
     * @return parsing completion signal
     */
    protected Mono<Void> parse(ServerWebExchange exchange, Chain chain, Context context) {
        ServerHttpRequest request = exchange.getRequest();
        if (context.getHttpMethod() == Http.Method.GET) {
            return handleGetRequest(exchange, chain, context);
        }
        var contentType = request.getHeaders().getContentType();
        if (contentType == null) {
            return handleFormRequest(exchange, chain, context);
        } else if (MediaType.isJson(contentType.toString())) {
            return handleJsonRequest(exchange, chain, context, false);
        } else if (MULTIPART_FORM_DATA.isCompatibleWith(contentType)) {
            long contentLength = request.getHeaders().getContentLength();
            if (contentLength > Holder.getMaxMultipartRequestSize()) {
                throw new ValidateException(ErrorCode._100530);
            }
            return handleMultipartRequest(exchange, chain, context);
        } else if (APPLICATION_FORM_URLENCODED.isCompatibleWith(contentType)) {
            return handleFormRequest(exchange, chain, context);
        }
        return handleFormRequest(exchange, chain, context);
    }

    /**
     * Determines whether this strategy's dynamic chain handles the current request.
     *
     * @param exchange current server exchange
     * @return whether this strategy selects its dynamic chain
     */
    protected boolean matches(ServerWebExchange exchange) {
        return false;
    }

    /**
     * Handles GET requests by extracting parameters directly from the URL query.
     *
     * @param exchange The current server exchange.
     * @param chain    The next strategy in the chain.
     * @param context  The request context to be populated.
     * @return A {@code Mono<Void>} that signals the completion of processing.
     */
    private Mono<Void> handleGetRequest(ServerWebExchange exchange, Chain chain, Context context) {
        return Mono.fromRunnable(() -> {
            context.getParameters().putAll(context.getQueryValues());
            Logger.debug(
                    true,
                    "Vortex",
                    "GET request parameter snapshot: strategy=request, clientIp={}, path={}",
                    context.getX_request_ip(),
                    exchange.getRequest().getURI().getPath());
            Logger.debug(
                    true,
                    "Vortex",
                    "Request parameters: strategy=request, clientIp={}, parameterNames={}",
                    context.getX_request_ip(),
                    context.getParameters().keySet());
            Logger.info(
                    true,
                    "Vortex",
                    "GET request parameters processed: strategy=request, clientIp={}, path={}, parameterCount={}",
                    context.getX_request_ip(),
                    exchange.getRequest().getURI().getPath(),
                    context.getParameters().size());
        }).then(chain.apply(exchange)).doFinally(
                signalType -> Logger.info(
                        false,
                        "Vortex",
                        "Request processing completed: strategy=request, clientIp={}, path={}, executionTimeMs={}",
                        context.getX_request_ip(),
                        exchange.getRequest().getURI().getPath(),
                        (System.currentTimeMillis() - context.getTimestamp())));
    }

    /**
     * Checks bindable raw requests before exposing an exact byte replay to downstream strategies.
     *
     * @param exchange prepared exchange
     * @param chain    remaining strategies
     * @param context  request state
     * @return continuation with the original bytes, or a bounded input rejection
     */
    protected final Mono<Void> passthrough(ServerWebExchange exchange, Chain chain, Context context) {
        var headers = exchange.getRequest().getHeaders();
        if (headers.getContentLength() == 0 || headers.getContentLength() < 0
                && !headers.containsHeader(Http.Header.TRANSFER_ENCODING) && !context.getHttpMethod().permitsBody()) {
            return chain.apply(exchange);
        }
        var media = headers.getContentType();
        if (media == null || !MediaType.isJson(media.toString())) {
            return Mono.error(new ResponseStatusException(HttpStatusCode.valueOf(Http.Status.UNSUPPORTED_MEDIA_TYPE)));
        }
        return handleJsonRequest(exchange, chain, context, true);
    }

    /**
     * Handles a bounded {@code application/json} request after acquiring its exact logical-byte budget.
     * <p>
     * Buffered request modes require Content-Length. The resulting lease remains active through downstream request
     * replay and the complete response lifecycle.
     *
     * @param exchange The current server exchange.
     * @param chain    The next strategy in the chain.
     * @param context  The request context.
     * @param raw      whether the original body is forwarded without reconstruction
     * @return A {@code Mono<Void>} that signals the completion of processing.
     */
    private Mono<Void> handleJsonRequest(ServerWebExchange exchange, Chain chain, Context context, boolean raw) {
        return Octets
                .readForParsing(
                        exchange.getRequest().getBody(),
                        Math.toIntExact(Holder.get().getMaxBufferedRequestSize()),
                        Holder.requestBufferBudget(),
                        exchange.getRequest().getHeaders().getContentLength())
                .onErrorMap(DataBufferLimitException.class, RouteFailure::contentTooLarge).flatMap(
                        body -> processJsonData(exchange, chain, context, body, raw).doFinally(signal -> body.close()));
    }

    /**
     * Performs the actual parsing of a JSON request body.
     * <p>
     * The body has already been copied into one exact array. Object values and routing parameters are captured
     * separately; array roots are validated and marked for original-body forwarding. A request decorator then exposes
     * the same bytes to the downstream client without another aggregation.
     *
     * @param exchange The current server exchange.
     * @param chain    The next strategy in the chain.
     * @param context  The request context to be populated.
     * @param body     bounded request body and its logical-byte lease
     * @param raw      whether the original body is forwarded without reconstruction
     * @return A {@code Mono<Void>} that signals the completion of processing.
     */
    private Mono<Void> processJsonData(
            ServerWebExchange exchange,
            Chain chain,
            Context context,
            Octets.BufferedBody body,
            boolean raw) {

        return Mono.fromCallable(() -> {
            byte[] bytes = body.bytes();
            try {
                JsonValue json = JsonKit.readValue(bytes, Normal._64, true);
                if (raw) {
                    Context.checkOriginal(json);
                    exchange.getAttributes().put(Context.RAW_BODY_PASSTHROUGH_ATTRIBUTE, Boolean.TRUE);
                } else if (json instanceof JsonValue.ArrayValue) {
                    Context.checkOriginal(json);
                    context.getParameters().putAll(context.getQueryValues());
                    exchange.getAttributes().put(Context.JSON_ARRAY_BODY_ATTRIBUTE, Boolean.TRUE);
                } else if (json instanceof JsonValue.ObjectValue object) {
                    context.captureJsonRequestBody(object);
                } else {
                    throw new ValidateException(ErrorCode._100302);
                }
            } catch (ValidateException exception) {
                throw exception;
            } catch (RuntimeException exception) {
                throw RouteFailure.badRequest(exception);
            }
            Logger.debug(
                    true,
                    "Vortex",
                    "JSON request parameter snapshot: strategy=request, clientIp={}, path={}, bytes={}",
                    context.getX_request_ip(),
                    exchange.getRequest().getURI().getPath(),
                    bytes.length);
            Logger.debug(
                    true,
                    "Vortex",
                    "Request parameters: strategy=request, clientIp={}, parameterNames={}",
                    context.getX_request_ip(),
                    context.getParameters().keySet());

            ServerHttpRequest newRequest = body.replay(exchange, true);

            Logger.info(
                    true,
                    "Vortex",
                    "JSON request processed: strategy=request, clientIp={}, path={}, parameterCount={}",
                    context.getX_request_ip(),
                    exchange.getRequest().getURI().getPath(),
                    context.getParameters().size());

            return exchange.mutate().request(newRequest).build();
        }).flatMap(chain::apply).doFinally(
                signalType -> Logger.info(
                        false,
                        "Vortex",
                        "Request processing completed: strategy=request, clientIp={}, path={}, executionTimeMs={}",
                        context.getX_request_ip(),
                        exchange.getRequest().getURI().getPath(),
                        (System.currentTimeMillis() - context.getTimestamp())))
                .onErrorResume(e -> {
                    Logger.error(
                            false,
                            "Vortex",
                            e,
                            "JSON request processing failed: strategy=request, clientIp={}, exception={}",
                            context.getX_request_ip(),
                            e.getClass().getSimpleName());
                    return Mono.error(e);
                });
    }

    /**
     * Handles a bounded {@code application/x-www-form-urlencoded} body under the request-byte budget.
     *
     * @param exchange The current server exchange.
     * @param chain    The next strategy in the chain.
     * @param context  The request context.
     * @return A {@code Mono<Void>} that signals the completion of processing.
     */
    private Mono<Void> handleFormRequest(ServerWebExchange exchange, Chain chain, Context context) {
        return Octets
                .readForParsing(
                        exchange.getRequest().getBody(),
                        Math.toIntExact(Holder.get().getMaxBufferedRequestSize()),
                        Holder.requestBufferBudget(),
                        exchange.getRequest().getHeaders().getContentLength())
                .onErrorMap(DataBufferLimitException.class, RouteFailure::contentTooLarge)
                .flatMap(body -> processFormData(exchange, chain, context, body).doFinally(signal -> body.close()));
    }

    /**
     * Performs the actual parsing of a form-data request body.
     * <p>
     * WebFlux parses and caches the form from the replayable bytes. The downstream exchange keeps the original request
     * metadata and shares attributes with the outer filters.
     *
     * @param exchange The current server exchange.
     * @param chain    The next strategy in the chain.
     * @param context  The request context to be populated.
     * @param body     bounded request body and its logical-byte lease
     * @return A {@code Mono<Void>} that signals the completion of processing.
     */
    private Mono<Void> processFormData(
            ServerWebExchange exchange,
            Chain chain,
            Context context,
            Octets.BufferedBody body) {

        return Mono.defer(() -> {
            ServerHttpRequest newRequest = body.replay(exchange, false);

            FormHttpMessageReader reader = new FormHttpMessageReader();
            reader.setMaxInMemorySize(Math.toIntExact(Holder.get().getMaxBufferedRequestSize()));
            var contentType = newRequest.getHeaders().getContentType();
            if (contentType != null && contentType.getCharset() != null) {
                reader.setDefaultCharset(contentType.getCharset());
            }
            // Select the form reader for fallback requests without changing the headers seen by the chain.
            var replay = ServerRequest.from(ServerRequest.create(exchange, List.of(reader)))
                    .headers(headers -> headers.setContentType(APPLICATION_FORM_URLENCODED)).body(newRequest.getBody())
                    .build().exchange();
            ServerWebExchange newExchange = new ServerWebExchangeDecorator(replay) {

                /**
                 * Exposes the decorated request that carries the replayable body.
                 *
                 * @return the request used by the remaining strategies
                 */
                @Override
                public ServerHttpRequest getRequest() {
                    return newRequest;
                }

                /**
                 * Shares route, authorization and response state with the original exchange.
                 *
                 * @return the live attributes of the incoming exchange
                 */
                @Override
                public Map<String, Object> getAttributes() {
                    return exchange.getAttributes();
                }

            };

            return newExchange.getFormData().flatMap(params -> {
                context.addFormFields(params);
                Logger.debug(
                        true,
                        "Vortex",
                        "Form request fields: strategy=request, clientIp={}, path={}, bodyBytes={}, fieldNames={}",
                        getClientIp(exchange.getRequest()),
                        exchange.getRequest().getURI().getPath(),
                        body.length(),
                        params.keySet());
                Logger.info(
                        true,
                        "Vortex",
                        "Form request processed: strategy=request, clientIp={}, path={}, parameterCount={}",
                        getClientIp(exchange.getRequest()),
                        exchange.getRequest().getURI().getPath(),
                        params.size());
                return chain.apply(newExchange);
            });
        }).doFinally(
                signalType -> Logger.info(
                        false,
                        "Vortex",
                        "Request processing completed: strategy=request, clientIp={}, path={}, executionTimeMs={}",
                        context.getX_request_ip(),
                        exchange.getRequest().getURI().getPath(),
                        (System.currentTimeMillis() - context.getTimestamp())))
                .onErrorResume(e -> {
                    Logger.error(
                            false,
                            "Vortex",
                            e,
                            "Form request processing failed: strategy=request, clientIp={}, exception={}",
                            context.getX_request_ip(),
                            e.getClass().getSimpleName());
                    return Mono.error(e);
                });
    }

    /**
     * Handles {@code multipart/form-data} requests, typically used for file uploads.
     * <p>
     * This method delegates directly to {@link #processMultipartData(ServerWebExchange, Chain, Context, Map)} after
     * using the built-in {@link ServerWebExchange#getMultipartData()} parser.
     * <p>
     * <b>Performance Optimization:</b> Spring WebFlux's getMultipartData() already uses streaming processing for file
     * uploads. File parts are not loaded entirely into memory but are processed as streams. This prevents OOM errors
     * when handling large file uploads.
     * <p>
     * Note: Timeout and retry are handled at VortexHandler level, not here.
     *
     * @param exchange The current server exchange.
     * @param chain    The next strategy in the chain.
     * @param context  The request context.
     * @return A {@code Mono<Void>} that signals the completion of processing.
     */
    private Mono<Void> handleMultipartRequest(ServerWebExchange exchange, Chain chain, Context context) {
        long contentLength = exchange.getRequest().getHeaders().getContentLength();

        if (contentLength > 0) {
            Logger.info(
                    true,
                    "Vortex",
                    "Multipart request detected: strategy=request, clientIp={}, bytes={}, mode=streaming",
                    context.getX_request_ip(),
                    contentLength);
        }

        return exchange.getMultipartData().flatMap(params -> processMultipartData(exchange, chain, context, params));
    }

    /**
     * Performs the actual processing of multipart form data.
     * <p>
     * This method iterates through the parsed parts, separating them into form fields (which are added to
     * {@link Context#getParameters()}) and file parts (which are added to {@link Context#getFilePartValues()}).
     *
     * @param exchange The current server exchange.
     * @param chain    The next strategy in the chain.
     * @param context  The request context to be populated.
     * @param params   All parts grouped by field name in arrival order.
     * @return A {@code Mono<Void>} that signals the completion of processing.
     */
    private Mono<Void> processMultipartData(
            ServerWebExchange exchange,
            Chain chain,
            Context context,
            Map<String, List<Part>> params) {

        return Mono.fromRunnable(() -> {
            ListValueMap<String, String> formMap = new ListValueMap<>(LinkedHashMap::new);
            var fileMap = context.getFilePartValues();
            params.forEach((name, parts) -> parts.forEach(part -> {
                if (part instanceof FormFieldPart field) {
                    formMap.putValue(name, field.value());
                } else if (part instanceof FilePart) {
                    if (Args.isAuthorizationParameter(name)) {
                        throw RouteFailure.badRequest(null);
                    }
                    fileMap.putValue(name, part);
                }
            }));
            context.addFormFields(formMap);

            Logger.debug(
                    true,
                    "Vortex",
                    "Multipart request parameter snapshot: strategy=request, clientIp={}, path={}",
                    context.getX_request_ip(),
                    exchange.getRequest().getURI().getPath());
            Logger.debug(
                    true,
                    "Vortex",
                    "Request parameters: strategy=request, clientIp={}, parameterNames={}",
                    context.getX_request_ip(),
                    context.getParameters().keySet());
            Logger.debug(
                    true,
                    "Vortex",
                    "Request file fields: strategy=request, clientIp={}, fileFields={}",
                    context.getX_request_ip(),
                    fileMap.keySet());

            Logger.info(
                    true,
                    "Vortex",
                    "Multipart request processed: strategy=request, clientIp={}, path={}, parameterCount={}",
                    context.getX_request_ip(),
                    exchange.getRequest().getURI().getPath(),
                    context.getParameters().size());
        }).then(chain.apply(exchange)).doFinally(
                signalType -> Logger.info(
                        false,
                        "Vortex",
                        "Request processing completed: strategy=request, clientIp={}, path={}, executionTimeMs={}",
                        context.getX_request_ip(),
                        exchange.getRequest().getURI().getPath(),
                        (System.currentTimeMillis() - context.getTimestamp())))
                .onErrorResume(e -> {
                    Logger.error(
                            false,
                            "Vortex",
                            e,
                            "Multipart request processing failed: strategy=request, clientIp={}, exception={}",
                            context.getX_request_ip(),
                            e.getClass().getSimpleName());
                    return Mono.error(e);
                });
    }

}
