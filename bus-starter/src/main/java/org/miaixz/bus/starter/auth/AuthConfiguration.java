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
package org.miaixz.bus.starter.auth;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.core.Ordered;
import org.springframework.core.ResolvableType;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

import org.miaixz.bus.auth.FabricX;
import org.miaixz.bus.auth.guard.ForwardDecision;
import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.GuardEvaluator.Mode;
import org.miaixz.bus.auth.guard.SignValidator;
import org.miaixz.bus.auth.guard.token.Hs256TokenProvider;
import org.miaixz.bus.auth.guard.token.ServiceKeyProvider;
import org.miaixz.bus.auth.guard.token.ServiceTokenProvider;
import org.miaixz.bus.auth.shared.jwt.JwtService;
import org.miaixz.bus.auth.source.SourceAggregate;
import org.miaixz.bus.auth.source.SourceSuite;
import org.miaixz.bus.cache.CacheX;
import org.miaixz.bus.cache.Factory;
import org.miaixz.bus.cache.nimble.MemoryCache;
import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.Algorithm;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.crypto.Keeper;
import org.miaixz.bus.fabric.Address;
import org.miaixz.bus.fabric.Fabric;
import org.miaixz.bus.fabric.Headers;
import org.miaixz.bus.fabric.Timeout;
import org.miaixz.bus.fabric.protocol.http.HttpRequest;
import org.miaixz.bus.fabric.protocol.http.HttpResponse;
import org.miaixz.bus.fabric.protocol.http.retry.HttpRetryPolicy;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.spring.boot.condition.ConditionalOnEnabled;
import org.miaixz.bus.starter.GeniusBuilder;
import org.miaixz.bus.starter.annotation.EnableAuth;
import org.miaixz.bus.starter.context.WebConfiguration;

/**
 * Assembles the Spring-owned infrastructure required by the bus-auth Source runtime.
 * <p>
 * The configuration freezes one Source registration snapshot, creates one atomic authentication cache, and supplies
 * both to {@link AuthService}. When {@code bus.auth.jwt.secret} is present it also creates one reusable
 * {@link JwtService}. The Source integration is enabled by default and follows {@code bus.auth.enabled} and
 * {@link EnableAuth}. The service token Guard is configured independently through {@code bus.auth.guard}.
 * </p>
 *
 * @author Kimi Liu
 */
@EnableConfigurationProperties(AuthProperties.class)
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "org.miaixz.bus.auth.cache.AuthCache")
public class AuthConfiguration {

    /**
     * Exact optional property activating the shared JWT service.
     */
    private static final String JWT_SECRET_PROPERTY = GeniusBuilder.AUTH + ".jwt.secret";

    /**
     * Bound root authentication properties.
     */
    private final AuthProperties properties;

    /**
     * Creates authentication auto-configuration from bound root properties.
     *
     * @param properties bound root authentication properties
     */
    public AuthConfiguration(AuthProperties properties) {
        this.properties = properties;
    }

    /**
     * Creates the MVC method-argument resolver for the current authenticated subject.
     *
     * @return authentication method-argument resolver
     */
    @Bean
    @ConditionalOnMissingBean(AuthMethodResolver.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public AuthMethodResolver authMethodResolver() {
        return new AuthMethodResolver();
    }

    /**
     * Creates the context-owned executor used by authentication cache and Runtime operations.
     * <p>
     * Applications may replace it with an {@link Executor} bean named {@code authExecutor}.
     * </p>
     *
     * @return context-owned authentication executor
     */
    @Bean(name = "authExecutor", destroyMethod = "shutdown")
    @ConditionalOnMissingBean(name = "authExecutor")
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public ExecutorService authExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /**
     * Discovers and freezes protocol and Vendor Source registrations exactly once.
     *
     * @return immutable Source aggregate
     */
    @Bean
    @ConditionalOnMissingBean(SourceAggregate.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public SourceAggregate authSources() {
        return SourceSuite.load().freeze();
    }

    /**
     * Creates the Spring facade over the shared Source aggregate and authentication infrastructure.
     *
     * @param environment protected Spring configuration environment
     * @param cache       atomic authentication cache
     * @param executor    authentication Runtime executor
     * @param sources     shared immutable Source aggregate
     * @return configured authentication service
     */
    @Bean
    @ConditionalOnMissingBean(AuthService.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public AuthService authService(
            Environment environment,
            @Qualifier("authCache") CacheX<String, Object> cache,
            @Qualifier("authExecutor") Executor executor,
            SourceAggregate sources) {
        return new AuthService(environment, cache, executor, sources);
    }

    /**
     * Creates one reusable HS256 JWT service when exact String key material is configured.
     * <p>
     * The service derives its key once during context initialization. Compatibility policy accepts every non-empty
     * String and warns for values shorter than 32 UTF-8 bytes; strict policy rejects those values. Neither path logs
     * secret or derived key material.
     * </p>
     *
     * @return configured immutable JWT service
     */
    @Bean
    @ConditionalOnMissingBean(JwtService.class)
    @Conditional(JwtSecretCondition.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public JwtService jwtService() {
        final AuthProperties.Jwt jwt = Assert.notNull(properties.getJwt(), "JWT settings must not be null");
        final String secret = Assert.notEmpty(jwt.secret(), "JWT String secret must not be empty");
        final int secretBytes = secret.getBytes(Charset.UTF_8).length;
        if (secretBytes < 32) {
            if (AuthProperties.SecretPolicy.STRICT == jwt.secretPolicy()) {
                throw new ValidateException("Strict JWT String secret must contain at least 32 UTF-8 bytes");
            }
            Logger.warn(
                    false,
                    "Starter",
                    "Configured JWT String secret contains fewer than 32 UTF-8 bytes; compatibility mode accepts it but cannot add entropy");
        }
        return JwtService.hs256(secret);
    }

    /**
     * Creates the atomic cache used by authentication security-state flows.
     * <p>
     * {@code bus.auth.cache.type} may select {@code memory}, {@code redis}, or {@code redis-cluster}. When absent, the
     * starter creates an atomic in-memory backend. Client secrets are never stored in this cache.
     * </p>
     *
     * @param executor executor used by asynchronous cache backends
     * @return authentication-specific atomic cache
     */
    @Bean(name = "authCache")
    @ConditionalOnMissingBean(name = "authCache")
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public CacheX<String, Object> authCache(@Qualifier("authExecutor") Executor executor) {
        if (hasAuthBackend()) {
            return new Factory().initialize(properties.getCache(), executor);
        }
        return new MemoryCache<>(FabricX.clock()::millis);
    }

    /**
     * Supplies the default local key provider for the configured service identity directions.
     *
     * @return service identity key provider
     */
    @Bean
    @Lazy
    @ConditionalOnMissingBean(ServiceKeyProvider.class)
    public ServiceKeyProvider authGuardKeyProvider() {
        return properties.getGuard().keyProvider();
    }

    /**
     * Supplies the default HS256 service token implementation.
     *
     * @return service token cryptographic provider
     */
    @Bean
    @ConditionalOnMissingBean(ServiceTokenProvider.class)
    public ServiceTokenProvider authGuardTokenProvider() {
        return new Hs256TokenProvider();
    }

    /**
     * Creates the service token evaluator with the bound Auth Guard settings and effective providers.
     *
     * @param keys   trusted service identity key source
     * @param tokens service token cryptographic provider
     * @return shared service token evaluator for the application context
     */
    @Bean
    @ConditionalOnMissingBean(GuardEvaluator.class)
    public GuardEvaluator authGuardEvaluator(ServiceKeyProvider keys, ServiceTokenProvider tokens) {
        return properties.getGuard().identity(keys, tokens);
    }

    /**
     * Builds a Fabric exchange that signs requests for the configured Cortex gateway.
     * <p>
     * Each request must match the configured gateway origin before a token is issued. The exchange replaces caller
     * service identity headers, disables redirects and retries, and closes unsuccessful responses.
     *
     * @param identity    shared service identity evaluator
     * @param auth        Auth settings for the gateway audience
     * @param environment deployment configuration containing the gateway endpoint and timeout
     * @return signed HTTP exchange whose successful responses must be closed by the caller
     * @throws IllegalArgumentException if the configured gateway endpoint is invalid
     */
    @Bean
    @ConditionalOnProperty(prefix = GeniusBuilder.AUTH_GUARD, name = "enabled", havingValue = "true")
    @ConditionalOnProperty(prefix = GeniusBuilder.AUTH_GUARD, name = "outbound.gateway-endpoint")
    FunctionX<HttpRequest, HttpResponse> client(GuardEvaluator identity, AuthProperties auth, Environment environment) {
        String prefix = GeniusBuilder.AUTH_GUARD + ".outbound.";
        URI gateway = URI.create(environment.getRequiredProperty(prefix + "gateway-endpoint"));
        if (!(Protocol.HTTP.name.equalsIgnoreCase(gateway.getScheme())
                || Protocol.HTTPS.name.equalsIgnoreCase(gateway.getScheme())) || gateway.getHost() == null
                || gateway.getRawUserInfo() != null || gateway.getRawQuery() != null
                || gateway.getRawFragment() != null) {
            throw new IllegalArgumentException("A valid Cortex gateway endpoint is required");
        }
        Address origin = Address.from(gateway);
        Duration duration = Duration
                .ofSeconds(environment.getProperty(prefix + "gateway-timeout", Long.class, (long) Normal._30));
        if (!duration.isPositive()) {
            throw new IllegalArgumentException("The Cortex gateway timeout must be positive");
        }
        Timeout timeout = Timeout.builder().connect(duration).read(duration).build();
        HttpRetryPolicy retry = HttpRetryPolicy.builder().maxAttempts(0).maxStaleRetries(0).maxRedirects(0)
                .retryOnConnectionFailure(false).build();
        String audience = auth.getGuard().getOutbound().gateway();
        return request -> {
            URI target = request.url().uri();
            if (target.getHost() == null || target.getRawUserInfo() != null || target.getRawFragment() != null) {
                throw new IllegalArgumentException("The Cortex request must target the configured gateway");
            }
            Address destination = Address.from(target);
            if (!origin.scheme().equals(destination.scheme()) || !origin.host().equals(destination.host())
                    || origin.port() != destination.port()) {
                throw new IllegalArgumentException("The Cortex request must target the configured gateway");
            }
            String token = identity.outbound(null, audience, target.getRawPath(), Mode.REQUIRED, null, false);
            if (StringKit.isBlank(token)) {
                throw new IllegalStateException("Required Cortex service identity is unavailable");
            }
            Headers headers = serviceHeaders(identity, request.headers(), token).without(Http.Header.HOST);
            HttpResponse response = Fabric.http().to(target.toASCIIString()).method(request.method()).headers(headers)
                    .body(request.body()).retryPolicy(retry).timeout(timeout).execute();
            if (!response.successful()) {
                int status = response.code();
                response.close();
                throw new IllegalStateException("Cortex gateway returned HTTP " + status);
            }
            return response;
        };
    }

    /**
     * Replaces reserved service identity headers on a copy of the supplied Fabric headers.
     *
     * @param identity shared service identity evaluator
     * @param source   original request headers
     * @param token    issued token or {@code null} to clear the reserved headers
     * @return request headers with the effective service identity
     */
    private static Headers serviceHeaders(GuardEvaluator identity, Headers source, String token) {
        var headers = source.newBuilder();
        identity.forwardHeaders(null, token, source.asMap().keySet(), headers::remove, headers::set);
        return headers.build();
    }

    /**
     * Returns whether authentication defines a concrete dedicated cache backend.
     *
     * @return {@code true} when {@code bus.auth.cache.type} selects a concrete backend
     */
    private boolean hasAuthBackend() {
        if (properties.getCache() == null) {
            return false;
        }
        String type = properties.getCache().getType();
        return StringKit.isNotBlank(type) && !Normal.DEFAULT.equalsIgnoreCase(type.trim());
    }

    /**
     * Activates the optional JWT bean whenever the secret property is present, including values such as {@code false}
     * or whitespace that generic boolean-oriented property conditions would misinterpret.
     *
     * @author Kimi Liu
     */
    static final class JwtSecretCondition implements Condition {

        /**
         * Creates the condition used to decide whether to register the optional JWT service.
         */
        JwtSecretCondition() {
            // No initialization required.
        }

        /**
         * Returns whether Spring contains an explicit JWT secret property.
         *
         * @param context  current condition context
         * @param metadata annotated component metadata
         * @return {@code true} when the property is present
         */
        @Override
        public boolean matches(final ConditionContext context, final AnnotatedTypeMetadata metadata) {
            return context.getEnvironment().containsProperty(JWT_SECRET_PROPERTY);
        }

    }

    /**
     * Isolates Servlet filter registration from the shared Auth configuration. Spring loads this configuration in
     * Servlet web applications with the Servlet API on the classpath.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = { "jakarta.servlet.Servlet", "jakarta.servlet.Filter" })
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    static class ServiceGuardConfig {

        /**
         * Root of the deployment-owned forward decision verifier configuration.
         */
        private static final String FORWARD_DECISION = GeniusBuilder.AUTH_GUARD + ".forward-decision";

        /**
         * Creates the Servlet-only configuration that declares the service guard filter.
         */
        ServiceGuardConfig() {
            // No initialization required.
        }

        /**
         * Registers the Servlet identity filter and places exclusive proof admission before context binding.
         *
         * @param identity    shared service identity evaluator
         * @param environment environment containing the deployment policy
         * @param nonceStores shared atomic consumption adapter supplied by the application
         * @return Servlet service identity filter registration
         */
        @Bean
        FilterRegistrationBean<ServiceGuardFilter> serviceGuardFilter(
                GuardEvaluator identity,
                Environment environment,
                ObjectProvider<ForwardDecision.NonceStore> nonceStores) {
            boolean verifiedOnly = WebConfiguration.verifiedProjectionOnly(environment);
            boolean forwardEnabled = environment
                    .getProperty(FORWARD_DECISION + Symbol.DOT + Normal.ENABLED, Boolean.class, false);
            Binder binder = Binder.get(environment);
            Map<ServiceGuardFilter.ProofRoute, ServiceGuardFilter.ProofPayload> routes = verifiedOnly
                    ? forwardRoutes(binder)
                    : Map.of();
            Set<ServiceGuardFilter.ProofRoute> identityOnlyRoutes = verifiedOnly ? identityOnlyRoutes(binder)
                    : Set.of();
            ForwardDecision.Verifier verifier = forwardEnabled ? forwardVerifier(binder, nonceStores) : null;
            long limit = Math.min(WebConfiguration.requestBodyLimit(environment), SignValidator.FORWARD_BODY_LIMIT);
            var registration = new FilterRegistrationBean<>(new ServiceGuardFilter(identity, verifiedOnly, routes,
                    identityOnlyRoutes, verifier, Math.max(Normal._1, limit)));
            registration.setEnabled(
                    verifiedOnly || environment
                            .getProperty(GeniusBuilder.AUTH_GUARD + Symbol.DOT + Normal.ENABLED, Boolean.class, false)
                            || identity.hasRequiredInboundRules());
            registration.setOrder(Ordered.HIGHEST_PRECEDENCE + (verifiedOnly ? Normal._5 : Normal._20));
            registration.setDispatcherTypes(DispatcherType.REQUEST);
            registration.setAsyncSupported(true);
            registration.addUrlPatterns(Symbol.SLASH + Symbol.STAR);
            return registration;
        }

        /**
         * Reads exact local proof routes without accepting patterns or conflicting enrollments.
         *
         * @param binder deployment property binder
         * @return enrolled routes, or an empty map if the deployment definition is invalid
         */
        private static Map<ServiceGuardFilter.ProofRoute, ServiceGuardFilter.ProofPayload> forwardRoutes(
                Binder binder) {
            Map<ServiceGuardFilter.ProofRoute, ServiceGuardFilter.ProofPayload> routes = new HashMap<>();
            try {
                for (Map<String, String> route : routeDeclarations(binder, "routes")) {
                    var coordinate = routeCoordinate(route);
                    String value = route.get("payload");
                    if (value == null) {
                        throw new IllegalArgumentException("Incomplete forward decision route");
                    }
                    var payload = ForwardDecision.Payload.of(value);
                    boolean multipart = payload == ForwardDecision.Payload.MULTIPART_PARTS_V1;
                    String textPart = route.get("text-part");
                    String filePart = route.get("file-part");
                    if (route.size() != (multipart ? Normal._5 : Normal._3) || multipart && (StringKit.isBlank(textPart)
                            || StringKit.isBlank(filePart) || textPart.equals(filePart))) {
                        throw new IllegalArgumentException("Invalid forward decision payload enrollment");
                    }
                    String mediaType = Http.Method.GET.matches(coordinate.method()) ? null
                            : multipart ? MediaType.MULTIPART_FORM_DATA : MediaType.APPLICATION_JSON;
                    ForwardDecision.RequestRoute
                            .of(coordinate.method(), coordinate.path(), Normal.EMPTY, null, mediaType, payload);
                    if (routes.putIfAbsent(
                            coordinate,
                            new ServiceGuardFilter.ProofPayload(payload, textPart, filePart)) != null) {
                        throw new IllegalArgumentException("Duplicate forward decision route");
                    }
                }
                return routes;
            } catch (IllegalArgumentException | BindException invalid) {
                Logger.warn(false, "Starter", "Forward decision route enrollment is invalid");
                return Map.of();
            }
        }

        /**
         * Reads the exact routes that keep only the regular service identity decision.
         *
         * @param binder deployment property binder
         * @return identity-only routes, or an empty set for an invalid definition
         */
        private static Set<ServiceGuardFilter.ProofRoute> identityOnlyRoutes(Binder binder) {
            Set<ServiceGuardFilter.ProofRoute> routes = new HashSet<>();
            try {
                for (Map<String, String> route : routeDeclarations(binder, "identity-only-routes")) {
                    if (route.size() != Normal._2 || !routes.add(routeCoordinate(route))) {
                        throw new IllegalArgumentException("Invalid identity-only route");
                    }
                }
                return routes;
            } catch (IllegalArgumentException | BindException invalid) {
                Logger.warn(false, "Starter", "Identity-only route enrollment is invalid");
                return Set.of();
            }
        }

        /**
         * Binds local route declarations using plain collection types.
         *
         * @param binder deployment property binder
         * @param name   exact route list property
         * @return local route declarations
         */
        private static List<Map<String, String>> routeDeclarations(Binder binder, String name) {
            Bindable<List<Map<String, String>>> type = Bindable.of(
                    ResolvableType.forClassWithGenerics(
                            List.class,
                            ResolvableType.forClassWithGenerics(Map.class, String.class, String.class)));
            return binder.bind(FORWARD_DECISION + Symbol.DOT + name, type).orElse(List.of());
        }

        /**
         * Resolves the exact method and application-relative path for one route declaration.
         *
         * @param route deployment-owned route record
         * @return validated route coordinates
         */
        private static ServiceGuardFilter.ProofRoute routeCoordinate(Map<String, String> route) {
            String method = route.get(Http.Param.METHOD);
            String path = route.get("path");
            if (method == null || path == null || path.indexOf(Symbol.C_STAR) >= 0
                    || !method.equals(Http.Method.of(method).value())) {
                throw new IllegalArgumentException("Invalid forward decision route");
            }
            ForwardDecision.RequestRoute
                    .of(Http.Method.GET.value(), path, Normal.EMPTY, null, null, ForwardDecision.Payload.HTTP_BODY_V1);
            return new ServiceGuardFilter.ProofRoute(method, path);
        }

        /**
         * Assembles the business verifier without reading deployment files or connecting to a database at startup.
         *
         * @param binder      deployment property binder
         * @param nonceStores lazy shared nonce persistence adapter
         * @return configured verifier, or null when the deployment trust contract is incomplete
         */
        private static ForwardDecision.Verifier forwardVerifier(
                Binder binder,
                ObjectProvider<ForwardDecision.NonceStore> nonceStores) {
            try {
                var keyFiles = Map.copyOf(
                        binder.bind(FORWARD_DECISION + ".public-key-files", Bindable.mapOf(String.class, String.class))
                                .orElse(Map.of()));
                if (keyFiles.isEmpty()) {
                    return null;
                }
                Duration ttl = binder.bind(FORWARD_DECISION + ".max-ttl", Duration.class)
                        .orElse(Duration.ofSeconds(Normal._30));
                Duration skew = binder.bind(FORWARD_DECISION + ".clock-skew", Duration.class)
                        .orElse(Duration.ofSeconds(Normal._5));
                var policy = new ForwardDecision.Policy(
                        binder.bind(FORWARD_DECISION + Symbol.DOT + Consts.TYPE, String.class).orElse(Normal.EMPTY),
                        binder.bind(FORWARD_DECISION + ".issuer", String.class).orElse(Normal.EMPTY),
                        binder.bind(FORWARD_DECISION + ".audience", String.class).orElse(Normal.EMPTY),
                        binder.bind(FORWARD_DECISION + ".gateway-subject", String.class).orElse(Normal.EMPTY),
                        ttl.toMillis(), skew.toMillis());
                Map<String, PublicKey> keys = new ConcurrentHashMap<>();
                return new ForwardDecision.Verifier(policy,
                        kid -> keys.computeIfAbsent(kid, name -> readForwardKey(keyFiles.get(name))),
                        (digest, expires) -> {
                            var store = nonceStores.getIfUnique();
                            if (store == null) {
                                throw new IllegalStateException("Shared forward decision nonce storage is unavailable");
                            }
                            return store.consume(digest, expires);
                        });
            } catch (IllegalArgumentException | ArithmeticException | BindException invalid) {
                Logger.warn(false, "Starter", "Forward decision verification configuration is invalid");
                return null;
            }
        }

        /**
         * Loads a configured public key without deriving its path from request data.
         *
         * @param filename explicit deployment-owned key file, or null for an unknown key ID
         * @return parsed public key, or null when the key ID is not enrolled
         */
        private static PublicKey readForwardKey(String filename) {
            if (StringKit.isBlank(filename)) {
                return null;
            }
            try (var stream = Files.newInputStream(Path.of(filename))) {
                PublicKey key = Keeper.generatePublicKey(Algorithm.EC.getValue(), Keeper.readPem(stream));
                if (key == null) {
                    throw new IllegalStateException("Configured forward decision public key is unavailable");
                }
                return key;
            } catch (IOException failure) {
                throw new UncheckedIOException("Configured forward decision public key is unavailable", failure);
            }
        }

    }

}
