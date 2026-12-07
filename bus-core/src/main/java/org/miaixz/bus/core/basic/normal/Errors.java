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
package org.miaixz.bus.core.basic.normal;

import java.io.Serial;
import java.io.Serializable;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.miaixz.bus.core.lang.I18n;
import org.miaixz.bus.core.lang.Keys;
import org.miaixz.bus.core.lang.exception.DuplicateException;
import org.miaixz.bus.core.xyz.StringKit;

/**
 * An interface for defining error codes and their corresponding messages. It provides methods for retrieving,
 * registering, and managing error codes in a unified manner.
 *
 * @author Kimi Liu
 */
public interface Errors {

    /**
     * A global cache for storing all registered error code entries. It uses a thread-safe {@link ConcurrentHashMap}
     * where the key is the error code (String) and the value is the {@link Entry} object.
     */
    Map<String, Entry> ERRORS_CACHE = new ConcurrentHashMap<>();

    /**
     * Checks if the global cache contains the specified error code.
     *
     * @param code The error code to check.
     * @return {@code true} if the cache contains the error code, {@code false} otherwise.
     */
    static boolean contains(String code) {
        return ERRORS_CACHE.containsKey(code);
    }

    /**
     * Retrieves the error code entry for the specified key from the global cache.
     *
     * @param key The error code.
     * @return The corresponding {@link Entry} object, or {@code null} if it does not exist.
     */
    static Entry require(String key) {
        return ERRORS_CACHE.get(key);
    }

    /**
     * Resolves an exception message from an error code, explicit message, and fallback message.
     *
     * @param code     The error code.
     * @param desc     The explicit error message.
     * @param fallback The fallback message.
     * @return The resolved message.
     */
    static String message(final String code, final String desc, final String fallback) {
        return null != code && null != desc ? desc : fallback;
    }

    /**
     * Resolves a localized exception message using auto-detected locale.
     *
     * @param code     The error code.
     * @param desc     The explicit error message.
     * @param fallback The fallback message.
     * @return The resolved localized message.
     */
    static String localizedMessage(final String code, final String desc, final String fallback) {
        return localizedMessage(I18n.AUTO_DETECT, code, desc, fallback);
    }

    /**
     * Resolves a localized exception message from a resource bundle, explicit message, registered error entry, or
     * fallback message.
     *
     * @param i18n     The locale enumeration.
     * @param code     The error code.
     * @param desc     The explicit error message.
     * @param fallback The fallback message.
     * @return The resolved localized message.
     */
    static String localizedMessage(final I18n i18n, final String code, final String desc, final String fallback) {
        if (null == code) {
            return fallback;
        }
        try {
            final String message = I18n.message(i18n, Keys.BUNDLE_NAME, code);
            if (!code.equals(message)) {
                return message;
            }
        } catch (final Exception ignored) {
            // Fall back to registered errors or the supplied exception message.
        }
        if (StringKit.isNotBlank(desc)) {
            return desc;
        }
        final Entry entry = require(code);
        return null != entry ? entry.getValue() : fallback;
    }

    /**
     * Gets the unique error code.
     *
     * @return The error code string, used to uniquely identify an error.
     */
    String getKey();

    /**
     * Gets the detailed error message.
     *
     * @return The error message string, describing the error in detail.
     */
    String getValue();

    /**
     * Registers the error code into the global cache. If the error code already exists in the cache, this method will
     * throw an exception to prevent duplicates.
     *
     * @throws DuplicateException if attempting to register a duplicate error code.
     */
    default void register() {
        String key = Objects.requireNonNull(getKey(), "Registered error code");
        if (this instanceof Entry entry && (entry.getType() != null || entry.getStatus() != null)) {
            throw new IllegalArgumentException("Only basic error definitions can be registered");
        }
        if (ERRORS_CACHE.putIfAbsent(key, Entry.of(key, getValue())) != null) {
            throw new DuplicateException("Key already exists for : " + getKey());
        }
    }

    /**
     * Immutable entry storing an error code and description.
     *
     * @author Kimi Liu
     */
    final class Entry implements Errors, Serializable {

        @Serial
        private static final long serialVersionUID = 2536912255335L;

        /**
         * The unique error code.
         */
        private final String key;

        /**
         * The detailed error message.
         */
        private final String value;

        /**
         * Constructs a new error code entry.
         *
         * @param key   The error code.
         * @param value The error message.
         */
        public Entry(String key, String value) {
            this(key, value, null, null, null, Map.of());
        }

        /**
         * Semantic classification supplied by a component or the error engine.
         */
        private final Type type;
        /**
         * Optional protocol status, independent of the application code.
         */
        private final Integer status;
        /**
         * Reference used to look up the public message template.
         */
        private final String reference;
        /**
         * Immutable arguments supplied for message rendering.
         */
        private final Map<String, String> args;

        /**
         * Creates an immutable entry from its application and protocol fields.
         *
         * @param key       application error code, if supplied
         * @param value     original error description
         * @param type      semantic error classification
         * @param status    protocol status associated with the error
         * @param reference reference to the public message template
         * @param args      arguments stored in the immutable entry
         */
        private Entry(String key, String value, Type type, Integer status, String reference, Map<String, String> args) {
            this.key = key;
            this.value = value;
            this.type = type;
            this.status = status;
            this.reference = reference;
            this.args = Map.copyOf(args);
        }

        /**
         * Creates an entry carrying an application code and description.
         *
         * @param key   application error code, if supplied
         * @param value original error description
         * @return the immutable error entry
         */
        public static Entry of(String key, String value) {
            return new Entry(key, value);
        }

        /**
         * Creates an entry carrying an explicit protocol status.
         *
         * @param status protocol status associated with the error
         * @return the immutable error entry
         */
        public static Entry of(int status) {
            return of(status, null, null);
        }

        /**
         * Creates an entry carrying both a protocol status and application error data.
         *
         * @param status protocol status associated with the error
         * @param key    application error code, if supplied
         * @param value  original error description
         * @return the immutable error entry
         */
        public static Entry of(int status, String key, String value) {
            return new Entry(key, value).withStatus(status);
        }

        /**
         * Creates a classified entry using the type identifier as its default message key.
         *
         * @param type semantic error classification
         * @return the immutable error entry
         */
        public static Entry of(Type type) {
            return of(type, null, Objects.requireNonNull(type, "type").id(), Map.of());
        }

        /**
         * Creates a classified entry with an optional application code and approved message arguments.
         *
         * @param type      semantic error classification
         * @param key       application error code, if supplied
         * @param reference reference to the public message template
         * @param args      arguments stored in the immutable entry
         * @return the immutable error entry
         */
        public static Entry of(Type type, String key, String reference, Map<String, String> args) {
            Objects.requireNonNull(type, "type");
            if (Objects.requireNonNull(reference, "reference").isBlank() || (key != null && key.isBlank())) {
                throw new IllegalArgumentException("Error message key and any application code must be nonblank");
            }
            Map<String, String> parameters = Map.copyOf(args);
            if (parameters.keySet().stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("Public error parameter names must be nonblank");
            }
            return new Entry(key, null, type, null, reference, parameters);
        }

        /**
         * Copies an error definition, retaining an immutable entry's complete metadata.
         *
         * @param error error information supplied by the caller
         * @return the immutable error entry
         */
        public static Entry of(Errors error) {
            return error instanceof Entry entry ? entry : new Entry(error.getKey(), error.getValue());
        }

        /**
         * Returns a copy carrying the supplied protocol status.
         *
         * @param status protocol status associated with the error
         * @return the copied entry with the supplied status
         */
        public Entry withStatus(int status) {
            return new Entry(key, value, type, status, reference, args);
        }

        /**
         * Returns an entry with the supplied description.
         *
         * @param value original error description
         * @return the copied entry with the supplied description
         */
        public Entry withDescription(String value) {
            return new Entry(key, value, type, status, reference, args);
        }

        /**
         * Supplies the semantic classification inferred from verified facts.
         *
         * @param type semantic error classification
         * @return the copied entry with the supplied classification
         */
        public Entry withType(Type type) {
            Objects.requireNonNull(type, "type");
            return new Entry(key, value, type, status, reference == null ? type.id() : reference, args);
        }

        /**
         * Returns the semantic classification when supplied.
         *
         * @return the classification, or null when absent
         */
        public Type getType() {
            return type;
        }

        /**
         * Returns the declared status, or null when absent.
         *
         * @return the declared protocol status, or null when absent
         */
        public Integer getStatus() {
            return status;
        }

        /**
         * Returns the public message key when supplied.
         *
         * @return the public message reference, or null when absent
         */
        public String getReference() {
            return reference;
        }

        /**
         * Returns the immutable message arguments.
         *
         * @return the immutable arguments supplied for rendering
         */
        public Map<String, String> getArgs() {
            return args;
        }

        /**
         * Gets the unique error code.
         *
         * @return The error code string.
         */
        @Override
        public String getKey() {
            return key;
        }

        /**
         * Gets the detailed error message.
         *
         * @return The error message string.
         */
        @Override
        public String getValue() {
            return value;
        }

    }

    /**
     * Identifies a failure by its stable semantic name across components.
     *
     * <p>
     * Each dot-separated segment starts with a lowercase ASCII letter and contains lowercase ASCII letters, digits, and
     * single hyphens between groups. Components can namespace their own types, such as {@code cache.backend-timeout}.
     * Compare types by value and retain published identifiers as part of the caller's contract.
     * </p>
     *
     * @param id stable identifier in its canonical spelling
     * @author Kimi Liu
     */
    record Type(String id) implements Serializable {

        @Serial
        private static final long serialVersionUID = 2536912255536L;

        /**
         * Grammar for standard and component-qualified error identifiers.
         */
        private static final Pattern IDENTIFIER = Pattern
                .compile("[a-z][a-z0-9]*+(?:-[a-z0-9]++|\\.[a-z][a-z0-9]*+)*+");

        /**
         * The caller has no visible matching route.
         */
        public static final Type ROUTE_NOT_FOUND = new Type("route-not-found");

        /**
         * The requested method is unavailable on a route visible to the caller.
         */
        public static final Type METHOD_NOT_ALLOWED = new Type("method-not-allowed");

        /**
         * The request media type or content encoding is unsupported by the receiving operation.
         */
        public static final Type UNSUPPORTED_MEDIA_TYPE = new Type("unsupported-media-type");

        /**
         * The inbound payload exceeds a configured size limit.
         */
        public static final Type PAYLOAD_TOO_LARGE = new Type("payload-too-large");

        /**
         * The request exceeds a caller or resource quota.
         */
        public static final Type RATE_LIMITED = new Type("rate-limited");

        /**
         * The gateway has insufficient capacity to admit or continue an operation.
         */
        public static final Type GATEWAY_OVERLOADED = new Type("gateway-overloaded");

        /**
         * A dependency needed to complete an operation is unavailable.
         */
        public static final Type DEPENDENCY_UNAVAILABLE = new Type("dependency-unavailable");

        /**
         * The requested representation cannot be produced.
         */
        public static final Type NOT_ACCEPTABLE = new Type("not-acceptable");

        /**
         * The caller's input failed validation.
         */
        public static final Type INVALID_REQUEST = new Type("invalid-request");

        /**
         * Authentication is missing or invalid.
         */
        public static final Type UNAUTHENTICATED = new Type("unauthenticated");

        /**
         * An authenticated caller lacks permission.
         */
        public static final Type FORBIDDEN = new Type("forbidden");

        /**
         * The operation or a required dependency exceeded a deadline.
         */
        public static final Type TIMEOUT = new Type("timeout");

        /**
         * The operation was cancelled or interrupted.
         */
        public static final Type CANCELLED = new Type("cancelled");

        /**
         * No registered classification applies.
         */
        public static final Type UNKNOWN = new Type("unknown");

        /**
         * An input or output operation failed.
         */
        public static final Type IO_FAILURE = new Type("io-failure");

        /**
         * The component could not interpret or validate data.
         */
        public static final Type INVALID_DATA = new Type("invalid-data");

        /**
         * The component could not load or apply its configuration.
         */
        public static final Type CONFIGURATION_FAILURE = new Type("configuration-failure");

        /**
         * A security provider, cryptographic operation or integrity check failed.
         */
        public static final Type SECURITY_FAILURE = new Type("security-failure");

        /**
         * A user-supplied callback failed.
         */
        public static final Type CALLBACK_FAILURE = new Type("callback-failure");

        /**
         * A component could not complete its operation.
         */
        public static final Type EXECUTION_FAILURE = new Type("execution-failure");

        /**
         * A side effect may have occurred and the outcome requires verification.
         */
        public static final Type OUTCOME_UNKNOWN = new Type("outcome-unknown");

        /**
         * Creates a type using its exact identifier.
         *
         * @param id canonical type identifier
         * @throws NullPointerException     if the identifier is {@code null}
         * @throws IllegalArgumentException if the identifier does not match the documented grammar
         */
        public Type {
            Objects.requireNonNull(id, "id");
            if (!IDENTIFIER.matcher(id).matches()) {
                throw new IllegalArgumentException("Invalid error type identifier");
            }
        }

    }

}
