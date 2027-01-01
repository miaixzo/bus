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
package org.miaixz.bus.starter.wrapper.converter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.extra.json.JsonFactory;
import org.miaixz.bus.extra.json.JsonProvider;
import org.miaixz.bus.spring.web.binding.RequestBindingOptions;
import org.miaixz.bus.spring.web.configurer.MessageWebMvcConfigurer;
import org.miaixz.bus.spring.web.converter.JsonMessageValueConverter;
import org.miaixz.bus.spring.web.converter.MessageValueConverter;
import org.miaixz.bus.spring.web.converter.TextMessageValueConverter;
import org.miaixz.bus.starter.GeniusBuilder;
import org.miaixz.bus.starter.context.WebProperties;

/**
 * Configures application message converters.
 *
 * @author Kimi Liu
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties({ MessageConverterProperties.class, WebProperties.class })
@ConditionalOnProperty(prefix = GeniusBuilder.WRAPPER_MESSAGE_CONVERTERS, name = Normal.ENABLED, havingValue = Normal.TRUE, matchIfMissing = true)
public class MessageConverterConfiguration {

    /**
     * Initializes HTTP message conversion when the wrapper converter feature is enabled.
     */
    public MessageConverterConfiguration() {
        // No initialization required.
    }

    /**
     * Assembles the Servlet converters using the same JSON provider lookup as the reactive reader. A converter supplied
     * by the application takes precedence over the default converter.
     *
     * @param customConverters application suppliers of MVC converters
     * @param providers        application JSON providers
     * @param properties       message-converter type policy and explicit allow-list
     * @param beanFactory      current bean factory containing the application base-package registration
     * @return configurer that applies the converters in order
     */
    @Bean
    @ConditionalOnMissingBean(MessageWebMvcConfigurer.class)
    public MessageWebMvcConfigurer messageWebMvcConfigurer(
            ObjectProvider<Supplier<? extends MessageValueConverter<?>>> customConverters,
            ObjectProvider<JsonProvider> providers,
            MessageConverterProperties properties,
            BeanFactory beanFactory) {
        List<MessageValueConverter<?>> converters = new ArrayList<>();
        customConverters.stream().map(Supplier::get).forEach(converters::add);
        if (converters.stream().noneMatch(TextMessageValueConverter.class::isInstance)) {
            converters.add(new TextMessageValueConverter());
        }
        if (converters.stream().noneMatch(JsonMessageValueConverter.class::isInstance)) {
            var web = beanFactory.getBeanProvider(WebProperties.class).getIfAvailable(WebProperties::new);
            var options = beanFactory.getBeanProvider(RequestBindingOptions.class)
                    .getIfAvailable(RequestBindingOptions::new);
            converters.add(
                    new JsonMessageValueConverter(providers.getIfAvailable(JsonFactory::get),
                            properties.typeFilter(beanFactory), web.requestBodyLimit(options)));
        }
        return new MessageWebMvcConfigurer(converters);
    }

}
