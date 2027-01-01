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

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

import org.springframework.core.ResolvableType;
import org.springframework.core.codec.DecodingException;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ReactiveHttpInputMessage;
import org.springframework.http.codec.FormHttpMessageReader;
import org.springframework.http.codec.multipart.DefaultPartHttpMessageReader;
import org.springframework.http.codec.multipart.FormFieldPart;
import org.springframework.http.codec.multipart.Part;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebExchangeDecorator;

import org.miaixz.bus.core.Order;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.center.map.multiple.ListValueMap;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Holder;
import org.miaixz.bus.vortex.Octets;
import org.miaixz.bus.vortex.guard.AsyncByteBudget;
import org.miaixz.bus.vortex.magic.ErrorCode;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.util.context.ContextView;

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
     * Determines whether this strategy's dynamic chain handles the current request.
     *
     * @param exchange current server exchange
     * @return whether this strategy selects its dynamic chain
     */
    protected boolean matches(ServerWebExchange exchange) {
        return false;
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
            return handleMultipartRequest(exchange, chain, context);
        } else if (APPLICATION_FORM_URLENCODED.isCompatibleWith(contentType)) {
            return handleFormRequest(exchange, chain, context);
        }
        return handleFormRequest(exchange, chain, context);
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
     * Checks declared size before decoding and reserves the configured parsing window for unknown lengths. Cancelling
     * the outer chain also stops the reader behind the exchange's cached multipart result.
     *
     * @param exchange original exchange
     * @param chain    remaining strategies
     * @param context  request context
     * @return completion of multipart processing
     */
    private Mono<Void> handleMultipartRequest(ServerWebExchange exchange, Chain chain, Context context) {
        long length = exchange.getRequest().getHeaders().getContentLength();
        if (length > Holder.getMaxMultipartRequestSize()) {
            throw new ValidateException(ErrorCode._100530);
        }
        var stop = Sinks.<Part>empty();
        var read = exchange.getMultipartData().contextWrite(view -> view.put(MultipartReader.class, stop))
                .doOnCancel(() -> stop.tryEmitError(new CancellationException()))
                .onErrorMap(DataBufferLimitException.class, RouteFailure::contentTooLarge)
                .onErrorMap(DecodingException.class, RouteFailure::badRequest);
        if (length < 0) {
            var performance = Holder.get();
            long window = Math.min(performance.getMaxBufferedRequestSize(), Holder.getMaxMultipartRequestSize());
            var capacity = Holder.requestBufferBudget().acquire(window)
                    .timeout(Duration.ofSeconds(performance.getBufferAcquireTimeoutSeconds()))
                    .onErrorMap(TimeoutException.class, error -> RouteFailure.unavailable());
            var source = read;
            read = capacity.flatMap(lease -> source.doOnTerminate(lease::close).doOnCancel(lease::close))
                    .doOnDiscard(AsyncByteBudget.Lease.class, AsyncByteBudget.Lease::close);
        }
        return read.flatMap(parts -> processMultipartData(exchange, chain, context, parts));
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
                 * Shares route, authorization and response state with the original exchange.
                 *
                 * @return the live attributes of the incoming exchange
                 */
                @Override
                public Map<String, Object> getAttributes() {
                    return exchange.getAttributes();
                }

                /**
                 * Exposes the decorated request that carries the replayable body.
                 *
                 * @return the request used by the remaining strategies
                 */
                @Override
                public ServerHttpRequest getRequest() {
                    return newRequest;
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
     * Collects text fields as parameters and retains files and other business parts for the multipart writer. A JSON
     * part without a filename can be a plain {@link Part}. Keeping it intact preserves its media type and content
     * without reading its body during qualification.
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
            var attachments = context.getFilePartValues();
            params.forEach((name, parts) -> parts.forEach(part -> {
                if (part instanceof FormFieldPart field) {
                    formMap.putValue(name, field.value());
                } else if (Args.isAuthorizationParameter(name)) {
                    throw RouteFailure.badRequest(null);
                } else if (!Args.isForwardingControlParameter(name)) {
                    attachments.putValue(name, part);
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
                    "Request multipart attachments: strategy=request, clientIp={}, partNames={}",
                    context.getX_request_ip(),
                    attachments.keySet());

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

    /**
     * Counts unknown-length input before the configured WebFlux part decoder consumes it. The decoder may stop at the
     * closing delimiter. The second subscriber waits for the end of the transport, including any epilogue. Only the
     * decoder stores parts and the transport is subscribed to once.
     *
     * @author Kimi Liu
     */
    public static final class MultipartReader extends DefaultPartHttpMessageReader {

        /**
         * Reads parts under the limits configured on this reader. Rejects missing names before the multipart collector
         * uses them as map keys.
         *
         * @param elementType requested element type
         * @param message     original HTTP input
         * @param hints       codec hints
         * @return decoded parts followed by confirmation of transport completion
         */
        @Override
        public Flux<Part> read(
                ResolvableType elementType,
                ReactiveHttpInputMessage message,
                Map<String, Object> hints) {
            FunctionX<ContextView, Flux<Part>> decode = view -> {
                Flux<Part> parts = message instanceof ServerHttpRequest request
                        && request.getHeaders().getContentLength() < 0 ? counted(elementType, request, hints)
                                : super.read(elementType, message, hints);
                FunctionX<Part, Mono<Part>> validate = part -> {
                    if (StringKit.isEmpty(part.headers().getContentDisposition().getName())) {
                        return part.delete().then(Mono.error(RouteFailure.badRequest(null)));
                    }
                    return Mono.just(part);
                };
                var validated = parts.concatMap(validate, 1);
                if (!view.hasKey(MultipartReader.class)) {
                    return validated;
                }
                // Failing the merged stream cancels the input and discards any files already in the collector.
                var stop = view.<Sinks.Empty<Part>>get(MultipartReader.class);
                return Flux.merge(List.of(stop.asMono().flux(), validated.doOnComplete(stop::tryEmitEmpty)));
            };
            return Flux.deferContextual(decode);
        }

        /**
         * Shares a bounded sequence of independent chunks. A pooled input cannot be shared directly because the decoder
         * can split or release it before the transport observer receives it.
         *
         * @param elementType requested element type
         * @param message     original HTTP input
         * @param hints       codec hints
         * @return parts whose completion also requires all input bytes to fit the request limit
         */
        private Flux<Part> counted(ResolvableType elementType, ServerHttpRequest message, Map<String, Object> hints) {
            long[] remaining = { Holder.getMaxMultipartRequestSize() };
            var chunks = message.getBody().map(buffer -> {
                try {
                    int size = buffer.readableByteCount();
                    if ((remaining[0] -= size) < 0) {
                        throw new ValidateException(ErrorCode._100530);
                    }
                    byte[] bytes = new byte[size];
                    buffer.read(bytes);
                    return bytes;
                } finally {
                    Octets.release(buffer);
                }
            }).publish(1).refCount(2);
            var input = new ServerHttpRequestDecorator(message) {

                /**
                 * Supplies the counted chunks to the decoder.
                 *
                 * @return the decoder's view of the counted chunks
                 */
                @Override
                public Flux<DataBuffer> getBody() {
                    return chunks.map(DefaultDataBufferFactory.sharedInstance::wrap);
                }

            };
            var completion = chunks.then().then(Mono.<Part>empty()).flux();
            return Flux.merge(List.of(completion, super.read(elementType, input, hints)));
        }

    }

}
