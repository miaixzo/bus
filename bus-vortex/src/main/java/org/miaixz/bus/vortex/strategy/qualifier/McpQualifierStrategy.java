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
package org.miaixz.bus.vortex.strategy.qualifier;

import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.Order;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.Keying;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.guard.IdentityGuard;
import org.miaixz.bus.vortex.guard.SignatureVerifier;
import org.miaixz.bus.vortex.magic.ErrorCode;
import org.miaixz.bus.vortex.provider.AuthorizeProvider;
import org.miaixz.bus.vortex.registry.AssetsRegistry;
import org.miaixz.bus.vortex.strategy.QualifierStrategy;

import reactor.core.publisher.Mono;

/**
 * Qualifies MCP ingress requests by resolving the registered MCP service route asset.
 * <p>
 * MCP qualification owns ingress-route matching, HTTP method verification, authorization, invocation of the shared
 * signature verifier, and final downstream parameter cleanup.
 *
 * @author Kimi Liu
 */
@org.springframework.core.annotation.Order(Order.THIRD)
public class McpQualifierStrategy extends QualifierStrategy {

    /**
     * Creates an MCP qualifier strategy.
     *
     * @param provider credential validation provider
     * @param registry asset registry
     */
    public McpQualifierStrategy(AuthorizeProvider provider, AssetsRegistry registry) {
        super(provider, registry);
    }

    /**
     * Creates the MCP qualifier with the gateway identity adapter.
     *
     * @param provider   credential validation provider
     * @param registry   runtime asset registry
     * @param identities shared service identity adapter
     */
    public McpQualifierStrategy(AuthorizeProvider provider, AssetsRegistry registry, IdentityGuard identities) {
        super(provider, registry, identities);
    }

    /**
     * Reports whether the gateway chain uses this stage.
     *
     * @param family requested gateway family
     * @return whether this stage serves the requested family
     */
    @Override
    public boolean supports(Family family) {
        return family == Family.MCP;
    }

    /**
     * Resolves the MCP route version and supplies the default when the request does not carry one.
     *
     * @param exchange current web exchange
     * @param context  current request context
     * @return resolved MCP route version
     */
    @Override
    protected String version(ServerWebExchange exchange, Context context) {
        String version = value(context, Args.VERSION);
        return StringKit.isBlank(version) ? Args.DEFAULT_VERSION : version;
    }

    /**
     * Resolves the MCP service-prefix asset and stores it in the request context.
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
                        "MCP route asset not found: strategy=mcp-qualifier, clientIp={}, type={}, appId={}, method={}, version={}, verb={}",
                        context.getX_request_ip(),
                        type,
                        appId,
                        method,
                        version,
                        verb);
                return Mono.error(routeMiss(exchange, requestRoute, ErrorCode._100800));
            })).flatMap(match -> {
                Assets assets = match.assets();
                context.setAssets(assets);
                context.setRemainingPath(match.remainingPath());
                Logger.info(
                        true,
                        "Vortex",
                        "MCP route asset resolved: strategy=mcp-qualifier, clientIp={}, type={}, appId={}, method={}, version={}, verb={}, policy={}, signing={}, remainingPath={}",
                        context.getX_request_ip(),
                        assets.getType(),
                        assets.getApp_id(),
                        assets.getMethod(),
                        assets.getVersion(),
                        assets.getVerb(),
                        assets.getPolicy(),
                        assets.getSigning(),
                        match.remainingPath());
                Mono<Void> validationMono = this.validateOperation(context, assets);
                Mono<Void> authMono = !Args.Policy.ANONYMOUS.matches(assets.getPolicy()) ? this.authorize(context)
                        : Mono.empty();
                return validationMono.then(authMono).then(
                        SignatureVerifier.verifyMcp(
                                exchange,
                                context,
                                assets,
                                validatedExchange -> finalizeParameters(validatedExchange, context).then(
                                        Mono.fromRunnable(
                                                () -> Logger.info(
                                                        true,
                                                        "Vortex",
                                                        "MCP qualifier completed: strategy=mcp-qualifier, clientIp={}, type={}, appId={}, method={}, version={}",
                                                        context.getX_request_ip(),
                                                        type,
                                                        appId,
                                                        method,
                                                        version)))
                                        .then(chain.apply(validatedExchange))));
            });
        });
    }

}
