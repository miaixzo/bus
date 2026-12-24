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

import java.util.Objects;

import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.Order;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.guard.IdentityGuard;
import org.miaixz.bus.vortex.guard.SignatureVerifier;
import org.miaixz.bus.vortex.magic.ErrorCode;
import org.miaixz.bus.vortex.registry.AssetsRegistry;
import org.miaixz.bus.vortex.routing.slug.SlugRouteMatcher;
import org.miaixz.bus.vortex.strategy.QualifierStrategy;

import reactor.core.publisher.Mono;

/**
 * Qualifies public Slug forwarding requests and delegates optional signature verification to the shared verifier.
 *
 * @author Kimi Liu
 */
@org.springframework.core.annotation.Order(Order.THIRD)
public class SlugQualifierStrategy extends QualifierStrategy {

    /**
     * Matcher used to resolve public slug assets.
     */
    private final SlugRouteMatcher matcher;

    /**
     * Creates the slug qualifier with the gateway identity adapter.
     *
     * @param matcher    public slug asset matcher
     * @param identities shared service identity adapter
     */
    public SlugQualifierStrategy(SlugRouteMatcher matcher, IdentityGuard identities) {
        super(null, identities);
        this.matcher = matcher;
    }

    /**
     * Returns this strategy's dynamic protocol.
     *
     * @return slug protocol number
     */
    @Override
    public Integer protocol() {
        return Family.SLUG.code();
    }

    /**
     * Matches the public slug path and binds its upstream before applying route qualification.
     *
     * @param exchange current exchange
     * @param chain    remaining strategy chain
     * @return completion signal
     */
    @Override
    public Mono<Void> apply(ServerWebExchange exchange, Chain chain) {
        return Mono.deferContextual(contextView -> {
            final Context context = contextView.get(Context.class);
            SlugRouteMatcher.Match match = this.matcher.resolve(exchange);
            validateIdentity(exchange, match == null ? null : match.assets());
            if (match == null) {
                return Mono.error(new ValidateException(ErrorCode._100800));
            }
            exchange.getAttributes().put(SlugRouteMatcher.MATCH_ATTRIBUTE, match);
            Assets assets = match.assets();
            context.setAssets(assets);
            context.confirmWith(AssetsRegistry.confirmation(assets, () -> {
                var current = matcher.match(exchange);
                return current != null && Objects.equals(match.prefix(), current.prefix())
                        && Objects.equals(match.slug(), current.slug())
                        && Objects.equals(match.template(), current.template()) ? current.assets() : null;
            }));
            Logger.info(
                    true,
                    "Vortex",
                    "Public slug asset resolved: clientIp={}, method={}, version={}, verb={}, policy={}, signing={}, instances={}",
                    context.getX_request_ip(),
                    assets.getMethod(),
                    assets.getVersion(),
                    assets.getVerb(),
                    assets.getPolicy(),
                    assets.getSigning(),
                    assets.getInstances() == null ? Normal._0 : assets.getInstances().size());
            return validateOperation(context, assets).then(authorize(exchange, context))
                    .then(Mono.defer(() -> chain.apply(exchange)));
        });
    }

    /**
     * Verifies the original Slug parameters before authorization.
     *
     * @param context current request state
     * @param assets  selected Slug asset
     * @return signature verification completion
     */
    @Override
    protected Mono<Void> signature(Context context, Assets assets) {
        return SignatureVerifier.verifySlug(context, assets);
    }

}
