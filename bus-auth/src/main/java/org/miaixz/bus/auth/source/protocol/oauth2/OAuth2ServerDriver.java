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

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import org.miaixz.bus.auth.*;
import org.miaixz.bus.auth.FabricX.Request;
import org.miaixz.bus.auth.FabricX.Response;
import org.miaixz.bus.auth.Scheme.Options;
import org.miaixz.bus.auth.guard.verify.RedirectUriValidator;
import org.miaixz.bus.auth.guard.verify.ScopeValidator;
import org.miaixz.bus.auth.guard.verify.SecretGuard;
import org.miaixz.bus.auth.shared.jose.JwaAlgorithm;
import org.miaixz.bus.auth.shared.pkce.PkceValidator;
import org.miaixz.bus.auth.source.SourceServices;
import org.miaixz.bus.auth.source.protocol.ProtocolDriver;
import org.miaixz.bus.auth.source.protocol.oauth2.codec.*;
import org.miaixz.bus.auth.source.protocol.oauth2.grant.AccessTokenIssuer;
import org.miaixz.bus.auth.source.protocol.oauth2.grant.AuthorizationCodeIssuer;
import org.miaixz.bus.auth.source.protocol.oauth2.grant.RefreshTokenRotator;
import org.miaixz.bus.auth.source.protocol.oauth2.grant.TokenMaterial;
import org.miaixz.bus.auth.source.protocol.oauth2.server.*;
import org.miaixz.bus.auth.worker.SourceWorker;
import org.miaixz.bus.auth.worker.WorkerSlots;
import org.miaixz.bus.core.Version;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Compiles one validated server-role OAuth 2.x Source configuration into typed authorization-server services.
 *
 * @author Kimi Liu
 */
public class OAuth2ServerDriver implements ProtocolDriver<OAuth2ServerOptions> {

    /**
     * Immutable OAuth 2.x authorization server scheme shared by compiled registrations.
     */
    private final OAuth2ServerScheme scheme;

    /**
     * Creates a driver with the deterministic OAuth 2.x authorization server scheme.
     */
    public OAuth2ServerDriver() {
        this.scheme = new OAuth2ServerScheme();
    }

    /**
     * Consumes typed options and assembles one endpoint-accurate OAuth 2.x server-role Source runtime.
     *
     * @param prepared one-time validated Source graph, Options and dependency declaration
     * @param services capability-limited Source services
     * @return executable immutable Source worker
     * @throws IllegalArgumentException if an argument is {@code null}
     * @throws ValidateException        if the Source routing fields do not match this driver
     */
    @Override
    public SourceWorker compile(final Prepared<OAuth2ServerOptions> prepared, final SourceServices services) {
        return compile(prepared, services, OAuth2.Options.VERSION_2_0);
    }

    /**
     * Derives the framework caches and services used by enabled OAuth server endpoints.
     *
     * @param source  Source configuration
     * @param options validated OAuth 2.x server options
     * @return exact framework dependencies
     */
    @Override
    public Dependencies dependencies(final Source source, final OAuth2ServerOptions options) {
        final Set<Dependencies.Service> dependencies = new LinkedHashSet<>(List.of(
                Dependencies.Service.AUTHORIZATION_CODE_CACHE,
                Dependencies.Service.DEVICE_CODE_CACHE,
                Dependencies.Service.AUTHORIZATION_CACHE,
                Dependencies.Service.ACCESS_TOKEN_CACHE,
                Dependencies.Service.REFRESH_TOKEN_CACHE,
                Dependencies.Service.POLICIES));
        if (options.federatedJwtEnabled()
                || options.tokenEndpointAuthMethodsSupported().contains(ClientAuthenticationMethod.PRIVATE_KEY_JWT)) {
            dependencies.add(Dependencies.Service.REPLAY_CACHE);
        }
        return new Dependencies(Set.copyOf(dependencies));
    }

    /**
     * Narrows generic Source options to OAuth 2.x server options.
     *
     * @param options generic Source options
     * @return validated OAuth 2.x server options
     */
    @Override
    public OAuth2ServerOptions require(final Options<?> options) {
        if (options instanceof OAuth2ServerOptions value) {
            return value;
        }
        throw new ValidateException("OAuth 2.x server driver requires OAuth2ServerOptions");
    }

    /**
     * Returns the OAuth 2.x server scheme bound to this driver.
     *
     * @return immutable OAuth 2.x authorization server scheme
     */
    @Override
    public OAuth2ServerScheme scheme() {
        return scheme;
    }

    /**
     * Derives only the project slots used by enabled OAuth server endpoints.
     *
     * @param source  Source configuration
     * @param options validated OAuth 2.x server options
     * @return exact project integration slots
     */
    @Override
    public WorkerSlots slots(final Source source, final OAuth2ServerOptions options) {
        WorkerSlots slots = WorkerSlots.none();
        if (options.authorizationEndpoint().isPresent()) {
            slots = slots.with(WorkerSlots.Slot.CONSUMER, WorkerSlots.Slot.CONSENT);
        }
        if (options.tokenEndpoint().isPresent()) {
            slots = slots.with(WorkerSlots.Slot.CONSUMER, WorkerSlots.Slot.RESOURCE);
        }
        if (options.introspectionEndpoint().isPresent() || options.revocationEndpoint().isPresent()
                || options.deviceAuthorizationEndpoint().isPresent()) {
            slots = slots.with(WorkerSlots.Slot.CONSUMER);
        }
        if (usesClientSecret(options.tokenEndpoint().getOrNull())
                || usesClientSecret(options.introspectionEndpoint().getOrNull())
                || usesClientSecret(options.revocationEndpoint().getOrNull())
                || usesClientSecret(options.deviceAuthorizationEndpoint().getOrNull())) {
            slots = slots.with(WorkerSlots.Slot.CONSUMER_VERIFIER);
        }
        if (options.tokenEndpointAuthMethodsSupported().contains(ClientAuthenticationMethod.PRIVATE_KEY_JWT)) {
            slots = slots.with(WorkerSlots.Slot.KEY);
        }
        if (options.federatedJwtEnabled()) {
            slots = slots.with(WorkerSlots.Slot.KEY, WorkerSlots.Slot.FEDERATION);
        }
        return slots;
    }

    /**
     * Compiles one source under its trusted OAuth version. The version is never inferred from the request.
     *
     * @param prepared validated Source graph, options, worker slots and dependencies
     * @param services capability-limited services for this Source
     * @param version  trusted protocol version, exactly {@code 2.0} or {@code 2.1}
     * @return a server worker whose handlers share the selected protocol version
     * @throws ValidateException if the version, Source graph, endpoints or required authentication capabilities are
     *                           invalid
     */
    public SourceWorker compile(
            final Prepared<OAuth2ServerOptions> prepared,
            final SourceServices services,
            final Version version) {
        final boolean strict = OAuth2.Options.strict(version);
        Assert.notNull(prepared, "OAuth 2.x authorization server preparation must not be null");
        Assert.notNull(services, "OAuth 2.x authorization server execution services must not be null");
        final Blueprint.SourceEntry entry = prepared.entry();
        final Provider provider = prepared.provider();
        final Library library = prepared.library();
        final Source source = entry.resource();
        if (!scheme().id().equals(source.getType()) || !supports(source.getProtocol())
                || !provider.getId().equals(source.getProvider_id())
                || !library.getId().equals(provider.getLibrary_id())) {
            throw new ValidateException("OAuth 2.x server driver requires a matching Source configuration");
        }
        final OAuth2ServerOptions options = prepared.options();

        final List<JwaAlgorithm> signing;
        if (strict) {
            if (options.authorizationEndpoint().isPresent() != options.grantTypesSupported()
                    .contains(GrantType.AUTHORIZATION_CODE) || options.deviceAuthorizationEndpoint().isPresent()
                    || options.grantTypesSupported().contains(GrantType.DEVICE_CODE)) {
                throw new ValidateException("OAuth endpoint and supported grants do not match the selected profile");
            }
            options.authorizationEndpoint().ifPresent(OAuth2.Parameters::validateEndpoint);
            options.authorizationServerMetadataEndpoint().ifPresent(OAuth2.Parameters::validateEndpoint);
            options.tokenEndpoint().ifPresent(endpoint -> {
                OAuth2.Parameters.validateEndpoint(endpoint);
                if (options.grantTypesSupported().contains(GrantType.CLIENT_CREDENTIALS)
                        && !options.federatedJwtEnabled() && options.tokenEndpointAuthMethodsSupported()
                                .equals(Set.of(ClientAuthenticationMethod.NONE))) {
                    throw new ValidateException("Client credentials require a confidential authentication method");
                }
                if (endpoint.authentication().size() != options.tokenEndpointAuthMethodsSupported().size()) {
                    throw new ValidateException("OAuth token authentication must match the published methods");
                }
            });
            options.introspectionEndpoint().ifPresent(endpoint -> validateControl(endpoint, false));
            options.revocationEndpoint().ifPresent(endpoint -> validateControl(endpoint, true));
        }
        if (strict
                && options.tokenEndpointAuthMethodsSupported().contains(ClientAuthenticationMethod.PRIVATE_KEY_JWT)) {
            signing = services.policies().require(Protocol.OAUTH2).algorithms().stream().sorted().map(JwaAlgorithm::of)
                    .filter(JwtClientAuthenticator::signingAlgorithm).toList();
            if (signing.isEmpty() || services.keyLoader() == null || services.keyParser() == null
                    || services.replayCache() == null) {
                throw new ValidateException(
                        "Private key JWT requires signature algorithms, key resolution and replay protection");
            }
        } else {
            signing = List.of();
        }
        final ScopeValidator scopeValidator = new ScopeValidator();
        final OAuth2ErrorMapper errorMapper = new OAuth2ErrorMapper(strict ? options.issuer() : null);
        final Map<Capability<?, ?>, EndpointHandler> endpoints = new LinkedHashMap<>();
        if (options.authorizationEndpoint().isPresent()) {
            final AuthorizationCodeIssuer issuer = new AuthorizationCodeIssuer(source.getId(), options, services,
                    new RedirectUriValidator(), scopeValidator, strict);
            final AuthorizationEndpoint endpoint = new AuthorizationEndpoint(
                    new AuthorizationRequestDecoder(strict ? options.authorizationEndpoint().getOrNull() : null),
                    new AuthorizationService(issuer), new AuthorizationResponseEncoder(), errorMapper);
            endpoints.put(OAuth2ServerScheme.AUTHORIZATION, endpoint::handle);
        }
        if (options.tokenEndpoint().isPresent()) {
            final TokenMaterial tokenMaterial = new TokenMaterial(source.getId(), services);
            final AccessTokenIssuer issuer = new AccessTokenIssuer(source.getId(), library.getTenant_id(), options,
                    services, scopeValidator, PkceValidator.strict(new SecretGuard()),
                    AccessTokenIssuer.Augmenter.passThrough(), tokenMaterial, strict);
            final RefreshTokenRotator rotator = new RefreshTokenRotator(source.getId(), options, services,
                    scopeValidator, issuer, tokenMaterial);
            final TokenEndpoint endpoint = new TokenEndpoint(
                    new TokenRequestDecoder(strict ? options.tokenEndpoint().getOrNull() : null),
                    new OAuth2ClientAuthenticator(library.getTenant_id(), options, services, strict),
                    new TokenService(issuer, rotator), new TokenResponseEncoder(strict), errorMapper);
            endpoints.put(OAuth2ServerScheme.TOKEN, endpoint::handle);
        }
        if (options.introspectionEndpoint().isPresent()) {
            final IntrospectionEndpoint endpoint = new IntrospectionEndpoint(new IntrospectionCodec(),
                    new OAuth2ClientAuthenticator(options.introspectionEndpoint().getOrNull(), services, strict),
                    new IntrospectionService(source.getId(), options, services), errorMapper);
            endpoints.put(OAuth2ServerScheme.INTROSPECTION, endpoint::handle);
        }
        if (options.revocationEndpoint().isPresent()) {
            final RevocationEndpoint endpoint = new RevocationEndpoint(new RevocationRequestDecoder(),
                    new OAuth2ClientAuthenticator(options.revocationEndpoint().getOrNull(), services, strict),
                    new RevocationService(source.getId(), services), errorMapper);
            endpoints.put(OAuth2ServerScheme.REVOCATION, endpoint::handle);
        }
        if (options.deviceAuthorizationEndpoint().isPresent()) {
            final DeviceAuthorizationEndpoint endpoint = new DeviceAuthorizationEndpoint(new DeviceAuthorizationCodec(),
                    new OAuth2ClientAuthenticator(options.deviceAuthorizationEndpoint().getOrNull(), services),
                    new DeviceAuthorizationService(source.getId(), options, services, scopeValidator), errorMapper);
            endpoints.put(OAuth2ServerScheme.DEVICE_AUTHORIZATION, endpoint::handle);
        }
        if (options.authorizationServerMetadataEndpoint().isPresent()) {
            final AuthorizationServerMetadataEndpoint endpoint = new AuthorizationServerMetadataEndpoint(
                    new AuthorizationServerMetadataCodec(), new AuthorizationServerMetadataService(options, signing),
                    errorMapper);
            endpoints.put(OAuth2ServerScheme.AUTHORIZATION_SERVER_METADATA, endpoint::handle);
        }
        return new CompiledServer(manifest(options), endpoints);
    }

    /**
     * Builds the exact ordered capability set represented by configured authorization-server endpoints.
     *
     * @param options validated authorization-server options
     * @return non-empty endpoint-accurate capability manifest
     */
    private static Capability.Manifest manifest(final OAuth2ServerOptions options) {
        final List<Capability<?, ?>> capabilities = new ArrayList<>();
        if (options.authorizationEndpoint().isPresent()) {
            capabilities.add(OAuth2ServerScheme.AUTHORIZATION);
        }
        if (options.tokenEndpoint().isPresent()) {
            capabilities.add(OAuth2ServerScheme.TOKEN);
        }
        if (options.introspectionEndpoint().isPresent()) {
            capabilities.add(OAuth2ServerScheme.INTROSPECTION);
        }
        if (options.revocationEndpoint().isPresent()) {
            capabilities.add(OAuth2ServerScheme.REVOCATION);
        }
        if (options.deviceAuthorizationEndpoint().isPresent()) {
            capabilities.add(OAuth2ServerScheme.DEVICE_AUTHORIZATION);
        }
        if (options.authorizationServerMetadataEndpoint().isPresent()) {
            capabilities.add(OAuth2ServerScheme.AUTHORIZATION_SERVER_METADATA);
        }
        return new Capability.Manifest(capabilities);
    }

    /**
     * Tests whether an enabled endpoint accepts either client-secret method.
     *
     * @param endpoint optional configured endpoint
     * @return whether client-secret loading is required
     */
    private static boolean usesClientSecret(final Endpoint endpoint) {
        return endpoint != null && (endpoint.authentication().contains(Endpoint.Authentication.CLIENT_SECRET_BASIC)
                || endpoint.authentication().contains(Endpoint.Authentication.CLIENT_SECRET_POST));
    }

    /**
     * Checks the endpoint transport and the authentication methods supported by its control handler.
     *
     * @param endpoint     configured introspection or revocation endpoint
     * @param publicClient whether the control endpoint permits the registered public client method
     * @throws ValidateException if the handler cannot enforce the endpoint authentication policy
     */
    private static void validateControl(final Endpoint endpoint, final boolean publicClient) {
        OAuth2.Parameters.validateEndpoint(endpoint);
        if (endpoint.authentication().isEmpty()) {
            throw new ValidateException("OAuth control endpoint requires an authentication policy");
        }
        for (final var method : endpoint.authentication()) {
            if (!Endpoint.Authentication.CLIENT_SECRET_BASIC.equals(method)
                    && !Endpoint.Authentication.CLIENT_SECRET_POST.equals(method)
                    && !(publicClient && Endpoint.Authentication.NONE.equals(method))) {
                throw new ValidateException("Unsupported OAuth control endpoint authentication");
            }
        }
    }

    /**
     * Adapts one compiled HTTP endpoint to the common Source-worker invocation shape.
     */
    @FunctionalInterface
    private interface EndpointHandler {

        /**
         * Handles one validated endpoint request.
         *
         * @param request incoming HTTP request
         * @param context immutable invocation context
         * @param timeout shared operation timeout
         * @return asynchronous HTTP response
         */
        CompletionStage<Response> handle(Request request, Context context, Timeout timeout);

    }

    /**
     * Routes the exact enabled OAuth 2.x authorization server capabilities to compiled HTTP endpoints.
     */
    private static final class CompiledServer implements SourceWorker {

        /**
         * Endpoint-accurate immutable capability manifest.
         */
        private final Capability.Manifest manifest;

        /**
         * Exact endpoint handler indexed by its declared capability.
         */
        private final Map<Capability<?, ?>, EndpointHandler> endpoints;

        /**
         * Creates one compiled authorization-server Source runtime from its exact manifest and HTTP endpoints.
         *
         * @param manifest  endpoint-accurate manifest
         * @param endpoints endpoint handlers keyed by the exact declared capability
         */
        private CompiledServer(final Capability.Manifest manifest,
                final Map<Capability<?, ?>, EndpointHandler> endpoints) {
            this.manifest = Assert.notNull(manifest, "OAuth 2.x authorization server manifest must not be null");
            this.endpoints = Map.copyOf(Assert.notNull(endpoints, "OAuth 2.x endpoints must not be null"));
        }

        /**
         * Invokes one exact declared OAuth 2.x server-role Source capability.
         *
         * @param capability exact declared capability
         * @param request    exact standard request or {@code null} for metadata
         * @param context    immutable invocation context
         * @param timeout    shared end-to-end timeout
         * @param <Q>        request type
         * @param <S>        success type
         * @return delegated typed outcome or rejected unsupported capability
         */
        @Override
        public <Q, S> CompletionStage<Outcome<S>> invoke(
                final Capability<Q, S> capability,
                final Q request,
                final Context context,
                final Timeout timeout) {
            Assert.notNull(capability, "OAuth 2.x authorization server capability must not be null");
            Assert.notNull(context, "OAuth 2.x authorization server context must not be null");
            Assert.notNull(timeout, "OAuth 2.x authorization server timeout must not be null");
            if (!manifest.capabilities().contains(capability)) {
                return rejected();
            }
            final EndpointHandler endpoint = endpoints.get(capability);
            if (endpoint == null || !(request instanceof Request httpRequest)) {
                return rejected();
            }
            return endpoint.handle(httpRequest, context, timeout)
                    .thenApply(response -> Outcome.succeeded(capability.responseType().cast(response)));
        }

        /**
         * Returns the exact capabilities backed by configured endpoints.
         *
         * @return immutable capability manifest
         */
        @Override
        public Capability.Manifest manifest() {
            return manifest;
        }

        /**
         * Creates an already completed rejection for an undeclared or mismatched capability.
         *
         * @param <S> expected success type
         * @return completed rejected outcome
         */
        private static <S> CompletionStage<Outcome<S>> rejected() {
            return CompletableFuture.completedFuture(
                    Outcome.rejected(
                            new Outcome.Failure(ErrorCode._400,
                                    "OAuth 2.x authorization server does not implement the requested capability",
                                    new JsonValue.ObjectValue(Map.of()))));
        }

    }

}
