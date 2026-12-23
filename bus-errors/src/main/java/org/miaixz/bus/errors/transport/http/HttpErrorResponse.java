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
package org.miaixz.bus.errors.transport.http;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;

/**
 * Immutable HTTP status and headers for a verified empty error response.
 *
 * @param status  verified HTTP status
 * @param headers detached, read-only response headers
 * @author Kimi Liu
 */
public record HttpErrorResponse(HttpStatusCode status, HttpHeaders headers) {

    /**
     * Authentication challenges with fixed public values for framework errors.
     */
    private static final Set<String> CHALLENGES = Set.of(
            Http.Auth.BASIC,
            Http.Auth.BEARER,
            Http.Auth.BEARER_PREFIX + "error=\"invalid_token\"",
            Http.Auth.BEARER_PREFIX + "error=\"insufficient_scope\"",
            Http.Auth.BEARER_PREFIX + "error=\"invalid_request\"");

    /**
     * Methods permitted in a public Allow header.
     */
    private static final Pattern ALLOWED_METHODS = commaSeparated(
            Stream.of(
                    Http.Method.GET,
                    Http.Method.HEAD,
                    Http.Method.POST,
                    Http.Method.PUT,
                    Http.Method.PATCH,
                    Http.Method.DELETE,
                    Http.Method.OPTIONS,
                    Http.Method.TRACE,
                    Http.Method.CONNECT).map(Http.Method::value).map(Pattern::quote));

    /**
     * Directives permitted in a public Cache-Control header.
     */
    private static final Pattern ALLOWED_CACHE_DIRECTIVES = commaSeparated(
            Stream.concat(
                    Stream.of(
                            Http.Cache.NO_STORE,
                            Http.Cache.NO_CACHE,
                            Http.Cache.PRIVATE,
                            Http.Cache.PUBLIC,
                            Http.Cache.MUST_REVALIDATE).map(Pattern::quote),
                    Stream.of(Pattern.quote(Http.Cache.MAX_AGE + Symbol.EQUAL) + "[0-9]{1," + Normal._10 + "}")));

    /**
     * Compiles a list containing at least one item from a fixed set of alternatives.
     *
     * @param alternatives regular expressions matching an individual list item
     * @return the pattern for a comma-separated header list
     */
    private static Pattern commaSeparated(Stream<String> alternatives) {
        String item = alternatives.collect(Collectors.joining(Symbol.OR, "(?:", Symbol.PARENTHESE_RIGHT));
        return Pattern.compile(item + "(?:" + Symbol.COMMA + Symbol.SPACE + Symbol.STAR + item + ")*");
    }

    /**
     * Copies legal repeated header values without retaining writable aliases.
     *
     * @param status  verified HTTP status
     * @param headers detached, read-only response headers
     */
    public HttpErrorResponse {
        HttpHeaders detached = new HttpHeaders();
        headers.forEach((name, values) -> values.forEach(value -> {
            if (lineSafe(name) && lineSafe(value)) {
                detached.add(name, value);
            }
        }));
        headers = HttpHeaders.readOnlyHttpHeaders(detached);
    }

    /**
     * Extracts only protocol facts established by a handler or a request decoder. Arbitrary I/O failures, application
     * codes and IllegalArgumentException do not establish a client error.
     *
     * @param failure local request failure
     * @return verified HTTP status, or zero for the error engine to classify
     */
    public static int localStatus(Throwable failure) {
        if (failure instanceof RouteFailure route) {
            return route.status().value();
        }
        if (failure instanceof ErrorResponse error && error.getStatusCode().isError()) {
            return error.getStatusCode().value();
        }
        return failure instanceof HttpMessageNotReadableException || failure instanceof BindException
                || failure instanceof MethodArgumentTypeMismatchException ? Http.Status.BAD_REQUEST : 0;
    }

    /**
     * Extracts headers supplied by the protocol adapter for subsequent public-header filtering.
     *
     * @param failure local request failure
     * @return the protocol headers, or an empty collection for an unclassified failure
     */
    public static HttpHeaders localHeaders(Throwable failure) {
        if (failure instanceof RouteFailure route) {
            return route.headers();
        }
        return failure instanceof ErrorResponse error && error.getStatusCode().isError() ? error.getHeaders()
                : HttpHeaders.EMPTY;
    }

    /**
     * Selects approved headers for the verified status and applies the configured cache override.
     *
     * @param status       verified status
     * @param headers      original response headers
     * @param cacheControl optional Cache-Control override
     * @return immutable response metadata
     */
    public static HttpErrorResponse empty(HttpStatusCode status, HttpHeaders headers, String cacheControl) {
        HttpHeaders resolved = new HttpHeaders();
        headers.forEach((name, values) -> {
            if (publicHeader(status.value(), name)) {
                var safe = values.stream().filter(value -> publicValue(name, value)).toList();
                if (!safe.isEmpty()) {
                    resolved.put(name, safe);
                }
            }
        });
        if (status.value() == Http.Status.SERVICE_UNAVAILABLE && !resolved.containsHeader(Http.Header.RETRY_AFTER)) {
            resolved.set(Http.Header.RETRY_AFTER, Symbol.ONE);
        }
        if (!cacheControl.isBlank()) {
            resolved.setCacheControl(cacheControl);
        }
        return new HttpErrorResponse(status, resolved);
    }

    /**
     * Selects protocol headers applicable to the verified error status.
     *
     * @param status numeric error status
     * @param name   response header name
     * @return whether the error response can carry the header
     */
    private static boolean publicHeader(int status, String name) {
        return Http.Header.CACHE_CONTROL.equalsIgnoreCase(name)
                || (status == Http.Status.METHOD_NOT_ALLOWED && Http.Header.ALLOW.equalsIgnoreCase(name))
                || ((status == Http.Status.NOT_ACCEPTABLE || status == Http.Status.UNSUPPORTED_MEDIA_TYPE)
                        && Http.Header.ACCEPT.equalsIgnoreCase(name))
                || (status == Http.Status.UNSUPPORTED_MEDIA_TYPE && Http.Header.ACCEPT_PATCH.equalsIgnoreCase(name))
                || (status == Http.Status.UNAUTHORIZED && Http.Header.WWW_AUTHENTICATE.equalsIgnoreCase(name))
                || ((status == Http.Status.TOO_MANY_REQUESTS || status == Http.Status.SERVICE_UNAVAILABLE)
                        && Http.Header.RETRY_AFTER.equalsIgnoreCase(name));
    }

    /**
     * Validates the syntax or fixed vocabulary of a permitted protocol header.
     *
     * @param name  permitted header name
     * @param value proposed header value
     * @return whether the value can be included in the public response
     */
    private static boolean publicValue(String name, String value) {
        if (!lineSafe(value) || value.length() > Normal._1024) {
            return false;
        }
        if (Http.Header.ALLOW.equalsIgnoreCase(name)) {
            return ALLOWED_METHODS.matcher(value).matches();
        }
        if (Http.Header.WWW_AUTHENTICATE.equalsIgnoreCase(name)) {
            return CHALLENGES.contains(value);
        }
        if (Http.Header.RETRY_AFTER.equalsIgnoreCase(name)) {
            if (value.matches("[0-9]{1,10}")) {
                return true;
            }
            try {
                ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME);
                return true;
            } catch (DateTimeParseException invalid) {
                return false;
            }
        }
        if (Http.Header.CACHE_CONTROL.equalsIgnoreCase(name)) {
            return ALLOWED_CACHE_DIRECTIVES.matcher(value).matches();
        }
        try {
            return !MediaType.parseMediaTypes(value).isEmpty();
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /**
     * Checks whether a header name or value occupies one HTTP header line.
     *
     * @param value candidate header text
     * @return whether the value is nonnull and contains no line breaks
     */
    private static boolean lineSafe(String value) {
        return value != null && value.indexOf(Symbol.C_CR) < 0 && value.indexOf(Symbol.C_LF) < 0;
    }

}
