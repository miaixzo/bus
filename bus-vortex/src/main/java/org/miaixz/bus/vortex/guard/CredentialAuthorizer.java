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

import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.magic.Delegate;
import org.miaixz.bus.vortex.magic.Principal;
import org.miaixz.bus.vortex.provider.AuthorizeProvider;

import reactor.core.publisher.Mono;

/**
 * Evaluates the configured authorization provider for both gateway protocols. Only a successful result containing
 * verified attributes permits the request to proceed.
 *
 * @author Kimi Liu
 */
public final class CredentialAuthorizer {

    /**
     * Provider that evaluates the credentials against the selected asset.
     */
    private final AuthorizeProvider provider;

    /**
     * Creates an adapter for the configured authorization provider.
     *
     * @param provider shared provider used for the authorization decision
     */
    public CredentialAuthorizer(AuthorizeProvider provider) {
        this.provider = provider;
    }

    /**
     * Evaluates the supplied principal when the returned publisher is subscribed.
     *
     * @param principal presented credentials and the resolved asset context
     * @return the classified provider response, or an unavailable decision if verification failed
     */
    public Mono<Decision> authorize(Principal principal) {
        return Mono.defer(() -> provider.authorize(principal)).map(this::decision)
                .switchIfEmpty(Mono.fromSupplier(() -> reject(Delegate.Failure.UNAVAILABLE))).onErrorResume(error -> {
                    Logger.warn("Credential provider failed: errorType={}", error.getClass().getName());
                    return Mono.just(reject(Delegate.Failure.UNAVAILABLE));
                });
    }

    /**
     * Builds a rejection for a failure detected by the gateway before or during provider evaluation.
     *
     * @param failure protocol-independent rejection category
     * @return rejected decision with the configured public error
     */
    public Decision reject(Delegate.Failure failure) {
        return new Decision(provider.rejectCredential(failure), failure);
    }

    /**
     * Accepts explicit rejections and successful results containing verified authorization attributes.
     *
     * @param result result returned by the credential provider
     * @return a decision suitable for enforcement at either protocol entry point
     */
    private Decision decision(Delegate result) {
        Delegate.Failure failure = result.getFailure();
        if (failure != null) {
            var message = result.getMessage();
            if (message == null || StringKit.isBlank(message.getCode()) || result.isOk()) {
                return reject(failure);
            }
            return new Decision(result, failure);
        }
        if (result.isOk() && result.getAuthorize() != null) {
            return new Decision(result, null);
        }
        return reject(Delegate.Failure.UNAVAILABLE);
    }

    /**
     * Contains a provider response and its protocol-independent rejection category.
     *
     * @param result  original response including authorization attributes or an error message
     * @param failure rejection category or {@code null} for a successful response
     */
    public record Decision(Delegate result, Delegate.Failure failure) {

        /**
         * Indicates whether the request may proceed using the verified authorization attributes.
         *
         * @return whether credential verification succeeded
         */
        public boolean allowed() {
            return failure == null;
        }

    }

}
