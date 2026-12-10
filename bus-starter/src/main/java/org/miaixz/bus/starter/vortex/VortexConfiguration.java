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
package org.miaixz.bus.starter.vortex;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.http.codec.multipart.DefaultPartHttpMessageReader;
import org.springframework.http.codec.multipart.MultipartHttpMessageReader;
import org.springframework.http.server.reactive.HttpHandler;
import org.springframework.http.server.reactive.ReactorHttpHandlerAdapter;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.server.*;
import org.springframework.web.server.WebHandler;
import org.springframework.web.server.adapter.ForwardedHeaderTransformer;
import org.springframework.web.server.adapter.WebHttpHandlerBuilder;

import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.Port;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.cortex.Keying;
import org.miaixz.bus.cortex.builtin.RegistryGenerator;
import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.errors.transport.reactive.ReactiveResponseGuard;
import org.miaixz.bus.fabric.Address;
import org.miaixz.bus.spring.boot.condition.ConditionalOnEnabled;
import org.miaixz.bus.starter.GeniusBuilder;
import org.miaixz.bus.starter.annotation.EnableVortex;
import org.miaixz.bus.starter.auth.AuthProperties;
import org.miaixz.bus.starter.cortex.CortexConfiguration;
import org.miaixz.bus.starter.errors.ErrorsConfiguration;
import org.miaixz.bus.starter.errors.ErrorsProperties;
import org.miaixz.bus.starter.errors.ErrorsProperties.Target;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Egress;
import org.miaixz.bus.vortex.Executor;
import org.miaixz.bus.vortex.Factory;
import org.miaixz.bus.vortex.Filter;
import org.miaixz.bus.vortex.Handler;
import org.miaixz.bus.vortex.Holder;
import org.miaixz.bus.vortex.Router;
import org.miaixz.bus.vortex.Strategy;
import org.miaixz.bus.vortex.Vortex;
import org.miaixz.bus.vortex.filter.AdmissionFilter;
import org.miaixz.bus.vortex.filter.PrimaryFilter;
import org.miaixz.bus.vortex.guard.CredentialAuthorizer;
import org.miaixz.bus.vortex.guard.IdentityGuard;
import org.miaixz.bus.vortex.handler.ErrorsHandler;
import org.miaixz.bus.vortex.handler.VortexHandler;
import org.miaixz.bus.vortex.magic.Delegate;
import org.miaixz.bus.vortex.magic.GrpcCall;
import org.miaixz.bus.vortex.magic.Principal;
import org.miaixz.bus.vortex.provider.AudienceResolver;
import org.miaixz.bus.vortex.provider.AuthorizeProvider;
import org.miaixz.bus.vortex.registry.AssetsRegistry;
import org.miaixz.bus.vortex.registry.LimiterRegistry;
import org.miaixz.bus.vortex.routing.GrpcRouter;
import org.miaixz.bus.vortex.routing.LlmRouter;
import org.miaixz.bus.vortex.routing.McpRouter;
import org.miaixz.bus.vortex.routing.MqRouter;
import org.miaixz.bus.vortex.routing.RestRouter;
import org.miaixz.bus.vortex.routing.SdcRouter;
import org.miaixz.bus.vortex.routing.SlugRouter;
import org.miaixz.bus.vortex.routing.WsRouter;
import org.miaixz.bus.vortex.routing.grpc.GrpcExecutor;
import org.miaixz.bus.vortex.routing.llm.LlmExecutor;
import org.miaixz.bus.vortex.routing.llm.LlmFactory;
import org.miaixz.bus.vortex.routing.mcp.McpExecutor;
import org.miaixz.bus.vortex.routing.mq.MqExecutor;
import org.miaixz.bus.vortex.routing.rest.RestExecutor;
import org.miaixz.bus.vortex.routing.sdc.SdcExecutor;
import org.miaixz.bus.vortex.routing.slug.SlugExecutor;
import org.miaixz.bus.vortex.routing.slug.SlugRouteMatcher;
import org.miaixz.bus.vortex.routing.ws.WsExecutor;
import org.miaixz.bus.vortex.strategy.*;
import org.miaixz.bus.vortex.strategy.qualifier.*;
import org.miaixz.bus.vortex.strategy.qualifier.GrpcQualifierStrategy;
import org.miaixz.bus.vortex.strategy.request.*;
import org.miaixz.bus.vortex.strategy.request.GrpcRequestStrategy;
import org.miaixz.bus.vortex.strategy.vetting.*;
import org.miaixz.bus.vortex.strategy.vetting.GrpcVettingStrategy;

import io.netty.channel.ChannelOption;
import io.netty.channel.WriteBufferWaterMark;
import reactor.core.publisher.Mono;
import reactor.netty.http.HttpProtocol;
import reactor.netty.http.server.HttpServer;

/**
 * Configures the Vortex routing gateway and its asset registry lifecycle.
 * <p>
 * This configuration class sets up the complete request processing pipeline for the Vortex API gateway, including:
 * </p>
 * <ul>
 * <li>WebFlux routers delegate REST, WebSocket, MQ and MCP requests to their respective executors.</li>
 * <li>Native gRPC uses the shared WebFlux strategies, handler and protocol router when enabled.</li>
 * <li><b>Executor Beans</b>: Protocol executors that handle actual request execution and response formatting</li>
 * <li><b>Strategy Beans</b>: Request processing strategies (request parsing, vetting, qualification, rate limiting,
 * response formatting)</li>
 * <li><b>Core Component</b>: The main Vortex bean that integrates WebFlux, filters, and the HTTP server</li>
 * </ul>
 * <p>
 * {@link Router} implementations coordinate the WebFlux request flow and {@link Executor} implementations handle
 * protocol-specific work. The native gRPC entry point shares the same service identity, credential authorization and
 * quota components.
 * </p>
 * <p>
 * <b>Supported Protocols:</b>
 * <ul>
 * <li>HTTP/REST (protocol 1): Standard REST API proxying</li>
 * <li>MQ (protocol 2): Message Queue integration</li>
 * <li>MCP (protocol 3): Model Context Protocol Streamable HTTP proxying</li>
 * <li>gRPC (protocol 4): native HTTP/2 forwarding</li>
 * <li>WebSocket (protocol 5): WebSocket connection management</li>
 * <li>LLM (protocol 6): Large language model proxying</li>
 * </ul>
 *
 * @author Kimi Liu
 * @see Router
 * @see Executor
 * @see Strategy
 */
@EnableConfigurationProperties(VortexProperties.class)
@Import(CortexConfiguration.class)
@ImportAutoConfiguration(ErrorsConfiguration.class)
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = { "org.miaixz.bus.vortex.Context", "reactor.netty.http.server.HttpServer" })
@ConditionalOnEnabled(annotation = EnableVortex.class, prefix = GeniusBuilder.VORTEX)
public class VortexConfiguration {

    /** The retired JSON gRPC route and its subpaths are never dispatched as REST. */
    private static final String RETIRED_GRPC_PATH = Symbol.SLASH + "router" + Symbol.SLASH + "grpc";

    /**
     * Bound Vortex configuration properties.
     */
    private final VortexProperties properties;

    /**
     * Application error boundary shared by gateway admission and exception handling.
     */
    private final ErrorBoundary errorBoundary;

    /**
     * Shared error settings used to select the gateway route policy.
     */
    private final Optional<ErrorsProperties> errors;

    /**
     * Stores and validates the Vortex gateway properties and installs performance settings before any runtime Bean is
     * created.
     *
     * @param properties bound configuration properties
     */
    public VortexConfiguration(VortexProperties properties) {
        this(properties, Optional.empty());
    }

    /**
     * Initializes the gateway with its transport settings and the shared route error configuration.
     *
     * @param properties bound gateway configuration properties
     * @param errors     optional shared error settings
     */
    public VortexConfiguration(VortexProperties properties, Optional<ErrorsProperties> errors) {
        this(properties, errors, Optional.empty());
    }

    /**
     * Initializes the gateway with an optional application classifier and observer.
     *
     * @param properties bound gateway configuration
     * @param errors     optional shared error settings
     * @param boundary   optional application error boundary
     */
    @Autowired
    public VortexConfiguration(VortexProperties properties, Optional<ErrorsProperties> errors,
            Optional<ErrorBoundary> boundary) {
        this.errorBoundary = boundary.orElseGet(ErrorBoundary::standard);
        this.properties = properties;
        this.errors = errors;
        this.properties.validate();
        Holder.of(this.properties.getPerformance());
    }

    /**
     * Configures the Vortex request pipeline and returns a factory for unstarted listeners.
     * <p>
     * The codec limit follows the bounded-request limit, multipart parts spill to disk after their configured memory
     * threshold, and {@link AdmissionFilter} is installed before protocol filters. Inbound channels use the unified
     * allocator and configured write-buffer watermarks so downloads remain backpressure-aware.
     * <p>
     * When native gRPC is enabled, the same listener accepts HTTP/1.1 and cleartext HTTP/2. The first WebFlux filter
     * classifies native calls before admission, and the common strategy and handler chain dispatches protocol 4.
     * <p>
     * Each call to {@link Factory#create()} wraps the configured Reactor Netty server in a new {@link Vortex} instance.
     * The listening socket is bound when {@link Vortex#start()} runs.
     *
     * @param filters    A list of all available {@link Filter} beans, injected by Spring.
     * @param handlers   A list of all available {@link Handler} beans, injected by Spring.
     * @param restRouter The REST forwarding router bean.
     * @param mqRouter   The MQ router bean.
     * @param mcpRouter  The MCP router bean.
     * @param grpcRouter The native gRPC router bean.
     * @param wsRouter   The WebSocket router bean.
     * @param llmRouter  The LLM router bean.
     * @param slugRouter The public slug forwarding router bean.
     * @param sdcRouter  The service discovery and configuration router bean.
     * @return factory for the gateway listener
     */
    @Bean
    public Factory vortexServerFactory(
            List<Filter> filters,
            List<Handler> handlers,
            @Qualifier("http") Router<ServerRequest, ?> restRouter,
            @Qualifier("mq") Router<ServerRequest, ?> mqRouter,
            @Qualifier("mcp") Router<ServerRequest, ?> mcpRouter,
            @Qualifier("grpc") Router<ServerRequest, ?> grpcRouter,
            @Qualifier("ws") Router<ServerRequest, ?> wsRouter,
            @Qualifier("llm") Router<ServerRequest, ?> llmRouter,
            @Qualifier("slug") Router<ServerRequest, ?> slugRouter,
            @Qualifier("sdc") Router<ServerRequest, ?> sdcRouter) {
        Map<Integer, Router<ServerRequest, ?>> routers = Map.ofEntries(
                // HTTP outbound routes, each with its own strategy chain and executor.
                Map.entry(Args.ROUTE_REST, restRouter),
                Map.entry(Args.ROUTE_LLM, llmRouter),
                Map.entry(Args.ROUTE_SLUG, slugRouter),
                Map.entry(Args.ROUTE_SDC, sdcRouter),
                // Protocol and message broker adapters.
                Map.entry(Args.ROUTE_MQ, mqRouter),
                Map.entry(Args.ROUTE_MCP, mcpRouter),
                Map.entry(Args.ROUTE_GRPC, grpcRouter),
                Map.entry(Args.ROUTE_WS, wsRouter));
        VortexHandler vortexHandler = new VortexHandler(handlers, routers);

        String routePath = this.properties.getPath();
        routePath = StringKit.isBlank(routePath) ? Symbol.SLASH + Symbol.STAR + Symbol.STAR : routePath.trim();
        if (Symbol.SLASH.equals(routePath)) {
            routePath = Symbol.SLASH + Symbol.STAR + Symbol.STAR;
        } else {
            if (!routePath.startsWith(Symbol.SLASH)) {
                routePath = Symbol.SLASH + routePath;
            }
            while (routePath.length() > 1 && routePath.endsWith(Symbol.SLASH)) {
                routePath = routePath.substring(0, routePath.length() - 1);
            }
            if (!routePath.endsWith(Symbol.SLASH + Symbol.STAR + Symbol.STAR)) {
                routePath = routePath + Symbol.SLASH + Symbol.STAR + Symbol.STAR;
            }
        }

        var grpc = this.properties.getGrpc();
        RouterFunction<ServerResponse> routerFunction = RouterFunctions
                .route(request -> grpc.isEnabled() && GrpcCall.isCandidate(request.exchange()), vortexHandler::handle)
                .and(RouterFunctions.route(RequestPredicates.path(routePath), vortexHandler::handle));

        ServerCodecConfigurer configurer = ServerCodecConfigurer.create();
        configurer.defaultCodecs()
                .maxInMemorySize(Math.toIntExact(this.properties.getPerformance().getMaxBufferedRequestSize()));
        DefaultPartHttpMessageReader partReader = new DefaultPartHttpMessageReader();
        partReader.setMaxInMemorySize(this.properties.getPerformance().getMultipartMemoryThresholdBytes());
        partReader.setMaxDiskUsagePerPart(this.properties.getPerformance().getMaxMultipartRequestSize());
        configurer.defaultCodecs().multipartReader(new MultipartHttpMessageReader(partReader));

        WebHandler webHandler = RouterFunctions.toWebHandler(routerFunction);
        AdmissionFilter admissionFilter = new AdmissionFilter(this.errorBoundary);
        var policy = this.errors.map(settings -> ErrorsConfiguration.policy(settings, Target.VORTEX)).orElse(null);
        HttpHandler httpHandler = WebHttpHandlerBuilder.webHandler(webHandler).filters(list -> {
            list.add((exchange, chain) -> {
                ReactiveErrorHandler.bindBoundary(exchange, this.errorBoundary);
                if (policy != null) {
                    ReactiveErrorHandler.bindPolicy(exchange, policy);
                }
                String path = exchange.getRequest().getURI().getRawPath();
                if (path.equals(RETIRED_GRPC_PATH) || path.startsWith(RETIRED_GRPC_PATH + Symbol.SLASH)
                        || GrpcCall.markCandidate(exchange) && !grpc.isEnabled()) {
                    exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
                    return exchange.getResponse().setComplete();
                }
                return chain.filter(exchange);
            });
            list.add(admissionFilter);
            list.addAll(filters);
        }).exceptionHandlers(list -> list.add(new ErrorsHandler(policy, this.errorBoundary)))
                .codecConfigurer(configurer).build();

        ReactorHttpHandlerAdapter adapter = new ReactorHttpHandlerAdapter(
                ReactiveResponseGuard.guard(httpHandler, this.errorBoundary));
        WriteBufferWaterMark writeWaterMark = new WriteBufferWaterMark(
                this.properties.getPerformance().getWriteBufferLowWatermarkBytes(),
                this.properties.getPerformance().getWriteBufferHighWatermarkBytes());
        HttpServer server = HttpServer.create().option(ChannelOption.ALLOCATOR, Holder.allocator())
                .childOption(ChannelOption.ALLOCATOR, Holder.allocator())
                .childOption(ChannelOption.WRITE_BUFFER_WATER_MARK, writeWaterMark)
                .port(this.properties.getPort() != Normal._0 ? this.properties.getPort() : Port._8765.getPort());
        if (grpc.isEnabled()) {
            server = server.protocol(HttpProtocol.HTTP11, HttpProtocol.H2C).http2Settings(
                    settings -> settings.maxHeaderListSize(grpc.getMaxHeaderListBytes())
                            .maxConcurrentStreams(grpc.getMaxStreamsPerConnection()));
        }
        HttpServer listener = server.handle(adapter);
        return () -> new Vortex(listener);
    }

    /**
     * Registers the native gRPC router in the shared protocol dispatcher.
     *
     * @param executor native streaming executor
     * @return router for protocol 4
     */
    @Bean(name = "grpc")
    @ConditionalOnMissingBean(name = "grpc")
    public Router<ServerRequest, ServerResponse> grpc(GrpcExecutor executor) {
        return new GrpcRouter(executor);
    }

    /**
     * Configures the native executor that confirms a target and streams through Egress.
     *
     * @param registry   shared registry and instance selector
     * @param identities shared service identity adapter
     * @return configured native executor
     */
    @Bean
    @ConditionalOnMissingBean(GrpcExecutor.class)
    public GrpcExecutor grpcExecutor(AssetsRegistry registry, IdentityGuard identities) {
        return new GrpcExecutor(registry, identities, properties.getGrpc().getResponseIdleTimeout());
    }

    /**
     * Configures the native request stage with call timing and capacity limits.
     *
     * @return configured native request strategy
     */
    @Bean
    public GrpcRequestStrategy grpcRequestStrategy() {
        var grpc = properties.getGrpc();
        return new GrpcRequestStrategy(grpc.getMaxConcurrentCalls(), grpc.getMaxCallDuration());
    }

    /**
     * Registers the native transport and metadata checks before asset qualification.
     *
     * @return native vetting strategy
     */
    @Bean
    public GrpcVettingStrategy grpcVettingStrategy() {
        return new GrpcVettingStrategy();
    }

    /**
     * Registers native asset qualification and shared authorization with listener-specific limits.
     *
     * @param registry   shared registry and instance selector
     * @param identities shared service identity adapter
     * @param authorizer shared client credential authorizer
     * @return configured native qualification strategy
     */
    @Bean
    public GrpcQualifierStrategy grpcQualifierStrategy(
            AssetsRegistry registry,
            IdentityGuard identities,
            CredentialAuthorizer authorizer) {
        var grpc = properties.getGrpc();
        return new GrpcQualifierStrategy(registry, identities, authorizer, grpc.getMaxConcurrentAuthorization(),
                grpc.getAuthorizationTimeout());
    }

    /**
     * Registers the listener with Spring-managed startup and shutdown.
     * <p>
     * The default listener is registered when {@code bus.vortex.auto-start} is {@code true} or omitted and the
     * application supplies no {@link Vortex} bean. Setting the property to {@code false} lets the application use the
     * factory to manage the listener lifecycle directly.
     *
     * @param factory gateway server factory
     * @return listener for Spring to start and stop
     */
    @Bean(initMethod = "start", destroyMethod = "stop")
    @ConditionalOnMissingBean(Vortex.class)
    @ConditionalOnProperty(prefix = GeniusBuilder.VORTEX, name = "auto-start", havingValue = "true", matchIfMissing = true)
    public Vortex vortex(Factory factory) {
        return factory.create();
    }

    /**
     * Configures the ForwardedHeaderTransformer bean.
     * <p>
     * This transformer processes proxy headers (X-Forwarded-For, X-Forwarded-Proto, Forwarded) to correctly identify
     * the original client IP address, protocol, and host when the application is behind a reverse proxy (e.g., Nginx,
     * HAProxy, AWS ELB).
     * <p>
     * Since Spring Framework 7.1 the header naming must be chosen explicitly, so {@code false} selects the
     * {@code X-Forwarded-*} family (the Spring Boot default) instead of the RFC 7239 {@code Forwarded} header. The
     * {@code X-Forwarded-Prefix} header is intentionally not applied, as Vortex strips proxy headers and normalizes
     * them into the request context before routing.
     *
     * @return A new {@link ForwardedHeaderTransformer} instance.
     */
    @Bean
    @ConditionalOnMissingBean(ForwardedHeaderTransformer.class)
    public ForwardedHeaderTransformer forwardedHeaderTransformer() {
        return new ForwardedHeaderTransformer(false);
    }

    /**
     * Configures and provides the MCP router bean. This router is responsible for handling MCP (Model Context
     * Protocol)-specific routing logic.
     *
     * @param executor The McpExecutor instance to be used by the router.
     * @return A new instance of McpRouter.
     */
    @Bean(name = "mcp")
    @ConditionalOnMissingBean(name = "mcp")
    public Router<ServerRequest, ServerResponse> mcp(McpExecutor executor) {
        return new McpRouter(executor);
    }

    /**
     * Configures and provides the MQ router bean. This router is responsible for handling Message Queue-specific
     * routing logic.
     *
     * @param executor The MqExecutor instance to be used by the router.
     * @return A new instance of MqRouter.
     */
    @Bean(name = "mq")
    @ConditionalOnMissingBean(name = "mq")
    public Router<ServerRequest, ServerResponse> mq(MqExecutor executor) {
        return new MqRouter(executor);
    }

    /**
     * Configures and provides the HTTP/REST router bean. This router is responsible for handling HTTP-specific routing
     * logic.
     * <p>
     * Note: The method name is {@code rest} to align with the new architecture naming convention (RestExecutor), but
     * the bean name remains {@code "http"} for backward compatibility with existing configurations.
     *
     * @param executor The RestExecutor instance to be used by the router.
     * @return A new instance of RestRouter.
     */
    @Bean(name = "http")
    @ConditionalOnMissingBean(name = "http")
    public Router<ServerRequest, ServerResponse> rest(RestExecutor executor) {
        return new RestRouter(executor);
    }

    /**
     * Configures and provides the WebSocket router bean. This router is responsible for handling WebSocket-specific
     * routing logic.
     *
     * @param executor The WsExecutor instance to be used by the router.
     * @return A new instance of WsRouter.
     */
    @Bean(name = "ws")
    @ConditionalOnMissingBean(name = "ws")
    public Router<ServerRequest, ServerResponse> ws(WsExecutor executor) {
        return new WsRouter(executor);
    }

    /**
     * Configures and provides the LLM router bean. This router is responsible for handling Large Language Model proxy
     * routing logic.
     *
     * @param executor The LlmExecutor instance to be used by the router.
     * @return A new instance of LlmRouter.
     */
    @Bean(name = "llm")
    @ConditionalOnMissingBean(name = "llm")
    public Router<ServerRequest, ServerResponse> llm(LlmExecutor executor) {
        return new LlmRouter(executor);
    }

    /**
     * Provides the service discovery and configuration router.
     *
     * @param executor SDC executor
     * @return SDC router
     */
    @Bean(name = "sdc")
    @ConditionalOnMissingBean(name = "sdc")
    public Router<ServerRequest, ServerResponse> sdc(SdcExecutor executor) {
        return new SdcRouter(executor);
    }

    /**
     * Configures and provides the public slug forwarding router bean.
     *
     * @param executor The SlugExecutor instance to be used by the router.
     * @return A new instance of SlugRouter.
     */
    @Bean(name = "slug")
    @ConditionalOnMissingBean(name = "slug")
    public Router<ServerRequest, ServerResponse> slug(SlugExecutor executor) {
        return new SlugRouter(executor);
    }

    /**
     * Provides the McpExecutor bean. This executor proxies standard MCP Streamable HTTP requests.
     *
     * @return A new instance of McpExecutor.
     */
    @Bean
    @ConditionalOnMissingBean(McpExecutor.class)
    public McpExecutor mcpExecutor() {
        return new McpExecutor();
    }

    /**
     * Provides the MqExecutor bean. This executor handles sending messages to a message queue.
     * <p>
     * Uses {@link Holder#get()} to obtain the global Performance configuration installed by this configuration's
     * constructor before executor Beans are created.
     *
     * @param mq outbound MQ resource owner
     * @return MQ route executor
     */
    @Bean
    @ConditionalOnMissingBean(MqExecutor.class)
    public MqExecutor mqExecutor(Egress.Mq mq) {
        return new MqExecutor(mq);
    }

    /**
     * Provides the producer cache and worker pool for outbound MQ messages.
     *
     * @return MQ resource owner
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(Egress.Mq.class)
    public Egress.Mq mqEgress() {
        return new Egress.Mq();
    }

    /**
     * Creates the HTTP proxy executor using the shared egress client.
     *
     * @return REST executor
     */
    @Bean
    @ConditionalOnMissingBean(RestExecutor.class)
    public RestExecutor restExecutor() {
        return new RestExecutor();
    }

    /**
     * Provides the HTTP relay for the service discovery and configuration route.
     *
     * @return SDC executor
     */
    @Bean
    @ConditionalOnMissingBean(SdcExecutor.class)
    public SdcExecutor sdcExecutor() {
        return new SdcExecutor();
    }

    /**
     * Provides the WsExecutor bean. This executor is responsible for managing WebSocket connections and sessions.
     *
     * @return A new instance of WsExecutor.
     */
    @Bean
    @ConditionalOnMissingBean(WsExecutor.class)
    public WsExecutor wsExecutor() {
        return new WsExecutor();
    }

    /**
     * Provides the LlmFactory bean. This factory creates and caches LLM provider instances.
     *
     * @return A new instance of LlmFactory.
     */
    @Bean
    @ConditionalOnMissingBean(LlmFactory.class)
    public LlmFactory llmProviderFactory() {
        return new LlmFactory();
    }

    /**
     * Provides the LlmExecutor bean. This executor handles LLM proxy requests.
     *
     * @param providerFactory The LLM provider factory.
     * @return A new instance of LlmExecutor.
     */
    @Bean
    @ConditionalOnMissingBean(LlmExecutor.class)
    public LlmExecutor llmExecutor(LlmFactory providerFactory) {
        return new LlmExecutor(providerFactory);
    }

    /**
     * Provides the public slug forwarding executor bean.
     *
     * @param matcher The slug route matcher.
     * @return A new instance of SlugExecutor.
     */
    @Bean
    @ConditionalOnMissingBean(SlugExecutor.class)
    public SlugExecutor slugExecutor(SlugRouteMatcher matcher) {
        return new SlugExecutor(matcher);
    }

    /**
     * Provides the public slug route matcher bean.
     *
     * @param registry The assets registry.
     * @return A new instance of SlugRouteMatcher.
     */
    @Bean
    @ConditionalOnMissingBean(SlugRouteMatcher.class)
    public SlugRouteMatcher slugRouteMatcher(AssetsRegistry registry) {
        return new SlugRouteMatcher(registry, properties.getAssets().getSlugMethod());
    }

    /**
     * Provides the AssetsRegistry bean with the effective route-key strategy.
     *
     * @param keyingProvider optional route-key strategy bean
     * @return assets registry
     */
    @Bean
    @ConditionalOnMissingBean(AssetsRegistry.class)
    public AssetsRegistry assetsRegistry(
            @Qualifier("registryKeying") ObjectProvider<Keying<Keying.RegistrySpec>> keyingProvider) {
        return new AssetsRegistry(keyingProvider.getIfAvailable(() -> RegistryGenerator.INSTANCE));
    }

    /**
     * Provides a fail-closed authorization provider when applications do not supply one.
     * <p>
     * Anonymous routes with {@code policy=0} do not invoke this provider. Protected routes require applications to
     * provide a real {@link AuthorizeProvider}; otherwise authorization fails instead of silently allowing access.
     *
     * @return A conservative default authorization provider.
     */
    @Bean
    @ConditionalOnMissingBean(AuthorizeProvider.class)
    public AuthorizeProvider authorizeProvider() {
        return new AuthorizeProvider() {

            /**
             * Rejects protected routes when no application-specific authorization provider is configured.
             *
             * @param principal The principal to authorize.
             * @return A classified authorization rejection.
             */
            @Override
            public Mono<Delegate> authorize(Principal principal) {
                return Mono.just(rejectCredential(Delegate.Failure.UNAUTHENTICATED));
            }

        };
    }

    /**
     * Exposes the shared authorization provider adapter for native gRPC.
     *
     * @param provider configured client authorization provider
     * @return adapter that classifies the provider response
     */
    @Bean
    @ConditionalOnMissingBean(CredentialAuthorizer.class)
    public CredentialAuthorizer credentialAuthorizer(AuthorizeProvider provider) {
        return new CredentialAuthorizer(provider);
    }

    /**
     * Provides the basic request strategy bean. This strategy initializes request metadata without protocol-specific
     * body parsing.
     *
     * @return A new instance of RequestStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(RequestStrategy.class)
    public RequestStrategy requestStrategy() {
        return new RequestStrategy();
    }

    /**
     * Provides the REST request strategy bean. This strategy parses REST/API request parameters.
     *
     * @return A new instance of RestRequestStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(RestRequestStrategy.class)
    public RestRequestStrategy restRequestStrategy() {
        return new RestRequestStrategy();
    }

    /**
     * Provides the CST request strategy bean. This strategy uses REST-like parameter parsing with CST-specific chain
     * typing.
     *
     * @return A new instance of CstRequestStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(CstRequestStrategy.class)
    public CstRequestStrategy cstRequestStrategy() {
        return new CstRequestStrategy();
    }

    /**
     * Provides the MCP request strategy bean. This strategy passes MCP requests through without body parsing.
     *
     * @return A new instance of McpRequestStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(McpRequestStrategy.class)
    public McpRequestStrategy mcpRequestStrategy() {
        return new McpRequestStrategy();
    }

    /**
     * Provides the service discovery and configuration request strategy.
     *
     * @return SDC request strategy
     */
    @Bean
    @ConditionalOnMissingBean(SdcRequestStrategy.class)
    public SdcRequestStrategy sdcRequestStrategy() {
        return new SdcRequestStrategy();
    }

    /**
     * Provides the public slug request strategy bean.
     *
     * @param matcher The slug route matcher.
     * @return A new instance of SlugRequestStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(SlugRequestStrategy.class)
    public SlugRequestStrategy slugRequestStrategy(SlugRouteMatcher matcher) {
        return new SlugRequestStrategy(matcher);
    }

    /**
     * Provides the basic vetting strategy bean. This strategy supplies common undefined-value validation,
     * authorization-attribute merge, and request metadata enrichment for routes that do not yet have protocol-specific
     * vetting.
     *
     * @return A new instance of VettingStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(VettingStrategy.class)
    public VettingStrategy vettingStrategy() {
        return new VettingStrategy();
    }

    /**
     * Provides the REST vetting strategy bean. This strategy validates REST/API parameters and timestamps before route
     * assets are resolved.
     *
     * @param auth bound request-signature and timestamp configuration
     * @return A new instance of RestVettingStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(RestVettingStrategy.class)
    public RestVettingStrategy restVettingStrategy(AuthProperties auth) {
        return new RestVettingStrategy(auth.getGuard().getSigning());
    }

    /**
     * Provides the CST vetting strategy bean. This strategy supplies CST-specific strategy typing while using common
     * vetting behavior.
     *
     * @return A new instance of CstVettingStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(CstVettingStrategy.class)
    public CstVettingStrategy cstVettingStrategy() {
        return new CstVettingStrategy();
    }

    /**
     * Provides the MCP vetting strategy bean. This strategy validates MCP Streamable HTTP rules and optional route
     * signatures using the asset already stored in the request context.
     *
     * @return A new instance of McpVettingStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(McpVettingStrategy.class)
    public McpVettingStrategy mcpVettingStrategy() {
        return new McpVettingStrategy();
    }

    /**
     * Provides the service discovery and configuration vetting strategy.
     *
     * @return SDC vetting strategy
     */
    @Bean
    @ConditionalOnMissingBean(SdcVettingStrategy.class)
    public SdcVettingStrategy sdcVettingStrategy() {
        return new SdcVettingStrategy();
    }

    /**
     * Provides the public slug vetting strategy bean.
     *
     * @return A new instance of SlugVettingStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(SlugVettingStrategy.class)
    public SlugVettingStrategy slugVettingStrategy() {
        return new SlugVettingStrategy();
    }

    /**
     * Provides the basic qualifier strategy bean. This strategy resolves route assets and applies authorization for
     * routes that do not yet have protocol-specific qualification.
     *
     * @param authorizeProvider The AuthorizeProvider for handling authorization logic.
     * @param assetsRegistry    The AssetsRegistry for accessing API asset information.
     * @param identities        The shared adapter for service identity on resolved assets.
     * @return A new instance of QualifierStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(QualifierStrategy.class)
    public QualifierStrategy qualifierStrategy(
            AuthorizeProvider authorizeProvider,
            AssetsRegistry assetsRegistry,
            IdentityGuard identities) {
        return new QualifierStrategy(authorizeProvider, assetsRegistry, identities);
    }

    /**
     * Creates the gateway identity adapter with the shared rule evaluator and trusted audience resolver.
     *
     * @param identity         shared service identity evaluator
     * @param audienceResolver resolver for outbound audiences of registered applications
     * @return gateway service identity adapter
     */
    @Bean
    @ConditionalOnMissingBean(IdentityGuard.class)
    public IdentityGuard vortexIdentityGuard(
            GuardEvaluator identity,
            ObjectProvider<AudienceResolver> audienceResolver) {
        return new IdentityGuard(identity, audienceResolver.getIfAvailable(() -> appId -> null)::resolve);
    }

    /**
     * Creates the reactive client for the configured Cortex gateway and signs each outbound request.
     * <p>
     * The normalized origin and actual request path must satisfy the deployment endpoint and the outbound rules before
     * the client may attach a credential for the configured gateway.
     *
     * @param identity    shared service identity evaluator
     * @param auth        bound Auth settings for the configured gateway audience
     * @param environment deployment configuration containing the gateway endpoint and response size limit
     * @return gateway client that sends signed requests without following redirects
     */
    @Bean
    @ConditionalOnProperty(prefix = GeniusBuilder.AUTH_GUARD, name = "enabled", havingValue = "true")
    @ConditionalOnProperty(prefix = GeniusBuilder.AUTH_GUARD, name = "outbound.gateway-endpoint")
    WebClient cortexGatewayWebClient(GuardEvaluator identity, AuthProperties auth, Environment environment) {
        String prefix = GeniusBuilder.AUTH_GUARD + ".outbound.";
        URI gateway = URI.create(environment.getRequiredProperty(prefix + "gateway-endpoint"));
        if (gateway.getRawQuery() != null) {
            throw new IllegalArgumentException("The Cortex gateway endpoint must not include a query");
        }
        Address origin = gatewayAddress(gateway);
        int responseBytes = environment.getProperty(
                prefix + "gateway-response-bytes",
                Integer.class,
                Normal._16 * Normal._1024 * Normal._1024);
        return Egress.Http.gatewayClient(gateway, responseBytes, (request, next) -> {
            URI target = request.url();
            Address destination = gatewayAddress(target);
            if (!origin.scheme().equals(destination.scheme()) || !origin.host().equals(destination.host())
                    || origin.port() != destination.port()) {
                throw new IllegalArgumentException("The Cortex request must target the configured gateway");
            }
            String token = identity.outbound(
                    null,
                    auth.getGuard().getOutbound().gateway(),
                    target.getRawPath(),
                    GuardEvaluator.Mode.REQUIRED,
                    null,
                    false);
            if (StringKit.isBlank(token)) {
                throw new IllegalStateException("The Cortex request requires outbound service identity");
            }
            var signed = ClientRequest.from(request).headers(headers -> {
                identity.forwardHeaders(null, token, headers.headerNames(), headers::remove, headers::set);
                headers.remove(Http.Header.HOST);
            }).build();
            return next.exchange(signed);
        });
    }

    /**
     * Validates an HTTP target and resolves its effective origin without DNS lookup.
     *
     * @param uri gateway endpoint or actual request target
     * @return validated address
     */
    private static Address gatewayAddress(URI uri) {
        if (!(Protocol.HTTP.name.equalsIgnoreCase(uri.getScheme())
                || Protocol.HTTPS.name.equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("A valid Cortex gateway HTTP address is required");
        }
        return Address.from(uri);
    }

    /**
     * Provides the REST qualifier strategy bean. This strategy resolves REST/API route assets and applies authorization
     * before REST vetting.
     *
     * @param authorizeProvider The AuthorizeProvider for handling authorization logic.
     * @param assetsRegistry    The AssetsRegistry for accessing API asset information.
     * @param identities        The service identity adapter for the resolved REST asset.
     * @return A new instance of RestQualifierStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(RestQualifierStrategy.class)
    public RestQualifierStrategy restQualifierStrategy(
            AuthorizeProvider authorizeProvider,
            AssetsRegistry assetsRegistry,
            IdentityGuard identities) {
        return new RestQualifierStrategy(authorizeProvider, assetsRegistry, identities);
    }

    /**
     * Provides the CST qualifier strategy bean. This strategy resolves URL-based CST route assets.
     *
     * @param authorizeProvider The AuthorizeProvider for handling authorization logic.
     * @param assetsRegistry    The AssetsRegistry for accessing API asset information.
     * @param identities        Shared gateway service identity adapter.
     * @return A new instance of CstQualifierStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(CstQualifierStrategy.class)
    public CstQualifierStrategy cstQualifierStrategy(
            AuthorizeProvider authorizeProvider,
            AssetsRegistry assetsRegistry,
            IdentityGuard identities) {
        return new CstQualifierStrategy(authorizeProvider, assetsRegistry, identities);
    }

    /**
     * Provides the MCP qualifier strategy bean. This strategy resolves MCP ingress route assets and applies
     * authorization before MCP vetting.
     *
     * @param authorizeProvider The AuthorizeProvider for handling authorization logic.
     * @param assetsRegistry    The AssetsRegistry for accessing API asset information.
     * @param identities        Shared gateway service identity adapter.
     * @return A new instance of McpQualifierStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(McpQualifierStrategy.class)
    public McpQualifierStrategy mcpQualifierStrategy(
            AuthorizeProvider authorizeProvider,
            AssetsRegistry assetsRegistry,
            IdentityGuard identities) {
        return new McpQualifierStrategy(authorizeProvider, assetsRegistry, identities);
    }

    /**
     * Qualifies the SDC request against registered API assets.
     *
     * @param authorizeProvider shared authorization provider
     * @param assetsRegistry    runtime asset registry
     * @param identities        shared gateway service identity adapter
     * @return SDC qualification strategy
     */
    @Bean
    public SdcQualifierStrategy sdcQualifierStrategy(
            AuthorizeProvider authorizeProvider,
            AssetsRegistry assetsRegistry,
            IdentityGuard identities) {
        return new SdcQualifierStrategy(authorizeProvider, assetsRegistry, identities);
    }

    /**
     * Provides the LimitStrategy bean. This strategy applies rate limiting to requests.
     *
     * @param limiterRegistryProvider The LimiterRegistry provider for managing rate limiter configurations.
     * @return A new instance of LimitStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(LimiterStrategy.class)
    public LimiterStrategy limitStrategy(ObjectProvider<LimiterRegistry> limiterRegistryProvider) {
        return new LimiterStrategy(limiterRegistryProvider.getIfAvailable(LimiterRegistry::new));
    }

    /**
     * Provides the public slug qualifier strategy bean.
     *
     * @param matcher           The slug route matcher.
     * @param authorizeProvider The AuthorizeProvider for handling authorization logic.
     * @param identities        Shared gateway service identity adapter.
     * @return A new instance of SlugQualifierStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(SlugQualifierStrategy.class)
    public SlugQualifierStrategy slugQualifierStrategy(
            SlugRouteMatcher matcher,
            AuthorizeProvider authorizeProvider,
            IdentityGuard identities) {
        return new SlugQualifierStrategy(matcher, authorizeProvider, identities);
    }

    /**
     * Provides the ResponseStrategy bean. This strategy handles response formatting, e.g., converting JSON to XML
     * responses when requested.
     *
     * @return A new instance of ResponseStrategy.
     */
    @Bean
    @ConditionalOnMissingBean(ResponseStrategy.class)
    public ResponseStrategy responseStrategy() {
        return new ResponseStrategy();
    }

    /**
     * Defines the StrategyFactory bean. This factory is responsible for providing the correct chain of {@link Strategy}
     * instances based on the incoming request. Spring will inject all available {@link Strategy} beans into the
     * constructor.
     *
     * @param strategies A list of all available {@link Strategy} beans, injected by Spring.
     * @return A new instance of StrategyFactory.
     */
    @Bean
    @ConditionalOnMissingBean(StrategyFactory.class)
    public StrategyFactory strategyFactory(List<Strategy> strategies) {
        return new StrategyFactory(strategies);
    }

    /**
     * Defines the PrimaryFilter bean. This filter acts as the main entry point and dispatcher for a dynamic chain of
     * strategies. Spring will inject the {@link StrategyFactory} bean into the constructor. Since PrimaryFilter
     * implements {@link org.springframework.web.server.WebFilter} and is annotated with {@code @Order}, Spring Boot
     * will automatically register it in the WebFlux filter chain.
     *
     * @param strategyFactory The StrategyFactory instance.
     * @param identities      The service identity adapter for inbound and outbound requests.
     * @param auth            The configuration of client Guard checks.
     * @return A new instance of PrimaryFilter.
     */
    @Bean
    @ConditionalOnMissingBean(PrimaryFilter.class)
    public PrimaryFilter primaryFilter(StrategyFactory strategyFactory, IdentityGuard identities, AuthProperties auth) {
        return new PrimaryFilter(strategyFactory, identities, auth.getGuard());
    }

}
