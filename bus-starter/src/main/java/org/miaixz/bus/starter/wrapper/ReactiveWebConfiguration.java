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
package org.miaixz.bus.starter.wrapper;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBuffers;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.server.WebFilter;

import org.miaixz.bus.base.spring.BaseController;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.data.id.ID;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.extra.json.JsonFactory;
import org.miaixz.bus.extra.json.JsonProvider;
import org.miaixz.bus.extra.json.JsonReadOptions;
import org.miaixz.bus.spring.context.ContextState;
import org.miaixz.bus.spring.context.ContextTransfer;
import org.miaixz.bus.spring.context.resolver.ContextResolver;
import org.miaixz.bus.spring.context.resolver.ContextResolver.Request;
import org.miaixz.bus.spring.context.spi.ContextProvider;
import org.miaixz.bus.spring.context.task.ReactiveExecutor;
import org.miaixz.bus.spring.web.accessor.ReactiveRequestAccessor;
import org.miaixz.bus.spring.web.binding.RequestBindingOptions;
import org.miaixz.bus.spring.web.configurer.RequestWebFluxConfigurer;
import org.miaixz.bus.spring.web.converter.ReactiveJsonReader;
import org.miaixz.bus.spring.web.handler.ReactiveMessageHandler;
import org.miaixz.bus.spring.web.resolver.ReactiveRequestResolver;
import org.miaixz.bus.starter.GeniusBuilder;
import org.miaixz.bus.starter.auth.AuthConfiguration.ReactiveGuard;
import org.miaixz.bus.starter.context.WebProperties;
import org.miaixz.bus.starter.wrapper.binding.RequestBindingProperties;
import org.miaixz.bus.starter.wrapper.converter.MessageConverterProperties;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Integrates reactive controllers with Bus request binding, identity propagation and public error responses.
 *
 * @author Kimi Liu
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnClass(name = "org.springframework.web.reactive.DispatcherHandler")
@EnableConfigurationProperties({ RequestBindingProperties.class, MessageConverterProperties.class,
        WebProperties.class })
public class ReactiveWebConfiguration {

    /**
     * JSON provider selected for this application.
     */
    private final JsonProvider provider;

    /**
     * Request limits shared with the Servlet binder.
     */
    private final RequestBindingOptions options;

    /**
     * Reader used by implicit request objects and single JSON request bodies.
     */
    private final ReactiveJsonReader reader;

    /**
     * Whether implicit request object binding is enabled.
     */
    private final boolean binding;

    /**
     * Whether to register the Bus JSON reader and message writer.
     */
    private final boolean converters;

    /**
     * Shared virtual thread executor, when supplied by the application or enabled for base controllers.
     */
    private final ObjectProvider<ReactiveExecutor> execution;

    /**
     * Creates the reactive integration from the same properties used by MVC.
     *
     * @param providers  application JSON provider
     * @param limits     optional application binding limits
     * @param properties request object binding settings
     * @param messages   JSON conversion settings
     * @param web        request body limit
     * @param factory    application source for the JSON type policy and optional executor
     */
    public ReactiveWebConfiguration(ObjectProvider<JsonProvider> providers,
            ObjectProvider<RequestBindingOptions> limits, RequestBindingProperties properties,
            MessageConverterProperties messages, WebProperties web, BeanFactory factory) {
        this.execution = factory.getBeanProvider(ReactiveExecutor.class);
        this.provider = providers.getIfAvailable(JsonFactory::get);
        this.options = limits.getIfAvailable(RequestBindingOptions::new);
        this.binding = properties.isEnabled();
        this.converters = messages.isEnabled();
        int limit = web.requestBodyLimit(options);
        this.reader = new ReactiveJsonReader(provider, new JsonReadOptions(messages.typeFilter(factory)), limit,
                binding);
    }

    /**
     * Supplies the WebFlux configurer with the shared JSON reader and optional blocking executor.
     *
     * @return the request processing configurer
     */
    @Bean
    @ConditionalOnMissingBean(RequestWebFluxConfigurer.class)
    public RequestWebFluxConfigurer requestWebFluxConfigurer() {
        return new RequestWebFluxConfigurer(options, reader, execution, binding, converters);
    }

    /**
     * Applies identity protection to explicit WebFlux model attributes only when request binding is enabled.
     */
    @ControllerAdvice
    @ConditionalOnProperty(prefix = GeniusBuilder.WRAPPER_REQUEST_BINDING, name = Normal.ENABLED, matchIfMissing = true)
    static class ReactiveModelAdvice extends ReactiveRequestResolver.ModelAdvice {

        /**
         * Creates advice for identity binding on explicit model attributes.
         */
        ReactiveModelAdvice() {
        }

    }

    /**
     * Shares request identity resolution with reactive controllers that enable authentication alone.
     */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(WebProperties.class)
    @ConditionalOnProperty(prefix = GeniusBuilder.CONTEXT_WEB, name = Normal.ENABLED, matchIfMissing = true)
    public static class ContextConfiguration implements InitializingBean, DisposableBean {

        /**
         * Shared scheduler hook key, scoped to HTTP continuations.
         */
        private static final String KEY = ContextConfiguration.class.getName();

        /**
         * Number of active contexts sharing the same Reactor scheduler hook.
         */
        private static int users;

        /**
         * Creates the configuration that manages request context propagation for this application.
         */
        public ContextConfiguration() {
        }

        /**
         * Installs the propagation hook once across coexisting WebFlux application contexts.
         */
        @Override
        public void afterPropertiesSet() {
            synchronized (ContextConfiguration.class) {
                if (users++ == 0) {
                    Schedulers.onScheduleHook(KEY, ContextTransfer::dispatch);
                }
            }
        }

        /**
         * Removes only the hook owned by this configuration.
         */
        @Override
        public void destroy() {
            synchronized (ContextConfiguration.class) {
                if (--users == 0) {
                    Schedulers.resetOnScheduleHook(KEY);
                }
            }
        }

        /**
         * Supplies the application's single bounded request reader.
         *
         * @param web    common web properties
         * @param limits optional binding limits
         * @return request reader
         */
        @Bean
        @ConditionalOnMissingBean(ReactiveRequestAccessor.class)
        ReactiveRequestAccessor reactiveRequestAccessor(
                WebProperties web,
                ObjectProvider<RequestBindingOptions> limits) {
            return new ReactiveRequestAccessor(web.getMaxJsonDepth(),
                    web.requestBodyLimit(limits.getIfAvailable(RequestBindingOptions::new)));
        }

        /**
         * Resolves credentials off the event loop and scopes request values to the downstream subscription.
         *
         * @param providers ordered identity providers
         * @param web       selected request fields
         * @param reader    reactive request reader
         * @param guards    optional authentication integration
         * @return request-scoped context filter
         */
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE + Normal._30)
        WebFilter requestContextWebFilter(
                List<ContextProvider> providers,
                WebProperties web,
                ReactiveRequestAccessor reader,
                ObjectProvider<ReactiveGuard> guards) {
            var resolver = new ContextResolver(providers);
            var guard = guards.getIfAvailable();
            var names = web.getParameters();
            return (exchange, chain) -> Mono.fromCallable(() -> {
                var headers = exchange.getRequest().getHeaders().toSingleValueMap();
                return resolver.resolve(
                        ID.objectId(),
                        Http.Auth.bearerCredential(headers),
                        Http.Auth.apiKeyCredential(headers));
            }).subscribeOn(Schedulers.boundedElastic()).flatMap(initial -> {
                boolean restricted = guard != null && guard.restricted();
                boolean verified = restricted && guard.accepts(exchange);
                boolean permitted = !restricted || verified;
                boolean select = permitted && resolver.needsFields(names, verified);
                return reader.read(exchange, permitted, select).flatMap(snapshot -> {
                    var state = select ? resolver.bind(initial, names, snapshot.request(), verified) : initial;
                    exchange.getAttributes().put(ContextState.class.getName(), state);
                    var active = new AtomicReference<>(snapshot.request());
                    SupplierX<Request> lookup = active::get;
                    var worker = Schedulers.fromExecutor(task -> Schedulers.boundedElastic().schedule(() -> {
                        try (var ignored = ContextTransfer.install(state, lookup)) {
                            task.run();
                        }
                    }));
                    var request = new ServerHttpRequestDecorator(exchange.getRequest()) {

                        /**
                         * Restores the resolved identity when network reads resume on another thread.
                         *
                         * @return the original request buffers in order, without collecting a streaming body
                         */
                        @Override
                        public Flux<DataBuffer> getBody() {
                            var body = snapshot.body() == null ? super.getBody()
                                    : Mono.fromSupplier(
                                            () -> exchange.getResponse().bufferFactory().wrap(snapshot.body())).flux();
                            return body.publishOn(worker, 1).doOnDiscard(DataBuffer.class, DataBuffers::release);
                        }

                    };
                    var scoped = exchange.mutate().request(request).build();
                    return Mono.defer(() -> chain.filter(scoped))
                            .contextWrite(
                                    context -> context.put(ContextState.class, state).put(Request.class, lookup)
                                            .put(ReactiveRequestResolver.class, worker))
                            .subscribeOn(worker).doFinally(signal -> active.set(Request.EMPTY));
                });
            });
        }

    }

    /**
     * Handles single Bus responses without changing streaming codec selection.
     *
     * @param errors public error response boundary
     * @return the application message handler
     */
    @Bean
    @ConditionalOnProperty(prefix = GeniusBuilder.WRAPPER_MESSAGE_CONVERTERS, name = Normal.ENABLED, matchIfMissing = true)
    ReactiveMessageHandler reactiveMessageHandler(ReactiveErrorHandler errors) {
        return new ReactiveMessageHandler(provider, errors);
    }

    /**
     * Uses the configured Bus boundary to redact errors before sending the public application message.
     *
     * @param boundary application error boundary
     * @return reactive error handler ordered before the default WebFlux error page
     */
    @Bean
    @Order(-2)
    @ConditionalOnMissingBean(ReactiveErrorHandler.class)
    ReactiveErrorHandler reactiveErrorHandler(ErrorBoundary boundary) {
        return new ReactiveErrorHandler("webflux", null, ReactiveMessageHandler.errorWriter(provider), boundary);
    }

    /**
     * Keeps Reactor's bounded elastic scheduler as the default for applications without base controllers.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(BaseController.class)
    @EnableConfigurationProperties(ExecutionProperties.class)
    static class ExecutionConfiguration {

        /**
         * Creates the configuration for blocking operations in reactive controllers.
         */
        ExecutionConfiguration() {
        }

        /**
         * Restores the request state for each blocking operation and releases it on the same worker thread.
         *
         * @param properties application concurrency limit
         * @return shared executor for reactive controllers
         */
        @Bean
        @ConditionalOnMissingBean(ReactiveExecutor.class)
        static ReactiveExecutor reactiveExecutor(ExecutionProperties properties) {
            Integer concurrency = properties.concurrency();
            return new ReactiveExecutor(concurrency == null ? Schedulers.DEFAULT_BOUNDED_ELASTIC_SIZE : concurrency,
                    view -> ContextTransfer.install(
                            view.getOrDefault(ContextState.class, ContextState.empty()),
                            view.getOrDefault(Request.class, null)));
        }

    }

    /**
     * Configures the shared limit for blocking controller invocations and deferred operations.
     *
     * @param concurrency maximum active operations, defaulting to Reactor's bounded elastic worker count
     */
    @ConfigurationProperties(prefix = GeniusBuilder.WRAPPER_EXECUTION)
    public record ExecutionProperties(Integer concurrency) {
    }

}
