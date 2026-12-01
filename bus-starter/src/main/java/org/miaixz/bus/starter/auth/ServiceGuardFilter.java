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
package org.miaixz.bus.starter.auth;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer.PathSegment;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.WebUtils;

import org.miaixz.bus.auth.guard.GuardConfig.Admission;
import org.miaixz.bus.auth.guard.GuardConfig.ApplicationScope;
import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.SignValidator;
import org.miaixz.bus.auth.guard.inbound.InboundDecision;
import org.miaixz.bus.auth.guard.inbound.InboundDecision.Status;
import org.miaixz.bus.core.lang.exception.RelevantException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.spring.web.wrapper.CachedBodyRequestWrapper;

/**
 * Applies the common service identity decision at the Servlet boundary.
 * <p>
 * Admitted requests expose any verified identity through {@link InboundDecision#ATTRIBUTE}. The request wrapper hides
 * reserved service identity headers from the remaining filter chain.
 *
 * @author Kimi Liu
 */
public class ServiceGuardFilter extends OncePerRequestFilter {

    /**
     * Identity component shared with the outbound adapter.
     */
    private final GuardEvaluator identity;

    /**
     * Whether the application explicitly binds the listener to a loopback address.
     */
    private final boolean loopbackListener;

    /**
     * Additional admission rules indexed by the exact Servlet path.
     */
    private final Map<String, Admission> admission;

    /**
     * Creates the Servlet adapter.
     *
     * @param identity shared identity component
     */
    public ServiceGuardFilter(GuardEvaluator identity) {
        this(identity, List.of(), null);
    }

    /**
     * Creates the Servlet adapter with endpoint admission rules.
     *
     * @param identity        shared identity component
     * @param admission       declared endpoint admission rules
     * @param listenerAddress explicitly configured listener address, when present
     * @throws IllegalStateException if multiple admission rules declare the same endpoint path
     */
    public ServiceGuardFilter(GuardEvaluator identity, List<Admission> admission, String listenerAddress) {
        this.identity = identity;
        this.admission = admission.stream().collect(Collectors.toUnmodifiableMap(Admission::path, Function.identity()));
        this.loopbackListener = isLoopback(listenerAddress);
    }

    /**
     * Checks the context-relative route before passing the request down the filter chain.
     * <p>
     * Identity or admission rejection returns HTTP 401, and unavailable identity verification returns HTTP 503. On
     * application-scoped endpoints, the filter compares the query or JSON application field with the verified subject
     * or forwarded origin. Discovery requests selected by the admission rule skip the application field check. An
     * absent or invalid field returns HTTP 400, and an application mismatch returns HTTP 403. Application-scoped JSON
     * operations require {@code application/json}. Scoped query operations reject a request body. Either content
     * mismatch returns HTTP 415. The filter caches the body for these requests and JSON requests carrying a forwarding
     * proof, returning HTTP 413 when the cache limit is exceeded.
     *
     * @param request  current Servlet request
     * @param response current Servlet response
     * @param chain    remaining Servlet filters
     * @throws ServletException when downstream handling fails
     * @throws IOException      when the request or response stream fails
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = ServletRequestPathUtils.parseAndCache(request).pathWithinApplication().elements().stream()
                .map(part -> part instanceof PathSegment segment ? segment.valueToMatch() : part.value())
                .collect(Collectors.joining());
        var decision = identity.acceptHeaders(path, null, name -> Collections.list(request.getHeaders(name)));
        if (decision.status() != Status.ACCEPTED) {
            int status = decision.status() == Status.REJECTED ? Http.Status.UNAUTHORIZED
                    : Http.Status.SERVICE_UNAVAILABLE;
            reject(response, status);
            return;
        }
        Admission rule = admission.get(path);
        String method = request.getMethod();
        boolean read = Http.Method.GET.matches(method) || Http.Method.HEAD.matches(method);
        ApplicationScope scope = rule == null ? null : rule.application();
        boolean jsonOperation = scope != null && scope.jsonMethods().contains(method);
        boolean discovery = false;
        if (rule != null) {
            boolean discoveryMethod = scope == null ? Http.Method.GET.matches(method) : read && !jsonOperation;
            if (rule.directGetParameter() != null && discoveryMethod) {
                String selector = scope == null ? request.getParameter(rule.directGetParameter())
                        : queryApplication(request, rule.directGetParameter());
                discovery = selector != null && (scope == null || !selector.isBlank());
            }
            boolean local = !identity.inboundEnabled() && loopbackListener && isLoopback(request.getLocalAddr())
                    && isLoopback(request.getRemoteAddr());
            boolean direct = discovery;
            if (scope != null) {
                direct |= jsonOperation ? scope.directJson()
                        : read && scope.directGetParameter() != null
                                && queryApplication(request, scope.directGetParameter()) != null;
            }
            var caller = decision.verified();
            if (scope != null && caller != null && !scope.subjects().isEmpty()
                    && !scope.subjects().contains(caller.subject())
                    || !rule.admits(caller, caller == null ? discovery : direct, local)) {
                reject(response, Http.Status.UNAUTHORIZED);
                return;
            }
        }
        HttpServletRequest admitted = request;
        boolean json = isJson(request.getContentType());
        boolean hasBody = request.getContentLengthLong() > 0 || request.getHeader(Http.Header.TRANSFER_ENCODING) != null
                || !read && request.getContentLengthLong() < 0 && request.getContentType() != null;
        if (scope != null && (jsonOperation ? !json : hasBody)) {
            reject(response, Http.Status.UNSUPPORTED_MEDIA_TYPE);
            return;
        }
        boolean forwardProof = json && (!read || hasBody) && request.getHeader(Http.Auth.FORWARD_PROOF_HEADER) != null;
        if ((jsonOperation || forwardProof)
                && WebUtils.getNativeRequest(request, CachedBodyRequestWrapper.class) == null) {
            if (request.getContentLengthLong() > SignValidator.FORWARD_BODY_LIMIT) {
                reject(response, HttpStatus.CONTENT_TOO_LARGE.value());
                return;
            }
            try {
                admitted = new CachedBodyRequestWrapper(request, SignValidator.FORWARD_BODY_LIMIT);
            } catch (RelevantException oversized) {
                reject(response, HttpStatus.CONTENT_TOO_LARGE.value());
                return;
            }
        }
        if (scope != null && !discovery) {
            String application;
            if (jsonOperation) {
                byte[] body = WebUtils.getNativeRequest(admitted, CachedBodyRequestWrapper.class).getBody();
                if (body.length > SignValidator.FORWARD_BODY_LIMIT) {
                    reject(response, Http.Status.CONTENT_TOO_LARGE);
                    return;
                }
                application = bodyApplication(body, scope.field());
            } else {
                application = queryApplication(admitted, scope.field());
            }
            if (application == null || application.isBlank()) {
                reject(response, Http.Status.BAD_REQUEST);
                return;
            }
            var caller = decision.verified();
            String owner = caller.origin() == null ? caller.subject() : caller.origin();
            if (!owner.equals(application)) {
                reject(response, Http.Status.FORBIDDEN);
                return;
            }
        }
        request.setAttribute(InboundDecision.ATTRIBUTE, decision);
        chain.doFilter(new HttpServletRequestWrapper(admitted) {

            /**
             * Returns a visible request header.
             *
             * @param name requested header
             * @return value or null when the header is reserved for service identity
             */
            @Override
            public String getHeader(String name) {
                return identity.reservesHeader(null, name) ? null : super.getHeader(name);
            }

            /**
             * Returns all visible values of a request header.
             *
             * @param name requested header
             * @return values with service identity credentials omitted
             */
            @Override
            public Enumeration<String> getHeaders(String name) {
                return identity.reservesHeader(null, name) ? Collections.emptyEnumeration() : super.getHeaders(name);
            }

            /**
             * Returns visible header names.
             *
             * @return header names excluding those reserved for service identity
             */
            @Override
            public Enumeration<String> getHeaderNames() {
                return Collections.enumeration(
                        Collections.list(super.getHeaderNames()).stream()
                                .filter(name -> !identity.reservesHeader(null, name)).toList());
            }

        }, response);
    }

    /**
     * Recognizes the {@code application/json} media type with optional parameters.
     *
     * @param contentType request content type, possibly {@code null}
     * @return whether the content type is valid and has the JSON type and subtype
     */
    private static boolean isJson(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            return org.springframework.http.MediaType.APPLICATION_JSON
                    .equalsTypeAndSubtype(org.springframework.http.MediaType.parseMediaType(contentType));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /**
     * Reads exactly one occurrence of a scoped query parameter and excludes names that Spring can bind to the same
     * property.
     *
     * @param request current Servlet request
     * @param field   exact parameter name
     * @return its value, or {@code null} when the query omits it, repeats it, or supplies a binding alias
     */
    private static String queryApplication(HttpServletRequest request, String field) {
        String[] values = request.getParameterValues(field);
        if (values == null || values.length != 1) {
            return null;
        }
        // The guard and the downstream Spring binder must see the same application.
        for (String name : request.getParameterMap().keySet()) {
            if (field.equals(name)) {
                continue;
            }
            if (name.startsWith(WebDataBinder.DEFAULT_FIELD_DEFAULT_PREFIX)
                    || name.startsWith(WebDataBinder.DEFAULT_FIELD_MARKER_PREFIX)) {
                name = name.substring(1);
            }
            int index = name.indexOf('[');
            String property = index < 0 ? name : name.substring(0, index);
            if (field.equalsIgnoreCase(property)) {
                return null;
            }
        }
        return values[0];
    }

    /**
     * Reads a string field from a JSON request object with bounded depth and unique property names.
     *
     * @param body  cached JSON request body
     * @param field exact member name of the application field
     * @return its string value, or {@code null} when the payload or field is invalid
     */
    private static String bodyApplication(byte[] body, String field) {
        try {
            var value = JsonKit.readValue(body, 32, true);
            return value instanceof JsonValue.ObjectValue object
                    && object.values().get(field) instanceof JsonValue.StringValue application ? application.value()
                            : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    /**
     * Recognizes the literal loopback endpoints used by Servlet listeners without resolving names.
     *
     * @param address configured or socket endpoint address
     * @return whether it is a loopback literal
     */
    private static boolean isLoopback(String address) {
        return "127.0.0.1".equals(address) || "::1".equals(address) || "0:0:0:0:0:0:0:1".equals(address);
    }

    /**
     * Writes the rejection status as an uncached JSON response.
     *
     * @param response current Servlet response
     * @param status   HTTP status code to send
     * @throws IOException if the response body cannot be written
     */
    private static void reject(HttpServletResponse response, int status) throws IOException {
        response.setStatus(status);
        response.setHeader(Http.Header.CACHE_CONTROL, Http.Cache.NO_STORE);
        response.setContentType(MediaType.APPLICATION_JSON);
        response.getWriter().write("{\"code\":\"" + status + "\"}");
    }

}
