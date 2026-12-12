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

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Semaphore;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.cortex.registry.RegistryAssets;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Strategy;
import org.miaixz.bus.vortex.guard.AdmissionGate;
import org.miaixz.bus.vortex.guard.CredentialAuthorizer;
import org.miaixz.bus.vortex.guard.IdentityGuard;
import org.miaixz.bus.vortex.magic.GrpcCall;
import org.miaixz.bus.vortex.magic.Principal;
import org.miaixz.bus.vortex.registry.AssetsRegistry;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Resolves the registered asset and selects its upstream once. Applies service identity restrictions and the shared
 * client credential policy before dispatch through the common limiter.
 *
 * @author Kimi Liu
 */
@Order(org.miaixz.bus.core.Order.THIRD)
public final class GrpcQualifierStrategy implements Strategy {

    /**
     * Asset registry and shared instance selector.
     */
    private final AssetsRegistry registry;
    /**
     * Verifier for inbound service identity.
     */
    private final IdentityGuard identities;
    /**
     * Client credential authorizer shared with HTTP.
     */
    private final CredentialAuthorizer credentials;
    /**
     * Concurrent credential authorization permits for this listener.
     */
    private final Semaphore authorizations;
    /**
     * Time allowed for the client credential decision.
     */
    private final Duration timeout;

    /**
     * Creates the native qualifier with the shared registry and security services.
     *
     * @param registry                   registry used to resolve the asset and choose its target
     * @param identities                 inbound service identity verifier
     * @param credentials                shared client credential authorizer
     * @param maxConcurrentAuthorization maximum concurrent credential checks
     * @param timeout                    timeout for a credential check
     */
    public GrpcQualifierStrategy(AssetsRegistry registry, IdentityGuard identities, CredentialAuthorizer credentials,
            int maxConcurrentAuthorization, Duration timeout) {
        this.registry = registry;
        this.identities = identities;
        this.credentials = credentials;
        this.authorizations = new Semaphore(maxConcurrentAuthorization);
        this.timeout = timeout;
    }

    /**
     * Reports whether the gateway chain uses this stage.
     *
     * @param family requested gateway family
     * @return whether this stage serves the requested family
     */
    @Override
    public boolean supports(Family family) {
        return family == Family.GRPC;
    }

    /**
     * Verifies the caller against the matched asset and retains the resolution for confirmation at response write time.
     *
     * @param exchange current server exchange
     * @param chain    remaining strategy and WebFlux filter chain
     * @return completion of the remaining chain or a route or authorization failure
     */
    @Override
    public Mono<Void> apply(ServerWebExchange exchange, Chain chain) {
        return Mono.deferContextual(view -> {
            Context context = view.get(Context.class);
            GrpcCall call = GrpcCall.get(exchange);
            return Mono.fromCallable(() -> Optional.ofNullable(registry.resolveGrpc(call.key())))
                    .subscribeOn(Schedulers.boundedElastic()).flatMap(result -> {
                        if (result.isEmpty()) {
                            return Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN));
                        }
                        var selection = result.get();
                        var asset = RegistryAssets.copy(selection.asset());
                        context.setAssets(asset);
                        var caller = identities.verifyGrpcInbound(exchange, call.key().path(), asset);
                        return authorize(context).then(Mono.defer(() -> {
                            call.qualified(selection, caller);
                            return chain.apply(exchange);
                        }));
                    });
        });
    }

    /**
     * Applies the asset's client credential policy after service identity verification. Policy zero skips the bearer
     * check.
     *
     * @param context request context containing the matched asset and inbound credential
     * @return empty completion on allow, or the corresponding gateway failure
     */
    private Mono<Void> authorize(Context context) {
        if (Args.Policy.ANONYMOUS.matches(context.getAssets().getPolicy())) {
            return Mono.empty();
        }
        var credential = context.clientCredential();
        if (credential == null || credential.value().length() > context.getBearerMaxLength()) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        }
        context.setBearer(credential.value());
        var principal = Principal.builder().context(context).channel(context.getChannel().getType()).type(Consts.ONE)
                .value(credential.value()).build();
        return AdmissionGate.withPermit(authorizations, () -> credentials.authorize(principal).flatMap(decision -> {
            if (decision.allowed()) {
                return Mono.empty();
            }
            HttpStatus status = switch (decision.failure()) {
                case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
                case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
                case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            };
            return Mono.error(new ResponseStatusException(status));
        }).then().timeout(timeout, Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))));
    }

}
