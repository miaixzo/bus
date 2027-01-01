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
package org.miaixz.bus.auth.source.protocol.oidc.server;

import java.util.List;
import java.util.Set;

import org.miaixz.bus.auth.Builder;
import org.miaixz.bus.auth.FabricX.Headers;
import org.miaixz.bus.auth.FabricX.HeadersBuilder;
import org.miaixz.bus.auth.FabricX.Request;
import org.miaixz.bus.auth.FabricX.Response;
import org.miaixz.bus.auth.Outcome;
import org.miaixz.bus.auth.codec.HeaderCodec;
import org.miaixz.bus.auth.codec.HeaderValue;
import org.miaixz.bus.auth.codec.NameValue;
import org.miaixz.bus.auth.source.protocol.oauth2.OAuth2;
import org.miaixz.bus.auth.source.protocol.oauth2.OAuth2ErrorCode;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.errors.transport.ProtocolErrorBoundary;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Maps OpenID Provider resource failures to endpoint-specific standard HTTP responses.
 * <p>
 * Discovery, JWK Set, and RP-Initiated Logout define no reusable JSON error envelope, so their error bodies remain
 * empty. UserInfo failures use only the RFC 6750 Bearer challenge and never serialize internal errors, descriptions,
 * token values, hints, redirects, or structured failure details.
 * </p>
 *
 * @author Kimi Liu
 */
public class OpenIdErrorMapper {

    /**
     * Bearer errors allowed at the UserInfo protected-resource boundary.
     */
    private static final Set<OAuth2ErrorCode> USERINFO_ERRORS = Set
            .of(OAuth2ErrorCode.INVALID_REQUEST, OAuth2ErrorCode.INVALID_TOKEN, OAuth2ErrorCode.INSUFFICIENT_SCOPE);

    /**
     * Creates a stateless OpenID endpoint error mapper.
     */
    public OpenIdErrorMapper() {
        // No initialization required.
    }

    /**
     * Maps a discovery service failure to an empty internal-error response.
     *
     * @param request originating Fabric HTTP request
     * @param failure closed internal failure
     * @return complete empty error response
     */
    public Response discovery(final Request request, final Outcome.Failure failure) {
        Assert.notNull(failure, "OpenID Connect discovery failure must not be null");
        return empty(request, Http.Status.INTERNAL_SERVER_ERROR, null);
    }

    /**
     * Maps an invalid discovery resource request to an empty bad-request response.
     *
     * @param request originating Fabric HTTP request
     * @return complete empty error response
     */
    public Response discoveryMalformed(final Request request) {
        return empty(request, Http.Status.BAD_REQUEST, null);
    }

    /**
     * Maps an end-session service rejection or failure without redirecting unverified input.
     *
     * @param request originating Fabric HTTP request
     * @param failure closed internal failure
     * @return complete empty local error response
     */
    public Response endSession(final Request request, final Outcome.Failure failure) {
        Assert.notNull(failure, "OpenID Connect end-session failure must not be null");
        return empty(
                request,
                serverFailure(failure) ? Http.Status.INTERNAL_SERVER_ERROR : Http.Status.BAD_REQUEST,
                null);
    }

    /**
     * Maps an undecodable end-session request without redirecting any unverified URI.
     *
     * @param request originating Fabric HTTP request
     * @return complete empty bad-request response
     */
    public Response endSessionMalformed(final Request request) {
        return empty(request, Http.Status.BAD_REQUEST, null);
    }

    /**
     * Maps a public JWK Set service failure to an empty internal-error response.
     *
     * @param request originating Fabric HTTP request
     * @param failure closed internal failure
     * @return complete empty error response
     */
    public Response jwks(final Request request, final Outcome.Failure failure) {
        Assert.notNull(failure, "OpenID Connect JWK Set failure must not be null");
        return empty(request, Http.Status.INTERNAL_SERVER_ERROR, null);
    }

    /**
     * Maps an invalid JWK Set resource request to an empty bad-request response.
     *
     * @param request originating Fabric HTTP request
     * @return complete empty error response
     */
    public Response jwksMalformed(final Request request) {
        return empty(request, Http.Status.BAD_REQUEST, null);
    }

    /**
     * Maps a UserInfo failure to an empty RFC 6750 Bearer response or an empty server error.
     *
     * @param request originating Fabric HTTP request
     * @param failure closed internal failure
     * @return complete UserInfo error response
     */
    public Response userInfo(final Request request, final Outcome.Failure failure) {
        Assert.notNull(failure, "OpenID Connect UserInfo failure must not be null");
        if (serverFailure(failure)) {
            return empty(request, Http.Status.INTERNAL_SERVER_ERROR, null);
        }
        final OAuth2ErrorCode error = bearerError(failure, OAuth2ErrorCode.INVALID_TOKEN);
        final int status = OAuth2ErrorCode.INSUFFICIENT_SCOPE.equals(error) ? Http.Status.FORBIDDEN
                : OAuth2ErrorCode.INVALID_REQUEST.equals(error) ? Http.Status.BAD_REQUEST : Http.Status.UNAUTHORIZED;
        return empty(request, status, challenge(error));
    }

    /**
     * Distinguishes a missing Bearer credential from malformed authentication evidence. A missing header on an empty
     * request receives a bare challenge without an error code or token status.
     *
     * @param request originating Fabric HTTP request
     * @return HTTP 401 with a bare Bearer challenge or HTTP 400 with {@code invalid_request}
     */
    public Response userInfoMalformed(final Request request) {
        return request.headers().values(Http.Header.AUTHORIZATION).isEmpty() && request.body().length() == 0
                ? empty(request, Http.Status.UNAUTHORIZED, Http.Auth.BEARER)
                : empty(request, Http.Status.BAD_REQUEST, challenge(OAuth2ErrorCode.INVALID_REQUEST));
    }

    /**
     * Accepts only a registered UserInfo Bearer error from safe internal details.
     *
     * @param failure  closed internal failure
     * @param fallback default standard error
     * @return allowed registered bearer error
     */
    private static OAuth2ErrorCode bearerError(final Outcome.Failure failure, final OAuth2ErrorCode fallback) {
        final JsonValue value = failure.details().values().get(Builder.OAUTH_ERROR);
        if (value instanceof JsonValue.StringValue string) {
            try {
                final OAuth2ErrorCode candidate = new OAuth2ErrorCode(string.value());
                if (USERINFO_ERRORS.contains(candidate)) {
                    return candidate;
                }
            } catch (RuntimeException ignored) {
                // An invalid internal detail is deliberately replaced by the standard fallback.
            }
        }
        return fallback;
    }

    /**
     * Encodes one Bearer challenge with a single error attribute.
     *
     * @param error registered OAuth resource error safe to disclose
     * @return the encoded value of the WWW-Authenticate header
     */
    private static String challenge(final OAuth2ErrorCode error) {
        return new HeaderCodec().encode(
                new HeaderValue(Http.Auth.BEARER, Optional.empty(),
                        List.of(new NameValue(OAuth2.Parameters.ERROR, error.value()))));
    }

    /**
     * Builds an empty response with mandatory cache prevention and an optional Bearer challenge.
     *
     * @param request   originating Fabric HTTP request
     * @param status    exact HTTP status
     * @param challenge optional prevalidated WWW-Authenticate field value
     * @return complete empty HTTP response
     */
    private static Response empty(final Request request, final int status, final String challenge) {
        Assert.notNull(request, "OpenID Connect originating HTTP request must not be null");
        final HeadersBuilder headers = Headers.builder().add(Http.Header.CACHE_CONTROL, Http.Cache.NO_STORE)
                .add(Http.Header.PRAGMA, Http.Cache.NO_CACHE);
        if (challenge != null) {
            headers.add(Http.Header.WWW_AUTHENTICATE, challenge);
        }
        var decision = ProtocolErrorBoundary.decide(Protocol.OIDC, status, null);
        return Response.builder().request(request).code(decision.status()).headers(headers.build()).build();
    }

    /**
     * Detects a shared Bus five-hundred failure class without serializing it.
     *
     * @param failure closed internal failure
     * @return whether the stable Bus error key begins with five
     */
    private static boolean serverFailure(final Outcome.Failure failure) {
        final String key = failure.error().getKey();
        return key.length() == 3 && key.charAt(0) == Symbol.C_FIVE;
    }

}
