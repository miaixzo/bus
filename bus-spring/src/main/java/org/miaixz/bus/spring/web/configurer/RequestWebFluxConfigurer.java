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
package org.miaixz.bus.spring.web.configurer;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.codec.ByteArrayEncoder;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.reactive.config.BlockingExecutionConfigurer;
import org.springframework.web.reactive.config.WebFluxConfigurer;
import org.springframework.web.reactive.result.method.annotation.ArgumentResolverConfigurer;

import org.miaixz.bus.spring.context.ContextTransfer;
import org.miaixz.bus.spring.context.task.ReactiveExecutor;
import org.miaixz.bus.spring.web.binding.RequestBindingOptions;
import org.miaixz.bus.spring.web.converter.ReactiveJsonReader;
import org.miaixz.bus.spring.web.resolver.ReactiveRequestResolver;

import reactor.core.scheduler.Schedulers;

/**
 * Configures request binding, HTTP codecs and blocking controller execution for Spring WebFlux.
 *
 * @author Kimi Liu
 */
public class RequestWebFluxConfigurer implements WebFluxConfigurer {

    /**
     * Limits and binding policies for implicit request objects.
     */
    private final RequestBindingOptions options;

    /**
     * JSON reader shared by the argument resolver and HTTP codecs.
     */
    private final ReactiveJsonReader reader;

    /**
     * Supplies the optional executor when Spring configures blocking invocations.
     */
    private final ObjectProvider<ReactiveExecutor> execution;

    /**
     * Whether to resolve implicit request objects.
     */
    private final boolean binding;

    /**
     * Whether to register the JSON reader and the binary response encoder.
     */
    private final boolean converters;

    /**
     * Creates the request configurer using the application's WebFlux settings.
     *
     * @param options    request binding options
     * @param reader     shared JSON reader
     * @param execution  provider of the optional blocking executor
     * @param binding    whether implicit request binding is enabled
     * @param converters whether custom message conversion is enabled
     */
    public RequestWebFluxConfigurer(RequestBindingOptions options, ReactiveJsonReader reader,
            ObjectProvider<ReactiveExecutor> execution, boolean binding, boolean converters) {
        this.options = options;
        this.reader = reader;
        this.execution = execution;
        this.binding = binding;
        this.converters = converters;
    }

    /**
     * Registers the bounded JSON reader and gives raw byte arrays the same default media type as MVC. An explicit
     * response type or a specific client preference still takes precedence.
     *
     * @param configurer server codecs
     */
    @Override
    public void configureHttpMessageCodecs(ServerCodecConfigurer configurer) {
        if (converters) {
            configurer.customCodecs().register(reader);
            configurer.customCodecs().register(new ByteArrayEncoder() {

                /**
                 * Advertises the binary default ahead of the wildcard supported by the standard encoder.
                 *
                 * @return the preferred media types for raw bytes
                 */
                @Override
                public List<MimeType> getEncodableMimeTypes() {
                    return List.of(MimeTypeUtils.APPLICATION_OCTET_STREAM, MimeTypeUtils.ALL);
                }

            });
        }
    }

    /**
     * Supplies implicit DTO binding while leaving annotated parameters to Spring.
     *
     * @param configurer controller argument resolvers
     */
    @Override
    public void configureArgumentResolvers(ArgumentResolverConfigurer configurer) {
        if (binding) {
            configurer.addCustomResolver(new ReactiveRequestResolver(options, reader));
        }
    }

    /**
     * Executes synchronous controllers on bounded workers, keeping an entire imperative transaction on one thread.
     *
     * @param configurer Spring blocking method execution settings
     */
    @Override
    public void configureBlockingExecution(BlockingExecutionConfigurer configurer) {
        var workers = execution.getIfAvailable();
        if (workers == null) {
            configurer.setExecutor(task -> Schedulers.boundedElastic().schedule(ContextTransfer.dispatch(task)));
        } else {
            configurer.setExecutor(task -> workers.dispatch(ContextTransfer.dispatch(task)));
        }
    }

}
