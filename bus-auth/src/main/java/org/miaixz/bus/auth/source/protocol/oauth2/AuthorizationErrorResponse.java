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
package org.miaixz.bus.auth.source.protocol.oauth2;

import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Represents an RFC 6749 authorization-endpoint error response independently of token-endpoint errors.
 *
 * @param error            authorization error code
 * @param errorDescription optional human-readable NQSCHAR diagnostic
 * @param errorUri         optional explanatory URI-reference
 * @param state            exact request state when the authorization request contained state
 * @param extensions       additional authorization response parameters
 * @author Kimi Liu
 */
public record AuthorizationErrorResponse(OAuth2ErrorCode error, Optional<String> errorDescription,
        Optional<String> errorUri, Optional<String> state, JsonValue.ObjectValue extensions)
        implements AuthorizationResponse {

    /**
     * Validates standard error components and isolates extension parameters.
     *
     * @param error            authorization error code
     * @param errorDescription optional human-readable NQSCHAR diagnostic
     * @param errorUri         optional explanatory URI-reference
     * @param state            exact request state when the authorization request contained state
     * @param extensions       additional authorization response parameters
     * @throws IllegalArgumentException if a component or container is {@code null}
     * @throws ValidateException        if a component violates RFC 6749 or an extension replaces it
     */
    public AuthorizationErrorResponse {
        Assert.notNull(error, "OAuth authorization error code must not be null");
        Assert.notNull(errorDescription, "OAuth authorization error-description container must not be null");
        Assert.notNull(errorUri, "OAuth authorization error-URI container must not be null");
        Assert.notNull(state, "OAuth authorization error state container must not be null");
        Assert.notNull(extensions, "OAuth authorization error extensions must not be null");
        errorDescription.ifPresent(OAuth2ErrorCode::requireNqschar);
        errorUri.ifPresent(OAuth2ErrorCode::requireUriReference);
        state.ifPresent(value -> {
            Assert.notBlank(value, "OAuth authorization error state must not be blank");
            AuthorizationRequest.requireVisibleAscii(value, true, "OAuth authorization error state");
        });
        for (String name : extensions.values().keySet()) {
            Assert.notBlank(name, "OAuth authorization error extension name must not be blank");
            if (OAuth2.Parameters.authorizationError(name)) {
                throw new ValidateException("OAuth authorization error extension replaces a standard component");
            }
        }
        extensions = new JsonValue.ObjectValue(extensions.values());
    }

}
