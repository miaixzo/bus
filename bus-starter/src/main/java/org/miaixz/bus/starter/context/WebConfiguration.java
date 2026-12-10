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
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.util.unit.DataSize;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

import org.miaixz.bus.auth.guard.ForwardDecision;
import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.spring.context.spi.ContextProvider;
import org.miaixz.bus.spring.context.web.ContextBindingFilter;
import org.miaixz.bus.spring.web.RequestContext;
import org.miaixz.bus.spring.web.converter.MessageWebMvcConfigurer;
import org.miaixz.bus.spring.web.resolver.RequestBindingOptions;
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
public class WebConfiguration {

    /**
     * Initializes the configuration activated for Servlet runtime context propagation.
     */
    public WebConfiguration() {
        // No initialization required.
    }

    /**
     * Creates the request accessor used to resolve transport values at the Servlet boundary.
     *
     * @return stateless accessor whose derived values are stored in Servlet request attributes
     */
    @Bean
    @ConditionalOnMissingBean(RequestContext.class)
    RequestContext requestContext() {
        return new RequestContext();
    }

    /**
     * Creates the filter responsible for the runtime context lifecycle of a Servlet dispatch.
     *
     * <p>
     * The filter obtains or creates the dispatch state, installs it before invoking the filter chain, captures the
     * final state for a later dispatch, and restores the worker thread state when processing finishes.
     *
     * @param contextProviders ordered authenticated-context providers
     * @param requestContext   request accessor used to resolve credentials once per request
     * @param environment      existing Servlet request-size settings; the common binding limit is the fallback
     * @return a filter that manages runtime context state around the Servlet filter chain
     */
    @Bean
    @ConditionalOnMissingBean(ContextBindingFilter.class)
    @ConditionalOnProperty(prefix = GeniusBuilder.CONTEXT, name = "web.enabled", havingValue = "true", matchIfMissing = true)
    ContextBindingFilter contextBindingFilter(
            List<ContextProvider> contextProviders,
            RequestContext requestContext,
            Environment environment) {
        FunctionX<HttpServletRequest, Authorize> projection = verifiedProjectionOnly(environment)
                ? WebConfiguration::verifiedSubject
                : null;
        return new ContextBindingFilter(contextProviders, requestContext, requestBodyLimit(environment), projection);
    }

    /**
     * Identifies deployments where only the earlier verified decision can provide a user subject.
     *
     * @param environment current Servlet deployment properties
     * @return whether verified proof is the exclusive identity source
     */
    public static boolean verifiedProjectionOnly(Environment environment) {
        return environment.getProperty(GeniusBuilder.CONTEXT + ".web.verified-projection-only", Boolean.class, false)
                || environment.getProperty(
                        GeniusBuilder.AUTH_GUARD + ".forward-decision" + Symbol.DOT + Normal.ENABLED,
                        Boolean.class,
                        false);
    }

    /**
     * Reads the bounded body size shared by the Servlet proof and context filters.
     *
     * @param environment current Servlet deployment properties
     * @return configured form and JSON cache limit in bytes
     */
    public static long requestBodyLimit(Environment environment) {
        return Binder.get(environment).bind("server.tomcat.max-http-form-post-size", DataSize.class)
                .orElse(DataSize.ofBytes(new RequestBindingOptions().getMaxRequestBodySize())).toBytes();
    }

    /**
     * Projects only the subject carried by an accepted framework decision.
     *
     * @param request active Servlet request
     * @return verified subject, or {@code null} for a request without a decision
     */
    private static Authorize verifiedSubject(HttpServletRequest request) {
        if (!(request.getAttribute(ForwardDecision.ATTRIBUTE) instanceof ForwardDecision.Verified verified)) {
            return null;
        }
        var subject = verified.subject();
        return Authorize.builder().x_tenant_id(subject.tenantId()).x_user_id(subject.userId())
                .x_space_id(subject.spaceId()).build();
    }

    /**
     * Registers the context binding filter with the Servlet container.
     *
     * <p>
     * The registration enables asynchronous processing, applies the filter to {@link DispatcherType#REQUEST},
     * {@link DispatcherType#ASYNC}, and {@link DispatcherType#ERROR}, and assigns the order
     * {@code Ordered.HIGHEST_PRECEDENCE + 10}.
     *
     * @param contextBindingFilter filter that manages context state for every supported dispatch
     * @return the fully configured Servlet filter registration
     */
    @Bean("registrationContextFilter")
    @ConditionalOnMissingBean(name = "registrationContextFilter")
    @ConditionalOnProperty(prefix = GeniusBuilder.CONTEXT, name = "web.enabled", havingValue = "true", matchIfMissing = true)
    FilterRegistrationBean<ContextBindingFilter> registrationContextFilter(ContextBindingFilter contextBindingFilter) {
        FilterRegistrationBean<ContextBindingFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(contextBindingFilter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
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
