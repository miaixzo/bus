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
package org.miaixz.bus.vortex.filter;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

import org.miaixz.bus.auth.guard.GuardConfig;
import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.core.Order;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.DateKit;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Strategy;
import org.miaixz.bus.vortex.guard.IdentityGuard;
import org.miaixz.bus.vortex.handler.ErrorsHandler;
import org.miaixz.bus.vortex.magic.ErrorCode;
import org.miaixz.bus.vortex.magic.GrpcCall;
import org.miaixz.bus.vortex.strategy.StrategyFactory;

import reactor.core.publisher.Mono;

/**
 * The primary {@link WebFilter} that acts as the main entry point and orchestrator for the Vortex gateway.
 * <p>
 * After process-wide admission, this filter creates the request context and dispatches the exchange to a dynamic inner
 * chain of {@link Strategy} objects. Its minimum order keeps it ahead of protocol-level filters; the explicitly
 * installed {@link AdmissionFilter} remains the outer lifecycle boundary.
 *
 * @author Kimi Liu
 */
@org.springframework.core.annotation.Order(Order.MIN_VALUE)
public class PrimaryFilter extends AbstractFilter {

    /**
     * Gateway adapter for service identity.
     */
    private final IdentityGuard identities;

    /**
     * Effective client request checks for this listener.
     */
    private final GuardConfig guard;

    /**
     * Constructs a new {@code PrimaryFilter}.
     *
     * @param factory The strategy factory, which must not be {@code null}. It provides the appropriate chain of
     *                strategies for each request.
     */
    public PrimaryFilter(StrategyFactory factory) {
        this(factory, new IdentityGuard(GuardEvaluator.disabled(), appId -> null));
    }

    /**
     * Creates the gateway request filter with its scoped identity evaluator.
     *
     * @param factory    gateway strategy chain factory
     * @param identities shared service identity adapter
     */
    public PrimaryFilter(StrategyFactory factory, IdentityGuard identities) {
        this(factory, identities, new GuardConfig());
    }

    /**
     * Creates the gateway request filter with its service identity adapter and client Guard configuration.
     *
     * @param factory    gateway strategy chain factory
     * @param identities shared service identity adapter
     * @param guard      client request check configuration
     */
    public PrimaryFilter(StrategyFactory factory, IdentityGuard identities, GuardConfig guard) {
        Assert.notNull(factory, "StrategyFactory must not be null");
        this.factory = factory;
        this.identities = identities;
        this.guard = Assert.notNull(guard, "GuardConfig must not be null");
    }

    /**
     * Intercepts the incoming request to orchestrate the execution of the strategy chain.
     * <p>
     * This method performs four key steps:
     * <ol>
     * <li><b>Strategy Selection:</b> It queries the {@link StrategyFactory} to obtain the correct list of
     * {@link Strategy} instances for the current request.</li>
     * <li><b>Context Initialization:</b> It creates a new {@link Context} object and populates it with essential
     * initial data from the request, such as headers and the HTTP method.</li>
     * <li><b>Context Fallback Registration:</b> It stores the newly created {@code Context} in the
     * {@code ServerWebExchange} attributes. This serves as a "black box" fallback, ensuring the context is accessible
     * to the global {@link ErrorsHandler} even if the reactive stream is disrupted by an error.</li>
     * <li><b>Chain Execution:</b> It creates a new {@link Chain} and initiates its execution. Crucially, it also uses
     * {@code .contextWrite()} to inject the {@code Context} into the Reactor context, making it available to all
     * downstream reactive operators in a clean, functional way.</li>
     * </ol>
     *
     * @param exchange The current server exchange, provided by the WebFlux framework.
     * @param chain    The main WebFlux filter chain, to which control is eventually passed.
     * @return A {@code Mono<Void>} that signals the completion of the entire request processing.
     */
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return Mono.defer(() -> {
            String path = exchange.getRequest().getPath().pathWithinApplication().value();
            ServerWebExchange sanitized = identities.ingress(exchange);

            Logger.info(true, "Vortex", "Request received: clientIp=N/A, path={}", path);
            Logger.debug(true, "Vortex", "Request header snapshot: clientIp=N/A, path={}", path);
            Logger.debug(
                    true,
                    "Vortex",
                    "Request header names: clientIp=N/A, headerNames={}",
                    sanitized.getRequest().getHeaders().headerNames());
            Logger.debug(
                    true,
                    "Vortex",
                    "Request query field names: clientIp=N/A, fieldNames={}",
                    sanitized.getRequest().getQueryParams().keySet());

            if (isPathTraversalAttempt(path)) {
                throw new ValidateException(ErrorCode._LIMITER);
            }

            List<Strategy> strategies = factory.getStrategiesFor(sanitized);
            if (strategies == null || strategies.isEmpty()) {
                throw new RouteFailure(ErrorCode._BLOCKED, HttpStatus.NOT_FOUND, HttpHeaders.EMPTY);
            }
            boolean grpc = GrpcCall.isCandidate(sanitized);
            Context context = new Context(guard.getBearer(), grpc ? new GuardConfig.ApiKey(false) : guard.getApiKey(),
                    !grpc && guard.isSigningEnabled());
            context.setX_request_id(sanitized.getRequest().getId());
            context.setTimestamp(DateKit.current());
            var headers = sanitized.getRequest().getHeaders();
            if (!grpc && headers.getOrEmpty(Http.Header.AUTHORIZATION).size() > 1) {
                throw new ValidateException(Errors.Entry
                        .of(Http.Status.UNAUTHORIZED, ErrorCode._100160.getKey(), ErrorCode._100160.getValue()));
            }
            context.setHeaders(headers.toSingleValueMap());
            try {
                context.setHttpMethod(Http.Method.of(sanitized.getRequest().getMethod().name()));
            } catch (IllegalArgumentException e) {
                throw new ValidateException(ErrorCode._100802.getKey(), ErrorCode._100802.getValue(), e);
            }

            sanitized.getAttributes().put(Context.$, context);

            Logger.info(
                    true,
                    "Vortex",
                    "Strategy chain selected: requestId={}, path={}, strategies={}",
                    context.getX_request_id(),
                    path,
                    strategies.stream().map(strategy -> strategy.getClass().getSimpleName())
                            .collect(Collectors.joining(" -> ")));

            return new Chain(strategies, chain).apply(sanitized).contextWrite(ctx -> ctx.put(Context.class, context));
        }).doOnTerminate(() -> identities.discard(exchange)).doOnCancel(() -> identities.discard(exchange));
    }

    /**
     * Applies the final caller credential once before protocol dispatch. Service identity and unrelated multi-value
     * headers remain under the control of their respective transports.
     *
     * @param exchange qualified request with its original body publisher
     * @param context  gateway state after credential verification or exchange
     * @return request with gateway-only credentials removed and the selected Authorization value
     */
    private static ServerWebExchange authorized(ServerWebExchange exchange, Context context) {
        var incoming = exchange.getRequest().getHeaders();
        String authorization = context.getHeaders().get(Http.Header.AUTHORIZATION);
        if (Objects.equals(authorization, incoming.getFirst(Http.Header.AUTHORIZATION))
                && incoming.headerNames().stream().noneMatch(Args::isPrivateCredentialHeader)) {
            return exchange;
        }
        return exchange.mutate().request(request -> request.headers(headers -> {
            headers.headerNames().stream().filter(Args::isPrivateCredentialHeader).toList().forEach(headers::remove);
            if (authorization == null) {
                headers.remove(Http.Header.AUTHORIZATION);
            } else {
                headers.set(Http.Header.AUTHORIZATION, authorization);
            }
        })).build();
    }

    /**
     * Checks if the given URL path contains patterns indicative of a path traversal attack.
     *
     * @param path The URL path string to check.
     * @return {@code true} if a potential traversal attempt is detected, {@code false} otherwise.
     */
    private boolean isPathTraversalAttempt(String path) {
        return path.contains("../") || path.contains("..\\") || path.contains("%2e%2e%2f") || path.contains("%2e%2e\\")
                || path.contains("..%2f") || path.contains("..%5c");
    }

    /**
     * The private, inner implementation of {@link Strategy.Chain} used by {@link PrimaryFilter}.
     * <p>
     * This class implements the Chain of Responsibility pattern using a recursive-like delegation model. Each instance
     * of {@code PrimaryChain} represents one link in the chain, holding the complete list of strategies and the current
     * execution index.
     * <p>
     * When its {@link #apply} method is called, it executes the strategy at the current index and passes a <em>new</em>
     * {@code PrimaryChain} instance (with an incremented index) to it. This process continues until the end of the
     * strategy list is reached, at which point it delegates control back to the main Spring WebFlux
     * {@link WebFilterChain}.
     *
     * @author Kimi Liu
     */
    public class Chain implements Strategy.Chain {

        /**
         * The current position in the strategy list that this chain link is responsible for executing.
         */
        private final int index;

        /**
         * The complete, ordered list of strategies to be executed for the current request.
         */
        private final List<Strategy> list;

        /**
         * The original WebFlux filter chain, to be invoked after all strategies in this primary chain have been
         * executed.
         */
        private final WebFilterChain chain;

        /**
         * The initial constructor for creating the first link in the strategy chain.
         *
         * @param list  The complete, ordered list of strategies to execute for the current request.
         * @param chain The original WebFlux filter chain.
         */
        public Chain(List<Strategy> list, WebFilterChain chain) {
            this.list = list;
            this.chain = chain;
            this.index = 0;
        }

        /**
         * A private constructor used by a chain link to create the next link in the chain.
         *
         * @param parent The instance of the previous link in the chain.
         * @param index  The new index, pointing to the next strategy to be executed.
         */
        private Chain(Chain parent, int index) {
            this.list = parent.list;
            this.chain = parent.chain;
            this.index = index;
        }

        /**
         * Executes the current strategy in the chain or delegates to the main {@code WebFilterChain} if all strategies
         * are complete. For native gRPC, the response writer issues next-hop identity after confirming the selected
         * upstream.
         *
         * @param exchange The current server exchange.
         * @return A {@code Mono<Void>} that signals the completion of asynchronous processing.
         */
        @Override
        public Mono<Void> apply(ServerWebExchange exchange) {
            if (this.index < this.list.size()) {
                Strategy strategy = this.list.get(this.index);
                Logger.info(
                        true,
                        "Vortex",
                        "Strategy execution started: requestId={}, index={}, total={}, strategy={}",
                        exchange.getRequest().getId(),
                        this.index + 1,
                        this.list.size(),
                        strategy.getClass().getSimpleName());
                Chain next = new Chain(this, this.index + 1);
                return strategy.apply(exchange, next);
            }
            return Mono.defer(() -> {
                Context context = exchange.getRequiredAttribute(Context.$);
                ServerWebExchange qualified = GrpcCall.isCandidate(exchange) ? exchange
                        : identities.outbound(exchange, context);
                return this.chain.filter(authorized(qualified, context));
            });
        }

    }

}
