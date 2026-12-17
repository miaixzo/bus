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
package org.miaixz.bus.spring.web.handler;

import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.reactive.HandlerResult;
import org.springframework.web.reactive.HandlerResultHandler;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.basic.entity.Message;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.extra.json.JsonPropertyFilter;
import org.miaixz.bus.extra.json.JsonProvider;
import org.miaixz.bus.extra.json.JsonWriteOptions;

import reactor.core.publisher.Mono;

/**
 * Writes single Bus messages with the same JSON and explicit HTTP contracts as the MVC return value handler.
 *
 * @author Kimi Liu
 */
public final class ReactiveMessageHandler implements HandlerResultHandler, Ordered {

    /**
     * JSON serialization settings shared by normal and error responses.
     */
    private static final JsonWriteOptions OPTIONS = new JsonWriteOptions(null, false, JsonPropertyFilter.always(),
            true);

    /**
     * Selected application JSON provider.
     */
    private final JsonProvider provider;

    /**
     * Boundary that validates application error codes before delivery.
     */
    private final ReactiveErrorHandler errors;

    /**
     * Creates a single-message writer using the application provider.
     *
     * @param provider JSON serializer
     * @param errors   public error response boundary
     */
    public ReactiveMessageHandler(JsonProvider provider, ReactiveErrorHandler errors) {
        this.errors = errors;
        this.provider = provider;
    }

    /**
     * Selects this handler before the standard response body handler.
     *
     * @return handler precedence
     */
    @Override
    public int getOrder() {
        return 0;
    }

    /**
     * Leaves streaming, binary and other return types to the standard WebFlux handlers.
     *
     * @param result controller invocation result
     * @return whether the controller returns a single Bus message
     */
    @Override
    public boolean supports(HandlerResult result) {
        var type = result.getReturnType();
        return result.getReturnValue() instanceof Message<?> || (result.getReturnValue() instanceof Mono<?>
                && Message.class.isAssignableFrom(type.getGeneric(0).toClass()));
    }

    /**
     * Resolves a synchronous or asynchronous message once.
     *
     * @param exchange current HTTP exchange
     * @param result   controller invocation result
     * @return write completion
     */
    @Override
    public Mono<Void> handleResult(ServerWebExchange exchange, HandlerResult result) {
        Object value = result.getReturnValue();
        return value instanceof Mono<?> mono ? mono.flatMap(message -> write(exchange, (Message<?>) message))
                : write(exchange, (Message<?>) value);
    }

    /**
     * Preserves explicit status, repeated headers and body suppression rules for HTTP messages.
     *
     * @param exchange current HTTP exchange
     * @param message  application message
     * @return write completion
     */
    private Mono<Void> write(ServerWebExchange exchange, Message<?> message) {
        if (message.status() == null) {
            String code = message.getCode();
            if (!ErrorCode._SUCCESS.getKey().equals(code) && (code == null || !code.matches("2[0-9]{2}"))) {
                return errors.handleBusiness(exchange, Errors.Entry.of(code, message.getDesc()));
            }
            var accepted = exchange.getRequest().getHeaders().getAccept();
            if (!accepted.isEmpty() && accepted.stream().noneMatch(
                    media -> MediaType.APPLICATION_JSON_TYPE
                            .isCompatible(new MediaType(media.getType(), media.getSubtype())))) {
                HttpHeaders headers = new HttpHeaders();
                headers.set(Http.Header.ACCEPT, MediaType.APPLICATION_JSON);
                return Mono.error(new RouteFailure(ErrorCode._406, HttpStatus.NOT_ACCEPTABLE, headers));
            }
        }
        return writeResponse(exchange, message, provider);
    }

    /**
     * Creates a writer for errors already approved by the error boundary.
     *
     * @param provider application JSON provider
     * @return error writer using the same serialization settings as successful responses
     */
    public static ReactiveErrorHandler.Writer errorWriter(JsonProvider provider) {
        return (exchange, code, description) -> writeResponse(exchange, Message.failure(code, description), provider);
    }

    /**
     * Writes a successful message, an approved public error or an explicit HTTP response.
     *
     * @param exchange current HTTP exchange
     * @param message  vetted response
     * @param provider application JSON provider
     * @return write completion
     */
    private static Mono<Void> writeResponse(ServerWebExchange exchange, Message<?> message, JsonProvider provider) {
        var response = exchange.getResponse();
        var headers = response.getHeaders();
        byte[] bytes;
        if (message.status() == null) {
            bytes = provider.write(message, OPTIONS);
            headers.set(Http.Header.CONTENT_TYPE, MediaType.APPLICATION_JSON);
        } else {
            int status = message.status();
            bytes = (byte[]) message.getData();
            response.setStatusCode(HttpStatusCode.valueOf(status));
            message.headers().forEach((name, values) -> {
                if (!values.isEmpty() && !Http.Header.CONTENT_LENGTH.equalsIgnoreCase(name)) {
                    headers.put(name, values);
                }
            });
            if (status == Http.Status.NO_CONTENT || status == Http.Status.NOT_MODIFIED) {
                return response.setComplete();
            }
            if (status == Http.Status.RESET_CONTENT) {
                bytes = null;
            }
        }
        headers.setContentLength(bytes == null ? 0 : bytes.length);
        if (bytes == null || bytes.length == 0 || exchange.getRequest().getMethod() == HttpMethod.HEAD) {
            return response.setComplete();
        }
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }

}
