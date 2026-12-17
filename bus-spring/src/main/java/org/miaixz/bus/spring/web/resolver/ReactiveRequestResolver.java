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
package org.miaixz.bus.spring.web.resolver;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Stream;

import org.springframework.beans.MutablePropertyValues;
import org.springframework.core.Conventions;
import org.springframework.core.MethodParameter;
import org.springframework.core.ReactiveAdapterRegistry;
import org.springframework.core.ResolvableType;
import org.springframework.http.HttpMethod;
import org.springframework.http.codec.HttpMessageReader;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.bind.support.WebExchangeDataBinder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.reactive.BindingContext;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.reactive.result.method.HandlerMethodArgumentResolver;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.BeanKit;
import org.miaixz.bus.core.xyz.FieldKit;
import org.miaixz.bus.core.xyz.PatternKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.spring.context.ContextState;
import org.miaixz.bus.spring.web.binding.AutoBindingTypeMatcher;
import org.miaixz.bus.spring.web.binding.RequestBinding;
import org.miaixz.bus.spring.web.binding.RequestBindingOptions;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

/**
 * Binds implicit request objects without taking ownership of explicitly annotated or streaming arguments.
 *
 * @author Kimi Liu
 */
public class ReactiveRequestResolver implements HandlerMethodArgumentResolver {

    /**
     * Shared rules for selecting application request types.
     */
    private final AutoBindingTypeMatcher matcher = new AutoBindingTypeMatcher();

    /**
     * Limits and unknown field policy shared with MVC.
     */
    private final RequestBindingOptions options;

    /**
     * Reader for single JSON documents.
     */
    private final HttpMessageReader<Object> reader;

    /**
     * Creates an argument resolver for reactive controllers.
     *
     * @param options request binding limits
     * @param reader  configured JSON reader
     */
    public ReactiveRequestResolver(RequestBindingOptions options, HttpMessageReader<Object> reader) {
        this.options = options;
        this.reader = reader;
    }

    /**
     * Checks whether the parameter represents an implicit request object.
     *
     * @param parameter controller parameter
     * @return whether the parameter can be bound as a single object
     */
    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return matcher.matches(parameter)
                && ReactiveAdapterRegistry.getSharedInstance().getAdapter(parameter.getParameterType()) == null;
    }

    /**
     * Resolves one JSON document or binds query and form fields with the controller's binder.
     *
     * @param parameter controller parameter
     * @param context   controller binding settings
     * @param exchange  current request
     * @return the validated request object
     */
    @Override
    public Mono<Object> resolveArgument(MethodParameter parameter, BindingContext context, ServerWebExchange exchange) {
        var request = exchange.getRequest();
        var type = ResolvableType.forMethodParameter(parameter);
        var method = request.getMethod();
        var media = request.getHeaders().getContentType();
        boolean json = (method == HttpMethod.POST || method == HttpMethod.PUT || method == HttpMethod.PATCH)
                && media != null && reader.canRead(type, media);
        Mono<Object> target = json ? reader.readMono(type, request, Map.of()) : Mono.empty();
        return target.switchIfEmpty(Mono.fromSupplier(() -> BeanKit.createBean(parameter.getParameterType())))
                .flatMap(value -> {
                    String name = parameter.getParameterName();
                    var binder = context
                            .createDataBinder(exchange, value, name == null ? type.toClass().getSimpleName() : name);
                    Mono<Map<String, Object>> fields = json ? Mono.just(Map.of()) : Mono.deferContextual(view -> {
                        var form = WebExchangeDataBinder.extractValuesToBind(exchange);
                        Scheduler worker = view.getOrDefault(ReactiveRequestResolver.class, null);
                        return worker == null ? form : form.publishOn(worker);
                    });
                    return fields.map(values -> {
                        if (!json) {
                            binder.setAutoGrowCollectionLimit(options.getAutoGrowCollectionLimit());
                            binder.setIgnoreUnknownFields(options.isIgnoreUnknownFields());
                            binder.setBindEmptyMultipartFiles(options.isBindEmptyMultipartFiles());
                            try {
                                RequestBinding.initializeNestedBuilders(binder, values.keySet());
                                binder.bind(new MutablePropertyValues(values));
                            } catch (RuntimeException failure) {
                                binder.getBindingResult().reject("request.binding", "Invalid request object");
                                throw new WebExchangeBindException(parameter, binder.getBindingResult());
                            }
                            ContextState state = exchange.getAttribute(ContextState.class.getName());
                            RequestBinding.bindAuthorize(value, state == null ? null : state.getAuthorize());
                        }
                        if (RequestBinding.requiresValidation(parameter)) {
                            binder.validate();
                        }
                        if (binder.getBindingResult().hasErrors()) {
                            throw new WebExchangeBindException(parameter, binder.getBindingResult());
                        }
                        return value;
                    });
                });
    }

    /**
     * Protects explicit model attributes, which WebFlux resolves before custom argument resolvers.
     */
    public abstract static class ModelAdvice {

        /**
         * Creates the shared model binding support for WebFlux.
         */
        protected ModelAdvice() {
            // No initialization required.
        }

        /**
         * Supplies an identity-bearing target before native constructor binding can consume client claims.
         *
         * @param model    controller model
         * @param exchange current request
         */
        @ModelAttribute
        public void prepare(Model model, ServerWebExchange exchange) {
            if (!(exchange
                    .getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod handler)) {
                return;
            }
            for (var parameter : handler.getMethodParameters()) {
                var attribute = parameter.getParameterAnnotation(ModelAttribute.class);
                if (attribute == null) {
                    continue;
                }
                var type = Mono.class == parameter.getParameterType() ? parameter.nested().getNestedParameterType()
                        : parameter.getParameterType();
                if (Authorize.class.isAssignableFrom(type)) {
                    String name = StringKit.isBlank(attribute.value())
                            ? Conventions.getVariableNameForParameter(parameter)
                            : attribute.value();
                    Object target = model.asMap().computeIfAbsent(name, key -> BeanKit.createBean(type));
                    ContextState state = exchange.getAttribute(ContextState.class.getName());
                    RequestBinding.bindAuthorize(target, state == null ? null : state.getAuthorize());
                    exchange.getAttributes().put(ModelAdvice.class.getName() + name, target);
                }
            }
        }

        /**
         * Restricts native binding to business properties of the prepared model attribute.
         *
         * @param binder   controller binder
         * @param exchange current request
         */
        @InitBinder
        public void protect(WebExchangeDataBinder binder, ServerWebExchange exchange) {
            if (!(binder.getTarget() instanceof Authorize target)
                    || exchange.getAttribute(ModelAdvice.class.getName() + binder.getObjectName()) != target) {
                return;
            }
            var allowed = binder.getAllowedFields();
            boolean restricted = allowed != null && allowed.length > 0;
            if (binder.isDeclarativeBinding() && !restricted) {
                return;
            }
            var properties = BeanKit.getBeanDesc(target.getClass()).getProps().stream()
                    .map(property -> property.getFieldName())
                    .filter(name -> name != null && FieldKit.getDeclaredField(Authorize.class, name) == null);
            var paths = properties.flatMap(
                    name -> Stream.of(name, name + Symbol.DOT + Symbol.STAR, name + Symbol.BRACKET_LEFT + Symbol.STAR));
            if (restricted) {
                paths = paths.filter(
                        path -> Arrays.stream(allowed).anyMatch(pattern -> PatternKit.matchWildcard(pattern, path)));
            }
            binder.setAllowedFields(paths.toArray(String[]::new));
            binder.setDeclarativeBinding(true);
        }

    }

}
