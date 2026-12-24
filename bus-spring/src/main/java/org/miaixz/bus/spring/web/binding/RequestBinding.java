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
package org.miaixz.bus.spring.web.binding;

import java.lang.annotation.Annotation;
import java.util.Arrays;
import java.util.Collection;

import org.springframework.beans.InvalidPropertyException;
import org.springframework.beans.InvalidPropertyPathException;
import org.springframework.beans.PropertyPath;
import org.springframework.core.MethodParameter;
import org.springframework.validation.AbstractPropertyBindingResult;
import org.springframework.validation.annotation.ValidationAnnotationUtils;
import org.springframework.web.bind.WebDataBinder;

import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.bean.copier.CopyOptions;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.reflect.creator.BuilderCreator;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.xyz.BeanKit;
import org.miaixz.bus.core.xyz.PatternKit;

/**
 * Applies the same builder, validation and identity rules to Servlet and reactive request objects.
 *
 * @author Kimi Liu
 */
public class RequestBinding {

    /**
     * Prevents instantiation of the shared request binding operations.
     */
    private RequestBinding() {
        // No initialization required.
    }

    /**
     * Determines whether the JSON codec should handle a value. Raw strings and byte arrays belong to the transport's
     * text and binary codecs even when the media type is JSON.
     *
     * @param type resolved value type, or {@code null} for an unresolved generic type
     * @return whether the value requires JSON conversion
     */
    public static boolean jsonValue(Class<?> type) {
        return type != String.class && type != byte[].class;
    }

    /**
     * Determines whether the resolved argument requires Bean Validation.
     *
     * @param parameter controller method parameter to inspect
     * @return {@code true} when validation annotations are present
     */
    public static boolean requiresValidation(MethodParameter parameter) {
        return validationHints(parameter) != null;
    }

    /**
     * Resolves Spring validation groups and composed annotations. The Bus validation aspect interprets its own field
     * selectors separately.
     *
     * @param parameter controller parameter to inspect
     * @return validation hints, an empty array for the default group, or {@code null} to skip validation
     */
    private static Object[] validationHints(MethodParameter parameter) {
        for (Annotation annotation : parameter.getParameterAnnotations()) {
            if ("org.miaixz.bus.validate.magic.annotation.Valid".equals(annotation.annotationType().getName())) {
                continue;
            }
            Object[] hints = ValidationAnnotationUtils.determineValidationHints(annotation);
            if (hints != null) {
                return hints;
            }
        }
        return null;
    }

    /**
     * Validates the bound argument after its identity fields have been populated.
     *
     * @param parameter controller parameter declaring the validation hints
     * @param binder    binder configured for the final argument
     */
    public static void validate(MethodParameter parameter, WebDataBinder binder) {
        Object[] hints = validationHints(parameter);
        if (hints != null) {
            binder.validate(hints);
        }
    }

    /**
     * Determines whether the implicit argument is decoded from the request body.
     *
     * @param method      HTTP request method
     * @param contentType request content type, including optional parameters
     * @return {@code true} for JSON POST, PUT, PATCH and DELETE requests
     */
    public static boolean jsonBody(String method, String contentType) {
        return (Http.Method.POST.value().equals(method) || Http.Method.PUT.value().equals(method)
                || Http.Method.PATCH.value().equals(method) || Http.Method.DELETE.value().equals(method))
                && MediaType.isJson(contentType);
    }

    /**
     * Supplies nested beans with discovered Builders before Spring applies ordinary form field binding.
     *
     * @param binder configured binder for the current request
     * @param paths  submitted field paths
     */
    public static void initializeNestedBuilders(WebDataBinder binder, Iterable<String> paths) {
        if (binder.getTarget() == null || !(binder.getBindingResult() instanceof AbstractPropertyBindingResult result)
                || !result.getPropertyAccessor().isAutoGrowNestedPaths()) {
            return;
        }
        var accessor = result.getPropertyAccessor();
        var allowed = binder.getAllowedFields();
        boolean hasAllowedFields = allowed != null && allowed.length != 0;
        if (binder.isDeclarativeBinding() && !hasAllowedFields) {
            return;
        }
        for (String submitted : paths) {
            PropertyPath path;
            try {
                path = PropertyPath.parse(submitted);
            } catch (InvalidPropertyPathException invalid) {
                continue;
            }
            String field = path.canonicalName();
            if (hasAllowedFields
                    && Arrays.stream(allowed).noneMatch(pattern -> PatternKit.matchWildcard(pattern, field))) {
                continue;
            }
            var segments = path.segments();
            String prefix = Normal.EMPTY;
            for (int i = 0; i < segments.size() - 1; i++) {
                if (!segments.get(i).keys().isEmpty()) {
                    break;
                }
                prefix += (i == 0 ? Normal.EMPTY : Symbol.DOT) + segments.get(i).name();
                try {
                    if (accessor.getPropertyValue(prefix) == null) {
                        var type = accessor.getPropertyType(prefix);
                        var creator = type == null ? null : BuilderCreator.find(type);
                        if (creator == null || !accessor.isWritableProperty(prefix)) {
                            break;
                        }
                        accessor.setPropertyValue(prefix, creator.get());
                    }
                } catch (InvalidPropertyException invalid) {
                    break;
                }
            }
        }
    }

    /**
     * Replaces request identity fields with the current context snapshot before controller validation.
     * <p>
     * Only fields declared by {@link Authorize} participate; inherited query fields and application data remain
     * unchanged. Null identity fields are also copied so submitted roles or other claims cannot survive an absent
     * context value. Missing and anonymous contexts clear identity claims without requiring authentication. Arrays and
     * collections share one detached snapshot, and their direct elements are processed independently.
     *
     * @param target    request object, array, or collection to bind; unrelated values are ignored
     * @param authorize identity resolved by the server, or null for an anonymous request
     */
    public static void bindAuthorize(Object target, Authorize authorize) {
        if (authorize == null) {
            authorize = new Authorize();
        }
        CopyOptions copyOptions = CopyOptions.of().setEditable(Authorize.class).setTransientSupport(false)
                .setIgnoreNullValue(false)
                .setPropertiesFilter((field, value) -> field.getDeclaringClass() == Authorize.class);
        if (target instanceof Authorize) {
            BeanKit.copyProperties(authorize, target, copyOptions);
        } else if (target instanceof Object[] elements) {
            for (Object element : elements) {
                if (element instanceof Authorize) {
                    BeanKit.copyProperties(authorize, element, copyOptions);
                }
            }
        } else if (target instanceof Collection<?> elements) {
            for (Object element : elements) {
                if (element instanceof Authorize) {
                    BeanKit.copyProperties(authorize, element, copyOptions);
                }
            }
        }
    }

}
