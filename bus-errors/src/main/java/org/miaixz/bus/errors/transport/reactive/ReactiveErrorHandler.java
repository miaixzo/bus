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
package org.miaixz.bus.errors.transport.reactive;

import java.io.Serial;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeoutException;

import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.*;
import org.springframework.web.ErrorResponse;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClientException;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;

import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.FunctionKit;
import org.miaixz.bus.errors.*;
import org.miaixz.bus.errors.ErrorDecision.Basis;
import org.miaixz.bus.errors.internal.ThrowableNormalizer;
import org.miaixz.bus.errors.policy.PolicySnapshot.Mode;
import org.miaixz.bus.errors.transport.ProtocolErrorBoundary;
import org.miaixz.bus.errors.transport.http.HttpErrorFacts;
import org.miaixz.bus.errors.transport.http.HttpErrorPolicy;
import org.miaixz.bus.errors.transport.http.RouteFailure;

import reactor.core.publisher.Mono;

/**
 * Handles verified route failures and the gateway's legacy HTTP response contract through one boundary.
 *
 * @author Kimi Liu
 */
public final class ReactiveErrorHandler implements WebExceptionHandler {

    /**
     * Exchange attribute carrying the gateway’s compiled route error policy.
     */
    private static final String POLICY = ReactiveErrorHandler.class.getName() + ".policy";

    /**
     * Exchange attribute storing terminal action and observation claims.
     */
    private static final String OPERATION = ReactiveErrorHandler.class.getName() + ".operation";

    /**
     * Compiled route policy for this listener, or null to preserve legacy handling.
     */
    private final HttpErrorPolicy policy;

    /**
     * Optional writer for the gateway’s existing response representation.
     */
    private final Writer writer;

    /**
     * Classifier and observer shared by this reactive listener.
     */
    private final ErrorBoundary boundary;

    /**
     * Listener identifier included in the application error context.
     */
    private final String listener;

    /**
     * Creates a reactive listener adapter.
     *
     * @param policy listener route policy, or {@code null} for legacy behavior
     * @param writer existing response format adapter, or {@code null} for route-only delegation
     */
    public ReactiveErrorHandler(HttpErrorPolicy policy, Writer writer) {
        this(policy, writer, ErrorBoundary.standard());
    }

    /**
     * Creates a reactive adapter with an application error boundary.
     *
     * @param policy   listener route policy, or {@code null} for legacy behavior
     * @param writer   existing format adapter, or {@code null} for route-only delegation
     * @param boundary shared classifier and observer
     */
    public ReactiveErrorHandler(HttpErrorPolicy policy, Writer writer, ErrorBoundary boundary) {
        this(Consts.VORTEX, policy, writer, boundary);
    }

    /**
     * Creates an adapter for a named reactive HTTP listener.
     *
     * @param listener component producing error observations
     * @param policy   listener route policy, or null to keep the application format
     * @param writer   application response writer, or null for route-only delegation
     * @param boundary shared classifier and observer
     */
    public ReactiveErrorHandler(String listener, HttpErrorPolicy policy, Writer writer, ErrorBoundary boundary) {
        this.listener = Objects.requireNonNull(listener, "listener");
        this.policy = policy;
        this.writer = writer;
        this.boundary = Objects.requireNonNull(boundary, "boundary");
    }

    /**
     * Associates the listener's compiled policy with the active exchange before routing.
     *
     * @param exchange active server exchange
     * @param policy   selected HTTP policy
     */
    public static void bindPolicy(ServerWebExchange exchange, HttpErrorPolicy policy) {
        exchange.getAttributes().put(POLICY, policy);
    }

    /**
     * Checks whether a route owner should collect additional facts for an explicitly selected type.
     *
     * @param exchange active server exchange
     * @param type     semantic failure being considered
     * @return whether the gateway selected the native HTTP contract
     */
    public static boolean usesNativeRule(ServerWebExchange exchange, Errors.Type type) {
        HttpErrorPolicy policy = exchange.getAttribute(POLICY);
        return policy != null && policy
                .semanticMode(exchange.getRequest().getPath().pathWithinApplication(), type) == Mode.NATIVE_HTTP;
    }

    /**
     * Checks the policy before a protocol adapter validates facts for a prospective HTTP error.
     *
     * @param exchange active server exchange
     * @param status   status the adapter is able to verify
     * @return whether the current path selects the native contract for this status
     */
    public static boolean usesNativeStatus(ServerWebExchange exchange, HttpStatus status) {
        HttpErrorPolicy policy = exchange.getAttribute(POLICY);
        if (policy == null) {
            return false;
        }
        return policy.isStatusOnly()
                ? policy.matches(exchange.getRequest().getPath().pathWithinApplication(), status.value())
                : usesNativeRule(exchange, ErrorEngine.typeForStatus(status.value()));
    }

    /**
     * Requests visible route method facts when a verified lookup must distinguish 404 from 405.
     *
     * @param exchange active server exchange
     * @return whether the adapter should look for a visible route with another HTTP method
     */
    public static boolean needsRouteMethodFacts(ServerWebExchange exchange) {
        HttpErrorPolicy policy = exchange.getAttribute(POLICY);
        return usesNativeStatus(exchange, HttpStatus.METHOD_NOT_ALLOWED) || (policy != null && policy.isStatusOnly()
                && policy.matches(
                        exchange.getRequest().getPath().pathWithinApplication(),
                        HttpStatus.NOT_FOUND.value()));
    }

    /**
     * Rejects an explicitly incompatible request media type at an endpoint that consumes JSON. Requests without
     * Content-Type retain the endpoint's existing behavior.
     *
     * @param exchange active server exchange
     * @throws RouteFailure if the enabled rule rejects the declared media type
     */
    public static void verifyJsonContentType(ServerWebExchange exchange) {
        if (!usesNativeStatus(exchange, HttpStatus.UNSUPPORTED_MEDIA_TYPE)) {
            return;
        }
        try {
            var contentType = exchange.getRequest().getHeaders().getContentType();
            if (contentType == null || MediaType.isJson(contentType.toString())) {
                return;
            }
        } catch (InvalidMediaTypeException ignored) {
            // A malformed Content-Type is also incompatible with this JSON consumer.
        }
        HttpHeaders headers = new HttpHeaders();
        headers.set(Http.Header.ACCEPT, MediaType.APPLICATION_JSON);
        throw new RouteFailure(ErrorCode._100803, HttpStatus.UNSUPPORTED_MEDIA_TYPE, headers);
    }

    /**
     * Completes a gateway admission rejection with the existing empty 503 and retry hint.
     *
     * @param exchange active server exchange
     * @param boundary shared classifier and observer
     * @return response-write completion
     */
    public static Mono<Void> rejectOverload(ServerWebExchange exchange, ErrorBoundary boundary) {
        return Mono.defer(() -> {
            var context = context(exchange, exchange.getAttribute(POLICY), Consts.VORTEX);
            var operation = operation(exchange, boundary);
            var decision = operation.decide(
                    context,
                    new FailureFacts(FailureFacts.Source.LOCAL, Errors.Entry.of(Errors.Type.GATEWAY_OVERLOADED),
                            HttpStatus.SERVICE_UNAVAILABLE.value()),
                    null);
            if (decision.action() != ErrorDecision.Action.RENDER || !operation.claimTermination()) {
                return Mono.empty();
            }
            return writeResponse(exchange, operation, context, decision, null, () -> {
                var response = exchange.getResponse();
                response.setStatusCode(HttpStatusCode.valueOf(decision.status()));
                response.getHeaders().set(Http.Header.RETRY_AFTER, Symbol.ONE);
                return response.setComplete();
            });
        });
    }

    /**
     * Maps an upstream HTTP error to its status and approved protocol hints. WebClient discards the unconsumed body.
     *
     * @param response upstream HTTP error response
     * @return a failure carrying the verified status and allowed hints
     */
    public static Mono<? extends Throwable> upstreamFailure(ClientResponse response) {
        return Mono.just(new UpstreamStatus(response.statusCode(), response.headers().asHttpHeaders()));
    }

    /**
     * Stores only verified status facts from an upstream error.
     */
    private static final class UpstreamStatus extends ResponseStatusException {

        @Serial
        private static final long serialVersionUID = 2536912255565L;

        /**
         * Common media types that can be advertised without reflecting an upstream token.
         */
        private static final Set<String> PUBLIC_MEDIA = Set.of(
                MediaType.APPLICATION_JSON,
                MediaType.APPLICATION_XML,
                MediaType.TEXT_PLAIN,
                MediaType.APPLICATION_FORM_URLENCODED,
                MediaType.MULTIPART_FORM_DATA,
                MediaType.SERVER_SENT_EVENTS,
                MediaType.WILDCARD);

        /**
         * Detached protocol hints with catalogued or numeric values.
         */
        private final transient HttpHeaders headers;

        /**
         * Creates an upstream failure without retaining arbitrary remote fields.
         *
         * @param status verified response status
         * @param remote remote response headers
         */
        private UpstreamStatus(HttpStatusCode status, HttpHeaders remote) {
            super(status);
            var safe = new HttpHeaders();
            if (status.value() == Http.Status.METHOD_NOT_ALLOWED) {
                for (String value : remote.getOrEmpty(Http.Header.ALLOW)) {
                    Arrays.stream(value.split(Symbol.COMMA)).map(String::trim).filter(
                            method -> Arrays.stream(HttpMethod.values()).anyMatch(known -> known.matches(method)))
                            .forEach(method -> safe.add(Http.Header.ALLOW, method));
                }
            }
            if (status.value() == Http.Status.UNSUPPORTED_MEDIA_TYPE || status.value() == Http.Status.NOT_ACCEPTABLE) {
                for (String value : remote.getOrEmpty(Http.Header.ACCEPT)) {
                    Arrays.stream(value.split(Symbol.COMMA)).map(String::trim).filter(PUBLIC_MEDIA::contains)
                            .forEach(media -> safe.add(Http.Header.ACCEPT, media));
                }
            }
            String retry = remote.getFirst(Http.Header.RETRY_AFTER);
            if ((status.value() == Http.Status.TOO_MANY_REQUESTS || status.value() == Http.Status.SERVICE_UNAVAILABLE)
                    && retry != null && retry.matches("[0-9]{1,10}")) {
                safe.set(Http.Header.RETRY_AFTER, retry);
            }
            this.headers = HttpHeaders.readOnlyHttpHeaders(safe);
        }

        /**
         * Returns only the approved upstream protocol hints.
         *
         * @return approved upstream HTTP protocol hints
         */
        @Override
        public HttpHeaders getHeaders() {
            return this.headers == null ? HttpHeaders.EMPTY : this.headers;
        }

    }

    /**
     * Renders an explicit protocol failure with a code-owned public definition.
     *
     * @param status   verified error status
     * @param type     failure classification
     * @param failure  diagnostic cause, or null for a deliberate rejection
     * @param error    registered or code-owned public error
     * @param renderer serializer for the existing protocol contract
     * @return response that claims the shared boundary only when written
     */
    public static Mono<ServerResponse> render(
            HttpStatusCode status,
            Errors.Type type,
            Throwable failure,
            Errors.Entry error,
            FunctionX<Errors.Entry, Mono<ServerResponse>> renderer) {
        return ServerResponse.status(status).build((exchange, writerContext) -> {
            var context = ReactiveErrorHandler.context(exchange, exchange.getAttribute(POLICY), Consts.VORTEX);
            var operation = ReactiveErrorHandler.operation(exchange, ErrorBoundary.standard());
            var decision = operation.decide(
                    context,
                    new FailureFacts(FailureFacts.Source.LOCAL, protocolEntry(type, error), status.value(), true),
                    failure);
            if (decision.action() == ErrorDecision.Action.PROPAGATE && failure != null) {
                return Mono.error(failure);
            }
            if (decision.action() != ErrorDecision.Action.RENDER || !operation.claimTermination()) {
                return Mono.empty();
            }
            return writeResponse(
                    exchange,
                    operation,
                    context,
                    decision,
                    failure,
                    () -> renderer.apply(decision.publicError())
                            .flatMap(response -> response.writeTo(exchange, writerContext)));
        });
    }

    /**
     * Renders an in-band error as a separate protocol message. The HTTP exchange can stay open and carry other
     * messages, so this operation neither claims its termination nor changes its committed status.
     *
     * @param exchange active gateway exchange for correlation
     * @param type     shared failure classification
     * @param error    code-owned public error definition
     * @param renderer serializer for one protocol frame
     * @param <T>      encoded frame type
     * @return safe protocol frame
     */
    public static <T> T renderFrame(
            ServerWebExchange exchange,
            Errors.Type type,
            Errors.Entry error,
            FunctionX<Errors.Entry, T> renderer) {
        HttpErrorPolicy policy = exchange.getAttribute(POLICY);
        var context = new ErrorContext(Consts.VORTEX, Consts.SSE_FRAME, ErrorContext.Phase.OPEN,
                policy == null ? 0 : policy.version());
        ErrorBoundary boundary = exchange
                .getAttributeOrDefault(ErrorBoundary.class.getName(), ErrorBoundary.standard());
        var operation = boundary.open();
        var decision = operation.decide(
                context,
                new FailureFacts(FailureFacts.Source.LOCAL, protocolEntry(type, error), 0, true),
                null);
        return operation.complete(
                context,
                decision,
                null,
                exchange.getRequest().getId(),
                () -> renderer.apply(decision.publicError()));
    }

    /**
     * Attaches the protocol classification while preserving the entry metadata.
     *
     * @param type  semantic error classification
     * @param error error information supplied by the caller
     * @return the entry carrying the protocol classification
     */
    private static Errors.Entry protocolEntry(Errors.Type type, Errors.Entry error) {
        return error.withType(type);
    }

    /**
     * Captures the gateway transmission phase and selected policy version.
     *
     * @param exchange active exchange
     * @param policy   compiled listener policy, or null
     * @param listener component receiving the request
     * @return phase-aware error context
     */
    private static ErrorContext context(ServerWebExchange exchange, HttpErrorPolicy policy, String listener) {
        return new ErrorContext(listener, Protocol.HTTP.name,
                exchange.getResponse().isCommitted() ? ErrorContext.Phase.COMMITTED : ErrorContext.Phase.OPEN,
                policy == null ? 0 : policy.version());
    }

    /**
     * Binds the listener's error boundary to the exchange.
     *
     * @param exchange active exchange
     * @param boundary classifier and observer used to open the request operation
     */
    public static void bindBoundary(ServerWebExchange exchange, ErrorBoundary boundary) {
        exchange.getAttributes().put(ErrorBoundary.class.getName(), boundary);
    }

    /**
     * Looks up or creates the request-level error operation.
     *
     * @param exchange active reactive server exchange
     * @param boundary configured error boundary for the listener
     * @return the operation shared by handlers on the exchange
     */
    private static ErrorBoundary.Operation operation(ServerWebExchange exchange, ErrorBoundary boundary) {
        return (ErrorBoundary.Operation) exchange.getAttributes().computeIfAbsent(
                OPERATION,
                key -> ((ErrorBoundary) exchange.getAttributes().getOrDefault(ErrorBoundary.class.getName(), boundary))
                        .open());
    }

    /**
     * Reports a reactive response write error separately while preserving the original signal and disposition.
     *
     * @param exchange  active server exchange
     * @param operation operation that owns the response
     * @param context   context of the original failure
     * @param decision  selected original error decision
     * @param failure   original error, or null for a structured rejection
     * @param writer    response preparation and write
     * @return original write completion or failure
     */
    private static Mono<Void> writeResponse(
            ServerWebExchange exchange,
            ErrorBoundary.Operation operation,
            ErrorContext context,
            ErrorDecision decision,
            Throwable failure,
            SupplierX<Mono<Void>> writer) {
        String requestId = exchange.getRequest().getId();
        return Mono.defer(() -> {
            var response = exchange.getResponse();
            response.getHeaders().clear();
            response.getCookies().clear();
            ReactiveResponseGuard.approve(response);
            return FunctionKit.getUnwrapped(writer);
        }).onErrorResume(secondary -> {
            ErrorBoundary.diagnose(context, "error-response", secondary, requestId);
            return exchange.getResponse().isCommitted() ? Mono.error(secondary)
                    : ReactiveResponseGuard.completeSafely(exchange.getResponse(), HttpStatus.INTERNAL_SERVER_ERROR);
        }).doFinally(signal -> operation.observe(context, decision, true, failure, requestId, signal.name()));
    }

    /**
     * Applies the public error policy to an untrusted business message returned by a controller.
     *
     * @param exchange current request
     * @param error    application error to classify
     * @return completion of the sanitized response
     */
    public Mono<Void> handleBusiness(ServerWebExchange exchange, Errors.Entry error) {
        var status = exchange.getResponse().getStatusCode();
        int code = status != null && status.isError() ? status.value() : Http.Status.OK;
        var context = context(exchange, policy, listener);
        var operation = operation(exchange, boundary);
        var decision = operation.decide(context, new FailureFacts(FailureFacts.Source.LOCAL, error, code, false), null);
        if (writer == null || decision.action() != ErrorDecision.Action.RENDER || !operation.claimTermination()) {
            return exchange.getResponse().setComplete();
        }
        return writeResponse(
                exchange,
                operation,
                context,
                decision,
                null,
                () -> writer.write(exchange, decision.publicError().getKey(), decision.publicError().getValue()));
    }

    /**
     * Handles an unapproved application response using the same status-only facts as the Servlet fallback. The original
     * error body, cookies and application headers are never copied to the public response.
     *
     * @param exchange original application exchange
     * @param status   HTTP error status selected by the handler
     * @return completion of the single approved write
     */
    Mono<Void> fallback(ServerWebExchange exchange, HttpStatusCode status) {
        var response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        var context = context(exchange, policy, listener);
        var operation = operation(exchange, boundary);
        var decision = operation
                .decide(context, new FailureFacts(FailureFacts.Source.LOCAL, null, status.value()), null);
        if (!operation.claimTermination()) {
            return Mono.empty();
        }
        return writeResponse(exchange, operation, context, decision, null, () -> {
            var selected = HttpStatusCode.valueOf(decision.status());
            if (writer == null || decision.action() != ErrorDecision.Action.RENDER) {
                return ReactiveResponseGuard.completeSafely(response, selected);
            }
            response.setStatusCode(selected);
            response.getHeaders().setCacheControl(Http.Cache.NO_STORE);
            return writer.write(exchange, decision.publicError().getKey(), decision.publicError().getValue());
        });
    }

    /**
     * Sends an ingress rejection through the same error boundary as a handler failure.
     *
     * @param exchange active exchange
     * @param status   verified HTTP error status
     * @return completion of the error response
     */
    public Mono<Void> reject(ServerWebExchange exchange, int status) {
        return handle(exchange, new ResponseStatusException(HttpStatusCode.valueOf(status), null));
    }

    /**
     * Handles one reactive HTTP failure while retaining legacy negotiation and wire types.
     *
     * @param exchange active server exchange
     * @param failure  original failure
     * @return completion of the selected response or propagation of the failure
     */
    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable failure) {
        return Mono.defer(() -> handleFailure(exchange, failure));
    }

    /**
     * Selects a terminal signal, native HTTP response or legacy response for one gateway failure.
     *
     * @param exchange active gateway exchange
     * @param failure  original failure to process
     * @return response completion or the original error signal
     */
    private Mono<Void> handleFailure(ServerWebExchange exchange, Throwable failure) {
        var response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.error(failure);
        }
        var context = context(exchange, this.policy, this.listener);
        var operation = operation(exchange, this.boundary);
        Throwable primary = ThrowableNormalizer.primary(failure);
        int verifiedStatus = HttpErrorFacts.statusOf(primary);
        var causes = ThrowableNormalizer.causes(failure);
        var hint = verifiedStatus == 0 && ThrowableNormalizer.find(causes, DataBufferLimitException.class) != null
                ? Errors.Entry.of(Http.Status.BAD_GATEWAY)
                : null;
        if (hint == null && verifiedStatus == 0 && ThrowableNormalizer.find(causes, WebClientException.class) != null
                && ThrowableNormalizer.find(causes, TimeoutException.class) == null
                && ThrowableNormalizer.find(causes, SocketTimeoutException.class) == null) {
            hint = Errors.Entry.of(Http.Status.BAD_GATEWAY);
        }
        var facts = new FailureFacts(FailureFacts.Source.LOCAL, hint, verifiedStatus);
        var decision = operation.decide(context, facts, failure);
        if (decision.action() == ErrorDecision.Action.PROPAGATE) {
            if (decision.basis() != Basis.FATAL_SIGNAL) {
                operation.observe(context, decision, true, failure, exchange.getRequest().getId());
            }
            return Mono.error(failure);
        }
        if (decision.action() == ErrorDecision.Action.TERMINATE) {
            boolean terminal = ProtocolErrorBoundary
                    .claim(operation, context, decision, failure, exchange.getRequest().getId());
            return terminal ? Mono.error(failure) : Mono.empty();
        }
        var status = HttpStatusCode.valueOf(decision.status());
        if (this.policy != null && this.policy.select(
                exchange.getRequest().getPath().pathWithinApplication(),
                decision,
                this.policy.isStatusOnly() ? verifiedStatus != 0
                        : failure instanceof ErrorResponse) == Mode.NATIVE_HTTP) {
            if (!operation.claimTermination()) {
                return Mono.empty();
            }
            return writeResponse(exchange, operation, context, decision, failure, () -> {
                HttpHeaders headers = new HttpHeaders();
                HttpHeaders verifiedHeaders = HttpErrorFacts.headersOf(primary);
                verifiedHeaders.forEach(headers::addAll);
                var selected = HttpErrorFacts.empty(status, headers, this.policy.cacheControl());
                selected.headers().forEach((name, values) -> {
                    if (Http.Header.CACHE_CONTROL.equalsIgnoreCase(name) && !this.policy.cacheControl().isBlank()) {
                        response.getHeaders().put(name, values);
                    } else {
                        response.getHeaders().addAll(name, values);
                    }
                });
                response.setStatusCode(selected.status());
                return response.setComplete();
            });
        }
        if (this.writer == null) {
            return Mono.error(failure);
        }
        if (!operation.claimTermination()) {
            return Mono.empty();
        }
        return writeResponse(exchange, operation, context, decision, failure, () -> {
            response.setStatusCode(status);
            HttpHeaders verifiedHeaders = HttpErrorFacts.headersOf(primary);
            HttpErrorFacts.empty(status, verifiedHeaders, Http.Cache.NO_STORE).headers()
                    .forEach((name, values) -> response.getHeaders().put(name, values));
            return this.writer.write(exchange, decision.publicError().getKey(), decision.publicError().getValue());
        });
    }

    /**
     * Writes the existing gateway DTO in the negotiated format.
     */
    @FunctionalInterface
    public interface Writer {

        /**
         * Writes the previously selected legacy application code and description.
         *
         * @param exchange    active server exchange
         * @param code        legacy application code
         * @param description legacy description, possibly {@code null}
         * @return response-write completion
         */
        Mono<Void> write(ServerWebExchange exchange, String code, String description);

    }

}
