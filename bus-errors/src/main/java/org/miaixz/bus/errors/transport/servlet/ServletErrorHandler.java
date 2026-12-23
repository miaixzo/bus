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
package org.miaixz.bus.errors.transport.servlet;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;

import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.UnicodeKit;
import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.errors.ErrorContext;
import org.miaixz.bus.errors.ErrorDecision.Action;
import org.miaixz.bus.errors.FailureFacts;
import org.miaixz.bus.errors.transport.ProtocolErrorBoundary;
import org.miaixz.bus.errors.transport.http.HttpErrorFacts;

/**
 * Handles public Servlet rejections, MVC fallbacks and committed failures.
 *
 * @author Kimi Liu
 */
public final class ServletErrorHandler {

    /**
     * Stable label for direct Servlet rejection before MVC dispatch.
     */
    private static final ErrorContext CONTEXT = new ErrorContext(Consts.SERVLET, Protocol.HTTP.name,
            ErrorContext.Phase.OPEN);

    /**
     * Request attribute sharing the terminal observation across Servlet and MVC dispatches.
     */
    private static final String OPERATION = ServletErrorHandler.class.getName() + ".operation";

    /**
     * Private constructor for static servlet error handling operations.
     */
    private ServletErrorHandler() {
        // No initialization required.
    }

    /**
     * Writes the public HTTP rejection for the current dispatch using its existing error boundary.
     *
     * @param request  active request
     * @param response active response
     * @param status   confirmed HTTP error status
     * @throws IOException if the response cannot be written
     */
    public static void reject(HttpServletRequest request, HttpServletResponse response, int status) throws IOException {
        fallback(request, response, status, null, HttpHeaders.EMPTY);
    }

    /**
     * Rejects a request with an empty, boundary-owned HTTP error.
     *
     * @param boundary shared classifier and observer for Servlet
     * @param response response associated with the request
     * @param status   verified rejection status
     * @param cause    optional diagnostic cause
     * @throws IOException if the container cannot send the error
     */
    public static void reject(ErrorBoundary boundary, HttpServletResponse response, int status, Throwable cause)
            throws IOException {
        write(boundary, null, response, status, cause, HttpHeaders.EMPTY, null, false);
    }

    /**
     * Writes a verified empty error and optional cache directive without invoking a container error page.
     *
     * @param request      active request for correlation
     * @param response     uncommitted response
     * @param status       verified status
     * @param cause        diagnostic failure
     * @param cacheControl public cache directive, or null
     * @throws IOException if the connection cannot complete the response
     */
    public static void write(
            HttpServletRequest request,
            HttpServletResponse response,
            int status,
            Throwable cause,
            String cacheControl) throws IOException {
        write(ErrorBoundary.standard(), request, response, status, cause, HttpHeaders.EMPTY, cacheControl, false);
    }

    /**
     * Writes the safe MVC fallback and the protocol headers associated with its status.
     *
     * @param request  active request for correlation
     * @param response uncommitted response
     * @param status   verified status
     * @param cause    diagnostic failure
     * @param headers  verified framework or route headers
     * @throws IOException if the connection cannot complete the response
     */
    public static void fallback(
            HttpServletRequest request,
            HttpServletResponse response,
            int status,
            Throwable cause,
            HttpHeaders headers) throws IOException {
        write(ErrorBoundary.standard(), request, response, status, cause, headers, "no-store", true);
    }

    /**
     * Gets the single boundary operation shared by this Servlet request.
     *
     * @param boundary classifier to use for the first error
     * @param request  active request, or null for callers outside dispatch
     * @return request-scoped failure operation
     */
    public static ErrorBoundary.Operation operation(ErrorBoundary boundary, HttpServletRequest request) {
        if (request == null) {
            return boundary.open();
        }
        if (request.getAttribute(OPERATION) instanceof ErrorBoundary.Operation operation) {
            return operation;
        }
        var operation = boundary.open();
        request.setAttribute(OPERATION, operation);
        return operation;
    }

    /**
     * Shares a previously selected context with subsequent Servlet error handlers.
     *
     * @param request current HTTP request, if available
     * @param context error context for the current boundary and phase
     */
    public static void bindContext(HttpServletRequest request, ErrorContext context) {
        request.setAttribute(ErrorContext.class.getName(), context);
    }

    /**
     * Reads the shared error context for the current Servlet request.
     *
     * @param request current HTTP request, if available
     * @return the request context when bound, or the default Servlet context
     */
    private static ErrorContext context(HttpServletRequest request) {
        return request != null && request.getAttribute(ErrorContext.class.getName()) instanceof ErrorContext selected
                ? selected
                : CONTEXT;
    }

    /**
     * Records a failed response which has already been committed.
     *
     * @param request active request for correlation
     * @param cause   diagnostic failure
     */
    public static void terminate(HttpServletRequest request, Throwable cause) {
        var context = new ErrorContext(Consts.SERVLET, Protocol.HTTP.name, ErrorContext.Phase.COMMITTED);
        var operation = operation(ErrorBoundary.standard(), request);
        var decision = operation.decide(context, FailureFacts.UNKNOWN, cause);
        if (decision.action() == Action.TERMINATE) {
            ProtocolErrorBoundary.claim(operation, context, decision, cause, request.getRequestId());
        }
    }

    /**
     * Writes a bodyless rejection and prevents a second renderer from taking the response.
     *
     * @param boundary     shared classifier and observer
     * @param request      active request, if available
     * @param response     current response
     * @param status       verified status
     * @param cause        diagnostic failure
     * @param headers      verified framework or route headers
     * @param cacheControl optional public cache directive
     * @param fallbackBody whether to write the fixed HTTP fallback body
     * @throws IOException if the connection cannot complete the response
     */
    private static void write(
            ErrorBoundary boundary,
            HttpServletRequest request,
            HttpServletResponse response,
            int status,
            Throwable cause,
            HttpHeaders headers,
            String cacheControl,
            boolean fallbackBody) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        var operation = operation(boundary, request);
        int errorStatus = Http.Status.isError(status) ? status : HttpErrorFacts.statusOf(cause);
        var context = context(request);
        var decision = operation.decide(context, new FailureFacts(FailureFacts.Source.LOCAL, null, errorStatus), cause);
        if (decision.action() == Action.RENDER) {
            var selected = HttpErrorFacts.empty(
                    HttpStatusCode.valueOf(decision.status()),
                    headers,
                    cacheControl == null ? Normal.EMPTY : cacheControl);
            operation.complete(context, decision, cause, request == null ? null : request.getRequestId(), () -> {
                ServletErrorFilter.approve(response);
                response.setStatus(selected.status().value());
                selected.headers().forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
                if (fallbackBody) {
                    var error = decision.publicError();
                    byte[] body = (Symbol.BRACE_LEFT + jsonString(Consts.CODE) + Symbol.COLON
                            + jsonString(error.getKey()) + Symbol.COMMA + jsonString(Consts.DESC) + Symbol.COLON
                            + jsonString(error.getValue()) + Symbol.BRACE_RIGHT).getBytes(Charset.UTF_8);
                    response.setContentType(MediaType.APPLICATION_JSON);
                    response.setContentLength(body.length);
                    if (request == null || !Http.Method.HEAD.value().equals(request.getMethod())) {
                        response.getOutputStream().write(body);
                    }
                } else {
                    response.setContentLength(0);
                }
                return null;
            });
        }
    }

    /**
     * Escapes a public string for inclusion in the Servlet JSON error body.
     *
     * @param value original error description
     * @return a quoted JSON string
     */
    private static String jsonString(String value) {
        var escaped = new StringBuilder().append(Symbol.C_DOUBLE_QUOTES);
        value.codePoints().forEach(point -> {
            if (point < Symbol.C_SPACE) {
                escaped.append(UnicodeKit.toUnicode(point));
            } else {
                if (point == Symbol.C_DOUBLE_QUOTES || point == Symbol.C_BACKSLASH) {
                    escaped.append(Symbol.C_BACKSLASH);
                }
                escaped.appendCodePoint(point);
            }
        });
        return escaped.append(Symbol.C_DOUBLE_QUOTES).toString();
    }

}
