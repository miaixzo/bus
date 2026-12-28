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
package org.miaixz.bus.auth.source.vendor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.miaixz.bus.auth.shared.SecretLease;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Provides the stable identifiers and immutable presentation metadata used by registered third-party platforms.
 * <p>
 * A Vendor identifies a client-side integration source. It is neither a server-side Provider nor an industry protocol,
 * and it contains no endpoint routing or protocol operation switch.
 * </p>
 *
 * @author Kimi Liu
 */
public class Vendor {

    /**
     * Creates a Vendor constant holder with no retained state.
     */
    public Vendor() {
        // No initialization required.
    }

    /**
     * Creates a complete immutable Vendor integration set.
     *
     * @return newly constructed Vendor module
     */
    public static VendorModule module() {
        return builder().builtins().build();
    }

    /**
     * Creates an empty builder for discovered, explicit, or combined platform registrations.
     *
     * @return mutable build-scoped Vendor module builder
     */
    public static VendorModule.Builder builder() {
        return VendorModule.builder();
    }

    /**
     * Creates the complete immutable locator used by external management interfaces.
     *
     * @return newly constructed Vendor locator
     */
    public static VendorLocator locator() {
        return module().locator();
    }

    /**
     * Carries one short-lived client-side Vendor configuration command.
     * <p>
     * The credential lease contains caller-supplied plaintext only until {@link VendorConfigurer#configure} hands the
     * material to the project {@code VendorCredentialWriter}. This command is never a persistent Options value and must
     * not be logged or serialized.
     * </p>
     *
     * @param vendor     exact Vendor platform identifier
     * @param variant    exact platform variant identifier
     * @param clientId   public client identifier issued by the external platform
     * @param credential short-lived plaintext client secret or private key lease
     * @param callback   exact registered callback, empty only for direct variants
     * @param scopes     requested scopes, or empty to use manifest defaults
     * @param parameters immutable manifest-form parameter values
     */
    public record Configuration(Id vendor, Variant variant, String clientId, SecretLease credential,
            Optional<String> callback, List<String> scopes, JsonValue.ObjectValue parameters) {

        /**
         * Validates and freezes one short-lived Vendor configuration command.
         *
         * @param vendor     exact Vendor platform identifier
         * @param variant    exact platform variant identifier
         * @param clientId   public client identifier issued by the external platform
         * @param credential short-lived plaintext client secret or private key lease
         * @param callback   exact registered callback, empty only for direct variants
         * @param scopes     requested scopes, or empty to use manifest defaults
         * @param parameters immutable manifest-form parameter values
         */
        public Configuration {
            vendor = Assert.notNull(vendor, "Vendor configuration platform must not be null");
            variant = Assert.notNull(variant, "Vendor configuration variant must not be null");
            clientId = Assert.notBlank(clientId, "Vendor configuration client id must not be blank");
            credential = Assert.notNull(credential, "Vendor configuration credential lease must not be null");
            callback = Assert.notNull(callback, "Vendor configuration callback container must not be null");
            callback = Optional.ofNullable(callback.getOrNull());
            if (callback.isPresent()) {
                Assert.notBlank(callback.getOrNull(), "Vendor configuration callback must not be blank");
            }
            Assert.notNull(scopes, "Vendor configuration scopes must not be null");
            scopes = List.copyOf(scopes);
            parameters = new JsonValue.ObjectValue(
                    Assert.notNull(parameters, "Vendor configuration parameters must not be null").values());
        }

        /**
         * Creates the ordinary client configuration shape used by fixed Vendor platforms.
         *
         * @param vendor     exact Vendor platform identifier
         * @param variant    exact platform variant identifier
         * @param clientId   public client identifier
         * @param credential short-lived plaintext credential lease
         * @param callback   exact registered callback
         * @return configuration using manifest default scopes and no platform parameters
         */
        public static Configuration client(
                final Id vendor,
                final Variant variant,
                final String clientId,
                final SecretLease credential,
                final String callback) {
            return new Configuration(vendor, variant, clientId, credential, Optional.ofNullable(callback), List.of(),
                    new JsonValue.ObjectValue(Map.of()));
        }

    }

    /**
     * Identifies one third-party platform independently of its products or protocol variants.
     *
     * @param value stable non-blank platform identifier
     */
    public record Id(String value) implements Serializable {

        /**
         * Creates a stable platform identifier.
         *
         * @param value stable non-blank platform identifier
         * @throws IllegalArgumentException if the identifier is blank
         */
        public Id {
            Assert.notBlank(value, "Vendor id must not be blank");
        }

    }

    /**
     * Identifies one independently configured product or authentication flow of a platform.
     *
     * @param value stable non-blank variant identifier
     */
    public record Variant(String value) implements Serializable {

        /**
         * Creates a stable platform variant identifier.
         *
         * @param value stable non-blank variant identifier
         * @throws IllegalArgumentException if the identifier is blank
         */
        public Variant {
            Assert.notBlank(value, "Vendor variant must not be blank");
        }

    }

    /**
     * Reads and writes exact JSON fields for adapters with strict type and whitespace requirements. Each adapter
     * chooses which fields are mandatory, nullable or optional.
     *
     * @author Kimi Liu
     */
    public static final class JsonFields {

        /**
         * Prevents instantiation of the field accessors.
         */
        private JsonFields() {
            // No initialization required.
        }

        /**
         * Reads one required JSON object member.
         *
         * @param object decoded parent object
         * @param name   exact member name
         * @return required object member
         */
        public static JsonValue.ObjectValue requiredObject(final JsonValue.ObjectValue object, final String name) {
            return requiredObject(object.values().get(name), name);
        }

        /**
         * Narrows one decoded JSON value to a required object.
         *
         * @param value decoded JSON value
         * @param label safe semantic label
         * @return required object value
         */
        public static JsonValue.ObjectValue requiredObject(final JsonValue value, final String label) {
            if (!(value instanceof JsonValue.ObjectValue object)) {
                throw new ValidateException(label + " must be a JSON object");
            }
            return object;
        }

        /**
         * Reads one required JSON array member.
         *
         * @param object decoded parent object
         * @param name   exact member name
         * @return immutable decoded array elements
         */
        public static List<JsonValue> requiredArray(final JsonValue.ObjectValue object, final String name) {
            final JsonValue value = object.values().get(name);
            if (!(value instanceof JsonValue.ArrayValue array)) {
                throw new ValidateException(name + " must be a JSON array");
            }
            return array.values();
        }

        /**
         * Reads one required non-blank JSON string without trimming it.
         *
         * @param object decoded parent object
         * @param name   exact member name
         * @return original validated string
         */
        public static String requiredString(final JsonValue.ObjectValue object, final String name) {
            final JsonValue value = object.values().get(name);
            if (!(value instanceof JsonValue.StringValue text)) {
                throw new ValidateException(name + " must be a JSON string");
            }
            return requireText(text.value(), name);
        }

        /**
         * Reads one optional non-blank JSON string or JSON null.
         *
         * @param object decoded parent object
         * @param name   exact member name
         * @return normalized optional original string
         */
        public static Optional<String> optionalText(final JsonValue.ObjectValue object, final String name) {
            final JsonValue value = object.values().get(name);
            if (value == null || value instanceof JsonValue.NullValue) {
                return Optional.empty();
            }
            if (!(value instanceof JsonValue.StringValue text)) {
                throw new ValidateException(name + " must be a JSON string or null");
            }
            if (text.value().isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(requireText(text.value(), name));
        }

        /**
         * Reads one required JSON boolean member.
         *
         * @param object decoded parent object
         * @param name   exact member name
         * @return decoded boolean value
         */
        public static boolean requiredBoolean(final JsonValue.ObjectValue object, final String name) {
            final JsonValue value = object.values().get(name);
            if (!(value instanceof JsonValue.BooleanValue flag)) {
                throw new ValidateException(name + " must be a JSON boolean");
            }
            return flag.value();
        }

        /**
         * Reads one required exact JSON long member.
         *
         * @param object decoded parent object
         * @param name   exact member name
         * @return exact long value
         */
        public static long requiredLong(final JsonValue.ObjectValue object, final String name) {
            final JsonValue value = object.values().get(name);
            if (!(value instanceof JsonValue.NumberValue number)) {
                throw new ValidateException(name + " must be a JSON number");
            }
            try {
                return number.value().longValueExact();
            } catch (ArithmeticException cause) {
                throw new ValidateException(name + " must be an exact integer", cause);
            }
        }

        /**
         * Reads one required positive JSON long member.
         *
         * @param object decoded parent object
         * @param name   exact member name
         * @return positive exact long value
         */
        public static long requiredPositiveLong(final JsonValue.ObjectValue object, final String name) {
            final long value = requiredLong(object, name);
            if (value <= 0L) {
                throw new ValidateException(name + " must be positive");
            }
            return value;
        }

        /**
         * Reads one required exact JSON int member.
         *
         * @param object decoded parent object
         * @param name   exact member name
         * @return exact int value
         */
        public static int requiredInt(final JsonValue.ObjectValue object, final String name) {
            final long value = requiredLong(object, name);
            if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
                throw new ValidateException(name + " exceeds the integer range");
            }
            return (int) value;
        }

        /**
         * Reads one non-negative exact JSON int member.
         *
         * @param object decoded parent object
         * @param name   exact member name
         * @return non-negative int value
         */
        public static int nonNegativeInt(final JsonValue.ObjectValue object, final String name) {
            final int value = requiredInt(object, name);
            if (value < 0) {
                throw new ValidateException(name + " must not be negative");
            }
            return value;
        }

        /**
         * Reads one canonical optional JSON string member whose explicit absence is JSON null.
         *
         * @param object decoded parent object
         * @param name   exact member name
         * @return optional validated string
         */
        public static Optional<String> nullableString(final JsonValue.ObjectValue object, final String name) {
            final JsonValue value = object.values().get(name);
            if (value instanceof JsonValue.NullValue) {
                return Optional.empty();
            }
            if (!(value instanceof JsonValue.StringValue text)) {
                throw new ValidateException(name + " must be a JSON string or null");
            }
            return Optional.of(requireText(text.value(), name));
        }

        /**
         * Verifies an object's exact member-name closure.
         *
         * @param object   decoded object
         * @param expected exact allowed and required member set
         * @param label    safe semantic label
         */
        public static void exactMembers(
                final JsonValue.ObjectValue object,
                final Set<String> expected,
                final String label) {
            if (!object.values().keySet().equals(expected)) {
                throw new ValidateException(label + " contains an invalid member set");
            }
        }

        /**
         * Converts one optional string into a JSON string or explicit JSON null.
         *
         * @param value optional original string
         * @return implementation-neutral JSON value
         */
        public static JsonValue nullable(final Optional<String> value) {
            return value.isPresent() ? new JsonValue.StringValue(value.getOrNull()) : JsonValue.NullValue.instance();
        }

        /**
         * Creates one exact JSON integer value.
         *
         * @param value integral value
         * @return immutable JSON number
         */
        public static JsonValue.NumberValue number(final long value) {
            return new JsonValue.NumberValue(BigDecimal.valueOf(value));
        }

        /**
         * Validates required text without silently normalizing surrounding whitespace.
         *
         * @param value caller or upstream supplied text
         * @param label safe semantic field label
         * @return original validated text
         */
        public static String requireText(final String value, final String label) {
            final String text;
            try {
                text = Assert.notBlank(value, label + " must not be blank");
            } catch (IllegalArgumentException cause) {
                throw new ValidateException(label + " must not be blank", cause);
            }
            if (!text.equals(text.trim())) {
                throw new ValidateException(label + " must not contain surrounding whitespace");
            }
            return text;
        }

    }

}
