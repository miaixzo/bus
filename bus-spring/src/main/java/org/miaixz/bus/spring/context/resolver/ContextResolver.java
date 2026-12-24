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

import java.util.*;

import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.access.AccessClaims;
import org.miaixz.bus.auth.guard.service.inbound.InboundDecision;
import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.map.CaseInsensitiveMap;
import org.miaixz.bus.core.lang.EnumValue;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.exception.AuthorizedException;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.MapKit;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.spring.context.ContextState;

/**
 * Builds one final immutable state from normalized credentials and ordered authentication providers.
 *
 * @author Kimi Liu
 */
public final class ContextResolver {

    /**
     * Sole authentication coordinator for this application.
     */
    private final GuardEvaluator guard;

    /**
     * Effective service settings for this application.
     */
    private final ServiceSettings settings;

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
        public Request {
            headers = copy(headers, true);
            parameters = copy(parameters, false);
            cookies = Map.copyOf(cookies);
            json = freeze(json);
            multipart = Map.copyOf(multipart);
        }

        /**
         * Prevents logs from revealing cookies, headers or request fields.
         *
         * @return the view type without request data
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
            source.forEach((key, list) -> values.merge(key, List.copyOf(list), (first, next) -> {
                List<String> combined = new ArrayList<>(first);
                combined.addAll(next);
                return List.copyOf(combined);
            }));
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
     * Chooses the identity source before reading the body. When service admission is inactive, upstream identity fields
     * are accepted from any caller, including direct clients.
     *
     * @param decision current service decision, absent when the filter is inactive
     * @return the only permitted identity source
     * @throws ValidateException if a required decision is absent or admission failed
     */
    public Source source(InboundDecision decision) {
        if (settings.mode() == ServiceMode.DISABLED) {
            return Source.NONE;
        }
        if (decision != null && decision.status() != InboundDecision.Status.ACCEPTED) {
            var error = switch (decision.status()) {
                case REJECTED -> ErrorCode._401;
                case FORBIDDEN -> ErrorCode._403;
                default -> ErrorCode._503;
            };
            throw new ValidateException(Errors.Entry.of(decision.httpStatus(), error.getKey(), error.getValue()));
        }
        if (settings.mode() == ServiceMode.INACTIVE) {
            return Source.UPSTREAM;
        }
        if (settings.mode() == ServiceMode.ACTIVE) {
            if (decision == null) {
                throw RouteFailure.unavailable();
            }
            if (settings.identitySource() != null) {
                return decision.delegatesFrom(settings.identitySource()) ? Source.DIRECT_SERVICE : Source.NONE;
            }
        }
        return guard.hasLocalProviders() ? Source.LOCAL : Source.NONE;
    }

    /**
     * Determines whether application parameters or delegated fields require a snapshot.
     *
     * @param names  application-selected fields
     * @param source server-selected identity source
     * @return whether parameter capture is required
     */
    public boolean needsFields(Set<String> names, Source source) {
        return !names.isEmpty() || source.delegated();
    }

    /**
     * Reads the identity projection without allowing a second representation to override the first.
     *
     * @param request immutable request fields
     * @return verified subject or null when no claims were supplied
     */
    private static Authorize subject(Request request) {
        Map<String, String> fields = MapKit.newHashMap(true);
        request.parameters().forEach((name, values) -> {
            if (AccessClaims.canonical(name) != null) {
                if (!AccessClaims.transferable(name) || values.size() != Normal._1) {
                    throw RouteFailure.badRequest(null);
                }
                fields.put(name, values.getFirst());
            }
        });
        request.json().forEach((name, value) -> {
            if (AccessClaims.canonical(name) != null && (!AccessClaims.transferable(name)
                    || !(value instanceof String text) || fields.putIfAbsent(name, text) != null)) {
                throw RouteFailure.badRequest(null);
            }
        });
        var subject = AccessClaims.subject(fields);
        if (subject != null && !AccessClaims.complete(subject)) {
            throw new AuthorizedException(ErrorCode._401);
        }
        return subject;
    }

    /**
     * Validates the original multi-value headers with {@link GuardEvaluator#resolve} before resolving credentials,
     * identity, and ordinary parameters.
     *
     * @param requestId correlation identifier
     * @param headers   original multivalued request headers
     * @param source    server-selected source
     * @param request   request fields or an empty view when capture was skipped
     * @param names     application-selected fields
     * @return final detached request state
     */
    public ContextState resolve(
            String requestId,
            Map<String, List<String>> headers,
            Source source,
            Request request,
            Set<String> names) {
        Http.Auth.Credential candidate;
        try {
            candidate = guard.resolve(headers);
        } catch (IllegalArgumentException ambiguous) {
            throw RouteFailure.badRequest(ambiguous);
        }
        Authorize user = source.delegated() ? subject(request) : null;
        if (source == Source.LOCAL) {
            try {
                user = guard.local(requestId, candidate);
            } catch (AuthorizedException denied) {
                throw denied;
            } catch (RuntimeException unavailable) {
                throw RouteFailure.unavailable();
            }
        }
        var state = ContextState.of(
                requestId,
                user,
                candidate != null && candidate.type() == EnumValue.Credential.TOKEN ? candidate : null,
                candidate != null && candidate.type() == EnumValue.Credential.API_KEY ? candidate : null);
        if (names.isEmpty()) {
            return state;
        }
        Map<String, Object> fields = new CaseInsensitiveMap<>();
        fields.putAll(request.json());
        request.first(request.parameters()).forEach(fields::put);
        var claims = AccessClaims.project(state.getAuthorize());
        Map<String, String> selected = MapKit.newHashMap(true);
        for (String name : names) {
            var claim = AccessClaims.canonical(name);
            Object value = claim == null ? fields.get(name) : claims.get(claim);
            if (value != null) {
                selected.put(name, value.toString());
            }
        }
        return state.withParameters(selected);
    }

    /**
     * Binds the application's evaluator and effective service mode.
     *
     * @param guard    shared evaluator
     * @param settings normalized service configuration
     */
    public ContextResolver(GuardEvaluator guard, ServiceSettings settings) {
        this.guard = Objects.requireNonNull(guard);
        this.settings = Objects.requireNonNull(settings);
    }

    /**
     * Effective filter registration, independent of the user credential policy.
     */
    public enum ServiceMode {

        /**
         * A service decision is required on this dispatch.
         */
        ACTIVE,

        /**
         * The service guard is off and upstream identity fields are accepted by default.
         */
        INACTIVE,

        /**
         * The authentication component is disabled and no identity may be bound.
         */
        DISABLED,

        /**
         * No service configuration is available.
         */
        UNKNOWN
    }

    /**
     * Immutable application settings without service credentials.
     *
     * @param mode           actual service filter status
     * @param identitySource configured direct gateway, if any
     */
    public record ServiceSettings(ServiceMode mode, String identitySource) {

        /**
         * Default for applications without service guard integration.
         */
        public static final ServiceSettings UNKNOWN = new ServiceSettings(ServiceMode.UNKNOWN, null);

    }

    /**
     * Mutually exclusive sources of user identity for this dispatch.
     */
    public enum Source {

        /**
         * The configured service supplied the fields directly.
         */
        DIRECT_SERVICE,

        /**
         * The caller supplies the identity directly without service verification.
         */
        UPSTREAM,

        /**
         * The application owns credential verification.
         */
        LOCAL,

        /**
         * This request cannot bind a user identity.
         */
        NONE;

        /**
         * Determines whether an upstream projection must be read.
         *
         * @return whether the request carries delegated fields
         */
        public boolean delegated() {
            return this == DIRECT_SERVICE || this == UPSTREAM;
        }

    }

}
