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

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.errors.ErrorContext;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.*;
import org.miaixz.bus.vortex.magic.ErrorCode;
import org.miaixz.bus.vortex.magic.GrpcCall;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Request handling entry class, responsible for routing requests and asynchronously invoking multiple interceptor
 * logics.
 * <p>
 * This class implements the complete control flow for request processing, including context validation, routing
 * strategy selection, interceptor chain execution, and response handling. The concrete protocol handling logic is fully
 * delegated to the respective {@link Router} implementations (e.g., HTTP, MQ, MCP).
 * </p>
 *
 * @author Kimi Liu
 */
public class VortexHandler {

    /**
     * Thread-safe map of routing strategies, keyed by runtime protocol code, holding the corresponding {@link Router}
     * implementations.
     * <p>
     * Enables dynamic selection of routing strategies based on the protocol code stored in route assets. MCP is routed
     * as Streamable HTTP only. A thread-safe collection is used to support concurrent access.
     * <p>
     * Uses wildcard generics {@code Router<ServerRequest, ?>} to support different return types (ServerResponse,
     * String) across different protocol implementations.
     * </p>
     */
    private final Map<Integer, Router<ServerRequest, ?>> routers;

    /**
     * Ordered list of interceptors, sorted in ascending order by {@link Handler#getOrder()}, used to execute processing
     * logic at various request stages in sequence.
     * <p>
     * Interceptors are invoked at different phases of the request lifecycle (e.g., pre-processing, post-processing,
     * completion callback).
     * </p>
     */
    private final List<Handler> handlers;

    /**
     * Constructs a {@link VortexHandler} instance, initializing the routing strategy map and interceptor list.
     *
     * @param handlers list of interceptor instances, may be empty
     * @param routers  map of routing strategies, keyed by runtime protocol code, with values being the corresponding
     *                 {@link Router} implementations with wildcard return types
     * @throws NullPointerException if routers is null
     */
    public VortexHandler(List<Handler> handlers, Map<Integer, Router<ServerRequest, ?>> routers) {
        this.routers = Objects.requireNonNull(routers, "Routers map cannot be null");
        this.handlers = handlers.isEmpty() ? List.of(new AccessHandler())
                : handlers.stream().sorted(Comparator.comparingInt(Handler::getOrder)).collect(Collectors.toList());
    }

    /**
     * Handles client requests through the common Vortex routing entry point.
     * <p>
     * This method orchestrates the entire request processing flow:
     * <ol>
     * <li>Retrieve and validate the request context</li>
     * <li>Validate the Assets configuration</li>
     * <li>Execute pre-handle logic for all interceptors</li>
     * <li>Delegate to the selected {@link Router} to prepare the response</li>
     * <li>Execute post-handle and after-completion logic for all interceptors</li>
     * <li>Log successful request duration and propagate failures to the gateway error boundary</li>
     * </ol>
     *
     * @param request the client's {@link ServerRequest} containing full request information
     * @return reactive response descriptor. For native gRPC, the response write opens the upstream after the
     *         post-handle and after-completion callbacks. The request strategy enforces the call deadline.
     */
    public Mono<ServerResponse> handle(ServerRequest request) {
        return Mono.deferContextual(contextView -> {
            String method = request.method().name();
            String path = request.path();

            final Context context = contextView.get(Context.class);
            if (context == null) {
                throw new ValidateException(ErrorCode._100710);
            }
            final String ip = context.getX_request_ip();
            ServerWebExchange exchange = request.exchange();
            Logger.info(
                    true,
                    "Vortex",
                    "Request received: clientIp={}, method={}, path={}, event=REQUEST_START",
                    ip,
                    method,
                    path);
            Logger.debug(true, "Vortex", "Request header snapshot: clientIp={}, method={}, path={}", ip, method, path);
            Logger.debug(
                    true,
                    "Vortex",
                    "Request header names: clientIp={}, headerNames={}",
                    ip,
                    request.headers().asHttpHeaders().headerNames());
            Logger.debug(
                    true,
                    "Vortex",
                    "Request parameter names: clientIp={}, parameterNames={}",
                    ip,
                    context.getParameters().keySet());

            Assets assets = context.getAssets();
            if (assets == null) {
                throw new ValidateException(ErrorCode._100800);
            }

            Integer protocol = assets.getProtocol();
            if (protocol == null) {
                throw new ValidateException(ErrorCode._116000);
            }

            boolean grpc = GrpcCall.isCandidate(exchange);
            if (grpc != Integer.valueOf(Args.ROUTE_GRPC).equals(protocol)) {
                throw new RouteFailure(ErrorCode._100800, HttpStatus.FORBIDDEN, HttpHeaders.EMPTY);
            }
            Router<ServerRequest, ?> router = routers.get(protocol);
            if (router == null) {
                throw new ValidateException(ErrorCode._100800, "No router for protocol: " + protocol);
            }

            Logger.info(
                    true,
                    "Vortex",
                    "Using router: clientIp={}, method={}, path={}, event=ROUTER_SELECT, {}",
                    ip,
                    method,
                    path,
                    router.getClass().getSimpleName());

            return executePreHandle(exchange, router).flatMap(preHandleResult -> {
                if (!preHandleResult) {
                    throw new ValidateException(ErrorCode._100800);
                }

                if (Integer.valueOf(Consts.ONE).equals(assets.getMock())) {
                    Logger.info(
                            true,
                            "Vortex",
                            "Returning mock data for method: clientIp={}, method={}, path={}, event=MOCK_MODE, {}",
                            ip,
                            method,
                            path,
                            assets.getMethod());

                    return handleMockResponse(context, assets).flatMap(
                            response -> executePostHandlers(exchange, router, response, null).thenReturn(response))
                            .doOnSuccess(serverResponse -> {
                                long duration = System.currentTimeMillis() - context.getTimestamp();
                                Logger.info(
                                        false,
                                        "Vortex",
                                        "Method: clientIp={}, method={}, path={}, event=MOCK_SUCCESS, {}, Duration: {}ms",
                                        ip,
                                        method,
                                        path,
                                        assets.getMethod(),
                                        duration);
                                if (serverResponse != null) {
                                    Logger.info(
                                            false,
                                            "Vortex",
                                            "Status: clientIp={}, method={}, path={}, event=MOCK_COMPLETE, {}",
                                            ip,
                                            method,
                                            path,
                                            serverResponse.statusCode().value());
                                }
                            }).onErrorResume(
                                    Throwable.class,
                                    error -> executePostHandlersThenError(exchange, router, error));
                }

                Mono<?> routed = router.route(request);
                return (grpc ? routed : routed.timeout(Duration.ofSeconds(routeTimeoutSeconds(assets, request))))
                        .cast(ServerResponse.class)
                        .flatMap(
                                response -> executePostHandlers(exchange, router, response, null).thenReturn(response)
                                        .doOnError(error -> Octets.closeOwnedResponse(response))
                                        .doOnCancel(() -> Octets.closeOwnedResponse(response)))
                        .doOnDiscard(ServerResponse.class, Octets::closeOwnedResponse).doOnSuccess(serverResponse -> {
                            long duration = System.currentTimeMillis() - context.getTimestamp();
                            Logger.info(
                                    false,
                                    "Vortex",
                                    "Method: clientIp={}, method={}, path={}, event=REQUEST_SUCCESS, {}, Duration: {}ms",
                                    ip,
                                    method,
                                    path,
                                    assets.getMethod(),
                                    duration);
                            if (serverResponse != null) {
                                Logger.info(
                                        false,
                                        "Vortex",
                                        "Status: clientIp={}, method={}, path={}, event=REQUEST_COMPLETE, {}",
                                        ip,
                                        method,
                                        path,
                                        serverResponse.statusCode().value());
                            }
                        })
                        .onErrorResume(Throwable.class, error -> executePostHandlersThenError(exchange, router, error));
            });
        });
    }

    /**
     * Sequentially executes the pre-handle logic of all interceptors.
     * <p>
     * Interceptors are invoked in registration order. If any interceptor returns {@code false}, the chain is
     * immediately terminated, preventing subsequent routing.
     * </p>
     *
     * @param exchange the current request/response context
     * @param router   the selected routing strategy instance (with wildcard return type)
     * @return {@link Mono<Boolean>} indicating whether all pre-handle steps passed (true = all passed)
     */
    private Mono<Boolean> executePreHandle(ServerWebExchange exchange, Router<ServerRequest, ?> router) {
        return Flux.fromIterable(handlers).concatMap(handler -> handler.preHandle(exchange, router, null))
                .all(Boolean::booleanValue);
    }

    /**
     * Sequentially executes post-handle and after-completion logic of all interceptors.
     * <p>
     * First invokes {@link Handler#postHandle} for all handlers in sequence (only if no error), then invokes
     * {@link Handler#afterCompletion}. Completion callbacks should be executed regardless of success or failure.
     * </p>
     *
     * @param exchange the current request/response context
     * @param router   the selected routing strategy instance (with wildcard return type)
     * @param response response descriptor, or {@code null} if routing failed. A native gRPC descriptor has yet to open
     *                 the upstream stream.
     * @param error    the error that occurred (may be null if request succeeded)
     * @return {@link Mono<Void>} that completes when all post handlers have finished
     */
    private Mono<Void> executePostHandlers(
            ServerWebExchange exchange,
            Router<ServerRequest, ?> router,
            Object response,
            Throwable error) {
        ServerResponse serverResponse = response instanceof ServerResponse ? (ServerResponse) response : null;

        Mono<Void> postHandle = Mono.empty();
        if (error == null) {
            postHandle = Flux.fromIterable(handlers)
                    .concatMap(handler -> handler.postHandle(exchange, router, null, serverResponse)).then();
        }

        Mono<Void> afterCompletion = Flux.fromIterable(handlers)
                .concatMap(handler -> handler.afterCompletion(exchange, router, null, serverResponse, error)).then();

        return postHandle.then(afterCompletion);
    }

    /**
     * Executes completion handlers for a failed request and rethrows the original routing error.
     * <p>
     * Handler failures are attached as suppressed exceptions so a null response or cleanup failure cannot hide the
     * original failure, including critical errors such as {@link OutOfMemoryError}.
     * </p>
     *
     * @param exchange the current request/response context
     * @param router   the selected routing strategy instance
     * @param error    the original routing error
     * @return {@link Mono} that always terminates with the original error
     */
    private Mono<ServerResponse> executePostHandlersThenError(
            ServerWebExchange exchange,
            Router<ServerRequest, ?> router,
            Throwable error) {
        return executePostHandlers(exchange, router, null, error).onErrorResume(handlerError -> {
            if (handlerError != error) {
                error.addSuppressed(handlerError);
                var phase = exchange.getResponse().isCommitted() ? ErrorContext.Phase.COMMITTED
                        : ErrorContext.Phase.OPEN;
                ErrorBoundary.diagnose(
                        new ErrorContext("vortex", "http", phase),
                        "vortex-post-handler",
                        handlerError,
                        exchange.getRequest().getId());
            }
            return Mono.empty();
        }).then(Mono.error(error));
    }

    /**
     * Resolves the downstream routing timeout in seconds for one request.
     * <p>
     * Standard routes use {@link Assets#getTimeout()}. MCP GET requests are commonly used for SSE or other long-lived
     * stream reads, so their configured timeout is expanded to keep the stream open longer while still retaining an
     * upper bound.
     *
     * @param assets  route asset containing timeout and protocol configuration
     * @param request current server request
     * @return timeout in seconds
     */
    private long routeTimeoutSeconds(Assets assets, ServerRequest request) {
        long timeout = Egress.timeoutSeconds(assets);
        if (assets.getProtocol() != null && assets.getProtocol() == Args.ROUTE_MCP
                && Http.Method.GET.value().equalsIgnoreCase(request.method().name())) {
            return timeout * 10;
        }
        return timeout;
    }

    /**
     * Handles mock mode responses by returning the mock data from Assets.result field.
     * <p>
     * This method is invoked when the resolved asset enables mock mode. It bypasses the actual downstream service call
     * and returns the pre-configured mock data directly. The mock data is formatted according to the requested format
     * (JSON/XML/BINARY) specified in the context.
     * </p>
     *
     * @param context The request context
     * @param assets  The asset configuration containing the mock data in result field
     * @return A Mono of ServerResponse containing the mock data
     */
    private Mono<ServerResponse> handleMockResponse(Context context, Assets assets) {
        return Mono.fromCallable(() -> {
            String mockData = assets.getResult();

            if (mockData == null || mockData.isEmpty()) {
                Logger.warn(
                        true,
                        "Vortex",
                        "Mock mode has no result data: clientIp={}, method={}",
                        context.getX_request_ip(),
                        assets.getMethod());
                mockData = "{}";
            }

            Logger.info(
                    true,
                    "Vortex",
                    "Mock data prepared: clientIp={}, chars={}",
                    context.getX_request_ip(),
                    mockData.length());

            return mockData;
        }).flatMap(mockData -> {
            Formats format = context.getFormat();
            if (format == null) {
                format = Formats.JSON;
            }

            return ServerResponse.ok().contentType(format.getMediaType()).bodyValue(mockData);
        }).doOnSuccess(response -> {
            long duration = System.currentTimeMillis() - context.getTimestamp();
            Logger.info(
                    false,
                    "Vortex",
                    "Mock response returned: clientIp={}, durationMs={}",
                    context.getX_request_ip(),
                    duration);
        });
    }

}
