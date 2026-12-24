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
package org.miaixz.bus.spring.context;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.miaixz.bus.auth.guard.access.AccessClaims;
import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.convert.Convert;
import org.miaixz.bus.core.lang.EnumValue;
import org.miaixz.bus.core.lang.annotation.Nullable;
import org.miaixz.bus.core.lang.exception.AuthorizedException;
import org.miaixz.bus.core.lang.exception.TokenException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.spring.context.resolver.ContextResolver.Request;

/**
 * Static, read-only facade for the context installed around the current execution.
 * <p>
 * Every method is an in-memory lookup. This class never reads transport objects, resolves Spring Beans, authenticates
 * users, refreshes credentials, or performs network I/O. Raw credential values returned by this API are sensitive and
 * must never be written to logs.
 *
 * @author Kimi Liu
 */
public final class ContextBuilder {

    /**
     * Prevents instantiation of the static context facade.
     */
    private ContextBuilder() {
        // No initialization required.
    }

    /**
     * Tests whether an execution context is currently installed.
     *
     * @return {@code true} when a lexical context scope is active
     */
    public static boolean isPresent() {
        return ContextCarrier.isPresent();
    }

    /**
     * Returns the current immutable state, or the shared empty state outside a scope.
     *
     * @return current state
     */
    public static ContextState current() {
        return ContextCarrier.current();
    }

    /**
     * Captures the current immutable state for explicit propagation.
     *
     * @return current state
     */
    public static ContextState capture() {
        return current();
    }

    /**
     * Returns the correlation identifier associated with the current execution.
     *
     * @return current request identifier, or {@code null} when no identifier is available
     */
    @Nullable
    public static String getRequestId() {
        return current().getRequestId();
    }

    /**
     * Returns a detached copy of the authenticated subject in the current context.
     *
     * @return authenticated subject, or {@code null} when the current execution is anonymous
     */
    @Nullable
    public static Authorize getAuthorize() {
        return current().getAuthorize();
    }

    /**
     * Returns the authenticated subject in the current context.
     *
     * @return detached authenticated subject
     * @throws AuthorizedException when the current execution has no authenticated subject
     */
    public static Authorize requireAuthorize() {
        Authorize authorize = getAuthorize();
        if (authorize == null) {
            throw new AuthorizedException("No authenticated subject is available in the current context");
        }
        return authorize;
    }

    /**
     * Returns the normalized tenant identifier of the authenticated subject.
     *
     * @return tenant identifier, or {@code null} when no authenticated tenant is available
     */
    @Nullable
    public static String getTenantId() {
        Authorize authorize = getAuthorize();
        return authorize == null ? null : normalize(authorize.getX_tenant_id());
    }

    /**
     * Returns the preferred raw credential for the current execution.
     * <p>
     * A Bearer token takes precedence over an API key when both credential types are present.
     *
     * @return current credential, or {@code null} when no credential is available
     */
    @Nullable
    public static Http.Auth.Credential getCredential() {
        ContextState state = current();
        Http.Auth.Credential credential = state.getTokenCredential();
        return credential == null ? state.getApiKeyCredential() : credential;
    }

    /**
     * Returns the normalized Bearer-token value for the current execution.
     * <p>
     * The returned value is sensitive and must not be written to application logs.
     *
     * @return Bearer-token value, or {@code null} when unavailable
     */
    @Nullable
    public static String getToken() {
        return value(current().getTokenCredential());
    }

    /**
     * Returns the normalized Bearer-token value for the current execution.
     *
     * @return non-blank Bearer-token value
     * @throws TokenException when no Bearer token is available
     */
    public static String requireToken() {
        String token = getToken();
        if (token == null) {
            throw new TokenException("No Bearer token is available in the current context");
        }
        return token;
    }

    /**
     * Returns the normalized API-key value for the current execution.
     * <p>
     * The returned value is sensitive and must not be written to application logs.
     *
     * @return API-key value, or {@code null} when unavailable
     */
    @Nullable
    public static String getApiKey() {
        return value(current().getApiKeyCredential());
    }

    /**
     * Returns the normalized API-key value for the current execution.
     *
     * @return non-blank API-key value
     * @throws AuthorizedException when no API key is available
     */
    public static String requireApiKey() {
        String apiKey = getApiKey();
        if (apiKey == null) {
            throw new AuthorizedException("No API key is available in the current context");
        }
        return apiKey;
    }

    /**
     * Reads the current HTTP view without attaching it to transferable execution state.
     *
     * @return request values or the empty view
     */
    private static Request request() {
        var lookup = ContextCarrier.request();
        return lookup == null ? Request.EMPTY : lookup.get();
    }

    /**
     * HTTP request method or null outside a request.
     *
     * @return HTTP request method or null outside a request
     */
    public static String getMethod() {
        return request().method();
    }

    /**
     * Application-relative request path or null outside a request.
     *
     * @return application-relative request path or null outside a request
     */
    public static String getPath() {
        return request().path();
    }

    /**
     * First value of each request header.
     *
     * @return first value of each request header
     */
    public static Map<String, String> getHeaders() {
        var request = request();
        return request.first(request.headers());
    }

    /**
     * All header values in received order or an empty list.
     *
     * @param name value name
     * @return all header values in received order or an empty list
     */
    public static List<String> getHeaderValues(String name) {
        var values = name == null ? null : request().headers().get(name);
        return values == null ? List.of() : values;
    }

    /**
     * First header value or null if absent.
     *
     * @param name value name
     * @return first header value or null if absent
     */
    public static String getHeader(String name) {
        var values = getHeaderValues(name);
        return values.isEmpty() ? null : values.getFirst();
    }

    /**
     * First value of each request parameter.
     *
     * @return first value of each request parameter
     */
    public static Map<String, String> getParameters() {
        var request = request();
        var result = new LinkedHashMap<>(businessFields(request.first(request.parameters())));
        result.putAll(AccessClaims.project(getAuthorize()));
        return Collections.unmodifiableMap(result);
    }

    /**
     * All parameter values in received order or an empty list.
     *
     * @param name value name
     * @return all parameter values in received order or an empty list
     */
    public static List<String> getParameterValues(String name) {
        if (AccessClaims.canonical(name) != null) {
            String value = claim(name);
            return value == null ? List.of() : List.of(value);
        }
        return name == null ? List.of() : request().parameters().getOrDefault(name, List.of());
    }

    /**
     * First parameter value or null if absent.
     *
     * @param name value name
     * @return first parameter value or null if absent
     */
    public static String getParameter(String name) {
        var values = getParameterValues(name);
        return values.isEmpty() ? null : values.getFirst();
    }

    /**
     * Immutable cookie values.
     *
     * @return immutable cookie values
     */
    public static Map<String, String> getCookies() {
        return businessFields(request().cookies());
    }

    /**
     * Named cookie or null if absent.
     *
     * @param name value name
     * @return named cookie or null if absent
     */
    public static String getCookie(String name) {
        return name == null ? null : getCookies().get(name);
    }

    /**
     * Immutable path variable values.
     *
     * @return immutable path variable values
     */
    public static Map<String, String> getPathVariables() {
        return businessFields(request().variables().get());
    }

    /**
     * Named path variable or null if absent.
     *
     * @param name value name
     * @return named path variable or null if absent
     */
    public static String getPathVariable(String name) {
        return name == null ? null : getPathVariables().get(name);
    }

    /**
     * Immutable JSON object or an empty map for unavailable bodies.
     *
     * @return immutable JSON object or an empty map for unavailable bodies
     */
    public static Map<String, Object> getJsonBody() {
        var fields = request().json();
        var view = businessFields(fields);
        if (view == fields) {
            return view;
        }
        var result = new LinkedHashMap<>(view);
        AccessClaims.project(getAuthorize()).forEach((name, value) -> {
            if (fields.containsKey(name)) {
                result.put(name, value);
            }
        });
        return Collections.unmodifiableMap(result);
    }

    /**
     * JSON member as text or null if absent.
     *
     * @param name value name
     * @return JSON member as text or null if absent
     */
    public static String getJsonValue(String name) {
        if (AccessClaims.canonical(name) != null) {
            return claim(name);
        }
        Object value = name == null ? null : getJsonBody().get(name);
        return value == null ? null : value instanceof String text ? text : JsonKit.toJsonString(value);
    }

    /**
     * Text part or null for a file or missing part.
     *
     * @param name value name
     * @return text part or null for a file or missing part
     */
    public static String getMultipartParameterValue(String name) {
        if (AccessClaims.canonical(name) != null) {
            return claim(name);
        }
        return name == null ? null : request().multipart().get(name);
    }

    /**
     * Mapped controller type or null before handler selection.
     *
     * @return mapped controller type or null before handler selection
     */
    public static Class<?> getHandlerType() {
        return request().handler().get();
    }

    /**
     * Typed server attribute, never a client parameter.
     *
     * @param name value name
     * @param type expected attribute type
     * @param <T>  attribute type
     * @return typed server attribute, never a client parameter
     */
    public static <T> T getAttribute(String name, Class<T> type) {
        Object value = name == null ? null : request().attribute().apply(name);
        return type.isInstance(value) ? type.cast(value) : null;
    }

    /**
     * Value from the selected source or null if unavailable.
     *
     * @param name   value name
     * @param source request data source
     * @return value from the selected source or null if unavailable
     */
    public static String getValue(String name, EnumValue.Params source) {
        if (AccessClaims.canonical(name) != null) {
            return claim(name);
        }
        if (StringKit.isEmpty(name)) {
            return null;
        }
        return switch (source) {
            case HEADER -> getHeader(name);
            case PARAMETER -> getParameter(name);
            case JSON_BODY -> getJsonValue(name);
            case COOKIE -> getCookie(name);
            case PATH_VARIABLE -> getPathVariable(name);
            case MULTIPART -> getMultipartParameterValue(name);
            case CONTEXT -> current().getParameters() == null ? null : current().getParameters().get(name);
            case ALL -> {
                String value = getHeader(name);
                if (value == null)
                    value = getParameter(name);
                if (value == null)
                    value = getPathVariable(name);
                if (value == null)
                    value = getJsonValue(name);
                if (value == null)
                    value = getCookie(name);
                if (value == null)
                    value = getMultipartParameterValue(name);
                yield value;
            }
        };
    }

    /**
     * Converted JSON member or null for an invalid value.
     *
     * @param name value name
     * @param type target type
     * @param <T>  result type
     * @return converted JSON member or null for an invalid value
     */
    public static <T> T getJsonValue(String name, Class<T> type) {
        return convert(getJsonValue(name), type);
    }

    /**
     * Converted request value or null for an invalid value.
     *
     * @param name value name
     * @param type target type
     * @param <T>  result type
     * @return converted request value or null for an invalid value
     */
    public static <T> T getValue(String name, Class<T> type) {
        return convert(getValue(name, EnumValue.Params.ALL), type);
    }

    /**
     * Converts scalar and structured text with the shared Bus converters.
     *
     * @param text input text
     * @param type target type
     * @param <T>  result type
     * @return converted value or null
     */
    private static <T> T convert(String text, Class<T> type) {
        if (StringKit.isEmpty(text)) {
            return null;
        }
        try {
            if (type == String.class) {
                return type.cast(text);
            }
            return JsonKit.isJson(text) ? JsonKit.toPojo(text, type) : Convert.convert(type, text);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    /**
     * Extracts and normalizes the secret value from a credential.
     *
     * @param credential credential to inspect
     * @return normalized credential value, or {@code null} when absent or blank
     */
    private static String value(Http.Auth.Credential credential) {
        return credential == null ? null : normalize(credential.value());
    }

    /**
     * Trims a text value and converts blank text to {@code null}.
     *
     * @param value value to normalize
     * @return normalized value, or {@code null} when absent or blank
     */
    private static String normalize(String value) {
        return StringKit.isBlank(value) ? null : value.trim();
    }

    /**
     * Removes reserved names from a business field view before binding server values.
     *
     * @param fields raw field projection
     * @param <T>    field value type
     * @return a read-only projection containing no client claims
     */
    private static <T> Map<String, T> businessFields(Map<String, T> fields) {
        if (fields.keySet().stream().noneMatch(name -> AccessClaims.canonical(name) != null)) {
            return fields;
        }
        var sanitized = new LinkedHashMap<>(fields);
        sanitized.keySet().removeIf(name -> AccessClaims.canonical(name) != null);
        return Collections.unmodifiableMap(sanitized);
    }

    /**
     * Supplies an effective user field without falling back to a request-supplied value.
     *
     * @param name recognized identity name
     * @return value from the current verified state or null
     */
    private static String claim(String name) {
        return AccessClaims.project(getAuthorize()).get(AccessClaims.canonical(name));
    }

}
