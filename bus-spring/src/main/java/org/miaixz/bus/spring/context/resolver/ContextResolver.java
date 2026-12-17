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
package org.miaixz.bus.spring.context.resolver;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.bean.desc.PropDesc;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.map.CaseInsensitiveMap;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.BeanKit;
import org.miaixz.bus.core.xyz.MapKit;
import org.miaixz.bus.core.xyz.ObjectKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.spring.context.ContextState;
import org.miaixz.bus.spring.context.spi.ContextProvider;

/**
 * Builds one final immutable state from normalized credentials and ordered authentication providers.
 *
 * @author Kimi Liu
 */
public final class ContextResolver {

    /**
     * HTTP data available only inside the active dispatch. Routing metadata becomes available after mapping. This view
     * is deliberately separate from transferable {@link ContextState} instances.
     *
     * @param method     HTTP verb
     * @param path       application-relative path
     * @param headers    visible header values in wire order
     * @param parameters query and form values
     * @param cookies    first cookie of each name
     * @param json       cached JSON object
     * @param multipart  text parts only
     * @param variables  matched path variables
     * @param handler    mapped controller type
     * @param attribute  server-side attribute lookup
     */
    public record Request(String method, String path, Map<String, List<String>> headers,
            Map<String, List<String>> parameters, Map<String, String> cookies, Map<String, Object> json,
            Map<String, String> multipart, SupplierX<Map<String, String>> variables, SupplierX<Class<?>> handler,
            FunctionX<String, Object> attribute) {

        /**
         * Empty view used outside HTTP dispatches.
         */
        public static final Request EMPTY = new Request(null, null, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                Map::of, () -> null, name -> null);

        /**
         * Detaches all value collections, including nested JSON objects and arrays.
         */
        public Request {
            headers = copy(headers, true);
            parameters = copy(parameters, false);
            cookies = Map.copyOf(cookies);
            json = freeze(json);
            multipart = Map.copyOf(multipart);
        }

        /**
         * Prevents logs from revealing cookies, headers or request fields.
         */
        @Override
        public String toString() {
            return Request.class.getSimpleName();
        }

        /**
         * Copies all values, retaining header case-insensitivity and parameter spelling.
         *
         * @param source  incoming values
         * @param headers whether names are HTTP headers
         * @return immutable multi-value map
         */
        private static Map<String, List<String>> copy(Map<String, List<String>> source, boolean headers) {
            Map<String, List<String>> values = headers ? new CaseInsensitiveMap<>() : new LinkedHashMap<>();
            source.forEach((key, list) -> values.put(key, List.copyOf(list)));
            return Collections.unmodifiableMap(values);
        }

        /**
         * Freezes JSON containers while retaining JSON nulls.
         *
         * @param value decoded JSON
         * @param <T>   JSON value type
         * @return immutable representation
         */
        private static <T> T freeze(T value) {
            if (value instanceof Map<?, ?> object) {
                Map<Object, Object> result = new LinkedHashMap<>();
                object.forEach((key, item) -> result.put(key, freeze(item)));
                return (T) Collections.unmodifiableMap(result);
            }
            if (value instanceof List<?> array) {
                return (T) array.stream().map(Request::freeze).toList();
            }
            return value;
        }

        /**
         * Returns a first-value projection without discarding repeated values in the snapshot.
         *
         * @param source header or parameter values
         * @return read-only projection
         */
        public Map<String, String> first(Map<String, List<String>> source) {
            Map<String, String> result = source == headers ? new CaseInsensitiveMap<>() : new LinkedHashMap<>();
            source.forEach((name, values) -> {
                if (!values.isEmpty()) {
                    result.put(name, values.getFirst());
                }
            });
            return Collections.unmodifiableMap(result);
        }

    }

    /**
     * Identity fields exclude the inherited query parameters of {@link Authorize}.
     */
    private static final Map<String, PropDesc> CLAIMS = new CaseInsensitiveMap<>();

    static {
        for (var property : BeanKit.getBeanDesc(Authorize.class).getProps()) {
            if (property.getField() != null && property.getField().getDeclaringClass() == Authorize.class) {
                CLAIMS.put(property.getFieldName(), property);
            }
        }
    }

    /**
     * Looks up an identity field without treating application parameters as claims.
     *
     * @param name request field name
     * @return the identity property or {@code null} for an ordinary parameter
     */
    public static PropDesc claim(String name) {
        return CLAIMS.get(name);
    }

    /**
     * Projects only declared identity fields after the service guard has verified the direct caller.
     *
     * @param fields request fields supplied by the authorized caller
     * @return detached subject, or {@code null} when all claims are blank
     */
    private static Authorize subject(Map<String, Object> fields) {
        var subject = new Authorize();
        boolean present = false;
        for (var entry : fields.entrySet()) {
            var claim = claim(entry.getKey());
            if (claim != null && entry.getValue() != null) {
                String text = entry.getValue().toString();
                claim.setValue(subject, text);
                present |= StringKit.isNotBlank(text);
            }
        }
        return present ? subject : null;
    }

    /**
     * Resolves selected fields without allowing anonymous provider results to fall back to input claims.
     *
     * @param state    credential context
     * @param names    fields retained by the application
     * @param request  active dispatch
     * @param verified whether the authentication integration verified the direct caller
     * @return detached execution state
     */
    public ContextState bind(ContextState state, Iterable<String> names, Request request, boolean verified) {
        boolean delegated = verified && providers.isEmpty() && state.getAuthorize() == null;
        var parameters = request.first(request.parameters());
        Map<String, Object> fields = new CaseInsensitiveMap<>(parameters);
        request.json().forEach(fields::put);
        if (delegated) {
            state = state.withAuthorize(subject(fields));
        }
        // A delegated JSON subject can differ from the original query coordinates.
        parameters.forEach(fields::put);
        return select(state, names, fields, delegated);
    }

    /**
     * Retains selected fields, keeping provider-owned identity separate from request parameters. Only a verified
     * delegation can retain the original request coordinates alongside the resolved subject.
     *
     * @param state     resolved request context
     * @param names     selected parameter names
     * @param fields    request fields in precedence order
     * @param delegated whether the authentication integration verified delegated fields
     * @return context with a detached selection of request values
     */
    public static ContextState select(
            ContextState state,
            Iterable<String> names,
            Map<String, ?> fields,
            boolean delegated) {
        var identity = state.getAuthorize();
        Map<String, String> selected = MapKit.newHashMap();
        for (String name : names) {
            var claim = delegated ? null : claim(name);
            Object value = claim == null ? fields.get(name) : identity == null ? null : claim.getValue(identity, false);
            if (value != null) {
                selected.put(name, value.toString());
            }
        }
        return state.withParameters(selected);
    }

    /**
     * Immutable authentication providers ordered from highest to lowest precedence.
     */
    private final List<ContextProvider> providers;

    /**
     * Creates a resolver from the registered authentication providers.
     *
     * @param providers providers to sort and freeze; {@code null} is treated as an empty list
     */
    public ContextResolver(List<ContextProvider> providers) {
        List<ContextProvider> ordered = new ArrayList<>(providers == null ? List.of() : providers);
        ordered.sort(Comparator.comparingInt(ContextProvider::getOrder));
        this.providers = List.copyOf(ordered);
    }

    /**
     * Compares all non-static subject fields after normalizing textual values.
     *
     * @param left  first authenticated subject
     * @param right second authenticated subject
     * @return {@code true} when both subjects contain equivalent values
     * @throws IllegalStateException when reflective field access fails
     */
    private static boolean equivalent(Authorize left, Authorize right) {
        Class<?> type = Authorize.class;
        while (type != null && type != Object.class) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object leftValue = normalizedValue(field.get(left));
                    Object rightValue = normalizedValue(field.get(right));
                    if (!Objects.deepEquals(leftValue, rightValue)) {
                        return false;
                    }
                } catch (IllegalAccessException exception) {
                    throw new IllegalStateException("Unable to compare authenticated context", exception);
                }
            }
            type = type.getSuperclass();
        }
        return true;
    }

    /**
     * Normalizes text before provider-result comparison while retaining non-text values unchanged.
     *
     * @param value field value to normalize
     * @return normalized comparison value
     */
    private static Object normalizedValue(Object value) {
        return value instanceof String string ? (StringKit.isBlank(string) ? null : string.trim()) : value;
    }

    /**
     * Resolves one immutable context snapshot from normalized request-boundary values.
     *
     * @param requestId        request correlation identifier
     * @param tokenCredential  Bearer-token credential
     * @param apiKeyCredential API-key credential
     * @return resolved immutable context snapshot
     * @throws IllegalStateException when providers return conflicting authenticated subjects
     */
    public ContextState resolve(
            String requestId,
            Http.Auth.Credential tokenCredential,
            Http.Auth.Credential apiKeyCredential) {
        ContextState initial = ContextState.of(requestId, null, tokenCredential, apiKeyCredential);
        Authorize authorize = resolveAuthorize(initial);
        return authorize == null ? initial : initial.withAuthorize(authorize);
    }

    /**
     * Invokes every ordered provider and selects a consistent authenticated subject.
     *
     * @param initial initial context containing correlation and credential values
     * @return detached authenticated subject, or {@code null} when no provider authenticates the request
     * @throws IllegalStateException when two providers return conflicting subjects
     */
    private Authorize resolveAuthorize(ContextState initial) {
        Authorize selected = null;
        for (ContextProvider provider : providers) {
            Authorize candidate = provider.getAuthorize(initial);
            if (candidate == null) {
                continue;
            }
            if (selected == null) {
                selected = ObjectKit.clone(candidate);
            } else if (!equivalent(selected, candidate)) {
                throw new IllegalStateException("Conflicting authenticated context providers");
            }
        }
        return selected;
    }

}
