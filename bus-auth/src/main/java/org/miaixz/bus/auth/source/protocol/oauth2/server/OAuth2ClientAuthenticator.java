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

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

import org.miaixz.bus.auth.Builder;
import org.miaixz.bus.auth.Context;
import org.miaixz.bus.auth.Endpoint;
import org.miaixz.bus.auth.FabricX.Request;
import org.miaixz.bus.auth.Outcome;
import org.miaixz.bus.auth.Timeout;
import org.miaixz.bus.auth.codec.FormCodec;
import org.miaixz.bus.auth.codec.HeaderCodec;
import org.miaixz.bus.auth.codec.NameValue;
import org.miaixz.bus.auth.resolver.ConsumerMetadata;
import org.miaixz.bus.auth.shared.SecretLease;
import org.miaixz.bus.auth.source.SourceServices;
import org.miaixz.bus.auth.source.protocol.oauth2.ClientAuthenticationMethod;
import org.miaixz.bus.auth.source.protocol.oauth2.GrantType;
import org.miaixz.bus.auth.source.protocol.oauth2.OAuth2;
import org.miaixz.bus.auth.source.protocol.oauth2.OAuth2ErrorCode;
import org.miaixz.bus.auth.source.protocol.oauth2.codec.TokenRequestDecoder;
import org.miaixz.bus.auth.worker.loader.ConsumerLoader;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ProtocolException;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Authenticates the OAuth 2.x client evidence carried by one Fabric HTTP endpoint request.
 * <p>
 * The implementation selects RFC 6749 {@code none}, {@code client_secret_basic}, {@code client_secret_post}, or one JWT
 * assertion path from the request shape and endpoint policy. Secret verification remains project-owned through
 * {@code ConsumerVerifier}; standard {@code private_key_jwt} and explicitly enabled federated assertions delegate to
 * {@link JwtClientAuthenticator}. Duplicate rejection, single-profile selection, and evidence lifetime remain framework
 * responsibilities.
 * </p>
 *
 * @author Kimi Liu
 */
public class OAuth2ClientAuthenticator implements ClientAuthenticator<Request> {

    /**
     * Configured endpoint and its accepted client-authentication methods.
     */
    private final Endpoint endpoint;

    /**
     * Source-scoped project loaders and framework parsers.
     */
    private final SourceServices services;

    /**
     * Strict application/x-www-form-urlencoded codec.
     */
    private final FormCodec formCodec;

    /**
     * Optional token-endpoint JWT assertion verifier.
     */
    private final JwtClientAuthenticator jwtAuthenticator;

    /**
     * Whether the endpoint authenticates a control request that has no token grant.
     */
    private final boolean control;

    /**
     * Whether to enforce OAuth 2.1 authentication syntax and a single registered method.
     */
    private final boolean strict;

    /**
     * Creates an authenticator for one exact configured endpoint.
     *
     * @param endpoint configured OAuth endpoint and its accepted methods
     * @param services capability-limited Source services
     */
    public OAuth2ClientAuthenticator(final Endpoint endpoint, final SourceServices services) {
        this(endpoint, services, false);
    }

    /**
     * Control endpoints authenticate credentials without inventing a token grant.
     *
     * @param endpoint endpoint whose registered authentication methods apply
     * @param services capability-limited services for this Source
     * @param control  whether this is an OAuth 2.1 introspection or revocation request without a token grant
     * @throws IllegalArgumentException if a required collaborator is {@code null}
     */
    public OAuth2ClientAuthenticator(final Endpoint endpoint, final SourceServices services, final boolean control) {
        this(endpoint, services, null, control, control);
    }

    /**
     * Creates the token-endpoint authenticator with standard and federated JWT assertion support.
     *
     * @param tenantId tenant identifier resolved from the owning Library
     * @param options  frozen OAuth authorization server options
     * @param services capability-limited Source services
     */
    public OAuth2ClientAuthenticator(final String tenantId, final OAuth2ServerOptions options,
            final SourceServices services) {
        this(tenantId, options, services, false);
    }

    /**
     * Uses issuer-bound authentication only for an opted-in source.
     *
     * @param tenantId tenant identifier from the owning Library
     * @param options  validated options for this Source
     * @param services capability-limited services for this Source
     * @param strict   {@code true} for OAuth 2.1, {@code false} for the existing OAuth 2.0 contract
     * @throws IllegalArgumentException if a required identifier is blank or a collaborator is {@code null}
     */
    public OAuth2ClientAuthenticator(final String tenantId, final OAuth2ServerOptions options,
            final SourceServices services, final boolean strict) {
        this(Assert.notNull(options, "OAuth 2.x client options must not be null").tokenEndpoint().getOrNull(), services,
                jwt(tenantId, options, services, strict), false, strict);
    }

    /**
     * Creates an authenticator with an optional JWT assertion verifier.
     *
     * @param endpoint         configured OAuth endpoint and its accepted methods
     * @param services         capability-limited Source services
     * @param jwtAuthenticator optional token-endpoint JWT verifier
     * @param control          whether this is an OAuth 2.1 introspection or revocation request without a token grant
     * @param strict           {@code true} for OAuth 2.1, {@code false} for the existing OAuth 2.0 contract
     */
    private OAuth2ClientAuthenticator(final Endpoint endpoint, final SourceServices services,
            final JwtClientAuthenticator jwtAuthenticator, final boolean control, final boolean strict) {
        this.strict = strict;
        this.control = control;
        this.endpoint = Assert.notNull(endpoint, "OAuth 2.x authenticated endpoint must not be null");
        this.services = Assert.notNull(services, "OAuth 2.x client authentication services must not be null");
        this.formCodec = new FormCodec();
        this.jwtAuthenticator = jwtAuthenticator;
    }

    /**
     * Authenticates one request using only methods declared by its configured endpoint.
     *
     * @param request OAuth 2.x client-authentication request
     * @param context trusted invocation context
     * @param timeout authentication deadline
     * @return asynchronous authenticated-client outcome
     */
    @Override
    public CompletionStage<Outcome<ClientAuthentication>> authenticate(
            final Request request,
            final Context context,
            final Timeout timeout) {
        return authenticate(request, context, timeout, null);
    }

    /**
     * Authenticates from the same effective fields used by the grant decoder without copying secret values into
     * extensions.
     *
     * @param request originating HTTP request
     * @param context invocation context for this request
     * @param timeout shared operation deadline and clock
     * @param fields  immutable OAuth 2.1 token fields, or {@code null} for independent endpoint decoding
     * @return the asynchronous authentication decision after closing any borrowed secret
     */
    CompletionStage<Outcome<ClientAuthentication>> authenticate(
            final Request request,
            final Context context,
            final Timeout timeout,
            final Map<String, List<String>> fields) {
        Assert.notNull(request, "OAuth 2.x client authentication request must not be null");
        Assert.notNull(context, "OAuth 2.x client authentication context must not be null");
        Assert.notNull(timeout, "OAuth 2.x client authentication timeout must not be null");
        if (timeout.expired()) {
            return completed(Outcome.failed(failure(true, "OAuth 2.x client authentication timeout expired")));
        }
        final Evidence evidence;
        try {
            evidence = evidence(request, fields);
            if (!endpoint.authentication().contains(evidence.method())
                    && !(Endpoint.Authentication.PRIVATE_KEY_JWT.equals(evidence.method())
                            && jwtAuthenticator != null)) {
                evidence.close();
                return completed(
                        Outcome.rejected(failure(false, "OAuth 2.x client authentication method is disabled")));
            }
        } catch (RuntimeException cause) {
            if (strict && cause instanceof ProtocolException) {
                return completed(
                        Outcome.rejected(
                                new Outcome.Failure(ErrorCode._400, "Invalid OAuth credentials",
                                        new JsonValue.ObjectValue(Map.of(
                                                Builder.OAUTH_ERROR,
                                                new JsonValue.StringValue(OAuth2ErrorCode.INVALID_REQUEST.value()))))));
            }
            return completed(Outcome.rejected(failure(false, "OAuth 2.x client authentication evidence is invalid")));
        }
        return load(evidence, context, timeout).whenComplete((ignored, cause) -> evidence.close());
    }

    /**
     * Decodes and validates one client_secret_basic Authorization value.
     *
     * @param authorization complete Authorization header value
     * @param grantType     requested token grant, or {@code null} at a control endpoint
     * @return caller-owned client evidence
     * @throws ValidateException if the header, encoding or credential pair is invalid
     */
    private Evidence basic(final String authorization, final GrantType grantType) {
        final String encoded;
        if (strict) {
            encoded = new HeaderCodec().token68(authorization, Http.Auth.BASIC);
        } else {
            final String prefix = Http.Auth.BASIC + Symbol.SPACE;
            if (!authorization.regionMatches(true, 0, prefix, 0, prefix.length())) {
                throw new ValidateException("OAuth 2.x client authorization scheme is unsupported");
            }
            encoded = authorization.substring(prefix.length());
        }
        final byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException cause) {
            throw new ValidateException("OAuth 2.x Basic credentials are malformed", cause);
        }
        try {
            final String credentials;
            try {
                credentials = Charset.newDecoder(Charset.UTF_8, CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes))
                        .toString();
            } catch (CharacterCodingException cause) {
                throw new ValidateException("OAuth 2.x Basic credentials are not valid UTF-8", cause);
            }
            final int separator = credentials.indexOf(Symbol.C_COLON);
            if (separator <= 0) {
                throw new ValidateException("OAuth 2.x Basic credentials require client id and secret");
            }
            final String clientId = decoded(credentials.substring(0, separator));
            final char[] secret = decoded(credentials.substring(separator + 1)).toCharArray();
            if (clientId.isEmpty() || secret.length == 0) {
                Arrays.fill(secret, Symbol.C_NUL);
                throw new ValidateException("OAuth 2.x Basic credentials require client id and secret");
            }
            return new Evidence(clientId, secret, null, Endpoint.Authentication.CLIENT_SECRET_BASIC, grantType);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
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
     * Applies RFC 6749 form decoding to one Basic credential component.
     *
     * @param value encoded credential component
     * @return decoded component
     * @throws ValidateException if the component is not exactly one form-encoded value
     */
    private String decoded(final String value) {
        final byte[] encoded = (Symbol.EQUAL + value).getBytes(Charset.UTF_8);
        try {
            final List<NameValue> parameters = formCodec.decode(encoded);
            if (parameters.size() != 1 || !parameters.getFirst().name().isEmpty()) {
                throw new ValidateException("OAuth 2.x Basic credential contains invalid form encoding");
            }
            return parameters.getFirst().value();
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    /**
     * Selects exactly one supported client-authentication evidence source.
     *
     * @param request endpoint request
     * @param fields  effective token fields, or {@code null} to read the endpoint form
     * @return validated caller-owned evidence
     * @throws ProtocolException if Authorization headers repeat or client authentication methods conflict
     * @throws ValidateException if credentials are missing or malformed
     */
    private Evidence evidence(final Request request, final Map<String, List<String>> fields) {
        final List<String> authorization = request.headers().values(Http.Header.AUTHORIZATION);
        if (authorization.size() > 1) {
            throw new ProtocolException(OAuth2ErrorCode.INVALID_REQUEST.value(), "Repeated Authorization header");
        }
        final Function<String, String> values = fields == null ? form(request)
                : name -> OAuth2.Parameters.single(fields, name);
        final String grant = values.apply(OAuth2.Parameters.GRANT_TYPE);
        if (!control && (grant == null || grant.isEmpty())) {
            throw new ValidateException("OAuth 2.x client authentication requires grant_type");
        }
        final GrantType grantType = control ? null : new GrantType(grant);
        final String clientId = values.apply(OAuth2.Parameters.CLIENT_ID);
        final String clientSecret = values.apply(OAuth2.Parameters.CLIENT_SECRET);
        final String assertion = values.apply(OAuth2.Parameters.CLIENT_ASSERTION);
        final String assertionType = values.apply(OAuth2.Parameters.CLIENT_ASSERTION_TYPE);
        final boolean jwt = assertion != null || assertionType != null;
        if (!authorization.isEmpty() && (clientId != null || clientSecret != null || jwt)
                || jwt && clientSecret != null) {
            throw new ProtocolException(OAuth2ErrorCode.INVALID_REQUEST.value(),
                    "Conflicting OAuth authentication methods");
        }
        if (jwt) {
            if (clientId == null || clientId.isEmpty() || assertion == null || assertion.isEmpty()
                    || !OAuth2.Parameters.JWT_BEARER_ASSERTION_TYPE.equals(assertionType)) {
                throw new ValidateException("OAuth 2.x JWT client assertion evidence is invalid");
            }
            return new Evidence(clientId, null, assertion, Endpoint.Authentication.PRIVATE_KEY_JWT, grantType);
        }
        if (!authorization.isEmpty()) {
            return basic(authorization.getFirst(), grantType);
        }
        if (clientSecret != null) {
            if (clientId == null || clientId.isEmpty() || clientSecret.isEmpty()) {
                throw new ValidateException("OAuth 2.x form credentials require client id and secret");
            }
            return new Evidence(clientId, clientSecret.toCharArray(), null, Endpoint.Authentication.CLIENT_SECRET_POST,
                    grantType);
        }
        if (clientId == null || clientId.isEmpty()) {
            throw new ValidateException("OAuth 2.x public client request requires client_id");
        }
        return new Evidence(clientId, null, null, Endpoint.Authentication.NONE, grantType);
    }

    /**
     * Creates a safe client-authentication rejection or operational failure.
     *
     * @param operational whether the failure belongs to an unavailable dependency
     * @param description safe failure description
     * @return immutable failure value
     */
    private static Outcome.Failure failure(final boolean operational, final String description) {
        Map<String, JsonValue> details = operational ? Map.of()
                : Map.of(Builder.OAUTH_ERROR, new JsonValue.StringValue(OAuth2ErrorCode.INVALID_CLIENT.value()));
        return new Outcome.Failure(operational ? ErrorCode._500 : ErrorCode._401, description,
                new JsonValue.ObjectValue(details));
    }

    /**
     * Reads the bounded form for an endpoint that does not share token decoder output. Control requests expose only
     * authentication fields and check their cardinality before treating empty values as absent.
     *
     * @param request buffered endpoint request
     * @return lookup of client authentication fields by their decoded names
     * @throws ValidateException if the form cannot be buffered safely or repeats a single-valued field
     */
    private Function<String, String> form(final Request request) {
        if (!request.body().repeatable() || request.body().length() < 0L
                || request.body().length() > TokenRequestDecoder.MAXIMUM_FORM_BYTES) {
            throw new ValidateException("OAuth 2.x client authentication requires a bounded buffered form");
        }
        final List<NameValue> pairs = formCodec.decode(request.body().bytes(TokenRequestDecoder.MAXIMUM_FORM_BYTES));
        if (control) {
            final var fields = OAuth2.Parameters.group(
                    pairs,
                    name -> OAuth2.Parameters.credential(name) || OAuth2.Parameters.CLIENT_ID.equals(name));
            return name -> OAuth2.Parameters.single(fields, name);
        }
        final Map<String, String> values = new LinkedHashMap<>();
        for (NameValue parameter : pairs) {
            if (values.putIfAbsent(parameter.name(), parameter.value()) != null) {
                throw new ValidateException("OAuth 2.x client authentication parameters must not be repeated");
            }
        }
        return values::get;
    }

    /**
     * Creates a JWT verifier only when one configured authentication profile requires it.
     *
     * @param tenantId tenant identifier resolved from the owning Library
     * @param options  frozen OAuth authorization server options
     * @param services capability-limited Source services
     * @param strict   {@code true} for OAuth 2.1, {@code false} for the existing OAuth 2.0 contract
     * @return configured verifier or {@code null} when JWT authentication is disabled
     */
    private static JwtClientAuthenticator jwt(
            final String tenantId,
            final OAuth2ServerOptions options,
            final SourceServices services,
            final boolean strict) {
        final String tenant = Assert.notBlank(tenantId, "OAuth 2.x owning Library tenant id must not be blank");
        return options.federatedJwtEnabled()
                || options.tokenEndpointAuthMethodsSupported().contains(ClientAuthenticationMethod.PRIVATE_KEY_JWT)
                        ? new JwtClientAuthenticator(tenant, options, services, strict)
                        : null;
    }

    /**
     * Loads the exact registered consumer identified by client evidence.
     *
     * @param evidence validated client evidence
     * @param context  invocation context
     * @param timeout  operation timeout
     * @return authenticated consumer outcome stage
     */
    private CompletionStage<Outcome<ClientAuthentication>> load(
            final Evidence evidence,
            final Context context,
            final Timeout timeout) {
        final CompletionStage<Outcome<ConsumerLoader.Record>> loading;
        try {
            loading = services.consumerLoader()
                    .load(new ConsumerLoader.Request(services.entry(), evidence.clientId()), context, timeout);
        } catch (RuntimeException cause) {
            return completed(Outcome.failed(failure(true, "OAuth 2.x consumer loading failed")));
        }
        if (loading == null) {
            return completed(Outcome.failed(failure(true, "OAuth 2.x consumer loader returned no stage")));
        }
        return loading.handle((outcome, cause) -> cause == null ? outcome : null).thenCompose(outcome -> {
            if (outcome == null) {
                return completed(Outcome.failed(failure(true, "OAuth 2.x consumer loading failed")));
            }
            return switch (outcome) {
                case Outcome.Succeeded<ConsumerLoader.Record> success -> verify(
                        evidence,
                        success.value(),
                        context,
                        timeout);
                case Outcome.Rejected<ConsumerLoader.Record> ignored -> completed(
                        Outcome.rejected(failure(false, "OAuth 2.x client authentication failed")));
                case Outcome.Failed<ConsumerLoader.Record> ignored -> completed(
                        Outcome.failed(failure(true, "OAuth 2.x consumer loading failed")));
                default -> throw new IllegalStateException("Unsupported Outcome implementation");
            };
        });
    }

    /**
     * Parses consumer metadata and verifies public or confidential client evidence.
     *
     * @param evidence validated client evidence
     * @param record   project-loaded consumer record
     * @param context  invocation context
     * @param timeout  operation timeout
     * @return authenticated consumer outcome stage
     */
    private CompletionStage<Outcome<ClientAuthentication>> verify(
            final Evidence evidence,
            final ConsumerLoader.Record record,
            final Context context,
            final Timeout timeout) {
        final ConsumerMetadata consumer;
        try {
            consumer = services.consumerParser().parse(services.entry(), evidence.clientId(), record);
        } catch (RuntimeException cause) {
            return completed(Outcome.failed(failure(true, "OAuth 2.x consumer data is invalid")));
        }
        final ClientAuthenticationMethod method = new ClientAuthenticationMethod(evidence.method().value());
        if (!OAuth2.ClientMetadata.validAuthenticationRegistration(consumer, strict)) {
            if (strict) {
                return completed(
                        Outcome.rejected(failure(false, "OAuth client authentication registration is invalid")));
            }
            return completed(Outcome.failed(failure(true, "OAuth 2.x consumer authentication data is invalid")));
        }
        if (!consumer.authenticationMethods().contains(evidence.method())) {
            return completed(Outcome.rejected(failure(false, "OAuth 2.x client authentication failed")));
        }
        if (Endpoint.Authentication.NONE.equals(evidence.method())) {
            return completed(Outcome.succeeded(ClientAuthentication.standard(consumer, method)));
        }
        if (Endpoint.Authentication.PRIVATE_KEY_JWT.equals(evidence.method())) {
            return jwtAuthenticator == null
                    ? completed(Outcome.rejected(failure(false, "OAuth 2.x JWT client authentication is disabled")))
                    : jwtAuthenticator
                            .authenticate(consumer, evidence.grantType(), evidence.assertion(), context, timeout);
        }
        final CompletionStage<Outcome<Void>> verification;
        final SecretLease lease = new SecretLease(evidence.secret());
        try {
            verification = services.consumerVerifier()
                    .verify(services.entry(), consumer.id(), evidence.method(), lease, context, timeout);
        } catch (RuntimeException cause) {
            return completed(Outcome.failed(failure(true, "OAuth 2.x client verification failed")));
        } finally {
            lease.close();
        }
        if (verification == null) {
            return completed(Outcome.failed(failure(true, "OAuth 2.x client verifier returned no stage")));
        }
        return verification.handle((outcome, cause) -> cause == null ? outcome : null).thenApply(outcome -> {
            if (outcome instanceof Outcome.Succeeded<Void>) {
                return Outcome.succeeded(ClientAuthentication.standard(consumer, method));
            }
            return outcome instanceof Outcome.Failed<Void>
                    ? Outcome.failed(failure(true, "OAuth 2.x client verification failed"))
                    : Outcome.rejected(failure(false, "OAuth 2.x client authentication failed"));
        });
    }

    /**
     * Holds one selected client-authentication method and caller-owned secret material.
     *
     * @param clientId  asserted client identifier
     * @param secret    mutable client secret, or {@code null} for public clients
     * @param assertion submitted compact client assertion, or {@code null} for non-JWT methods
     * @param method    selected endpoint authentication method
     * @param grantType requested grant, or {@code null} for a control request
     */
    private record Evidence(String clientId, char[] secret, String assertion, Endpoint.Authentication method,
            GrantType grantType) implements AutoCloseable {

        /**
         * Validates that evidence shape matches the selected authentication method.
         *
         * @param clientId  asserted client identifier
         * @param secret    mutable client secret, or {@code null} for public clients
         * @param assertion submitted compact client assertion, or {@code null} for non-JWT methods
         * @param method    selected endpoint authentication method
         * @param grantType requested grant, or {@code null} for a control request
         */
        private Evidence {
            Assert.notBlank(clientId, "OAuth 2.x client identifier must not be blank");
            Assert.notNull(method, "OAuth 2.x client authentication method must not be null");
            final boolean secretMethod = Endpoint.Authentication.CLIENT_SECRET_BASIC.equals(method)
                    || Endpoint.Authentication.CLIENT_SECRET_POST.equals(method);
            final boolean assertionMethod = Endpoint.Authentication.PRIVATE_KEY_JWT.equals(method);
            if (secretMethod != (secret != null) || assertionMethod != (assertion != null)
                    || !secretMethod && !assertionMethod && (secret != null || assertion != null)) {
                throw new ValidateException("OAuth 2.x client evidence does not match its method");
            }
        }

        /**
         * Erases caller-owned secret material after authentication completes.
         */
        @Override
        public void close() {
            if (secret != null) {
                Arrays.fill(secret, Symbol.C_NUL);
            }
        }

    }

}
