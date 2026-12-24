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
package org.miaixz.bus.spring.web.accessor;

import java.io.IOException;
import java.util.*;

import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.WebUtils;

import org.miaixz.bus.auth.guard.access.AccessClaims;
import org.miaixz.bus.core.center.function.PredicateX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.map.CaseInsensitiveMap;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ProtocolException;
import org.miaixz.bus.core.lang.exception.RelevantException;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.provider.AbstractJsonProvider;
import org.miaixz.bus.spring.context.resolver.ContextResolver.Request;
import org.miaixz.bus.spring.web.wrapper.CachedBodyRequestWrapper;

/**
 * Reads Servlet data within one dispatch. Form ownership is decided before any parameter lookup.
 *
 * @author Kimi Liu
 */
public class ServletRequestAccessor {

    /**
     * Marker for endpoints that own the original form bytes.
     */
    private static final String RAW_FORM_ATTRIBUTE = ServletRequestAccessor.class.getName() + Symbol.DOT + "rawForm";

    /**
     * Application rule selecting endpoints that consume raw form bytes.
     */
    private final PredicateX<HttpServletRequest> rawForm;

    /**
     * Initializes a request accessor with standard form processing.
     */
    public ServletRequestAccessor() {
        this(request -> false);
    }

    /**
     * Creates a request accessor with an application rule for original form access.
     *
     * @param rawForm rule that matches request coordinates without reading parameters or the body
     */
    public ServletRequestAccessor(PredicateX<HttpServletRequest> rawForm) {
        this.rawForm = Objects.requireNonNull(rawForm, "rawForm");
    }

    /**
     * Records the form access decision before Servlet parameter access can parse the original bytes.
     *
     * @param request original HTTP request at its first dispatch
     */
    public void prepareFormAccess(HttpServletRequest request) {
        if (this.rawForm.test(request)) {
            request.setAttribute(RAW_FORM_ATTRIBUTE, Boolean.TRUE);
        }
    }

    /**
     * Reports whether reading Servlet parameters would interfere with the endpoint's original form access.
     *
     * @param request current Servlet request
     * @return whether the endpoint owns the original form bytes
     */
    public static boolean preservesFormBody(ServletRequest request) {
        return Boolean.TRUE.equals(request.getAttribute(RAW_FORM_ATTRIBUTE));
    }

    /**
     * Releases the form access decision when the request lifecycle completes.
     *
     * @param request completed Servlet request
     */
    public static void clearFormAccess(ServletRequest request) {
        request.removeAttribute(RAW_FORM_ATTRIBUTE);
    }

    /**
     * Retains header cardinality until credential validation has completed.
     *
     * @param request current dispatch
     * @return all request headers including repeated values
     */
    public Map<String, List<String>> headerValues(HttpServletRequest request) {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        var names = request.getHeaderNames();
        if (names != null) {
            names.asIterator().forEachRemaining(name -> headers.put(name, Collections.list(request.getHeaders(name))));
        }
        return headers;
    }

    /**
     * Reads credentials from the incoming headers before any request body access.
     *
     * @param request current dispatch
     * @return first header values
     */
    public Map<String, String> headers(HttpServletRequest request) {
        Map<String, String> result = new CaseInsensitiveMap<>();
        var names = request.getHeaderNames();
        if (names != null) {
            names.asIterator().forEachRemaining(name -> result.put(name, request.getHeader(name)));
        }
        return result;
    }

    /**
     * Selects scalar fields for a detached application context, with query values taking precedence.
     *
     * @param request current dispatch
     * @param names   selected names
     * @param depth   maximum JSON nesting
     * @return selected transport values
     * @throws RelevantException when a selected document cannot be decoded
     */
    public Map<String, Object> select(HttpServletRequest request, Set<String> names, int depth)
            throws RelevantException {
        Map<String, Object> values = new CaseInsensitiveMap<>();
        request.getParameterMap().forEach((name, items) -> {
            if (items.length > 0) {
                values.put(name, items[0]);
            }
        });
        json(request, depth, names::contains, true).forEach(values::putIfAbsent);
        return values;
    }

    /**
     * Reads only a cached document. Optional inspection never changes the endpoint's validation outcome.
     *
     * @param request current dispatch
     * @param depth   maximum JSON nesting
     * @param names   selected members
     * @param strict  whether invalid input must fail context binding
     * @return decoded JSON members
     * @throws RelevantException when strict decoding fails
     */
    private Map<String, Object> json(HttpServletRequest request, int depth, PredicateX<String> names, boolean strict)
            throws RelevantException {
        var cached = WebUtils.getNativeRequest(request, CachedBodyRequestWrapper.class);
        if (cached == null || !MediaType.isJson(request.getContentType())) {
            return Map.of();
        }
        byte[] bytes = cached.getBody();
        Map<String, Object> fields = new LinkedHashMap<>();
        if (bytes.length > 0) {
            try {
                AbstractJsonProvider.readMembers(bytes, depth, names)
                        .forEach((key, value) -> fields.put(key, JsonKit.toJavaValue(value)));
            } catch (RuntimeException invalid) {
                if (strict) {
                    throw RouteFailure.badRequest(invalid);
                }
                return Map.of();
            }
        }
        return fields;
    }

    /**
     * Uses the request visible to MVC after filters have removed reserved headers. A redispatch gets a new view.
     *
     * @param original request passed to the context filter
     * @param depth    maximum nesting for cached JSON
     * @return lazy, dispatch-local lookup
     */
    public SupplierX<Request> view(HttpServletRequest original, int depth) {
        return view(original, depth, false);
    }

    /**
     * Shares the request snapshot between the context binder and application code for the current dispatch. Only a
     * wrapper around the filtered request can replace it. An earlier request bound to the thread may still expose
     * reserved headers or lack the cached body.
     *
     * @param original original HTTP request
     * @param depth    maximum JSON nesting depth
     * @param strict   whether an invalid document must fail context binding
     * @return a supplier that refreshes the snapshot when the active request changes
     */
    public SupplierX<Request> view(HttpServletRequest original, int depth, boolean strict) {
        return new SupplierX<>() {

            /**
             * Last wrapper observed by this dispatch.
             */
            private HttpServletRequest source;

            /**
             * Values are reused only for the same request wrapper.
             */
            private Request values;

            /**
             * Resolves the view for the current dispatch and caches it per request wrapper.
             *
             * @return the current immutable request view
             * @throws RelevantException if the request view cannot be read
             */
            @Override
            public Request getting() throws RelevantException {
                var attributes = RequestContextHolder.getRequestAttributes();
                var current = original;
                if (attributes instanceof ServletRequestAttributes servlet
                        && servlet.getRequest() instanceof ServletRequestWrapper wrapper
                        && wrapper.isWrapperFor(original)) {
                    current = servlet.getRequest();
                }
                if (current != source) {
                    values = read(current, depth, strict);
                    source = current;
                }
                return values;
            }

        };
    }

    /**
     * Identifies form parts without interfering with the container's handling of malformed media types.
     *
     * @param contentType incoming content type
     * @return whether this is a multipart form
     */
    private static boolean multipart(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            return MediaType.equalsIgnoreParameters(MediaType.parse(contentType), MediaType.MULTIPART_FORM_DATA_TYPE);
        } catch (ProtocolException | ValidateException invalid) {
            return false;
        }
    }

    /**
     * Copies headers, parameters and cookies without reading a file or an uncached request stream.
     *
     * @param request active Servlet request
     * @param depth   maximum JSON depth
     * @param strict  whether invalid JSON must fail context binding
     * @return request values and dispatch-local mapping lookups
     * @throws RelevantException when strict decoding of the cached JSON document fails
     */
    private Request read(HttpServletRequest request, int depth, boolean strict) throws RelevantException {
        var headers = headerValues(request);
        Map<String, List<String>> parameters = new LinkedHashMap<>();
        Map<String, String> multipart = new LinkedHashMap<>();
        if (!preservesFormBody(request)) {
            request.getParameterMap().forEach((name, values) -> parameters.put(name, Arrays.asList(values)));
            if (multipart(request.getContentType())) {
                try {
                    for (var part : request.getParts()) {
                        if (part.getSubmittedFileName() != null && AccessClaims.canonical(part.getName()) != null) {
                            throw RouteFailure.badRequest(null);
                        }
                        if (part.getSubmittedFileName() == null) {
                            try (var input = part.getInputStream()) {
                                multipart.putIfAbsent(part.getName(), new String(input.readAllBytes(), Charset.UTF_8));
                            }
                        }
                    }
                } catch (IOException | ServletException unavailable) {
                    multipart.clear();
                }
            }
        }
        multipart.forEach((name, value) -> parameters.putIfAbsent(name, List.of(value)));
        Map<String, String> cookies = new LinkedHashMap<>();
        var incoming = request.getCookies();
        if (incoming != null) {
            for (var cookie : incoming) {
                cookies.putIfAbsent(cookie.getName(), cookie.getValue());
            }
        }
        return new Request(request.getMethod(), request.getRequestURI().substring(request.getContextPath().length()),
                headers, parameters, cookies, json(request, depth, name -> true, strict), multipart,
                () -> request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> paths
                        ? Map.copyOf((Map<String, String>) paths)
                        : Map.of(),
                () -> request
                        .getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod method
                                ? method.getBeanType()
                                : null,
                request::getAttribute);
    }

}
