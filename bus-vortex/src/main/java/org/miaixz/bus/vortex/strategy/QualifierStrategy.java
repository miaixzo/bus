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

import java.util.Objects;
import java.util.Set;

import org.springframework.http.HttpMethod;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.auth.guard.service.inbound.InboundDecision;
import org.miaixz.bus.auth.guard.verify.SignValidator.RequestMode;
import org.miaixz.bus.core.Order;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.Keying;
import org.miaixz.bus.cortex.Type;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Channel;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Formats;
import org.miaixz.bus.vortex.guard.IdentityGuard;
import org.miaixz.bus.vortex.magic.ErrorCode;
import org.miaixz.bus.vortex.registry.AssetsRegistry;

import reactor.core.publisher.Mono;

/**
 * Resolves route assets and applies shared service identity, HTTP verb and business authorization rules. A strategy
 * with custom asset resolution calls {@link #validateIdentity} before applying protocol-specific stages.
 *
 * @author Kimi Liu
 */
@org.springframework.core.annotation.Order(Order.THIRD)
public class QualifierStrategy extends AbstractStrategy {

    /**
     * Registry used by qualifier strategies to resolve route assets.
     */
    protected final AssetsRegistry registry;

    /**
     * Evaluates service identity after the actual runtime asset has been resolved.
     */
    private final IdentityGuard identities;

    /**
     * Creates a qualifier with the gateway's service identity adapter.
     *
     * @param registry   runtime asset registry
     * @param identities shared service identity adapter
     */
    public QualifierStrategy(AssetsRegistry registry, IdentityGuard identities) {
        this.registry = registry;
        this.identities = identities;
    }

    /**
     * Resolves a generic route asset, validates its HTTP verb, and performs policy authorization.
     *
     * @param exchange current exchange
     * @param chain    remaining strategy chain
     * @return qualification completion signal
     */
    @Override
    public Mono<Void> apply(ServerWebExchange exchange, Chain chain) {
        return Mono.deferContextual(contextView -> {
            final Context context = contextView.get(Context.class);

            Keying.RegistrySpec requestRoute = route(exchange, context);
            String type = requestRoute.typeKeyPart();
            String appId = requestRoute.appIdPart();
            String method = requestRoute.methodPart();
            String version = requestRoute.versionPart();
            Integer verb = requestRoute.verbPart();

            return resolve(exchange, requestRoute).switchIfEmpty(Mono.defer(() -> {
                Logger.warn(
                        false,
                        "Vortex",
                        "Asset not found: strategy=qualifier, clientIp={}, type={}, appId={}, method={}, version={}, verb={}",
                        context.getX_request_ip(),
                        type,
                        appId,
                        method,
                        version,
                        verb);
                return Mono.error(routeMiss(exchange, requestRoute, missingRoute()));
            })).flatMap(match -> {
                Assets assets = match.assets();
                context.setAssets(assets);
                context.confirmWith(binding(context, requestRoute, match));
                context.setRemainingPath(match.remainingPath());
                Logger.info(
                        true,
                        "Vortex",
                        "Asset resolved: strategy=qualifier, clientIp={}, type={}, appId={}, method={}, version={}, verb={}, policy={}, signing={}, mode={}, instances={}",
                        context.getX_request_ip(),
                        assets.getType(),
                        assets.getApp_id(),
                        assets.getMethod(),
                        assets.getVersion(),
                        assets.getVerb(),
                        assets.getPolicy(),
                        assets.getSigning(),
                        assets.getProtocol(),
                        assets.getInstances() == null ? Normal._0 : assets.getInstances().size());
                return validateOperation(context, assets).then(authorize(exchange, context));
            }).then(
                    Mono.fromRunnable(
                            () -> Logger.info(
                                    true,
                                    "Vortex",
                                    "Qualifier completed: strategy=qualifier, clientIp={}, type={}, appId={}, method={}, version={}",
                                    context.getX_request_ip(),
                                    type,
                                    appId,
                                    method,
                                    version)))
                    .then(Mono.defer(() -> chain.apply(exchange)));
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
     * Verifies the user only after transport and signature checks complete.
     *
     * @param exchange exchange carrying the server decision
     * @param context  matched operation
     * @return completion after successful projection
     */
    protected final Mono<Void> authorize(ServerWebExchange exchange, Context context) {
        return Mono.defer(() -> {
            InboundDecision decision = exchange.getAttribute(InboundDecision.ATTRIBUTE);
            if (decision == null) {
                return Mono.error(RouteFailure.unavailable());
            }
            return identities.authorize(context, decision)
                    .then(Mono.defer(() -> finalizeParameters(exchange, context)));
        });
    }

    /**
     * Adds final downstream parameters and removes gateway-only control parameters.
     * <p>
     * This method must run after route resolution, signature verification, and authorization so gateway parameters stay
     * available for those checks but are not forwarded to the target service.
     *
     * @param exchange current exchange
     * @param context  request context
     * @return completion signal
     */
    protected Mono<Void> finalizeParameters(ServerWebExchange exchange, Context context) {
        return Mono.fromRunnable(() -> {
            enrich(exchange, context);
            removeForwardingControlParameters(context);
        });
    }

    /**
     * Resolves a route from the runtime registry and binds its upstream for forwarding.
     *
     * @param exchange current gateway exchange
     * @param route    structured route key
     * @return route for forwarding, or {@code null} when no route matches
     * @throws ResponseStatusException if the matched route has an instance pool with no eligible upstream
     */
    protected AssetsRegistry.RouteMatch findRoute(ServerWebExchange exchange, Keying.RegistrySpec route) {
        Family family = Family.resolve(exchange.getRequest().getPath().pathWithinApplication().value());
        // IdentityGuard must see both sides of an SDC mismatch to preserve its explicit 403 decision.
        return registry.resolve(
                route,
                asset -> family == Family.SDC || Family.SDC.matches(asset.getProtocol()) || accepts(family, asset));
    }

    /**
     * Validates whether the request's HTTP method matches the route asset definition.
     *
     * @param context request context used for logging
     * @param assets  resolved route asset
     * @return completion signal
     */
    protected Mono<Void> method(Context context, Assets assets) {
        return Mono.fromRunnable(() -> {
            final Http.Method actualMethod = context.getHttpMethod();
            final Http.Method expectedMethod = this.methodOf(assets.getVerb());

            if (!Objects.equals(actualMethod, expectedMethod)) {
                Logger.warn(
                        false,
                        "Vortex",
                        "HTTP method mismatch: strategy=qualifier, clientIp={}, expected={}, actual={}",
                        context.getX_request_ip(),
                        expectedMethod,
                        actualMethod);

                final Errors error = switch (expectedMethod) {
                    case GET -> ErrorCode._100200;
                    case POST -> ErrorCode._100201;
                    case PUT -> ErrorCode._100202;
                    case DELETE -> ErrorCode._100203;
                    case OPTIONS -> ErrorCode._100204;
                    case HEAD -> ErrorCode._100205;
                    case PATCH -> ErrorCode._100206;
                    case TRACE -> ErrorCode._100207;
                    default -> ErrorCode._100802;
                };
                throw new ValidateException(error);
            }
        });
    }

    /**
     * Provides the legacy error code for an unsuccessful route lookup.
     *
     * @return route lookup error for this protocol
     */
    protected Errors missingRoute() {
        return ErrorCode._100800;
    }

    /**
     * Removes gateway control parameters from the downstream-visible parameter map after qualification has finished.
     * <p>
     * Matching is case-insensitive so variants such as {@code Method}, {@code VERSION}, or {@code Sign} are removed as
     * well. Anonymous routes also discard gateway-owned authorization fields.
     *
     * @param context request context
     */
    protected void removeForwardingControlParameters(Context context) {
        context.getParameters().keySet().removeIf(Args::isForwardingControlParameter);
        context.projectIdentity();
    }

    /**
     * Resolves one route for forwarding and evaluates service identity against the resulting asset.
     *
     * @param exchange sanitized request exchange
     * @param route    requested asset identity
     * @return matched asset and remainder, or an empty result for a miss
     */
    protected final Mono<AssetsRegistry.RouteMatch> resolve(ServerWebExchange exchange, Keying.RegistrySpec route) {
        return Mono.defer(() -> {
            AssetsRegistry.RouteMatch match;
            try {
                match = findRoute(exchange, route);
            } catch (RuntimeException unavailable) {
                if (unavailable instanceof ResponseStatusException
                        || Family.REST.matchesPath(exchange.getRequest().getPath().pathWithinApplication().value())) {
                    validateIdentity(exchange, null);
                }
                throw unavailable;
            }
            validateIdentity(exchange, match == null ? null : match.assets());
            return Mono.justOrEmpty(match);
        });
    }

    /**
     * Builds the runtime route specification from gateway parameters and query/header fallbacks.
     * <p>
     * REST and MCP share the same registry dimensions, so both concrete qualifiers use this method before asset lookup.
     *
     * @param exchange current web exchange
     * @param context  current request context
     * @return runtime route specification
     */
    protected Keying.RegistrySpec route(ServerWebExchange exchange, Context context) {
        context.setFormat(Formats.get(this.value(context, Args.FORMAT)));
        context.setChannel(Channel.get(this.value(context, Args.X_REMOTE_CHANNEL)));

        String appId = this.value(context, Args.APP_ID);
        if (StringKit.isBlank(appId)) {
            appId = exchange.getRequest().getHeaders().getFirst(Args.APP_ID);
        }
        Type type = this.type(this.value(context, Args.TYPE));
        String method = this.value(context, Args.METHOD);
        if (StringKit.isBlank(method)) {
            method = exchange.getRequest().getURI().getPath();
        }
        String version = this.version(exchange, context);
        Integer verb = context.getHttpMethod() == null ? null : context.getHttpMethod().verb();
        return Keying.RegistrySpec.route(null, type, appId, method, version, verb);
    }

    /**
     * Supplies route-specific status and headers for a confirmed lookup miss. The original validation code remains
     * available to legacy clients.
     *
     * @param exchange gateway exchange with its selected policy
     * @param route    exact request coordinates used for lookup
     * @param legacy   original lookup failure code
     * @return routing failure or the original validation failure for an incomplete lookup
     */
    protected ValidateException routeMiss(ServerWebExchange exchange, Keying.RegistrySpec route, Errors legacy) {
        if (!route.routable()) {
            return new ValidateException(legacy);
        }
        if (ReactiveErrorHandler.needsRouteMethodFacts(exchange)) {
            Family family = Family.resolve(exchange.getRequest().getPath().pathWithinApplication().value());
            Set<HttpMethod> methods = registry.publicMethods(route, asset -> accepts(family, asset));
            if (!methods.isEmpty()) {
                return RouteFailure.methodNotAllowed(legacy, methods);
            }
        }
        return RouteFailure.notFound(legacy);
    }

    /**
     * Applies the signature convention specific to this protocol, when it uses one.
     *
     * @param context qualified request context
     * @param assets  selected runtime asset
     * @return signature validation completion
     */
    protected Mono<Void> signature(Context context, Assets assets) {
        return context.requestMode(false) == RequestMode.SKIP ? Mono.empty() : Mono.error(RouteFailure.unavailable());
    }

    /**
     * Resolves one optional request type token from either the numeric type key or the historical enum name.
     *
     * @param token raw request token
     * @return resolved registry type or {@code null}
     */
    protected Type type(String token) {
        if (StringKit.isBlank(token)) {
            return null;
        }
        Type resolved = Type.tryFrom(token).orElseThrow(() -> new ValidateException(ErrorCode._100800));
        if (!resolved.isRegistry()) {
            throw new ValidateException(ErrorCode._100800);
        }
        return resolved;
    }

    /**
     * Applies the shared service identity policy to the result of asset resolution.
     *
     * @param exchange sanitized request exchange
     * @param assets   selected runtime asset, or null for a lookup miss
     */
    protected final void validateIdentity(ServerWebExchange exchange, Assets assets) {
        identities.qualified(exchange, assets);
    }

    /**
     * Validates the operation and its protocol signature before business authorization.
     *
     * @param context current request context
     * @param assets  selected runtime asset
     * @return completion of HTTP verb and protocol signature validation
     */
    protected final Mono<Void> validateOperation(Context context, Assets assets) {
        return method(context, assets).then(Mono.defer(() -> signature(context, assets)));
    }

    /**
     * Resolves the route version for asset lookup.
     *
     * @param exchange current web exchange
     * @param context  current request context
     * @return resolved route version, or {@code null}
     */
    protected String version(ServerWebExchange exchange, Context context) {
        return this.value(context, Args.VERSION);
    }

    /**
     * Applies the same protocol constraint to route lookup and alternate method discovery.
     *
     * @param family fixed entry point, or {@code null} for a dynamic request
     * @param asset  registered resource being considered
     * @return whether the resource belongs to the selected entry point
     */
    private boolean accepts(Family family, Assets asset) {
        return family == null ? Objects.equals(protocol(), asset.getProtocol()) : family.accepts(asset.getProtocol());
    }

    /**
     * Binds failure reporting and listener selection to the same lookup used for admission. Neither the registry nor
     * the lookup key is published to downstream Reactor subscribers.
     *
     * @param context current request
     * @param spec    coordinates used to resolve the operation
     * @param match   selected operation and remaining path
     * @return request-local route checks and failure handling
     */
    private Context.Route binding(Context context, Keying.RegistrySpec spec, AssetsRegistry.RouteMatch match) {
        Runnable original = registry.confirmation(spec, match);
        return new Context.Route() {

            /**
             * Revalidates the original binding before selecting a different listener for the same operation.
             *
             * @return a replacement binding, or {@code null} if no other eligible listener is available
             * @throws RouteFailure if the original binding or the current route is no longer valid
             */
            @Override
            public Assets alternative() {
                context.confirm(match.assets());
                return registry.alternative(spec, match.assets());
            }

            /**
             * Validates the replacement listener against the route and policy used for admission.
             *
             * @param candidate proposed replacement for the original destination
             * @throws RouteFailure if the original check cannot validate replacements or the binding is invalid
             */
            @Override
            public void confirm(Assets candidate) {
                if (!(original instanceof AssetsRegistry.Confirmation check)) {
                    throw RouteFailure.unavailable();
                }
                check.confirm(candidate);
            }

            /**
             * Reports a failed transport attempt to the registry for listener health tracking.
             *
             * @param bound   operation bound to the attempted listener
             * @param failure transport error reported for this attempt
             */
            @Override
            public void failed(Assets bound, Throwable failure) {
                registry.failed(bound, failure);
            }

            /**
             * Revalidates the original destination without selecting another listener.
             */
            @Override
            public void run() {
                original.run();
            }

        };
    }

}
