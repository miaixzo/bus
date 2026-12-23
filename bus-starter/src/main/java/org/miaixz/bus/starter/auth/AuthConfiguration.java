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
import java.util.stream.Collectors;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.PathContainer.PathSegment;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.reactive.config.WebFluxConfigurer;
import org.springframework.web.reactive.result.method.annotation.ArgumentResolverConfigurer;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import org.miaixz.bus.auth.FabricX;
import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.GuardEvaluator.Mode;
import org.miaixz.bus.auth.guard.inbound.InboundDecision;
import org.miaixz.bus.auth.guard.token.Hs256TokenProvider;
import org.miaixz.bus.auth.guard.token.ServiceKeyProvider;
import org.miaixz.bus.auth.guard.token.ServiceTokenProvider;
import org.miaixz.bus.auth.shared.jwt.JwtService;
import org.miaixz.bus.auth.source.SourceAggregate;
import org.miaixz.bus.auth.source.SourceSuite;
import org.miaixz.bus.cache.CacheX;
import org.miaixz.bus.cache.Factory;
import org.miaixz.bus.cache.nimble.MemoryCache;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ValidateException;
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
@EnableConfigurationProperties({ AuthProperties.class, AuthProperties.Transport.class })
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
     * Creates the argument resolver shared by Servlet and reactive controllers.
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
     * Binds the registered vendor clients when the default authentication service needs them.
     *
     * @param bindings application property resolver
     * @param sources  shared immutable Source aggregate
     * @return validated clients and their cache deployment identifier
     */
    @Bean
    @Lazy
    @ConditionalOnMissingBean(AuthProperties.Clients.class)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    AuthProperties.Clients authClients(EnvironmentResolver bindings, SourceAggregate sources) {
        return new AuthProperties.Clients(bindings, sources.vendorModule().locator());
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
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    public AuthService authService(
            AuthProperties.Clients clients,
            @Qualifier("authCache") CacheX<String, Object> cache,
            @Qualifier("authExecutor") Executor executor,
            SourceAggregate sources) {
        return new AuthService(clients, cache, executor, sources);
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
     * @param identity  shared service identity evaluator
     * @param transport gateway endpoint and timeout settings
     * @return signed HTTP exchange whose successful responses must be closed by the caller
     * @throws IllegalArgumentException if the configured gateway endpoint is invalid
     */
    @Bean
    @ConditionalOnProperty(prefix = GeniusBuilder.AUTH_GUARD, name = "enabled", havingValue = "true")
    @ConditionalOnProperty(prefix = GeniusBuilder.AUTH_GUARD, name = "outbound.gateway-endpoint")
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
     * Builds the service policy path from the application-relative matching segments.
     *
     * @param path decoded request path within the application
     * @return the path used by both service guard adapters
     */
    private static String guardPath(PathContainer path) {
        return path.elements().stream()
                .map(part -> part instanceof PathSegment segment ? segment.valueToMatch() : part.value())
                .collect(Collectors.joining());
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
     * Registers the authenticated subject before ordinary MVC request objects, independently of request binding.
     *
     * @param resolver configured subject resolver
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(WebMvcConfigurer.class)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    record ServletArguments(AuthMethodResolver resolver) implements WebMvcConfigurer {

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
    @ConditionalOnEnabled(annotation = EnableAuth.class, prefix = GeniusBuilder.AUTH, matchIfMissing = true)
    @Order(Ordered.HIGHEST_PRECEDENCE)
    @ImportAutoConfiguration(ReactiveWebConfiguration.ContextConfiguration.class)
    record ReactiveArguments(AuthMethodResolver resolver) implements WebFluxConfigurer {

        @Override
        public void configureArgumentResolvers(ArgumentResolverConfigurer configurer) {
            configurer.addCustomResolver(new AuthMethodResolver.Reactive(resolver));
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
         * Creates the Servlet-only configuration that declares the service guard filter.
         */
        ServiceGuardConfig() {
            // No initialization required.
        }

        /**
         * Registers the Servlet identity filter.
         *
         * @param identity  shared service identity evaluator
         * @param transport deployment settings for the Servlet identity filter
         * @return Servlet service identity filter registration
         */
        @Bean
        FilterRegistrationBean<ServiceGuardFilter> serviceGuardFilter(
                GuardEvaluator identity,
                AuthProperties.Transport transport) {
            var registration = new FilterRegistrationBean<>(
                    new ServiceGuardFilter(identity, transport.identitySource()));
            registration.setEnabled(transport.active(identity));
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
    @ConditionalOnMissingBean(annotation = EnableVortex.class)
    public static class ReactiveGuard {

        /**
         * Explicitly trusted direct caller, absent when no identity delegation is configured.
         */
        private final String source;

        /**
         * Application error boundary for service guard rejections.
         */
        private ReactiveErrorHandler errors;

        /**
         * Shares the configured error policy with the reactive ingress adapter.
         *
         * @param errors application error handler
         */
        @Autowired(required = false)
        void errorHandler(ReactiveErrorHandler errors) {
            this.errors = errors;
        }

        /**
         * Uses the same transport settings as the service guard.
         *
         * @param transport identity transport settings
         */
        public ReactiveGuard(AuthProperties.Transport transport) {
            this.source = transport.identitySource();
        }

        /**
         * Indicates whether request field capture is restricted to a verified direct caller.
         *
         * @return whether a delegation source is configured
         */
        public boolean restricted() {
            return source != null;
        }

        /**
         * Accepts only a verified direct call from the configured identity source.
         *
         * @param exchange guarded request
         * @return whether delegated fields are trusted
         */
        public boolean accepts(ServerWebExchange exchange) {
            InboundDecision decision = exchange.getAttribute(InboundDecision.ATTRIBUTE);
            return decision != null && decision.delegatesFrom(source);
        }

        /**
         * Verifies service credentials before application filters can read the body or resolve user identity.
         *
         * @param identity  service guard with the configured inbound rules
         * @param transport switches for the service identity transport
         * @return an ordered filter that exposes the verified decision and removes reserved headers
         */
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE + Normal._20)
        WebFilter serviceGuardWebFilter(GuardEvaluator identity, AuthProperties.Transport transport) {
            if (!transport.active(identity)) {
                return (exchange, chain) -> chain.filter(exchange);
            }
            if (errors == null) {
                errors = new ReactiveErrorHandler(
                        "webflux", null, (exchange, code, description) -> ReactiveMessageHandler
                                .errorWriter(JsonFactory.get()).write(exchange, code, description),
                        ErrorBoundary.standard());
            }
            return (exchange, chain) -> {
                var request = exchange.getRequest();
                String path = guardPath(request.getPath().pathWithinApplication());
                var decision = identity.acceptHeaders(path, null, request.getHeaders()::getOrEmpty);
                if (decision.status() != InboundDecision.Status.ACCEPTED) {
                    return errors.reject(exchange, decision.httpStatus());
                }
                exchange.getAttributes().put(InboundDecision.ATTRIBUTE, decision);
                var sanitized = request.mutate().headers(
                        headers -> headers.headerNames().stream().filter(name -> identity.reservesHeader(null, name))
                                .toList().forEach(headers::remove))
                        .build();
                return chain.filter(exchange.mutate().request(sanitized).build());
            };
        }

    }

}
