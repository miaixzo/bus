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
package org.miaixz.bus.starter.context;

import java.util.EnumSet;
import java.util.List;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.Servlet;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.spring.context.spi.ContextProvider;
import org.miaixz.bus.spring.context.web.ContextBindingFilter;
import org.miaixz.bus.spring.web.accessor.ServletRequestAccessor;
import org.miaixz.bus.spring.web.binding.RequestBindingOptions;
import org.miaixz.bus.spring.web.configurer.MessageWebMvcConfigurer;
import org.miaixz.bus.starter.GeniusBuilder;

/**
 * Configures shared Servlet request context and MVC message output.
 *
 * <p>
 * This configuration supplies the shared request accessor for every Servlet application. Context binding is activated
 * by default and can be disabled with {@code bus.context.web.enabled=false}; disabling binding does not create a second
 * request-access implementation for other Servlet integrations.
 *
 * @author Kimi Liu
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass({ Servlet.class, Filter.class, FilterRegistrationBean.class })
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(WebProperties.class)
public class WebConfiguration {

    /**
     * Request size and field selection settings.
     */
    private final WebProperties properties;

    /**
     * Configures Servlet request context binding.
     *
     * @param properties shared web context settings
     */
    public WebConfiguration(WebProperties properties) {
        this.properties = properties;
    }

    /**
     * Creates the request accessor used to resolve transport values at the Servlet boundary.
     *
     * @return stateless accessor whose derived values are stored in Servlet request attributes
     */
    @Bean
    @ConditionalOnMissingBean(ServletRequestAccessor.class)
    ServletRequestAccessor servletRequestAccessor() {
        return new ServletRequestAccessor();
    }

    /**
     * Creates the filter responsible for the runtime context lifecycle of a Servlet dispatch.
     *
     * <p>
     * The filter obtains or creates the dispatch state, installs it before invoking the filter chain, captures the
     * final state for a later dispatch, and restores the worker thread state when processing finishes.
     *
     * @param contextProviders ordered authenticated-context providers
     * @param accessor         request accessor used to resolve credentials once per request
     * @param limits           optional application request binding limits
     * @return a filter that manages runtime context state around the Servlet filter chain
     */
    @Bean
    @ConditionalOnMissingBean(ContextBindingFilter.class)
    @ConditionalOnProperty(prefix = GeniusBuilder.CONTEXT_WEB, name = Normal.ENABLED, havingValue = Normal.TRUE, matchIfMissing = true)
    ContextBindingFilter contextBindingFilter(
            List<ContextProvider> contextProviders,
            ServletRequestAccessor accessor,
            ObjectProvider<RequestBindingOptions> limits) {
        return new ContextBindingFilter(contextProviders, accessor,
                properties.requestBodyLimit(limits.getIfAvailable(RequestBindingOptions::new)),
                properties.getParameters(), properties.getMaxJsonDepth());
    }

    /**
     * Registers the context binding filter with the Servlet container.
     *
     * <p>
     * The registration enables asynchronous processing, applies the filter to {@link DispatcherType#REQUEST},
     * {@link DispatcherType#ASYNC}, and {@link DispatcherType#ERROR}, and assigns the order
     * {@code Ordered.HIGHEST_PRECEDENCE + 30}.
     *
     * @param contextBindingFilter filter that manages context state for every supported dispatch
     * @return the fully configured Servlet filter registration
     */
    @Bean("registrationContextFilter")
    @ConditionalOnMissingBean(name = "registrationContextFilter")
    @ConditionalOnProperty(prefix = GeniusBuilder.CONTEXT_WEB, name = Normal.ENABLED, havingValue = Normal.TRUE, matchIfMissing = true)
    FilterRegistrationBean<ContextBindingFilter> registrationContextFilter(ContextBindingFilter contextBindingFilter) {
        FilterRegistrationBean<ContextBindingFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(contextBindingFilter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 30);
        registration.setAsyncSupported(true);
        registration.setDispatcherTypes(EnumSet.of(DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR));
        return registration;
    }

    /**
     * Installs explicit HTTP message output on the initialized Servlet MVC adapter.
     *
     * @return post-processor extending the MVC return-value chain
     */
    @Bean
    @ConditionalOnClass(name = "org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter")
    static BeanPostProcessor messageHandlerRegistrar() {
        return new BeanPostProcessor() {

            /**
             * Adds HTTP message output after MVC has initialized its handlers.
             *
             * @param bean     initialized Spring bean
             * @param beanName registered bean name
             * @return the initialized bean
             */
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof RequestMappingHandlerAdapter adapter) {
                    MessageWebMvcConfigurer.configureMessageHandler(adapter);
                }
                return bean;
            }

        };
    }

}
