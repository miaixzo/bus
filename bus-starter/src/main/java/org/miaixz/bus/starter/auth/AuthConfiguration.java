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

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.DependsOn;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.reactive.config.WebFluxConfigurer;
import org.springframework.web.reactive.result.method.annotation.ArgumentResolverConfigurer;
import org.springframework.web.server.WebFilter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import org.miaixz.bus.auth.FabricX;
import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.GuardEvaluator.Mode;
import org.miaixz.bus.auth.guard.access.AuthorizeProvider;
import org.miaixz.bus.auth.guard.service.Hs256TokenProvider;
import org.miaixz.bus.auth.guard.service.ServiceKeyProvider;
import org.miaixz.bus.auth.guard.service.ServiceTokenProvider;
import org.miaixz.bus.auth.shared.jwt.JwtService;
import org.miaixz.bus.auth.source.SourceAggregate;
import org.miaixz.bus.auth.source.SourceSuite;
import org.miaixz.bus.cache.CacheX;
import org.miaixz.bus.cache.Factory;
import org.miaixz.bus.cache.nimble.MemoryCache;
import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.center.function.BiFunctionX;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.EnumValue;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.lang.loader.LazyFunLoader;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.extra.json.JsonFactory;
import org.miaixz.bus.fabric.Address;
import org.miaixz.bus.fabric.Fabric;
import org.miaixz.bus.fabric.Headers;
import org.miaixz.bus.fabric.Timeout;
import org.miaixz.bus.fabric.protocol.http.HttpRequest;
import org.miaixz.bus.fabric.protocol.http.HttpResponse;
import org.miaixz.bus.fabric.protocol.http.retry.HttpRetryPolicy;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.spring.bean.EnvironmentResolver;
import org.miaixz.bus.spring.boot.condition.ConditionalOnEnabled;
import org.miaixz.bus.spring.context.ContextState;
import org.miaixz.bus.spring.context.resolver.ContextResolver;
import org.miaixz.bus.spring.context.resolver.ContextResolver.ServiceMode;
import org.miaixz.bus.spring.context.resolver.ContextResolver.ServiceSettings;
import org.miaixz.bus.spring.context.spi.ContextProvider;
import org.miaixz.bus.spring.web.handler.ReactiveMessageHandler;
import org.miaixz.bus.spring.web.resolver.AuthMethodResolver;
import org.miaixz.bus.starter.GeniusBuilder;
import org.miaixz.bus.starter.GeniusStarter;
import org.miaixz.bus.starter.annotation.EnableAuth;
import org.miaixz.bus.starter.annotation.EnableVortex;
import org.miaixz.bus.starter.wrapper.ReactiveWebConfiguration;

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
@ImportAutoConfiguration(GeniusStarter.Bindings.class)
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
    @Conditional(GuardCondition.Auth.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public CacheX<String, Object> authCache(@Qualifier("authExecutor") Executor executor) {
        if (hasAuthBackend()) {
            return new Factory().initialize(properties.getCache(), executor);
        }
        return new MemoryCache<>(FabricX.clock()::millis);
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
    @Conditional(GuardCondition.Auth.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public ExecutorService authExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /**
     * Binds application providers lazily so that their constructors can depend on service issuance.
     *
     * @param keys      service key source
     * @param tokens    service token implementation
     * @param suppliers gateway-only provider binding
     * @param providers ordered local identity adapters
     * @return the application evaluator
     */
    @Bean
    public GuardEvaluator authGuardEvaluator(
            ObjectProvider<ServiceKeyProvider> keys,
            ServiceTokenProvider tokens,
            @Qualifier("vortexAuthorizeProviderSupplier") ObjectProvider<SupplierX<AuthorizeProvider>> suppliers,
            ObjectProvider<ContextProvider> providers) {
        var issuer = LazyFunLoader.of(() -> suppliers.getIfAvailable(() -> () -> AuthorizeProvider.DENY).get());
        var local = LazyFunLoader.of(
                () -> providers.orderedStream().<BiFunctionX<String, Http.Auth.Credential, Authorize>>map(
                        provider -> (id, credential) -> provider.getAuthorize(
                                ContextState.of(
                                        id,
                                        null,
                                        credential != null && credential.type() == EnumValue.Credential.TOKEN
                                                ? credential
                                                : null,
                                        credential != null && credential.type() == EnumValue.Credential.API_KEY
                                                ? credential
                                                : null)))
                        .toList());
        var config = properties.getGuard();
        var source = config.inboundEnabled() || config.outboundEnabled() ? keys.getObject() : config.keyProvider();
        return config.identity(source, tokens, issuer::get, properties.isGuardAvailable(), local::get);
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
     * Creates the Spring facade over the shared Source aggregate and authentication infrastructure.
     *
     * @param clients  validated settings for the registered vendors
     * @param cache    atomic authentication cache
     * @param executor authentication Runtime executor
     * @param sources  shared immutable Source aggregate
     * @return configured authentication service
     */
    @Bean
    @ConditionalOnMissingBean(AuthService.class)
    @Conditional(GuardCondition.Auth.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public AuthService authService(
            AuthProperties.Clients clients,
            @Qualifier("authCache") CacheX<String, Object> cache,
            @Qualifier("authExecutor") Executor executor,
            SourceAggregate sources) {
        return new AuthService(clients, cache, executor, sources);
    }

    /**
     * Discovers and freezes protocol and Vendor Source registrations exactly once.
     *
     * @return immutable Source aggregate
     */
    @Bean
    @ConditionalOnMissingBean(SourceAggregate.class)
    @Conditional(GuardCondition.Auth.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public SourceAggregate authSources() {
        return SourceSuite.load().freeze();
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
    @Conditional({ JwtSecretCondition.class, GuardCondition.Auth.class })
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
     * Binds the registered vendor clients when the default authentication service needs them.
     *
     * @param bindings application property resolver
     * @param sources  shared immutable Source aggregate
     * @return validated clients and their cache deployment identifier
     */
    @Bean
    @Lazy
    @ConditionalOnMissingBean(AuthProperties.Clients.class)
    @Conditional(GuardCondition.Auth.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    AuthProperties.Clients authClients(EnvironmentResolver bindings, SourceAggregate sources) {
        return new AuthProperties.Clients(bindings, sources.vendorModule().locator());
    }

    /**
     * Exposes transport decisions from the already normalized authentication settings.
     *
     * <p>
     * Checks the local factory definitions before creating either client. An AOT application must regenerate its
     * definitions when the effective client condition changes. An unrelated application bean named client does not
     * satisfy the Fabric condition.
     *
     * @param environment application environment for the context binding switch
     * @param definitions local bean definitions available without instantiating either client
     * @return effective transport settings
     * @throws IllegalStateException    if the client definitions disagree with the effective transport settings
     * @throws IllegalArgumentException if delegation is configured without web context binding
     */
    @Bean
    @Lazy(false)
    AuthProperties.Transport authTransport(Environment environment, ConfigurableListableBeanFactory definitions) {
        var transport = properties.getTransport();
        boolean fabric = definitions.containsBeanDefinition("client") && definitions.getBeanDefinition("authTransport")
                .getFactoryBeanName().equals(definitions.getBeanDefinition("client").getFactoryBeanName());
        boolean gateway = definitions.containsBeanDefinition("vortexIdentityGuard");
        if (fabric != transport.gatewayClient()
                || gateway && definitions.containsBeanDefinition("cortexGatewayWebClient") != fabric) {
            throw new IllegalStateException(
                    "Gateway client definitions do not match the effective authentication settings");
        }
        if (transport.identitySource() != null && !environment
                .getProperty(GeniusBuilder.CONTEXT_WEB + Symbol.DOT + Normal.ENABLED, Boolean.class, true)) {
            throw new IllegalArgumentException("Identity delegation requires web context binding");
        }
        return transport;
    }

    /**
     * Builds a Fabric exchange for the configured Cortex gateway with optional service signing.
     * <p>
     * Each request must match the configured gateway origin before a token is issued. The exchange replaces caller
     * service identity headers, disables redirects and retries, and closes unsuccessful responses.
     *
     * @param identity  shared service identity evaluator
     * @param transport gateway endpoint and timeout settings
     * @return HTTP exchange whose successful responses must be closed by the caller
     * @throws IllegalArgumentException if the configured gateway endpoint is invalid
     */
    @Bean
    @Conditional(GuardCondition.class)
    FunctionX<HttpRequest, HttpResponse> client(GuardEvaluator identity, AuthProperties.Transport transport) {
        URI gateway = transport.outbound().endpoint();
        if (!(Protocol.HTTP.name.equalsIgnoreCase(gateway.getScheme())
                || Protocol.HTTPS.name.equalsIgnoreCase(gateway.getScheme())) || gateway.getHost() == null
                || gateway.getRawUserInfo() != null || gateway.getRawQuery() != null
                || gateway.getRawFragment() != null) {
            throw new IllegalArgumentException("A valid Cortex gateway endpoint is required");
        }
        Address origin = Address.from(gateway);
        Duration duration = transport.outbound().timeout();
        if (!duration.isPositive()) {
            throw new IllegalArgumentException("The Cortex gateway timeout must be positive");
        }
        Timeout timeout = Timeout.builder().connect(duration).read(duration).build();
        HttpRetryPolicy retry = HttpRetryPolicy.builder().maxAttempts(0).maxStaleRetries(0).maxRedirects(0)
                .retryOnConnectionFailure(false).build();
        String audience = properties.getGuard().getOutbound().gateway();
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
            String token = identity.outbound(null, audience, target.getRawPath(), Mode.REQUIRED, null);
            if (identity.outboundEnabled() && StringKit.isBlank(token)) {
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
     * Creates the single downstream identity resolver.
     *
     * @param identity application evaluator
     * @param settings effective service policy
     * @return resolver shared by both web stacks
     */
    @Bean
    @Conditional(GuardCondition.Downstream.class)
    ContextResolver contextResolver(GuardEvaluator identity, ServiceSettings settings) {
        return new ContextResolver(identity, settings);
    }

    /**
     * Derives the downstream mode from the unique application evaluator.
     *
     * @param identity   framework evaluator
     * @param identities evaluator candidates including ancestors
     * @param transport  normalized transport switches
     * @return shared settings for both web stacks
     */
    @Bean
    @Lazy(false)
    @Conditional(GuardCondition.Downstream.class)
    ServiceSettings serviceSettings(
            @Qualifier("authGuardEvaluator") GuardEvaluator identity,
            ObjectProvider<GuardEvaluator> identities,
            AuthProperties.Transport transport) {
        GuardCondition.unique(identity, identities);
        var mode = !properties.isGuardAvailable() ? ServiceMode.DISABLED
                : transport.active(identity) ? ServiceMode.ACTIVE : ServiceMode.INACTIVE;
        return new ServiceSettings(mode, transport.identitySource());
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
     * Registers the authenticated subject before ordinary MVC request objects, independently of request binding.
     *
     * @param resolver configured subject resolver
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(WebMvcConfigurer.class)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @Conditional(GuardCondition.Auth.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    record ServletArguments(AuthMethodResolver resolver) implements WebMvcConfigurer {

        /**
         * Gives authenticated arguments precedence over implicit MVC binding.
         *
         * @param resolvers configured MVC argument resolvers
         */
        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            if (!resolvers.contains(resolver)) {
                resolvers.addFirst(resolver);
            }
        }

    }

    /**
     * Resolves authenticated subjects before WebFlux considers implicit request objects.
     *
     * @param resolver configured subject resolver
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(WebFluxConfigurer.class)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
    @Conditional(GuardCondition.Auth.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    @Order(Ordered.HIGHEST_PRECEDENCE)
    @ImportAutoConfiguration(ReactiveWebConfiguration.ContextConfiguration.class)
    record ReactiveArguments(AuthMethodResolver resolver) implements WebFluxConfigurer {

        /**
         * Registers the reactive adapter for authenticated arguments.
         *
         * @param configurer reactive argument resolver registry
         */
        @Override
        public void configureArgumentResolvers(ArgumentResolverConfigurer configurer) {
            configurer.addCustomResolver(new AuthMethodResolver.Reactive(resolver));
        }

    }

    /**
     * Activates the optional JWT bean whenever the secret property is present, including values such as {@code false}
     * or whitespace that generic boolean-oriented property conditions would misinterpret.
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
     * Keeps the shared controller argument resolver isolated from applications without Spring Web.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(HandlerMethodArgumentResolver.class)
    static class WebArguments {

        /**
         * Creates the argument resolver shared by Servlet and reactive controllers.
         *
         * @return authentication method-argument resolver
         */
        @Bean
        @ConditionalOnMissingBean(AuthMethodResolver.class)
        @Conditional(GuardCondition.Auth.class)
        @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
        public AuthMethodResolver authMethodResolver() {
            return new AuthMethodResolver();
        }

    }

    /**
     * Isolates Servlet filter registration from the shared Auth configuration. Spring loads this configuration in
     * Servlet web applications with the Servlet API on the classpath.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = { "jakarta.servlet.Servlet", "jakarta.servlet.Filter" })
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @Conditional(GuardCondition.Downstream.class)
    static class ServiceGuardConfig {

        /**
         * Creates the Servlet-only configuration that declares the service guard filter.
         */
        ServiceGuardConfig() {
            // No initialization required.
        }

        /**
         * Registers the Servlet identity filter.
         *
         * @param identity shared service identity evaluator
         * @param settings effective service admission settings
         * @return Servlet service identity filter registration
         */
        @Bean
        FilterRegistrationBean<ServiceGuardFilter.MvcGuardFilter> serviceGuardFilter(
                GuardEvaluator identity,
                ServiceSettings settings) {
            var registration = new FilterRegistrationBean<>(new ServiceGuardFilter.MvcGuardFilter(identity));
            registration.setEnabled(settings.mode() == ServiceMode.ACTIVE);
            registration.setOrder(Ordered.HIGHEST_PRECEDENCE + Normal._20);
            registration.setDispatcherTypes(DispatcherType.REQUEST);
            registration.setAsyncSupported(true);
            registration.addUrlPatterns(Symbol.SLASH + Symbol.STAR);
            return registration;
        }

    }

    /**
     * Protects reactive application endpoints. Gateways evaluate service identities in their protocol chains.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.web.reactive.DispatcherHandler")
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
    @Conditional(GuardCondition.Downstream.class)
    public static class ReactiveGuardConfig {

        /**
         * Creates the reactive service configuration.
         */
        public ReactiveGuardConfig() {
            // No initialization required.
        }

        /**
         * Registers service admission before reactive context capture.
         *
         * @param identity service identity evaluator
         * @param settings effective service admission settings
         * @param handlers optional application error boundary
         * @return an ordered admission filter or a transparent chain when disabled
         */
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE + Normal._20)
        WebFilter serviceGuardWebFilter(
                GuardEvaluator identity,
                ServiceSettings settings,
                ObjectProvider<ReactiveErrorHandler> handlers) {
            if (settings.mode() != ServiceMode.ACTIVE) {
                return (exchange, chain) -> chain.filter(exchange);
            }
            var errors = handlers
                    .getIfAvailable(
                            () -> new ReactiveErrorHandler("webflux", null,
                                    (exchange, code, description) -> ReactiveMessageHandler
                                            .errorWriter(JsonFactory.get()).write(exchange, code, description),
                                    ErrorBoundary.standard()));
            return new ServiceGuardFilter.ReactiveGuardFilter(identity, errors);
        }

    }

    /**
     * Fails startup when a requested gateway cannot install its request chain.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnEnabled(annotation = EnableVortex.class, prefix = GeniusBuilder.VORTEX)
    @DependsOn("primaryFilter")
    @Lazy(false)
    static class GatewayAdmission {
    }

}
