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
package org.miaixz.bus.vortex.provider;

import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.basic.entity.Message;
import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.ObjectKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.magic.Delegate;
import org.miaixz.bus.vortex.magic.ErrorCode;
import org.miaixz.bus.vortex.magic.Principal;

import reactor.core.publisher.Mono;

/**
 * A Service Provider Interface (SPI) for performing authentication and authorization.
 * <p>
 * This interface defines the contract for validating credentials. Implementations of this interface should contain the
 * actual business logic for checking tokens or API keys against a database, an authentication server, or any other
 * identity provider. An instance of this provider is injected into protocol-specific qualifier strategies.
 *
 * @author Kimi Liu
 */
public interface AuthorizeProvider {

    /**
     * Evaluates the presented credentials and requires verified authorization attributes for a successful result.
     *
     * @param principal presented credentials and the resolved asset context
     * @return verified authorization or a classified rejection
     */
    default Mono<Delegate> evaluate(Principal principal) {
        var unavailable = Mono.fromSupplier(
                () -> Delegate.builder()
                        .message(
                                Message.<Void>builder().status(Http.Status.SERVICE_UNAVAILABLE)
                                        .code(ErrorCode._503.getKey()).desc(ErrorCode._503.getValue()).build())
                        .build());
        return Mono.defer(() -> authorize(principal)).mapNotNull(result -> {
            var message = result.getMessage();
            Integer status = message == null ? null : message.status();
            if (status == null) {
                return result.isOk() && result.getAuthorize() != null ? result : null;
            }
            Errors error = switch (status) {
                case Http.Status.UNAUTHORIZED -> ErrorCode._100160;
                case Http.Status.FORBIDDEN -> ErrorCode._100800;
                case Http.Status.SERVICE_UNAVAILABLE -> ErrorCode._503;
                default -> null;
            };
            if (error == null) {
                return null;
            }
            if (StringKit.isNotBlank(message.getCode()) && !result.isOk()) {
                return result;
            }
            return Delegate.builder()
                    .message(Message.<Void>builder().status(status).code(error.getKey()).desc(error.getValue()).build())
                    .build();
        }).switchIfEmpty(unavailable).onErrorResume(error -> {
            Logger.warn("Credential provider failed: errorType={}", error.getClass().getName());
            return unavailable;
        });
    }

    /**
     * Asynchronously validates the provided principal and performs the authorization process. This default method acts
     * as a template, dispatching to the appropriate specific validation method (e.g., {@link #token(Principal)}, or
     * {@link #apiKey(Principal)}) based on the credential type. Providers owning a signed license must explicitly
     * verify it before returning a successful resource authorization.
     * <p>
     * Policy dispatch logic:
     * <ul>
     * <li>Type 1: Token-based authentication</li>
     * <li>Type 2: API key-based authentication</li>
     * <li>Route policies 2 and 3: Require application authorization for the selected resource</li>
     * </ul>
     * <p>
     * This method can be overridden to handle custom credential types or more complex dispatching logic.
     *
     * @param principal The {@link Principal} object containing the credential to be validated.
     * @return A {@code Mono<Delegate>} emitting verified attributes or an explicitly classified failure.
     */
    default Mono<Delegate> authorize(Principal principal) {
        if (ObjectKit.isEmpty(principal)) {
            Logger.warn(false, "Vortex", "Access validation failed: principal entity is null or empty.");
        } else {
            final Integer type = principal.getType();
            final Integer policy = principal.getContext() == null || principal.getContext().getAssets() == null ? null
                    : principal.getContext().getAssets().getPolicy();
            if (policy != null && !Args.Policy.CREDENTIAL.matches(policy) && !Args.Policy.requiresPermission(policy)) {
                Logger.warn(
                        false,
                        "Vortex",
                        "Unsupported assets policy: {}. Route policy must be in range 1..3.",
                        policy);
            } else if (Consts.ONE.equals(type)) {
                return this.token(principal);
            } else if (Consts.TWO.equals(type)) {
                return this.apiKey(principal);
            } else {
                Logger.warn(
                        false,
                        "Vortex",
                        "Unsupported principal type: {}. Override the 'authorize' method to handle it.",
                        type);
            }
        }
        return Mono.just(
                Delegate.builder()
                        .message(
                                Message.<Void>builder().status(Http.Status.UNAUTHORIZED)
                                        .code(ErrorCode._100160.getKey()).desc(ErrorCode._100160.getValue()).build())
                        .build());
    }

    /**
     * Asynchronously validates a token-based principal (e.g., JWT, Opaque Token).
     * <p>
     * Used when principal type is {@link Consts#ONE}.
     * <p>
     * The default implementation rejects the request. Override it to authenticate client Bearer credentials.
     *
     * @param principal The {@link Principal} object containing the token.
     * @return A {@code Mono<Delegate>} emitting the authorization result.
     */
    default Mono<Delegate> token(Principal principal) {
        return Mono.just(
                Delegate.builder()
                        .message(
                                Message.<Void>builder().status(Http.Status.UNAUTHORIZED)
                                        .code(ErrorCode._100160.getKey()).desc(ErrorCode._100160.getValue()).build())
                        .build());
    }

    /**
     * Asynchronously validates an API key-based principal.
     * <p>
     * Used when principal type is {@link Consts#TWO}.
     * <p>
     * The default implementation rejects the request. Override it to authenticate client API keys.
     *
     * @param principal The {@link Principal} object containing the API key.
     * @return A {@code Mono<Delegate>} emitting the authorization result.
     */
    default Mono<Delegate> apiKey(Principal principal) {
        return Mono.just(
                Delegate.builder()
                        .message(
                                Message.<Void>builder().status(Http.Status.UNAUTHORIZED)
                                        .code(ErrorCode._100160.getKey()).desc(ErrorCode._100160.getValue()).build())
                        .build());
    }

    /**
     * Asynchronously validates a license-based principal for enhanced security.
     * <p>
     * Reserved for explicit License workflows; ordinary route authorization does not invoke this operation.
     * <p>
     * <strong>Warning:</strong> The default implementation of this method provides no security and always returns a
     * successful result. It is a placeholder and **must be overridden** with actual validation logic, such as license
     * key verification against a database or license server.
     *
     * @param principal The {@link Principal} object containing the license credential.
     * @return A {@code Mono<Delegate>} emitting the authorization result.
     */
    default Mono<Delegate> license(Principal principal) {
        Logger.debug(
                true,
                "Vortex",
                "Executing default `license` method. This provides no security and should be overridden.");
        return Mono.just(
                Delegate.builder()
                        .message(
                                Message.<Void>builder().code(ErrorCode._SUCCESS.getKey())
                                        .desc(ErrorCode._SUCCESS.getValue()).build())
                        .authorize(Authorize.builder().build()).build());
    }

}
