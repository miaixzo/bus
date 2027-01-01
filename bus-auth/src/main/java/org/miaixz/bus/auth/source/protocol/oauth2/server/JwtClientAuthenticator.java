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

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import org.miaixz.bus.auth.*;
import org.miaixz.bus.auth.guard.verify.AlgorithmGuard;
import org.miaixz.bus.auth.guard.verify.IssuerValidator;
import org.miaixz.bus.auth.guard.verify.ReplayGuard;
import org.miaixz.bus.auth.guard.verify.TimeGuard;
import org.miaixz.bus.auth.resolver.ConsumerMetadata;
import org.miaixz.bus.auth.resolver.FederationMetadata;
import org.miaixz.bus.auth.resolver.KeyMaterial;
import org.miaixz.bus.auth.shared.jose.JoseHeader;
import org.miaixz.bus.auth.shared.jose.JwaAlgorithm;
import org.miaixz.bus.auth.shared.jose.JwsService;
import org.miaixz.bus.auth.shared.jwt.JwtClaims;
import org.miaixz.bus.auth.source.SourceServices;
import org.miaixz.bus.auth.source.protocol.oauth2.ClientAuthenticationMethod;
import org.miaixz.bus.auth.source.protocol.oauth2.GrantType;
import org.miaixz.bus.auth.worker.loader.FederationLoader;
import org.miaixz.bus.auth.worker.loader.KeyLoader;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Verifies standard private-key JWT client assertions and explicitly enabled federated machine assertions.
 * <p>
 * The standard and federation profiles are selected once from verified registration coordinates and never used as
 * fallback paths. Consumer, federation, and key records remain project-owned Worker data; this service only parses,
 * verifies, validates replay, and returns request-scoped authentication facts.
 * </p>
 *
 * @author Kimi Liu
 */
public class JwtClientAuthenticator {

    /**
     * Whether a standard client assertion must identify the issuer as its sole audience.
     */
    private final boolean strict;

    /**
     * Replay-cache purpose discriminator for client assertions.
     */
    private static final String ASSERTION_PURPOSE = "client-assertion";

    /**
     * Frozen OAuth authorization-server options.
     */
    private final OAuth2ServerOptions options;

    /**
     * Source-scoped project loaders and framework services.
     */
    private final SourceServices services;

    /**
     * Tenant identifier resolved from the owning Library during compilation.
     */
    private final String tenantId;

    /**
     * Exact Source identifier included in the replay authority.
     */
    private final String sourceId;

    /**
     * Token endpoint audience used for OAuth 2.0 and federated assertions. Standard OAuth 2.1 assertions use the
     * configured authorization server issuer instead.
     */
    private final String tokenAudience;

    /**
     * OAuth security rule used for bounded parsing and algorithm checks.
     */
    private final Policies.Rule rule;

    /**
     * Shared OAuth temporal validation guard.
     */
    private final TimeGuard timeGuard;

    /**
     * Shared single-use assertion replay guard.
     */
    private final ReplayGuard replayGuard;

    /**
     * Bus JOSE service used to parse and verify compact assertions.
     */
    private final JwsService jwsService;

    /**
     * Creates one Source-scoped JWT client assertion verifier.
     *
     * @param tenantId tenant identifier resolved from the owning Library
     * @param options  frozen OAuth authorization server options
     * @param services capability-limited Source services
     */
    public JwtClientAuthenticator(final String tenantId, final OAuth2ServerOptions options,
            final SourceServices services) {
        this(tenantId, options, services, false);
    }

    /**
     * Creates the JWT verifier for standard client assertions and any independently enabled federation.
     *
     * @param tenantId tenant identifier from the owning Library
     * @param options  validated options for this Source
     * @param services capability-limited services for this Source
     * @param strict   {@code true} for OAuth 2.1, {@code false} for the existing OAuth 2.0 contract
     * @throws IllegalArgumentException if a required identifier is blank or a collaborator is {@code null}
     */
    public JwtClientAuthenticator(final String tenantId, final OAuth2ServerOptions options,
            final SourceServices services, final boolean strict) {
        this.strict = strict;
        this.tenantId = Assert.notBlank(tenantId, "OAuth 2.x owning Library tenant id must not be blank");
        this.options = Assert.notNull(options, "OAuth 2.x JWT client options must not be null");
        this.services = Assert.notNull(services, "OAuth 2.x JWT client services must not be null");
        this.sourceId = services.entry().resource().getId();
        this.tokenAudience = options.tokenEndpoint()
                .orElseThrow(
                        () -> new ValidateException("OAuth 2.x JWT client authentication requires a token endpoint"))
                .url().toString();
        this.rule = services.policies().require(Protocol.OAUTH2);
        this.timeGuard = new TimeGuard(FabricX.clock(),
                services.policies().require(Protocol.OAUTH2).maximumClockSkew());
        this.replayGuard = new ReplayGuard(services.replayCache());
        this.jwsService = new JwsService(new AlgorithmGuard(), rule.algorithms());
    }

    /**
     * Verifies one client assertion under exactly one selected trust profile. Standard OAuth 2.1 authentication
     * requires exactly one audience equal to the configured issuer. The OAuth 2.0 and federated profiles keep the token
     * endpoint audience. Successful verification also registers the assertion identifier for replay detection.
     *
     * @param consumer       already parsed immutable consumer snapshot
     * @param requestedGrant requested token grant
     * @param compact        three-segment compact assertion
     * @param context        immutable invocation context
     * @param timeout        shared operation timeout
     * @return verified standard or federated client authentication
     */
    public CompletionStage<Outcome<ClientAuthentication>> authenticate(
            final ConsumerMetadata consumer,
            final GrantType requestedGrant,
            final String compact,
            final Context context,
            final Timeout timeout) {
        Assert.notNull(consumer, "OAuth 2.x JWT consumer must not be null");
        Assert.notNull(requestedGrant, "OAuth 2.x JWT requested grant must not be null");
        Assert.notNull(context, "OAuth 2.x JWT client context must not be null");
        Assert.notNull(timeout, "OAuth 2.x JWT client timeout must not be null");
        final Assertion assertion;
        try {
            assertion = parse(compact, timeout);
        } catch (RuntimeException exception) {
            return completed(Outcome.rejected(failure(false, "OAuth 2.x client assertion is invalid")));
        }
        final boolean standard = consumer.id().equals(assertion.issuer()) && consumer.id().equals(assertion.subject())
                && consumer.clientAssertionKeyId().isPresent();
        final var audiences = assertion.claims().audiences();
        if (standard && strict) {
            if (!signingAlgorithm(JwaAlgorithm.of(assertion.algorithm()))) {
                return completed(Outcome.rejected(failure(false, "Unsupported private-key signing algorithm")));
            }
            try {
                if (audiences.size() != 1) {
                    throw new ValidateException("Expected one issuer audience");
                }
                new IssuerValidator().validate(options.issuer(), audiences.getFirst());
            } catch (RuntimeException invalid) {
                return completed(Outcome.rejected(failure(false, "OAuth client assertion issuer audience is invalid")));
            }
        } else if (!audiences.contains(tokenAudience)) {
            return completed(Outcome.rejected(failure(false, "OAuth client assertion audience is invalid")));
        }
        if (standard) {
            if (!options.tokenEndpointAuthMethodsSupported().contains(ClientAuthenticationMethod.PRIVATE_KEY_JWT)
                    || !consumer.authenticationMethods().contains(Endpoint.Authentication.PRIVATE_KEY_JWT)) {
                return completed(Outcome.rejected(failure(false, "OAuth 2.x private-key JWT is not registered")));
            }
            final String configuredKey = consumer.clientAssertionKeyId().getOrNull();
            if (assertion.keyId() == null || !configuredKey.equals(assertion.keyId())) {
                return completed(Outcome.rejected(failure(false, "OAuth 2.x client assertion key is invalid")));
            }
            return resolveKey(consumer, assertion, configuredKey, null, context, timeout);
        }
        if (!options.federatedJwtEnabled() || !GrantType.CLIENT_CREDENTIALS.equals(requestedGrant)) {
            return completed(Outcome.rejected(failure(false, "OAuth 2.x federated client assertion is disabled")));
        }
        if (assertion.keyId() == null) {
            return completed(Outcome.rejected(failure(false, "OAuth 2.x federated assertion requires a key id")));
        }
        return resolveFederation(consumer, assertion, context, timeout);
    }

    /**
     * Uses the registered JWS mapping for both authentication and discovery, excluding shared secrets.
     *
     * @param algorithm registered JOSE algorithm to examine
     * @return {@code true} for a supported asymmetric signature algorithm
     */
    public static boolean signingAlgorithm(final JwaAlgorithm algorithm) {
        final var registration = algorithm.registration().getOrNull();
        return registration != null && registration.kind() == JwaAlgorithm.Kind.SIGNATURE
                && registration.coreAlgorithm().isPresent()
                && !registration.keyTypes().equals(JwaAlgorithm.HS256.registration().getOrNull().keyTypes());
    }

    /**
     * Wraps an outcome in an already completed stage.
     *
     * @param <T>     outcome value type
     * @param outcome outcome to expose
     * @return completed outcome stage
     */
    private static <T> CompletionStage<Outcome<T>> completed(final Outcome<T> outcome) {
        return CompletableFuture.completedFuture(outcome);
    }

    /**
     * Creates a safe assertion rejection or operational failure.
     *
     * @param operational whether the failure belongs to an unavailable dependency
     * @param description safe failure description
     * @return immutable failure value
     */
    private static Outcome.Failure failure(final boolean operational, final String description) {
        return new Outcome.Failure(operational ? ErrorCode._500 : ErrorCode._401, description,
                new JsonValue.ObjectValue(Map.of()));
    }

    /**
     * Parses a bounded assertion and checks its time window. The caller must still validate the audience, bind the
     * registered key, verify the signature and register the replay identifier.
     *
     * @param compact compact client assertion
     * @param timeout shared operation timeout
     * @return parsed claims awaiting client binding and signature verification
     * @throws ValidateException if the assertion exceeds the size limit, uses a disallowed algorithm or lacks a
     *                           required claim
     */
    private Assertion parse(final String compact, final Timeout timeout) {
        Assert.notBlank(compact, "OAuth 2.x client assertion must not be blank");
        if (compact.getBytes(Charset.UTF_8).length > rule.maximumMessageBytes()) {
            throw new ValidateException("OAuth 2.x client assertion exceeds the configured size limit");
        }
        final JwsService.Jws parsed = jwsService.parseCompact(compact, Set.of());
        final JwsService.Signature signature = parsed.signatures().getFirst();
        final JoseHeader header = signature.header();
        if (!rule.algorithms().contains(header.algorithm())) {
            throw new ValidateException("OAuth 2.x client assertion algorithm is not allowed");
        }
        final JsonValue decoded = strict ? JsonKit.readValue(parsed.payload(), Normal._64, true)
                : JsonKit.readValue(parsed.payload());
        if (!(decoded instanceof JsonValue.ObjectValue object)) {
            throw new ValidateException("OAuth 2.x client assertion claims must be an object");
        }
        final JwtClaims claims = new JwtClaims(object);
        final String issuer = claims.issuer()
                .orElseThrow(() -> new ValidateException("OAuth 2.x client assertion requires iss"));
        final String subject = claims.subject()
                .orElseThrow(() -> new ValidateException("OAuth 2.x client assertion requires sub"));
        final Instant issuedAt = claims.issuedAt()
                .orElseThrow(() -> new ValidateException("OAuth 2.x client assertion requires iat"));
        final Instant expiresAt = claims.expiration()
                .orElseThrow(() -> new ValidateException("OAuth 2.x client assertion requires exp"));
        final String jwtId = claims.jwtId()
                .orElseThrow(() -> new ValidateException("OAuth 2.x client assertion requires jti"));
        timeGuard.validateWindow(issuedAt, claims.notBefore(), expiresAt, timeout);
        return new Assertion(parsed, header.algorithm(), header.keyId().getOrNull(), claims, issuer, subject, jwtId,
                expiresAt);
    }

    /**
     * Registers the verified assertion identifier before returning authentication facts.
     *
     * @param consumer   registered OAuth consumer
     * @param assertion  verified assertion facts
     * @param federation optional resolved federation relation
     * @param timeout    shared operation timeout
     * @return stage resolving to single-use client authentication
     */
    private CompletionStage<Outcome<ClientAuthentication>> registerReplay(
            final ConsumerMetadata consumer,
            final Assertion assertion,
            final FederationMetadata federation,
            final Timeout timeout) {
        final Instant minimum = timeout.clock().now().plus(rule.minimumReplayWindow());
        final Instant replayExpiry = assertion.expiresAt().isAfter(minimum) ? assertion.expiresAt() : minimum;
        final String authority = sourceId + Symbol.C_NUL + consumer.id() + Symbol.C_NUL + assertion.issuer();
        return replayGuard.register(
                tenantId,
                Protocol.OAUTH2,
                authority,
                ASSERTION_PURPOSE,
                assertion.jwtId(),
                replayExpiry,
                timeout).thenApply(outcome -> switch (outcome) {
                    case Outcome.Succeeded<Void> ignored -> federation == null
                            ? Outcome.succeeded(
                                    ClientAuthentication.standard(consumer, ClientAuthenticationMethod.PRIVATE_KEY_JWT))
                            : Outcome.succeeded(
                                    ClientAuthentication.federated(
                                            consumer,
                                            federation.issuer(),
                                            federation.externalSubject(),
                                            federation.subject(),
                                            assertion.claims().values()));
                    case Outcome.Rejected<Void> rejected -> Outcome
                            .rejected(failure(false, "OAuth 2.x client assertion was already used"));
                    case Outcome.Failed<Void> failed -> Outcome
                            .failed(failure(true, "OAuth 2.x client assertion replay registration failed"));
                    default -> throw new IllegalStateException("Unsupported Outcome implementation");
                });
    }

    /**
     * Resolves an explicitly registered federation relation for a machine assertion.
     *
     * @param consumer  registered OAuth consumer
     * @param assertion validated assertion facts
     * @param context   immutable invocation context
     * @param timeout   shared operation timeout
     * @return stage resolving to verified authentication or a safe failure
     */
    private CompletionStage<Outcome<ClientAuthentication>> resolveFederation(
            final ConsumerMetadata consumer,
            final Assertion assertion,
            final Context context,
            final Timeout timeout) {
        final CompletionStage<Outcome<FederationLoader.Record>> loading;
        try {
            loading = services.federationLoader().load(
                    new FederationLoader.Request(services.entry(), consumer.id(), assertion.issuer(),
                            assertion.subject()),
                    context,
                    timeout);
        } catch (RuntimeException exception) {
            return completed(Outcome.failed(failure(true, "OAuth 2.x federation loading failed")));
        }
        return loading.handle((outcome, thrown) -> thrown == null ? outcome : null).thenCompose(outcome -> {
            if (!(outcome instanceof Outcome.Succeeded<FederationLoader.Record> success)) {
                return completed(
                        outcome instanceof Outcome.Failed<FederationLoader.Record>
                                ? Outcome.failed(failure(true, "OAuth 2.x federation loading failed"))
                                : Outcome.rejected(failure(false, "OAuth 2.x federation relation is unavailable")));
            }
            final FederationMetadata federation;
            try {
                federation = services.federationParser().parse(
                        services.entry(),
                        consumer.id(),
                        assertion.issuer(),
                        assertion.subject(),
                        success.value());
            } catch (RuntimeException exception) {
                return completed(Outcome.failed(failure(true, "OAuth 2.x federation data is invalid")));
            }
            return resolveKey(consumer, assertion, assertion.keyId(), federation, context, timeout);
        });
    }

    /**
     * Loads the exact verification key and verifies the assertion signature.
     *
     * @param consumer   registered OAuth consumer
     * @param assertion  validated assertion facts
     * @param keyId      exact registered verification key identifier
     * @param federation optional resolved federation relation
     * @param context    immutable invocation context
     * @param timeout    shared operation timeout
     * @return stage resolving to verified authentication or a safe failure
     */
    private CompletionStage<Outcome<ClientAuthentication>> resolveKey(
            final ConsumerMetadata consumer,
            final Assertion assertion,
            final String keyId,
            final FederationMetadata federation,
            final Context context,
            final Timeout timeout) {
        final String issuer = federation == null ? consumer.id() : assertion.issuer();
        final KeyLoader.Request request = new KeyLoader.Request(services.entry(), issuer, Optional.of(keyId),
                Builder.SIGNATURE, assertion.algorithm(), timeout.clock().now());
        final CompletionStage<Outcome<KeyLoader.Record>> loading;
        try {
            loading = services.keyLoader().load(request, context, timeout);
        } catch (RuntimeException exception) {
            return completed(Outcome.failed(failure(true, "OAuth 2.x assertion key loading failed")));
        }
        return loading.handle((outcome, thrown) -> thrown == null ? outcome : null).thenCompose(outcome -> {
            if (!(outcome instanceof Outcome.Succeeded<KeyLoader.Record> success)) {
                return completed(
                        outcome instanceof Outcome.Failed<KeyLoader.Record>
                                ? Outcome.failed(failure(true, "OAuth 2.x assertion key loading failed"))
                                : Outcome.rejected(failure(false, "OAuth 2.x assertion key is unavailable")));
            }
            final KeyMaterial material;
            try {
                material = services.keyParser().parse(services.entry(), request, success.value());
                final JwsService.Signature signature = assertion.jws().signatures().getFirst();
                jwsService.verify(signature, assertion.jws().payload(), material.key(), Set.of());
            } catch (RuntimeException exception) {
                return completed(Outcome.rejected(failure(false, "OAuth 2.x client assertion signature is invalid")));
            }
            return registerReplay(consumer, assertion, federation, timeout);
        });
    }

    /**
     * Retains bounded parsed assertion facts until exact-key verification completes.
     *
     * @param jws       parsed compact JWS
     * @param algorithm asserted signing algorithm
     * @param keyId     selected verification key identifier
     * @param claims    parsed bounded JWT claims
     * @param issuer    claimed issuer used to select the verification key
     * @param subject   claimed subject used to identify the client or federation
     * @param jwtId     assertion identifier to register after signature verification
     * @param expiresAt expiration instant checked against the permitted time window
     */
    private record Assertion(JwsService.Jws jws, String algorithm, String keyId, JwtClaims claims, String issuer,
            String subject, String jwtId, Instant expiresAt) {

    }

}
