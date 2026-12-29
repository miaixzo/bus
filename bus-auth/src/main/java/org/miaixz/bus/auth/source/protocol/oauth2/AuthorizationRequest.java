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

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.miaixz.bus.auth.codec.QueryCodec;
import org.miaixz.bus.auth.guard.verify.AudienceValidator;
import org.miaixz.bus.auth.guard.verify.RedirectUriValidator;
import org.miaixz.bus.auth.resolver.ConsumerMetadata;
import org.miaixz.bus.auth.shared.pkce.CodeChallenge;
import org.miaixz.bus.auth.shared.pkce.PkceMethod;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.NetKit;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Represents an OAuth 2.x authorization request for the authorization-code response flow.
 * <p>
 * Registered parameters use typed components while unrecognized extension parameters remain in a implementation-neutral
 * JSON object for codec-controlled wire conversion. This model does not select an endpoint or execute a redirect.
 * </p>
 *
 * @param responseType        requested registered response type
 * @param clientId            authorization server-issued client identifier
 * @param redirectUri         optional absolute redirection endpoint URI
 * @param scope               optional requested scope
 * @param state               optional client correlation and CSRF-mitigation value
 * @param codeChallenge       optional RFC 7636 proof-key challenge
 * @param codeChallengeMethod optional RFC 7636 proof-key transformation method
 * @param extensions          unknown extension parameters that do not duplicate registered components
 * @author Kimi Liu
 */
public record AuthorizationRequest(ResponseType responseType, String clientId, Optional<String> redirectUri,
        Optional<Scope> scope, Optional<String> state, Optional<String> codeChallenge,
        Optional<String> codeChallengeMethod, JsonValue.ObjectValue extensions) {

    /**
     * Metadata member identifying an RFC 7591 native client.
     */
    private static final String APPLICATION_TYPE = "application_type";

    /**
     * Creates and validates an immutable authorization request.
     *
     * @param responseType        requested registered response type
     * @param clientId            authorization server-issued client identifier
     * @param redirectUri         optional absolute redirection endpoint URI
     * @param scope               optional requested scope
     * @param state               optional client correlation and CSRF-mitigation value
     * @param codeChallenge       optional RFC 7636 proof-key challenge
     * @param codeChallengeMethod optional RFC 7636 proof-key transformation method
     * @param extensions          unknown extension parameters that do not duplicate registered components
     * @throws IllegalArgumentException if a required component or optional container is {@code null}
     * @throws ValidateException        if a component violates RFC 6749 or RFC 7636 wire syntax
     */
    public AuthorizationRequest {
        Assert.notNull(responseType, "OAuth 2.x authorization response type must not be null");
        Assert.notNull(clientId, "OAuth 2.x authorization client identifier must not be null");
        requireVisibleAscii(clientId, true, "OAuth 2.x authorization client identifier");
        Assert.notNull(redirectUri, "OAuth 2.x authorization redirect URI container must not be null");
        Assert.notNull(scope, "OAuth 2.x authorization scope container must not be null");
        Assert.notNull(state, "OAuth 2.x authorization state container must not be null");
        Assert.notNull(codeChallenge, "OAuth 2.x authorization code challenge container must not be null");
        Assert.notNull(codeChallengeMethod, "OAuth 2.x authorization code challenge method container must not be null");
        Assert.notNull(extensions, "OAuth 2.x authorization extensions must not be null");

        final String redirect = redirectUri.getOrNull();
        if (redirect != null) {
            absoluteUri(redirect);
        }
        final Scope requestedScope = scope.getOrNull();
        final String stateValue = state.getOrNull();
        if (stateValue != null) {
            requireVisibleAscii(stateValue, true, "OAuth 2.x authorization state");
        }
        final String challengeValue = codeChallenge.getOrNull();
        final String challengeMethodValue = codeChallengeMethod.getOrNull();
        if (challengeValue != null) {
            requireVisibleAscii(challengeValue, true, "OAuth 2.x authorization code challenge");
        }
        if (challengeMethodValue != null) {
            requireVisibleAscii(challengeMethodValue, true, "OAuth 2.x authorization code challenge method");
        }
        if (challengeValue == null && challengeMethodValue != null) {
            throw new ValidateException("OAuth 2.x code challenge method requires a code challenge");
        }
        for (String name : extensions.values().keySet()) {
            Assert.notBlank(name, "OAuth authorization request extension name must not be blank");
            if (OAuth2.Parameters.authorization(name)) {
                throw new ValidateException("OAuth authorization extension replaces a standard request component");
            }
        }

        redirectUri = Optional.ofNullable(redirect);
        scope = Optional.ofNullable(requestedScope);
        state = Optional.ofNullable(stateValue);
        codeChallenge = Optional.ofNullable(challengeValue);
        codeChallengeMethod = Optional.ofNullable(challengeMethodValue);
        extensions = new JsonValue.ObjectValue(extensions.values());
    }

    /**
     * Parses a redirect or resource URI without normalizing its original spelling.
     *
     * @param value unmodified callback or resource URI
     * @return the parsed absolute URI without a fragment
     * @throws ValidateException if the value is not an absolute URI or contains a fragment
     */
    private static URI absoluteUri(final String value) {
        final URI uri = RedirectUriValidator.parse(value);
        if (!uri.isAbsolute() || uri.getRawFragment() != null) {
            throw new ValidateException("OAuth URI must be absolute and must not contain a fragment");
        }
        return uri;
    }

    /**
     * Validates the response destination without normalizing its registered spelling.
     *
     * @param value    unmodified redirect URI
     * @param reserved predicate identifying response names that the decoded query must not supply
     * @return the parsed target with its original path and query
     * @throws ValidateException if the target is unsafe or its query predefines a reserved response name
     */
    public static URI responseTarget(final String value, final Predicate<String> reserved) {
        final URI target = RedirectUriValidator.parse(value);
        RedirectUriValidator.validateShape(target);
        if (target.getRawQuery() != null && new QueryCodec().decode(target.getRawQuery()).stream()
                .anyMatch(field -> reserved.test(field.name()))) {
            throw new ValidateException("OAuth redirect URI predefines a response field");
        }
        return target;
    }

    /**
     * Checks the selected callback against the current registration. The native port exception is only for matching a
     * registration, never for comparing the token request with the original callback.
     *
     * @param selected  exact callback selected at authorization, including any native loopback port
     * @param client    current consumer registration
     * @param validator validator for matching a callback against registered URIs
     * @param strict    {@code true} for OAuth 2.1, {@code false} for the existing OAuth 2.0 contract
     * @throws ValidateException if the client metadata conflicts or the selected URI fails registration checks
     */
    public static void validateRedirectUri(
            final String selected,
            final ConsumerMetadata client,
            final RedirectUriValidator validator,
            final boolean strict) {
        final boolean nativeClient = nativeClient(client, strict);
        if (strict) {
            client.redirectUris().forEach(uri -> validateRedirectUri(uri, nativeClient));
            validateRedirectUri(selected, nativeClient);
        }
        validator.validate(selected, client.redirectUris(), nativeClient);
    }

    /**
     * Reads the trusted application type in OAuth 2.1 and the legacy metadata marker in OAuth 2.0.
     *
     * @param client current consumer registration
     * @param strict {@code true} for OAuth 2.1, {@code false} for the existing OAuth 2.0 contract
     * @return {@code true} only for an explicitly registered native application
     * @throws ValidateException if legacy metadata contradicts the trusted application type
     */
    private static boolean nativeClient(final ConsumerMetadata client, final boolean strict) {
        final JsonValue value = client.metadata().values().get(APPLICATION_TYPE);
        if (strict) {
            final String registered = client.applicationType().getOrNull();
            if (value != null && (!(value instanceof JsonValue.StringValue text) || !text.value().equals(registered))) {
                throw new ValidateException("Conflicting OAuth application type");
            }
            return OAuth2.ClientMetadata.NATIVE.equals(registered);
        }
        return value instanceof JsonValue.StringValue text && OAuth2.ClientMetadata.NATIVE.equals(text.value());
    }

    /**
     * Checks registration shape before exact matching or the native loopback port exception.
     *
     * @param value        registered or requested redirect URI in its original spelling
     * @param nativeClient whether the trusted registration permits native redirect forms
     * @throws ValidateException if the URI violates transport, native application, port or query constraints
     */
    public static void validateRedirectUri(final String value, final boolean nativeClient) {
        final URI target = responseTarget(
                value,
                name -> OAuth2.Parameters.response(name) || OAuth2.Parameters.tokenSuccess(name)
                        || OAuth2.Parameters.credential(name));
        final String scheme = target.getScheme();
        final String authority = target.getRawAuthority();
        final int port = target.getPort();
        if (value.contains(Symbol.STAR) || target.isOpaque()
                || port != -1 && (port == 0 || !NetKit.isValidPort(port))) {
            throw new ValidateException("Invalid OAuth redirect URI");
        }
        if (authority != null) {
            if (target.getHost() == null || authority.endsWith(Symbol.COLON)
                    || !(Protocol.HTTPS.name.equals(scheme) || nativeClient && Protocol.HTTP.name.equals(scheme)
                            && RedirectUriValidator.loopback(target.getHost()))) {
                throw new ValidateException("Invalid OAuth redirect authority");
            }
        } else {
            if (!nativeClient || !scheme.contains(Symbol.DOT) || !value.startsWith(scheme + Symbol.COLON + Symbol.SLASH)
                    || value.startsWith(scheme + Symbol.COLON + Symbol.SLASH + Symbol.SLASH)) {
                throw new ValidateException("Invalid native OAuth redirect");
            }
            if (scheme.endsWith(Symbol.DOT)) {
                throw new ValidateException("Invalid reverse-domain scheme");
            }
            NetKit.normalizeHost(scheme, "OAuth reverse-domain scheme");
        }
    }

    /**
     * Validates an RFC 6749 visible-ASCII component.
     *
     * @param value    value to validate
     * @param nonEmpty whether an empty string is prohibited
     * @param label    safe component label used in diagnostics
     * @throws ValidateException if the value is empty when prohibited or contains a non-visible ASCII character
     */
    static void requireVisibleAscii(final String value, final boolean nonEmpty, final String label) {
        if (nonEmpty && value.isEmpty()) {
            throw new ValidateException(label + " must not be empty");
        }
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character < 0x20 || character > 0x7e) {
                throw new ValidateException(label + " contains a character outside RFC 6749 VSCHAR");
            }
        }
    }

    /**
     * Validates the challenge and the explicit S256 method before issuing or sending a code request.
     *
     * @throws ValidateException        if the method is absent or differs from S256, or the challenge syntax is invalid
     * @throws IllegalArgumentException if the challenge is missing or blank
     */
    public void requireS256() {
        if (!PkceMethod.S256.value().equals(codeChallengeMethod.getOrNull())) {
            throw new ValidateException("OAuth authorization requires explicit S256");
        }
        new CodeChallenge(codeChallenge.getOrNull(), PkceMethod.S256);
    }

    /**
     * Parses a resource indicator or ordered array, retaining the distinction between absent and empty.
     *
     * @param value resource string or array, or {@code null} if the field is absent
     * @return the original ordered resource strings, or an empty list for an absent field
     * @throws ValidateException if the value is malformed, empty, duplicated or contains a nonabsolute or fragmented
     *                           URI
     */
    public static List<String> resources(final JsonValue value) {
        if (value == null) {
            return List.of();
        }
        final List<String> values = new ArrayList<>();
        if (value instanceof JsonValue.StringValue text) {
            values.add(text.value());
        } else if (value instanceof JsonValue.ArrayValue array) {
            for (JsonValue element : array.values()) {
                if (!(element instanceof JsonValue.StringValue text)) {
                    throw new ValidateException("OAuth 2.x resource extension array must contain only strings");
                }
                values.add(text.value());
            }
        } else {
            throw new ValidateException("OAuth 2.x resource extension must be a string or string array");
        }
        final Set<String> unique = new LinkedHashSet<>(values);
        if (values.isEmpty() || unique.size() != values.size()) {
            throw new ValidateException("OAuth 2.x resource extension must contain unique values");
        }
        for (String resource : values) {
            absoluteUri(resource);
        }
        return List.copyOf(values);
    }

    /**
     * Selects a unique default or verifies every requested target against this registration.
     *
     * @param metadata  verified consumer metadata containing the registered resource servers
     * @param requested ordered requested targets, empty to request a unique registered default
     * @return the verified targets, without changing their order
     * @throws ValidateException if no unique default exists or a target is not registered
     */
    public static List<String> resources(final JsonValue.ObjectValue metadata, final List<String> requested) {
        if (!(metadata.values().get(OAuth2.ClientMetadata.RESOURCE_SERVERS) instanceof JsonValue.ArrayValue values)) {
            throw new ValidateException("Missing registered OAuth resources");
        }
        final List<String> registered = resources(values);
        final List<String> targets = requested.isEmpty() && registered.size() == 1 ? registered : requested;
        new AudienceValidator().validateResources(targets, Set.copyOf(registered));
        return targets;
    }

}
