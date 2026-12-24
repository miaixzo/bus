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

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;

import org.springframework.core.ReactiveAdapterRegistry;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBuffers;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.HttpHandler;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.web.server.WebFilter;

import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.center.function.BiFunctionX;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.reflect.method.MethodInvoker;
import org.miaixz.bus.core.xyz.MethodKit;
import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.errors.ErrorContext;
import org.miaixz.bus.errors.FailureFacts;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Prevents an unapproved HTTP error from writing its original body or headers.
 *
 * @author Kimi Liu
 */
public final class ReactiveResponseGuard extends ServerHttpResponseDecorator {

    /**
     * Identifies the immediate caller of the shared Spring delegation hook.
     */
    private static final StackWalker CALLER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    /**
     * Standard WebFlux operation for writing a single response stream.
     */
    private static final String WRITE = "writeWith";

    /**
     * Standard WebFlux operation for writing independently flushed groups.
     */
    private static final String FLUSH = "writeAndFlushWith";

    /**
     * Renders a verified status through the owning HTTP boundary when a handler writes an unapproved error.
     */
    private final FunctionX<HttpStatusCode, Mono<Void>> fallback;

    /**
     * Whether the common boundary owns the current error response.
     */
    private volatile boolean approved;

    /**
     * Optional body formatter for a response layered above the error boundary.
     */
    private final BiFunctionX<ServerHttpResponse, Flux<? extends DataBuffer>, Mono<Void>> writer;

    /**
     * Delegates WebFlux output operations while keeping the original response as the Spring decorator's delegate.
     * Native transport lookup follows that delegate without entering the write interceptor.
     */
    private final ServerHttpResponse output;

    /**
     * Wraps one server response for the lifetime of its HTTP exchange.
     *
     * @param response server-owned response
     * @param fallback status renderer for a guarded response, absent on a formatting layer
     * @param writer   ordinary body writer, absent on the error boundary
     */
    private ReactiveResponseGuard(ServerHttpResponse response, FunctionX<HttpStatusCode, Mono<Void>> fallback,
            BiFunctionX<ServerHttpResponse, Flux<? extends DataBuffer>, Mono<Void>> writer) {
        super(response);
        this.fallback = fallback;
        this.writer = writer;
        this.output = (ServerHttpResponse) Proxy.newProxyInstance(
                ServerHttpResponse.class.getClassLoader(),
                new Class<?>[] { ServerHttpResponse.class },
                this::write);
    }

    /**
     * Spring uses the same delegate for body writes and native transport lookup. Only its two inherited write methods
     * need the output interceptor. A missing caller frame keeps interception enabled.
     *
     * @return the intercepted output for writes or the underlying response for unwrapping and metadata access
     */
    @Override
    public ServerHttpResponse getDelegate() {
        boolean writing = CALLER.walk(
                frames -> frames.skip(1).findFirst()
                        .map(
                                frame -> frame.getDeclaringClass() == ServerHttpResponseDecorator.class
                                        && (WRITE.equals(frame.getMethodName()) || FLUSH.equals(frame.getMethodName())))
                        .orElse(true));
        return writing ? output : super.getDelegate();
    }

    /**
     * Installs the guard outside routing, filters and exception handling.
     *
     * @param handler  gateway HTTP handler
     * @param boundary shared error boundary
     * @return guarded HTTP handler
     */
    public static HttpHandler guard(HttpHandler handler, ErrorBoundary boundary) {
        return (request, response) -> handler.handle(request, new ReactiveResponseGuard(response, status -> {
            var context = new ErrorContext(Consts.VORTEX, Consts.UNAPPROVED_ERROR_RESPONSE, ErrorContext.Phase.OPEN);
            var operation = boundary.open();
            var decision = operation
                    .decide(context, new FailureFacts(FailureFacts.Source.LOCAL, null, status.value()), null);
            return completeSafely(response, status).doFinally(
                    signal -> operation.observe(context, decision, true, null, request.getId(), signal.name()));
        }, null));
    }

    /**
     * Protects application responses before a controller can commit an arbitrary HTTP error body. Approved writes
     * retain the application error handler's status, headers and serialization.
     *
     * @param errors application error handler
     * @return filter guarding one response per exchange
     */
    public static WebFilter guard(ReactiveErrorHandler errors) {
        return (exchange, chain) -> {
            var response = new ReactiveResponseGuard(exchange.getResponse(),
                    status -> errors.fallback(exchange, status), null);
            return chain.filter(exchange.mutate().response(response).build());
        };
    }

    /**
     * Adapts ordinary response writes to a Reactor body stream. Flush groups and empty responses retain the delegate's
     * original behavior.
     *
     * @param response response to decorate
     * @param writer   writes the body to the supplied delegate and signals completion
     * @return response that delegates each body write to the supplied writer
     */
    public static ServerHttpResponseDecorator decorate(
            ServerHttpResponse response,
            BiFunctionX<ServerHttpResponse, Flux<? extends DataBuffer>, Mono<Void>> writer) {
        return new ReactiveResponseGuard(response, null, writer);
    }

    /**
     * Permits the selected public error response to use its protocol writer.
     *
     * @param response exchange response, potentially wrapped by another filter
     */
    static void approve(ServerHttpResponse response) {
        while (response instanceof ServerHttpResponseDecorator decorator) {
            if (decorator instanceof ReactiveResponseGuard guard && guard.writer == null) {
                guard.approved = true;
                return;
            }
            response = decorator.getDelegate();
        }
    }

    /**
     * Completes an empty error without carrying diagnostic response headers or serializer state.
     *
     * @param response uncommitted server response
     * @param status   public HTTP status to preserve
     * @return completion signal
     */
    static Mono<Void> completeSafely(ServerHttpResponse response, HttpStatusCode status) {
        response.getHeaders().clear();
        response.getCookies().clear();
        response.setStatusCode(status);
        response.getHeaders().setCacheControl("no-store");
        return response.setComplete();
    }

    /**
     * Releases an already-produced buffer and cancels the rejected body without draining an arbitrary stream.
     *
     * @param body rejected body publisher
     * @return completion after release and cancellation
     */
    private static Mono<Void> discard(Flux<? extends DataBuffer> body) {
        return body.take(1).doOnNext(DataBuffers::release).doOnDiscard(DataBuffer.class, DataBuffers::release).then()
                .timeout(Duration.ofSeconds(1), Mono.empty()).onErrorResume(failure -> Mono.empty());
    }

    /**
     * Handles ordinary and grouped writes while leaving successful body streams and flush boundaries intact. The error
     * decision is deferred until subscription, when the response status is known.
     *
     * @param proxy  internal output adapter
     * @param method HTTP response operation
     * @param args   original operation arguments
     * @return result of the requested response operation
     */
    private Object write(Object proxy, Method method, Object[] args) {
        if (method.getDeclaringClass() == Object.class) {
            if (MethodKit.isEqualsMethod(method)) {
                return proxy == args[0];
            }
            if (MethodKit.isHashCodeMethod(method)) {
                return System.identityHashCode(proxy);
            }
        }
        boolean grouped = FLUSH.equals(method.getName());
        if (grouped || WRITE.equals(method.getName())) {
            Object body = args[0];
            if (writer == null) {
                return Mono.defer(() -> {
                    if (!blocked()) {
                        return ((Mono<?>) MethodInvoker.invokeExact(super.getDelegate(), method, args)).then();
                    }
                    Flux<DataBuffer> buffers = grouped
                            ? Flux.concat(stream(body).map(ReactiveResponseGuard::<DataBuffer>stream), 1)
                            : stream(body);
                    return discard(buffers).then(Mono.defer(this::reject));
                });
            }
            if (!grouped) {
                return writer.apply(super.getDelegate(), stream(body));
            }
        }
        return MethodInvoker.invokeExact(super.getDelegate(), method, args);
    }

    /**
     * Adapts a WebFlux body or flush group without collecting buffers or subscribing ahead of the writer.
     *
     * @param source body supplied by the HTTP response contract
     * @param <T>    buffer or flush group element type
     * @return lazily consumed stream
     */
    private static <T> Flux<T> stream(Object source) {
        var adapter = ReactiveAdapterRegistry.getSharedInstance().getAdapter(null, source);
        if (adapter == null) {
            throw new IllegalArgumentException("Unsupported reactive response body");
        }
        return Flux.from(adapter.<T>toPublisher(source));
    }

    /**
     * Completes an empty response after validating ownership of its status.
     *
     * @return response completion
     */
    @Override
    public Mono<Void> setComplete() {
        return Mono.defer(() -> blocked() ? reject() : super.setComplete());
    }

    /**
     * Determines whether the first public write would bypass the error boundary.
     *
     * @return whether a fallback is required
     */
    private boolean blocked() {
        var status = getStatusCode();
        return writer == null && !this.approved && !isCommitted() && status != null && status.isError();
    }

    /**
     * Discards unapproved response metadata and renders only the verified error status.
     *
     * @return completion of the safe error response
     */
    private Mono<Void> reject() {
        return fallback.apply(getStatusCode());
    }

}
