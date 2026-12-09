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
package org.miaixz.bus.vortex.handler;

import java.util.concurrent.TimeoutException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;

import org.miaixz.bus.core.basic.entity.Message;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.errors.ErrorContext;
import org.miaixz.bus.errors.ErrorDecision;
import org.miaixz.bus.errors.FailureFacts;
import org.miaixz.bus.errors.transport.http.HttpErrorPolicy;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Formats;
import org.miaixz.bus.vortex.magic.GrpcCall;

import reactor.core.Exceptions;
import reactor.core.publisher.Mono;

/**
 * Handles gateway failures through the shared error boundary and writes the response for the selected protocol.
 *
 * @author Kimi Liu
 */
public class ErrorsHandler implements WebExceptionHandler {

    /**
     * Unified reactive handler using the gateway’s legacy formatter when required.
     */
    private final ReactiveErrorHandler delegate;

    /**
     * Creates the original gateway handler without a listener route policy.
     */
    public ErrorsHandler() {
        this(null);
    }

    /**
     * Creates a unified handler for the Vortex listener.
     *
     * @param policy selected route policy, or {@code null} for the original gateway behavior
     */
    public ErrorsHandler(HttpErrorPolicy policy) {
        this(policy, ErrorBoundary.standard());
    }

    /**
     * Creates a gateway handler with the application's shared classifier and observer.
     *
     * @param policy   optional gateway route policy
     * @param boundary shared error boundary
     */
    public ErrorsHandler(HttpErrorPolicy policy, ErrorBoundary boundary) {
        this.delegate = new ReactiveErrorHandler(policy, ErrorsHandler::writeError, boundary);
    }

    /**
     * Handles the failure through the shared reactive boundary. An expired upstream binding is service unavailability.
     *
     * @param exchange current exchange
     * @param failure  original failure
     * @return response-write completion
     */
    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
        return GrpcCall.isCandidate(exchange) ? handleGrpcFailure(exchange, failure)
                : this.delegate.handle(exchange, failure);
    }

    /**
     * Reports an admission rejection using the protocol classification captured by the listener.
     *
     * @param exchange rejected server exchange
     * @param boundary shared boundary for HTTP admission rejection
     * @return completion of the rejection response
     */
    public static Mono<Void> rejectOverload(ServerWebExchange exchange, ErrorBoundary boundary) {
        if (GrpcCall.isCandidate(exchange)) {
            return handleGrpcFailure(exchange, new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS));
        }
        return ReactiveErrorHandler.rejectOverload(exchange, boundary);
    }

    /**
     * Classifies failures through the common error boundary. Before commitment, preserves listener HTTP rejections and
     * renders other handled failures as trailers-only gRPC responses. Committed and propagated failures remain errors.
     *
     * @param exchange current server exchange
     * @param error    failure reported by admission, a native strategy or the response write
     * @return response completion or a propagated error
     */
    private static Mono<Void> handleGrpcFailure(ServerWebExchange exchange, Throwable error) {
        return Mono.defer(() -> {
            var response = exchange.getResponse();
            var phase = response.isCommitted() ? ErrorContext.Phase.COMMITTED : ErrorContext.Phase.OPEN;
            var context = new ErrorContext("vortex", "grpc", phase);
            var boundary = exchange.getAttributeOrDefault(ErrorBoundary.class.getName(), ErrorBoundary.standard());
            var operation = boundary.open();
            Throwable failure = Exceptions.unwrap(error);
            int expected = httpStatus(failure);
            var decision = operation
                    .decide(context, new FailureFacts(FailureFacts.Source.LOCAL, null, expected), failure);
            if (decision.action() == ErrorDecision.Action.PROPAGATE
                    && decision.basis() == ErrorDecision.Basis.FATAL_SIGNAL) {
                return Mono.error(error);
            }
            Mono<Void> result;
            if (decision.action() == ErrorDecision.Action.PROPAGATE || response.isCommitted()) {
                result = Mono.error(error);
            } else if (expected == HttpStatus.UPGRADE_REQUIRED.value()
                    || expected == HttpStatus.METHOD_NOT_ALLOWED.value() || expected == HttpStatus.NOT_FOUND.value()) {
                response.setStatusCode(HttpStatus.valueOf(expected));
                result = response.setComplete();
            } else {
                result = writeGrpcStatus(exchange, grpcStatus(failure, decision.status()));
            }
            return result.doFinally(
                    signal -> operation
                            .observe(context, decision, true, failure, exchange.getRequest().getId(), signal.name()));
        });
    }

    /**
     * Maps a failure after header commitment to a terminal gRPC status.
     *
     * @param failure error from the upstream response relay
     * @return numeric gRPC wire status
     */
    public static String grpcStatus(Throwable failure) {
        return grpcStatus(Exceptions.unwrap(failure), httpStatus(failure));
    }

    /**
     * Maps deadline and gateway failure classifications to published gRPC statuses.
     *
     * @param failure unwrapped cause
     * @param http    classified HTTP status or zero when unspecified
     * @return numeric gRPC wire status
     */
    private static String grpcStatus(Throwable failure, int http) {
        if (failure instanceof TimeoutException) {
            return Symbol.FOUR;
        }
        return switch (http) {
            case Http.Status.BAD_REQUEST -> Symbol.THREE;
            case Http.Status.UNAUTHORIZED -> Integer.toString(Normal._16);
            case Http.Status.FORBIDDEN -> Symbol.SEVEN;
            case Http.Status.TOO_MANY_REQUESTS -> Symbol.EIGHT;
            default -> Integer.toString(Normal._14);
        };
    }

    /**
     * Extracts the HTTP status attached to a gateway or WebFlux failure.
     *
     * @param error failure to classify
     * @return explicit HTTP status code or zero when unspecified
     */
    private static int httpStatus(Throwable error) {
        Throwable failure = Exceptions.unwrap(error);
        if (failure instanceof ResponseStatusException response) {
            return response.getStatusCode().value();
        }
        if (failure instanceof RouteFailure route) {
            return route.status().value();
        }
        return Normal._0;
    }

    /**
     * Writes a trailers-only gRPC response using HTTP 200 and the terminal status in the initial header block.
     *
     * @param exchange current server exchange with an uncommitted response
     * @param status   numeric gRPC wire status
     * @return completion of the response without a DATA body
     */
    public static Mono<Void> writeGrpcStatus(ServerWebExchange exchange, String status) {
        var response = exchange.getResponse();
        response.getHeaders().clear();
        response.getCookies().clear();
        response.setStatusCode(HttpStatus.OK);
        response.getHeaders().set(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_GRPC);
        response.getHeaders().set(Http.Header.GRPC_STATUS, status);
        return response.setComplete();
    }

    /**
     * Serializes the original gateway DTO using the negotiated media type and byte length.
     *
     * @param exchange    exchange whose response is still writable
     * @param code        legacy application error code
     * @param description legacy description, possibly null
     * @return completion of the legacy response write
     */
    private static Mono<Void> writeError(ServerWebExchange exchange, String code, String description) {
        var response = exchange.getResponse();
        Context context = exchange.getAttribute(Context.$);
        Formats format = context == null ? Formats.JSON : context.getFormat();
        var body = format.getProvider().serialize(Message.failure(code, description)).map(value -> {
            byte[] bytes = value instanceof byte[] binary ? binary : String.valueOf(value).getBytes(Charset.UTF_8);
            response.getHeaders().setContentType(format.getMediaType());
            response.getHeaders().setContentLength(bytes.length);
            return response.bufferFactory().wrap(bytes);
        });
        return response.writeWith(body);
    }

}
