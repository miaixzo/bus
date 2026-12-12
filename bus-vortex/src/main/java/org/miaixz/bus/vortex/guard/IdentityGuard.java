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
package org.miaixz.bus.vortex.guard;

import java.net.URI;
import java.util.List;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.GuardEvaluator.Mode;
import org.miaixz.bus.auth.guard.GuardEvaluator.Target;
import org.miaixz.bus.auth.guard.inbound.InboundDecision;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.registry.MetadataCodec;
import org.miaixz.bus.cortex.registry.ServiceRoutes;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.registry.AssetsRegistry.GrpcTarget;
import org.miaixz.bus.vortex.routing.slug.SlugRouteMatcher;

import io.netty.handler.codec.http.HttpHeaders;

/**
 * Applies service identity to Vortex routes. The shared ingress path collects service tokens, and route qualification
 * verifies them against the matched asset. Native gRPC issues next-hop identity for the target confirmed during the
 * response write.
 *
 * @author Kimi Liu
 */
public final class IdentityGuard {

    /**
     * Exchange attribute containing header values up to the service identity decision.
     */
    private static final String TOKENS = IdentityGuard.class.getName() + ".tokens";

    /**
     * Shared service identity rule evaluator.
     */
    private final GuardEvaluator identity;

    /**
     * Resolves a registered application ID into its current service code.
     */
    private final FunctionX<String, String> resolver;

    /**
     * Creates the gateway service identity adapter.
     *
     * @param identity shared service identity evaluator
     * @param resolver resolver for outbound audiences of registered applications
     */
    public IdentityGuard(GuardEvaluator identity, FunctionX<String, String> resolver) {
        this.identity = Objects.requireNonNull(identity);
        this.resolver = Objects.requireNonNull(resolver);
    }

    /**
     * Removes the external credential from the request and retains it only when inbound verification is enabled.
     *
     * @param exchange actual ingress exchange
     * @return exchange with the reserved header removed, or the original exchange when no header was supplied
     */
    public ServerWebExchange ingress(ServerWebExchange exchange) {
        var headers = exchange.getRequest().getHeaders();
        if (!headers.containsHeader(Http.Auth.SERVICE_TOKEN_HEADER))
            return exchange;
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        var received = identity.receive(path, fixedInbound(path), true, headers::get);
        if (!received.values().isEmpty())
            exchange.getAttributes().put(TOKENS, received.values());
        return exchange.mutate().request(
                request -> request
                        .headers(mutable -> identity.clearHeaders(null, mutable.headerNames(), mutable::remove)))
                .build();
    }

    /**
     * Removes pending credentials when a request terminates before qualification consumes them.
     *
     * @param exchange gateway exchange owning pending ingress credentials
     */
    public void discard(ServerWebExchange exchange) {
        exchange.getAttributes().remove(TOKENS);
    }

    /**
     * Takes ownership of the stored credential values so they cannot be consumed by a later stage.
     *
     * @param exchange sanitized request exchange
     * @return supplied token values, or an empty list if none were kept
     */
    private static List<String> takeTokens(ServerWebExchange exchange) {
        List<String> tokens = exchange.getAttributeOrDefault(TOKENS, List.of());
        exchange.getAttributes().remove(TOKENS);
        return tokens;
    }

    /**
     * Passes the captured native gRPC service token headers to the shared rule evaluator.
     *
     * @param exchange exchange with the service token header removed
     * @param path     full RPC path
     * @param asset    matched asset
     * @return verified identity, or {@code null} when the rule allows an anonymous call
     */
    public GuardEvaluator.Verified verifyGrpcInbound(ServerWebExchange exchange, String path, Assets asset) {
        return verifyGrpcInbound(path, asset, takeTokens(exchange));
    }

    /**
     * Verifies a captured native gRPC service identity and applies the asset subject restrictions.
     *
     * @param path   full RPC path
     * @param asset  matched asset
     * @param tokens collected service token header values
     * @return verified identity, or {@code null} when the rule allows an anonymous call
     */
    GuardEvaluator.Verified verifyGrpcInbound(String path, Assets asset, List<String> tokens) {
        return requireAccepted(
                identity.acceptGateway(path, tokens, null, policy(asset, true, false), asset.getVisible(), false, true))
                        .verified();
    }

    /**
     * Issues a new service token for the bound upstream audience when the gRPC asset requires one.
     *
     * @param path   wire RPC path
     * @param asset  selected route asset
     * @param target selected destination and trusted application, when bound
     * @param caller verified service caller, when present
     * @return newly issued token or {@code null} if the asset does not require an outbound service token
     * @throws ResponseStatusException if the required token cannot be issued for the selected target
     */
    public String issueGrpcOutbound(String path, Assets asset, GrpcTarget target, GuardEvaluator.Verified caller) {
        GuardEvaluator.Asset policy = policy(asset, false, true);
        var decision = identity.forward(
                path,
                null,
                true,
                () -> policy,
                () -> new Target(target == null ? null : target.audience(), path),
                caller,
                asset.getId());
        return issued(decision);
    }

    /**
     * Clears reserved service identity metadata and writes the newly issued next-hop token when present.
     *
     * @param headers outgoing gRPC metadata
     * @param token   next-hop credential or null
     */
    public void grpcHeaders(HttpHeaders headers, String token) {
        identity.forwardHeaders(null, token, headers.names(), headers::remove, headers::set);
    }

    /**
     * Checks route and asset protocol compatibility and stores the shared identity decision.
     *
     * @param exchange exchange with the service token header removed
     * @param assets   matched asset, or {@code null} if the lookup missed
     */
    public void qualified(ServerWebExchange exchange, Assets assets) {
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        boolean control = Family.SDC.matchesPath(path);
        boolean sdcAsset = assets != null && Family.SDC.matches(assets.getProtocol());
        if (assets != null && control != sdcAsset) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }

        boolean rest = Family.REST.matchesPath(path);
        Integer visible = assets == null ? null : assets.getVisible();
        GuardEvaluator.Asset assetPolicy = assets != null
                && (rest || sdcAsset || GuardEvaluator.isPrivateAsset(visible)) ? policy(assets, true, false) : null;
        boolean restrictedCaller = sdcAsset && (assetPolicy != null || !Family.SDC.path().equals(path));
        InboundDecision decision = identity.acceptGateway(
                path,
                takeTokens(exchange),
                fixedInbound(path),
                assetPolicy,
                visible,
                restrictedCaller,
                false);
        exchange.getAttributes().put(InboundDecision.ATTRIBUTE, requireAccepted(decision));
    }

    /**
     * Reads the registered asset policy and maps malformed configuration to an HTTP service error.
     *
     * @param assets   selected runtime asset
     * @param inbound  whether to read inbound identity metadata
     * @param outbound whether to read outbound identity metadata
     * @return declared service identity policy, or {@code null} when absent
     * @throws ResponseStatusException if the configured policy is invalid
     */
    private static GuardEvaluator.Asset policy(Assets assets, boolean inbound, boolean outbound) {
        try {
            return !inbound && !outbound ? null
                    : GuardEvaluator.asset(MetadataCodec.serviceIdentity(assets.getMetadata()), inbound, outbound);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    /**
     * Maps a shared inbound decision to the gateway HTTP outcome.
     *
     * @param result decision from the shared evaluator
     * @return accepted decision
     * @throws ResponseStatusException if authentication fails, the caller is forbidden, or verification is unavailable
     */
    private static InboundDecision requireAccepted(InboundDecision result) {
        return switch (result.status()) {
            case REJECTED -> throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
            case FORBIDDEN -> throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            case UNAVAILABLE -> throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            case ACCEPTED -> result;
        };
    }

    /**
     * Reads the optional caller from the Auth decision for this request.
     *
     * @param exchange current exchange
     * @return verified caller, or null if the decision contains none
     */
    private static GuardEvaluator.Verified verified(ServerWebExchange exchange) {
        InboundDecision decision = exchange.getAttribute(InboundDecision.ATTRIBUTE);
        return decision == null ? null : decision.verified();
    }

    /**
     * Applies the Auth forwarding decision at the gateway's outbound stage.
     *
     * @param exchange qualified request
     * @param context  gateway routing context
     * @return exchange carrying the next-hop credential if required
     * @throws ResponseStatusException if a required caller or next-hop credential is unavailable
     */
    public ServerWebExchange outbound(ServerWebExchange exchange, Context context) {
        String route = exchange.getRequest().getPath().pathWithinApplication().value();
        Assets asset = context.getAssets();
        var caller = verified(exchange);
        GuardEvaluator.Asset policy = asset == null ? null : policy(asset, false, true);
        String assetId = asset == null ? null : asset.getId();
        if (asset != null
                && (Family.REST.matchesPath(route) || Family.MCP.matchesPath(route) || Family.WS.matchesPath(route))) {
            context.bindOutboundIdentity(
                    uri -> issued(
                            identity.forward(
                                    route,
                                    null,
                                    true,
                                    () -> policy,
                                    () -> target(asset, uri),
                                    caller,
                                    assetId)));
            return forward(exchange, context, null);
        }
        var decision = identity.forward(
                route,
                fixedInbound(route),
                asset != null,
                () -> policy,
                () -> target(exchange, asset),
                caller,
                assetId);
        String token = issued(decision);
        if (token != null
                && (Family.MQ.matchesPath(route) || exchange.getAttribute(SlugRouteMatcher.MATCH_ATTRIBUTE) != null)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        return forward(exchange, context, token);
    }

    /**
     * Maps the shared outbound decision to the gateway's transport status.
     *
     * @param decision shared identity decision
     * @return prepared next-hop credential, or null for an allowed public request
     */
    private static String issued(GuardEvaluator.OutboundDecision decision) {
        return switch (decision.status()) {
            case READY -> decision.token();
            case REJECTED -> throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
            case UNAVAILABLE -> throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        };
    }

    /**
     * Resolves the verified recipient and application-relative path for the actual HTTP target.
     *
     * @param asset  qualified route containing a selected service instance
     * @param target exact downstream request URI prepared by the executor
     * @return target coordinates, with no trusted audience for an externally configured URL
     */
    private Target target(Assets asset, URI target) {
        String path = target.getPath();
        if (asset.getInstances() == null || URI.create(asset.getUrl()).isAbsolute())
            return new Target(null, path);
        URI base = ServiceRoutes.resolve(asset);
        String prefix = base.getRawPath();
        String rawPath = target.getRawPath();
        if (!ServiceRoutes.origin(base).equals(ServiceRoutes.origin(target)) || target.getUserInfo() != null
                || target.getFragment() != null || !target.normalize().equals(target)
                || !(rawPath.equals(prefix) || rawPath.startsWith(prefix + Symbol.SLASH))) {
            throw new IllegalArgumentException("Resolved target does not match the selected service");
        }
        String operation = path.substring(base.getPath().length());
        String audience = asset.getApp_id() != null
                && asset.getApp_id().equals(asset.getInstances().getFirst().getApp_id())
                        ? resolver.apply(asset.getApp_id())
                        : null;
        return new Target(audience, operation.isEmpty() ? Symbol.SLASH : operation);
    }

    /**
     * Resolves the gateway's authorized target path and the registered service that owns it.
     *
     * @param exchange qualified request
     * @param asset    resolved route asset
     * @return target coordinates for Auth to evaluate
     */
    private Target target(ServerWebExchange exchange, Assets asset) {
        SlugRouteMatcher.Match slug = exchange.getAttribute(SlugRouteMatcher.MATCH_ATTRIBUTE);
        URI destination = slug != null ? SlugRouteMatcher.operation(slug, exchange.getRequest().getPath().value())
                : asset == null || asset.getUrl() == null ? null : URI.create(asset.getUrl());
        String audience = null;
        if (asset != null && destination != null && !destination.isAbsolute() && destination.getRawAuthority() == null
                && asset.getApp_id() != null && asset.getInstances() != null && asset.getInstances().size() == Normal._1
                && asset.getApp_id().equals(asset.getInstances().getFirst().getApp_id())) {
            audience = resolver.apply(asset.getApp_id());
        }
        return new Target(audience, destination == null ? null : destination.getPath());
    }

    /**
     * Applies the shared next-hop header handling to the gateway context and request.
     *
     * @param exchange qualified request
     * @param context  gateway routing context
     * @param token    freshly signed credential, or null to clear the reserved header
     * @return exchange with the outgoing service identity header applied
     */
    private ServerWebExchange forward(ServerWebExchange exchange, Context context, String token) {
        identity.forwardHeaders(null, token, context.getHeaders().keySet(), context::removeHeader, context::setHeader);
        if (token != null)
            context.removeHeader(Http.Header.HOST);
        if (token == null && exchange.getRequest().getHeaders().headerNames().stream()
                .noneMatch(name -> identity.reservesHeader(null, name)))
            return exchange;
        return exchange.mutate().request(request -> request.headers(headers -> {
            identity.forwardHeaders(null, token, headers.headerNames(), headers::remove, headers::set);
            if (token != null)
                headers.remove(Http.Header.HOST);
        })).build();
    }

    /**
     * Resolves gateway route families that always require an inbound service identity.
     *
     * @param path actual gateway route path
     * @return required for SDC, or null for a configurable route
     */
    private static Mode fixedInbound(String path) {
        return Family.SDC.matchesPath(path) ? Mode.REQUIRED : null;
    }

}
