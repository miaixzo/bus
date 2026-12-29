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
package org.miaixz.bus.auth.source.protocol.oauth2.server;

import java.util.*;
import java.util.function.Predicate;

import org.miaixz.bus.auth.Builder;
import org.miaixz.bus.auth.FabricX.*;
import org.miaixz.bus.auth.Outcome;
import org.miaixz.bus.auth.codec.HeaderCodec;
import org.miaixz.bus.auth.codec.HeaderValue;
import org.miaixz.bus.auth.codec.NameValue;
import org.miaixz.bus.auth.source.protocol.oauth2.*;
import org.miaixz.bus.auth.source.protocol.oauth2.codec.AuthorizationResponseEncoder;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.UncheckedException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.errors.transport.ProtocolErrorBoundary;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Maps closed framework failures to endpoint-specific standard OAuth 2.x HTTP error responses.
 * <p>
 * Only registered OAuth wire parameters leave this boundary. Internal error codes and structured failure details are
 * never serialized, and an authorization error is redirected only when the service explicitly marks its exact
 * registered redirect URI as already validated.
 * </p>
 *
 * @author Kimi Liu
 */
public class OAuth2ErrorMapper {

    /**
     * Authorization endpoint error values defined by RFC 6749.
     */
    private static final Set<OAuth2ErrorCode> AUTHORIZATION_ERRORS = Set.of(
            OAuth2ErrorCode.INVALID_REQUEST,
            OAuth2ErrorCode.UNAUTHORIZED_CLIENT,
            OAuth2ErrorCode.ACCESS_DENIED,
            OAuth2ErrorCode.UNSUPPORTED_RESPONSE_TYPE,
            OAuth2ErrorCode.INVALID_SCOPE,
            OAuth2ErrorCode.SERVER_ERROR,
            OAuth2ErrorCode.TEMPORARILY_UNAVAILABLE);

    /**
     * Token endpoint error values implemented by the enabled OAuth grants.
     */
    private static final Set<OAuth2ErrorCode> TOKEN_ERRORS = Set.of(
            OAuth2ErrorCode.INVALID_REQUEST,
            OAuth2ErrorCode.INVALID_CLIENT,
            OAuth2ErrorCode.INVALID_GRANT,
            OAuth2ErrorCode.UNAUTHORIZED_CLIENT,
            OAuth2ErrorCode.UNSUPPORTED_GRANT_TYPE,
            OAuth2ErrorCode.INVALID_SCOPE,
            OAuth2ErrorCode.AUTHORIZATION_PENDING,
            OAuth2ErrorCode.SLOW_DOWN,
            OAuth2ErrorCode.ACCESS_DENIED,
            OAuth2ErrorCode.EXPIRED_TOKEN,
            OAuth2ErrorCode.INVALID_TARGET,
            OAuth2ErrorCode.SERVER_ERROR,
            OAuth2ErrorCode.TEMPORARILY_UNAVAILABLE);

    /**
     * Device authorization endpoint error values defined by RFC 6749 and RFC 8628.
     */
    private static final Set<OAuth2ErrorCode> DEVICE_ERRORS = Set.of(
            OAuth2ErrorCode.INVALID_REQUEST,
            OAuth2ErrorCode.INVALID_CLIENT,
            OAuth2ErrorCode.UNAUTHORIZED_CLIENT,
            OAuth2ErrorCode.INVALID_SCOPE,
            OAuth2ErrorCode.SERVER_ERROR,
            OAuth2ErrorCode.TEMPORARILY_UNAVAILABLE);

    /**
     * Introspection endpoint errors that can be represented without inventing an RFC 7662 success envelope.
     */
    private static final Set<OAuth2ErrorCode> INTROSPECTION_ERRORS = Set.of(
            OAuth2ErrorCode.INVALID_REQUEST,
            OAuth2ErrorCode.INVALID_CLIENT,
            OAuth2ErrorCode.SERVER_ERROR,
            OAuth2ErrorCode.TEMPORARILY_UNAVAILABLE);

    /**
     * Revocation endpoint error values defined by RFC 7009 plus operational server values.
     */
    private static final Set<OAuth2ErrorCode> REVOCATION_ERRORS = Set.of(
            OAuth2ErrorCode.INVALID_REQUEST,
            OAuth2ErrorCode.INVALID_CLIENT,
            OAuth2ErrorCode.UNSUPPORTED_TOKEN_TYPE,
            OAuth2ErrorCode.SERVER_ERROR,
            OAuth2ErrorCode.TEMPORARILY_UNAVAILABLE);

    /**
     * Trusted issuer attached to OAuth 2.1 authorization errors, or {@code null} for the legacy contract.
     */
    private final String issuer;

    /**
     * Creates a standard OAuth error mapper that serializes JSON errors through {@link JsonKit}.
     */
    public OAuth2ErrorMapper() {
        this(null);
    }

    /**
     * Uses the trusted issuer only when the authorization source supports issuer-bound errors.
     *
     * @param issuer trusted authorization server issuer, or {@code null} for OAuth 2.0
     * @throws IllegalArgumentException if a supplied issuer is blank
     */
    public OAuth2ErrorMapper(final String issuer) {
        this.issuer = issuer == null ? null : Assert.notBlank(issuer, "OAuth issuer must not be blank");
    }

    /**
     * Maps an authorization failure to a safe redirect or a local standard JSON error.
     *
     * @param request       originating Fabric HTTP request
     * @param authorization decoded authorization request supplying only validated state
     * @param failure       closed internal failure
     * @return complete authorization endpoint response
     */
    public Response authorization(
            final Request request,
            final AuthorizationRequest authorization,
            final Outcome.Failure failure) {
        Assert.notNull(request, "OAuth 2.x authorization HTTP request must not be null");
        Assert.notNull(authorization, "OAuth 2.x decoded authorization request must not be null");
        return authorization(request, authorization.state(), failure);
    }

    /**
     * Maps an undecodable authorization request without reflecting unverified redirect or state input.
     *
     * @param request originating Fabric HTTP request
     * @return local invalid_request response
     */
    public Response authorizationMalformed(final Request request) {
        return malformed(request);
    }

    /**
     * Maps a device authorization endpoint failure to RFC 8628-compatible JSON.
     *
     * @param request originating Fabric HTTP request
     * @param failure closed internal failure
     * @return complete device authorization error response
     */
    public Response deviceAuthorization(final Request request, final Outcome.Failure failure) {
        return endpoint(request, failure, DEVICE_ERRORS);
    }

    /**
     * Maps an undecodable device authorization request to invalid_request.
     *
     * @param request originating Fabric HTTP request
     * @return standard malformed device authorization response
     */
    public Response deviceAuthorizationMalformed(final Request request) {
        return malformed(request);
    }

    /**
     * Maps an introspection endpoint failure without fabricating an active response.
     *
     * @param request originating Fabric HTTP request
     * @param failure closed internal failure
     * @return complete introspection error response
     */
    public Response introspection(final Request request, final Outcome.Failure failure) {
        return endpoint(request, failure, INTROSPECTION_ERRORS);
    }

    /**
     * Maps an undecodable introspection request to invalid_request.
     *
     * @param request originating Fabric HTTP request
     * @return standard malformed introspection response
     */
    public Response introspectionMalformed(final Request request) {
        return malformed(request);
    }

    /**
     * Maps a metadata service failure to an empty HTTP error because RFC 8414 defines no OAuth error envelope here.
     *
     * @param request originating Fabric HTTP request
     * @param failure closed internal failure
     * @return empty metadata error response
     */
    public Response metadata(final Request request, final Outcome.Failure failure) {
        Assert.notNull(request, "OAuth 2.x metadata HTTP request must not be null");
        Assert.notNull(failure, "OAuth 2.x metadata failure must not be null");
        return empty(request, metadataStatus(failure));
    }

    /**
     * Maps an invalid metadata resource request to an empty bad-request response.
     *
     * @param request originating Fabric HTTP request
     * @return empty metadata bad-request response
     */
    public Response metadataMalformed(final Request request) {
        Assert.notNull(request, "OAuth 2.x metadata HTTP request must not be null");
        return empty(request, Http.Status.BAD_REQUEST);
    }

    /**
     * Maps a revocation endpoint failure while preserving RFC 7009 error names.
     *
     * @param request originating Fabric HTTP request
     * @param failure closed internal failure
     * @return complete revocation error response
     */
    public Response revocation(final Request request, final Outcome.Failure failure) {
        return endpoint(request, failure, REVOCATION_ERRORS);
    }

    /**
     * Maps an undecodable revocation request to invalid_request.
     *
     * @param request originating Fabric HTTP request
     * @return standard malformed revocation response
     */
    public Response revocationMalformed(final Request request) {
        return malformed(request);
    }

    /**
     * Maps a token endpoint failure to a standard JSON response.
     *
     * @param request originating Fabric HTTP request
     * @param failure closed internal failure
     * @return complete token endpoint response
     */
    public Response token(final Request request, final Outcome.Failure failure) {
        return endpoint(request, failure, TOKEN_ERRORS);
    }

    /**
     * Maps an undecodable token request to invalid_request.
     *
     * @param request originating Fabric HTTP request
     * @param failure shared Bus parsing failure, optionally carrying a registered OAuth error identifier
     * @return standard malformed token response
     */
    public Response tokenMalformed(final Request request, final RuntimeException failure) {
        Assert.notNull(request, "OAuth 2.x token HTTP request must not be null");
        Assert.notNull(failure, "OAuth 2.x token parsing failure must not be null");
        final OAuth2ErrorCode error = failure instanceof UncheckedException unchecked
                && OAuth2ErrorCode.UNSUPPORTED_GRANT_TYPE.value().equals(unchecked.getError().getKey())
                        ? OAuth2ErrorCode.UNSUPPORTED_GRANT_TYPE
                        : OAuth2ErrorCode.INVALID_REQUEST;
        return errorJson(
                request,
                new TokenErrorResponse(error, Optional.empty(), Optional.empty(), new JsonValue.ObjectValue(Map.of())),
                Optional.empty(),
                Http.Status.BAD_REQUEST);
    }

    /**
     * Returns a redirect only when the failure carries a destination validated for this request.
     *
     * @param request originating HTTP request
     * @param state   unique nonempty state from the incoming query, empty when unavailable
     * @param failure authorization failure with any previously verified redirect binding
     * @return a non-cacheable authorization error response
     */
    Response authorization(final Request request, final Optional<String> state, final Outcome.Failure failure) {
        Assert.notNull(failure, "OAuth 2.x authorization failure must not be null");
        final String redirectUri = validatedRedirect(failure);
        if (issuer != null && redirectUri == null) {
            return authorizationMalformed(request);
        }
        final AuthorizationErrorResponse error;
        try {
            error = authorizationResponse(failure, state);
        } catch (RuntimeException invalid) {
            return authorizationMalformed(request);
        }
        if (redirectUri != null) {
            try {
                return new AuthorizationResponseEncoder().encode(request, redirectUri, error);
            } catch (RuntimeException invalid) {
                if (strict()) {
                    return authorizationMalformed(request);
                }
            }
        }
        return errorJson(
                request,
                new TokenErrorResponse(error.error(), error.errorDescription(), error.errorUri(), error.extensions()),
                error.state(),
                status(error.error(), failure));
    }

    /**
     * Reports whether this mapper was constructed with an issuer for OAuth 2.1.
     *
     * @return {@code true} when errors must carry the configured issuer on a trusted redirect
     */
    boolean strict() {
        return issuer != null;
    }

    /**
     * Builds the authorization error for a previously validated redirect or a local OAuth 2.0 response. Only the
     * issuer-bound flow may return {@code invalid_client} to the registered redirect URI.
     *
     * @param failure closed internal failure
     * @param state   decoded authorization state or empty
     * @return immutable standard error response
     */
    private AuthorizationErrorResponse authorizationResponse(
            final Outcome.Failure failure,
            final Optional<String> state) {
        final OAuth2ErrorCode error = operational(
                failure,
                candidate -> AUTHORIZATION_ERRORS.contains(candidate)
                        || strict() && OAuth2ErrorCode.INVALID_CLIENT.equals(candidate),
                OAuth2ErrorCode.INVALID_REQUEST);
        final String description = OAuth2ErrorCode.nqschar(failure.safeDescription()) ? failure.safeDescription()
                : null;
        return new AuthorizationErrorResponse(error, Optional.ofNullable(description), Optional.empty(), state,
                new JsonValue.ObjectValue(
                        issuer == null ? Map.of() : Map.of(OAuth2.Parameters.ISS, new JsonValue.StringValue(issuer))));
    }

    /**
     * Detects a Basic client-authentication attempt without interpreting credentials.
     *
     * @param request originating HTTP request
     * @return whether the Authorization scheme is Basic
     */
    private static boolean basic(final Request request) {
        final String authorization = request.headers().get(Http.Header.AUTHORIZATION);
        final String prefix = Http.Auth.BASIC + Symbol.SPACE;
        return authorization != null && authorization.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    /**
     * Creates an empty HTTP response with cache prevention.
     *
     * @param request originating HTTP request
     * @param status  HTTP status
     * @return complete empty response
     */
    private static Response empty(final Request request, final int status) {
        var decision = ProtocolErrorBoundary.decide(Protocol.OAUTH2, status, null);
        return Response.builder().request(request).code(decision.status()).headers(noStoreHeaders().build()).build();
    }

    /**
     * Maps one non-authorization OAuth endpoint failure through its allowed error set.
     *
     * @param request originating HTTP request
     * @param failure closed internal failure
     * @param allowed exact endpoint error allow-list
     * @return complete JSON error response
     */
    private Response endpoint(
            final Request request,
            final Outcome.Failure failure,
            final Set<OAuth2ErrorCode> allowed) {
        Assert.notNull(request, "OAuth 2.x HTTP request must not be null");
        Assert.notNull(failure, "OAuth 2.x endpoint failure must not be null");
        final TokenErrorResponse error = tokenResponse(
                failure,
                allowed,
                strict() && same(failure, ErrorCode._401) ? OAuth2ErrorCode.INVALID_CLIENT
                        : OAuth2ErrorCode.INVALID_REQUEST);
        return errorJson(
                request,
                error,
                Optional.empty(),
                strict() && OAuth2ErrorCode.INVALID_CLIENT.equals(error.error()) && !basic(request)
                        ? Http.Status.BAD_REQUEST
                        : status(error.error(), failure));
    }

    /**
     * Serializes a standard OAuth error model as UTF-8 JSON with mandatory no-store headers.
     *
     * @param request originating HTTP request
     * @param error   standard OAuth error parameters
     * @param state   validated state for a local OAuth 2.0 authorization error, empty for form endpoints
     * @param status  HTTP status
     * @return complete JSON response
     */
    private static Response errorJson(
            final Request request,
            final TokenErrorResponse error,
            final Optional<String> state,
            final int status) {
        var decision = ProtocolErrorBoundary.decide(
                Protocol.OAUTH2,
                status,
                Errors.Entry.of(error.error().value(), error.errorDescription().orElse(Normal.EMPTY)));
        final Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put(OAuth2.Parameters.ERROR, new JsonValue.StringValue(decision.publicError().getKey()));
        error.errorDescription().ifPresent(
                value -> members.put(
                        OAuth2.Parameters.ERROR_DESCRIPTION,
                        new JsonValue.StringValue(decision.publicError().getValue())));
        error.errorUri().ifPresent(value -> members.put(OAuth2.Parameters.ERROR_URI, new JsonValue.StringValue(value)));
        state.ifPresent(value -> members.put(OAuth2.Parameters.STATE, new JsonValue.StringValue(value)));
        error.extensions().values().forEach(members::put);
        final HeadersBuilder headers = noStoreHeaders();
        if (status == Http.Status.UNAUTHORIZED && basic(request)) {
            headers.add(
                    Http.Header.WWW_AUTHENTICATE,
                    new HeaderCodec().encode(
                            new HeaderValue(Http.Auth.BASIC, Optional.empty(),
                                    List.of(new NameValue(HeaderValue.REALM, OAuth2.ID)))));
        }
        final byte[] body = JsonKit.writeValue(new JsonValue.ObjectValue(members));
        return Response.builder().request(request).code(decision.status()).headers(headers.build())
                .body(Body.of(body, MediaType.APPLICATION_JSON_TYPE)).build();
    }

    /**
     * Creates the fixed malformed-request JSON response shared by OAuth form endpoints.
     *
     * @param request originating HTTP request
     * @return standard invalid_request response
     */
    private Response malformed(final Request request) {
        Assert.notNull(request, "OAuth 2.x malformed HTTP request must not be null");
        return errorJson(
                request,
                new TokenErrorResponse(OAuth2ErrorCode.INVALID_REQUEST, Optional.empty(), Optional.empty(),
                        new JsonValue.ObjectValue(Map.of())),
                Optional.empty(),
                Http.Status.BAD_REQUEST);
    }

    /**
     * Selects the empty HTTP status for the metadata resource.
     *
     * @param failure source failure
     * @return metadata HTTP status
     */
    private static int metadataStatus(final Outcome.Failure failure) {
        if (same(failure, ErrorCode._408)) {
            return Http.Status.SERVICE_UNAVAILABLE;
        }
        if (same(failure, ErrorCode._401)) {
            return Http.Status.UNAUTHORIZED;
        }
        final String key = failure.error().getKey();
        return key.length() == 3 && key.charAt(0) == Symbol.C_FOUR ? Http.Status.BAD_REQUEST
                : Http.Status.INTERNAL_SERVER_ERROR;
    }

    /**
     * Creates the standard cache-prevention header builder used by OAuth responses.
     *
     * @return mutable header builder containing no-store and no-cache directives
     */
    private static HeadersBuilder noStoreHeaders() {
        return Headers.builder().add(Http.Header.CACHE_CONTROL, Http.Cache.NO_STORE)
                .add(Http.Header.PRAGMA, Http.Cache.NO_CACHE);
    }

    /**
     * Resolves operational errors first and otherwise accepts only an endpoint-allowed detail value.
     *
     * @param failure  closed internal failure
     * @param allowed  predicate selecting errors that the endpoint may disclose
     * @param fallback protocol fallback error
     * @return allowed registered OAuth error
     */
    private static OAuth2ErrorCode operational(
            final Outcome.Failure failure,
            final Predicate<OAuth2ErrorCode> allowed,
            final OAuth2ErrorCode fallback) {
        if (same(failure, ErrorCode._408)) {
            return OAuth2ErrorCode.TEMPORARILY_UNAVAILABLE;
        }
        if (serverFailure(failure)) {
            return OAuth2ErrorCode.SERVER_ERROR;
        }
        final JsonValue value = failure.details().values().get(Builder.OAUTH_ERROR);
        if (value instanceof JsonValue.StringValue text) {
            try {
                final OAuth2ErrorCode candidate = new OAuth2ErrorCode(text.value());
                if (allowed.test(candidate)) {
                    return candidate;
                }
            } catch (RuntimeException ignored) {
                // Invalid internal detail is deliberately replaced by the endpoint fallback.
            }
        }
        return fallback;
    }

    /**
     * Compares one failure with a shared Bus error definition by stable key.
     *
     * @param failure closed internal failure
     * @param error   shared Bus error definition
     * @return whether the stable keys are equal
     */
    private static boolean same(final Outcome.Failure failure, final Errors error) {
        return failure.error().getKey().equals(error.getKey());
    }

    /**
     * Determines whether a failure belongs to the internal server-error class.
     *
     * @param failure closed internal failure
     * @return whether the Bus error key is a five-hundred status
     */
    private static boolean serverFailure(final Outcome.Failure failure) {
        final String key = failure.error().getKey();
        return key.length() == 3 && key.charAt(0) == Symbol.C_FIVE;
    }

    /**
     * Selects the HTTP status for one OAuth error.
     *
     * @param error   mapped standard error
     * @param failure source failure
     * @return standard HTTP status
     */
    private static int status(final OAuth2ErrorCode error, final Outcome.Failure failure) {
        if (OAuth2ErrorCode.INVALID_CLIENT.equals(error)) {
            return Http.Status.UNAUTHORIZED;
        }
        if (OAuth2ErrorCode.TEMPORARILY_UNAVAILABLE.equals(error) || same(failure, ErrorCode._408)) {
            return Http.Status.SERVICE_UNAVAILABLE;
        }
        return OAuth2ErrorCode.SERVER_ERROR.equals(error) || serverFailure(failure) ? Http.Status.INTERNAL_SERVER_ERROR
                : Http.Status.BAD_REQUEST;
    }

    /**
     * Converts an internal failure to a standard token endpoint error body.
     *
     * @param failure  closed internal failure
     * @param allowed  exact endpoint error allow-list
     * @param fallback protocol fallback error
     * @return immutable token error response
     */
    private TokenErrorResponse tokenResponse(
            final Outcome.Failure failure,
            final Set<OAuth2ErrorCode> allowed,
            final OAuth2ErrorCode fallback) {
        final OAuth2ErrorCode error = operational(failure, allowed::contains, fallback);
        final String description = OAuth2ErrorCode.nqschar(failure.safeDescription()) ? failure.safeDescription()
                : null;
        return new TokenErrorResponse(error, Optional.ofNullable(description), Optional.empty(),
                new JsonValue.ObjectValue(Map.of()));
    }

    /**
     * Returns an exact redirect URI only after explicit prior validation.
     *
     * @param failure closed internal authorization failure
     * @return validated redirect URI or {@code null}
     */
    private static String validatedRedirect(final Outcome.Failure failure) {
        final JsonValue validated = failure.details().values().get(Builder.REDIRECT_VALIDATED);
        final JsonValue redirect = failure.details().values().get(OAuth2.Parameters.REDIRECT_URI);
        return validated instanceof JsonValue.BooleanValue flag && flag.value()
                && redirect instanceof JsonValue.StringValue text ? text.value() : null;
    }

}
