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
package org.miaixz.bus.auth.guard.access;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import org.miaixz.bus.auth.Outcome;

/**
 * Authenticates a single selected credential and reports any permission actually confirmed by the issuer.
 * Implementations should propagate cancellation to the issuer and respect the supplied deadline.
 *
 * @author Kimi Liu
 */
public interface AuthorizeProvider {

    /**
     * Rejects protected requests when no application provider is installed.
     */
    AuthorizeProvider DENY = new AuthorizeProvider() {
    };

    /**
     * Verifies a bearer credential.
     *
     * @param request selected operation and credential
     * @return issuer outcome, rejected by default
     */
    default CompletionStage<Outcome<AccessGrant>> token(AccessRequest request) {
        return CompletableFuture.completedFuture(AccessGrant.unauthenticated());
    }

    /**
     * Performs the existing API key exchange and verification once.
     *
     * @param request selected operation and credential
     * @return issuer outcome, rejected by default
     */
    default CompletionStage<Outcome<AccessGrant>> apiKey(AccessRequest request) {
        return CompletableFuture.completedFuture(AccessGrant.unauthenticated());
    }

}
