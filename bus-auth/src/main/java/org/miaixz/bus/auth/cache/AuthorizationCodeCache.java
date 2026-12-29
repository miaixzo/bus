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
package org.miaixz.bus.auth.cache;

import java.io.Serializable;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CompletionStage;

import org.miaixz.bus.auth.FabricX.Clock;
import org.miaixz.bus.auth.Session;
import org.miaixz.bus.cache.CacheX;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Stores the server-side binding required to redeem an OAuth 2.0 authorization code exactly once.
 * <p>
 * The isolated backend key is an irreversible digest of the authorization code. The value binds the code to Provider,
 * client, subject, redirect URI, approved scope, and optional PKCE challenge. Token processing must use atomic take;
 * raw authorization codes and token material are never stored in the value.
 * </p>
 *
 * @author Kimi Liu
 */
public class AuthorizationCodeCache extends AuthCache<AuthorizationCodeCache.Entry> {

    /**
     * Isolates authorization-code state from every other bus-cache consumer.
     */
    private static final String PURPOSE = "authorization-code";

    /**
     * Separate cache purpose for successful authorization-code exchanges.
     */
    public static final String REDEMPTION = PURPOSE + "-redemption";

    /**
     * Separate purpose on the existing cache backend. Unscoped legacy caches have no redemption view.
     */
    private final AuthCache<Redemption> redemptions;

    /**
     * Creates an authorization-code cache view backed entirely by bus-cache.
     *
     * @param cache      shared bus-cache backend
     * @param deployment deployment-unique cache scope
     * @param clock      shared runtime clock used to derive entry lifetimes
     */
    public AuthorizationCodeCache(final CacheX<String, Object> cache, final String deployment, final Clock clock) {
        super(cache, deployment, PURPOSE, Entry.class, clock);
        redemptions = null;
    }

    /**
     * Creates a Source-epoch-scoped authorization-code cache view for compiled runtime use.
     *
     * @param cache      shared bus-cache backend
     * @param deployment deployment-unique cache scope
     * @param sourceId   exact Source identifier
     * @param epoch      non-negative Source configuration epoch
     * @param clock      shared runtime clock used to derive entry lifetimes
     */
    public AuthorizationCodeCache(final CacheX<String, Object> cache, final String deployment, final String sourceId,
            final long epoch, final Clock clock) {
        super(cache, deployment, PURPOSE, Entry.class, sourceId, epoch, clock);
        redemptions = sourceId == null ? null
                : new AuthCache<>(cache, deployment, REDEMPTION, Redemption.class, sourceId, epoch, clock) {
                };
    }

    /**
     * Stores an authorization-code binding when the digest key is absent.
     *
     * @param key   purpose-local irreversible code digest
     * @param value code binding and its absolute expiry instant
     * @return stage containing whether the binding was stored
     */
    public CompletionStage<Boolean> issue(final String key, final ExpiringValue<Entry> value) {
        return super.doIssue(key, value);
    }

    /**
     * Atomically consumes an authorization-code binding for one-time redemption.
     *
     * @param key purpose-local irreversible code digest
     * @return stage containing the consumed binding or {@code null}
     */
    public CompletionStage<ExpiringValue<Entry>> consume(final String key) {
        return super.doConsume(key);
    }

    /**
     * Records a successful exchange once, using the consumed code's local key and absolute deadline.
     *
     * @param key   Source-bound lookup key already computed for the consumed code
     * @param value minimal exchange binding with the consumed code expiration
     * @return a stage yielding {@code true} if created or {@code false} on a conflicting key
     * @throws IllegalArgumentException if the cache has no Source and epoch binding or an argument is invalid
     */
    public CompletionStage<Boolean> record(final String key, final ExpiringValue<Redemption> value) {
        return Assert.notNull(redemptions, "Redemption requires a source-scoped cache").doIssue(key, value);
    }

    /**
     * Looks up proof material without claiming a second code or altering the binding.
     *
     * @param key Source-bound lookup key already computed for the consumed code
     * @return the stored proof and expiration, or a stage yielding {@code null} on a cache miss
     * @throws IllegalArgumentException if the cache has no Source and epoch binding or an argument is invalid
     */
    public CompletionStage<ExpiringValue<Redemption>> redemption(final String key) {
        return Assert.notNull(redemptions, "Redemption requires a source-scoped cache").doFind(key);
    }

    /**
     * Minimal proof of exchange. Never contains a raw code, callback, verifier or bearer token.
     *
     * @param sourceId        identifier of the Source that issued the credential
     * @param clientId        identifier of the authenticated client
     * @param redirectDigest  digest of the exact redirect URI selected during authorization
     * @param challenge       PKCE challenge recorded at authorization
     * @param method          registered PKCE method for the challenge
     * @param authorizationId identifier of the authorization family created by this exchange
     */
    public record Redemption(String sourceId, String clientId, String redirectDigest, String challenge, String method,
            String authorizationId) implements Serializable {

        /**
         * Validates the minimum binding needed to distinguish a verified replay from an unrelated failed exchange.
         *
         * @param sourceId        identifier of the Source that issued the credential
         * @param clientId        identifier of the authenticated client
         * @param redirectDigest  digest of the exact redirect URI selected during authorization
         * @param challenge       PKCE challenge recorded at authorization
         * @param method          registered PKCE method for the challenge
         * @param authorizationId identifier of the authorization family created by this exchange
         * @throws IllegalArgumentException if a binding component is blank
         */
        public Redemption {
            Assert.notBlank(sourceId, "Missing source");
            Assert.notBlank(clientId, "Missing client");
            Assert.notBlank(redirectDigest, "Missing redirect digest");
            Assert.notBlank(challenge, "Missing challenge");
            Assert.notBlank(method, "Missing challenge method");
            Assert.notBlank(authorizationId, "Missing authorization");
        }

        /**
         * Omits all proof and family binding values from diagnostics.
         *
         * @return a redacted summary
         */
        @Override
        public String toString() {
            return "Redemption" + org.miaixz.bus.auth.Builder.REDACTED_VALUE;
        }

    }

    /**
     * Carries the immutable security binding of one issued authorization code.
     *
     * @param sourceId            server-side OAuth Source identifier
     * @param clientId            authenticated OAuth client identifier
     * @param subjectId           authorized internal subject identifier
     * @param redirectUri         exact redirect URI used by the authorization request
     * @param redirectUriRequired whether the authorization request explicitly supplied {@code redirect_uri}
     * @param scope               approved OAuth scope values
     * @param resource            ordered RFC 8707 resource indicators bound to the authorization grant
     * @param codeChallenge       optional PKCE code challenge
     * @param codeChallengeMethod optional PKCE method; it may be absent when the challenge uses the protocol default
     * @param openIdBinding       optional OpenID Connect authorization context atomically bound to this code
     */
    public record Entry(String sourceId, String clientId, String subjectId, String redirectUri,
            boolean redirectUriRequired, List<String> scope, List<String> resource, Optional<String> codeChallenge,
            Optional<String> codeChallengeMethod, Optional<OpenIdBinding> openIdBinding) implements Serializable {

        /**
         * Creates an immutable authorization-code binding.
         *
         * @param sourceId            OAuth authorization-server Source identifier
         * @param clientId            OAuth client identifier
         * @param subjectId           authorized subject identifier
         * @param redirectUri         exact registered redirect URI
         * @param redirectUriRequired whether token redemption must repeat the exact redirect URI
         * @param scope               approved scope values
         * @param resource            ordered resource indicators
         * @param codeChallenge       optional PKCE challenge
         * @param codeChallengeMethod optional PKCE method
         * @param openIdBinding       optional OpenID Connect authorization context
         * @throws IllegalArgumentException if a required value is missing, scope contains a blank entry, or a PKCE
         *                                  method is present without a challenge
         */
        public Entry {
            Assert.notBlank(sourceId, "Authorization code Source id must not be blank");
            Assert.notBlank(clientId, "Authorization code client id must not be blank");
            Assert.notBlank(subjectId, "Authorization code subject id must not be blank");
            Assert.notBlank(redirectUri, "Authorization code redirect URI must not be blank");
            scope = immutableText(scope, "Authorization code scope must not contain blank values");
            resource = immutableText(resource, "Authorization code resource must not contain blank values");
            Assert.notNull(codeChallenge, "PKCE code challenge container must not be null");
            if (!codeChallenge.isEmpty()) {
                Assert.notBlank(codeChallenge.getOrNull(), "PKCE code challenge must not be blank");
            }
            codeChallenge = Optional.ofNullable(codeChallenge.getOrNull());
            Assert.notNull(codeChallengeMethod, "PKCE code challenge method container must not be null");
            if (!codeChallengeMethod.isEmpty()) {
                Assert.notBlank(codeChallengeMethod.getOrNull(), "PKCE code challenge method must not be blank");
                Assert.isTrue(!codeChallenge.isEmpty(), "PKCE method requires a code challenge");
            }
            codeChallengeMethod = Optional.ofNullable(codeChallengeMethod.getOrNull());
            Assert.notNull(openIdBinding, "OpenID Connect authorization binding container must not be null");
            openIdBinding = Optional.ofNullable(openIdBinding.getOrNull());
        }

        /**
         * Validates and freezes an ordered list of protocol text values.
         *
         * @param values  protocol text values
         * @param message validation message used for a blank entry
         * @return immutable detached list
         */
        private static List<String> immutableText(final List<String> values, final String message) {
            Assert.notNull(values, "Authorization code bound value list must not be null");
            final List<String> copy = new ArrayList<>(values.size());
            for (String value : values) {
                copy.add(Assert.notBlank(value, message));
            }
            return List.copyOf(copy);
        }

    }

    /**
     * Carries the OpenID Connect authentication facts that must survive authorization-code redemption atomically.
     * <p>
     * This state is internal and never appears in an OAuth response. It binds the nonce and authentication event to the
     * exact code from which the token endpoint later issues the ID Token and UserInfo-capable token state.
     * </p>
     *
     * @param nonce                      nonce received in the Authentication Request
     * @param authenticatedAt            instant at which the external authentication event occurred
     * @param authenticationContextClass optional Authentication Context Class Reference
     * @param authenticationMethods      ordered Authentication Methods References
     * @param sessionKey                 stable root Session key represented by the eventual {@code sid} claim
     * @param requestedClaims            optional OIDC claims request object
     * @param subject                    optional final public or pairwise wire subject
     */
    public record OpenIdBinding(Optional<String> nonce, Instant authenticatedAt,
            Optional<String> authenticationContextClass, List<String> authenticationMethods, Session.Key sessionKey,
            Optional<JsonValue.ObjectValue> requestedClaims, Optional<String> subject) implements Serializable {

        /**
         * Validates and freezes one authorization-code-bound OpenID Connect context.
         *
         * @param nonce                      optional non-empty opaque nonce copied from the Authentication Request
         * @param authenticatedAt            authentication event instant
         * @param authenticationContextClass optional StringOrURI ACR
         * @param authenticationMethods      ordered, unique StringOrURI AMR values
         * @param sessionKey                 stable active-session key
         * @param requestedClaims            optional detached OIDC claims request
         * @param subject                    optional final public or pairwise wire subject
         * @throws IllegalArgumentException if a component is missing or a registered value is invalid
         */
        public OpenIdBinding {
            Assert.notNull(nonce, "OpenID Connect authorization nonce container must not be null");
            final String nonceValue = nonce.getOrNull();
            if (nonceValue != null) {
                Assert.notEmpty(nonceValue, "OpenID Connect authorization nonce must not be empty when present");
            }
            nonce = Optional.ofNullable(nonceValue);
            Assert.notNull(authenticatedAt, "OpenID Connect authentication time must not be null");
            Assert.notNull(
                    authenticationContextClass,
                    "OpenID Connect authentication context class container must not be null");
            final String contextClass = authenticationContextClass.getOrNull();
            if (contextClass != null) {
                validateStringOrUri(contextClass, "OpenID Connect authentication context class");
            }
            authenticationContextClass = Optional.ofNullable(contextClass);
            Assert.notNull(authenticationMethods, "OpenID Connect authentication methods must not be null");
            final LinkedHashSet<String> unique = new LinkedHashSet<>(authenticationMethods.size());
            for (String method : authenticationMethods) {
                validateStringOrUri(method, "OpenID Connect authentication method");
                Assert.isTrue(unique.add(method), "OpenID Connect authentication methods must not contain duplicates");
            }
            authenticationMethods = List.copyOf(unique);
            Assert.notNull(sessionKey, "OpenID Connect Session key must not be null");
            Assert.notNull(requestedClaims, "OpenID Connect requested claims container must not be null");
            final JsonValue.ObjectValue claims = requestedClaims.getOrNull();
            requestedClaims = claims == null ? Optional.empty()
                    : Optional.of(new JsonValue.ObjectValue(claims.values()));
            Assert.notNull(subject, "OpenID Connect subject container must not be null");
            final String subjectValue = subject.getOrNull();
            subject = subjectValue == null ? Optional.empty()
                    : Optional.of(Assert.notBlank(subjectValue, "OpenID Connect wire subject must not be blank"));
        }

        /**
         * Validates a non-blank JWT StringOrURI without rewriting its lexical value.
         *
         * @param value candidate value
         * @param label safe semantic label used in diagnostics
         * @throws IllegalArgumentException if the value is blank or has invalid URI syntax when it contains a colon
         */
        private static void validateStringOrUri(final String value, final String label) {
            Assert.notBlank(value, label + " must not be blank");
            if (!value.contains(Symbol.COLON)) {
                return;
            }
            try {
                new URI(value);
            } catch (URISyntaxException exception) {
                throw new IllegalArgumentException(label + " must satisfy JWT StringOrURI syntax", exception);
            }
        }

        /**
         * Returns a binding completed with its final public or pairwise wire subject.
         *
         * @param value validated final wire subject
         * @return immutable binding containing the final subject
         */
        public OpenIdBinding withSubject(final String value) {
            return new OpenIdBinding(nonce, authenticatedAt, authenticationContextClass, authenticationMethods,
                    sessionKey, requestedClaims, Optional.of(Assert.notBlank(value, "Wire subject must not be blank")));
        }

    }

}
