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
package org.miaixz.bus.core.lang;

import java.awt.*;
import java.util.Map;
import java.util.Set;

import lombok.Getter;

import org.miaixz.bus.core.center.map.BiMap;
import org.miaixz.bus.core.xyz.StringKit;

/**
 * Generic interface for enum elements, allowing custom enums to implement this interface for data conversion. It is
 * recommended to save {@code code()} values rather than {@code ordinal()} when persisting to a database, to guard
 * against future requirement changes.
 *
 * @param <E> The type of the enum implementing this interface.
 * @author Kimi Liu
 */
public interface EnumValue<E extends EnumValue<E>> extends Enumers {

    /**
     * Enumeration for action types.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Action {

        /**
         * Represents an insertion operation.
         */
        INSERT,
        /**
         * Represents a deletion operation.
         */
        DELETE,
        /**
         * Represents an update operation.
         */
        UPDATE,
        /**
         * Represents a selection or query operation.
         */
        SELECT,
        /**
         * Represents an import operation.
         */
        IMPORT,
        /**
         * Represents an export operation.
         */
        EXPORT,
        /**
         * Represents a grant or authorization operation.
         */
        GRANT,
        /**
         * Represents a data clearing operation.
         */
        CLEAN,
        /**
         * Represents any other unspecified operation.
         */
        OTHER,

    }

    /**
     * Enumeration for text alignment options.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Align {
        /**
         * Left alignment.
         */
        LEFT,
        /**
         * Right alignment.
         */
        RIGHT,
        /**
         * Center alignment.
         */
        CENTER

    }

    /**
     * Enumeration for append modes.
     *
     * @author Kimi Liu
     */
    enum Append {

        /**
         * Append to the beginning.
         */
        FIRST,

        /**
         * Append to the end.
         */
        LAST

    }

    /**
     * Enumeration for load balancing strategies.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Balance {
        /**
         * Round-robin strategy.
         */
        ROUND_ROBIN,
        /**
         * Random selection strategy.
         */
        RANDOM,
        /**
         * Weighted selection strategy.
         */
        WEIGHT

    }

    /**
     * Enumeration for comparison operators.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Compare {

        /**
         * Equal to.
         */
        EQ(Symbol.EQUAL),
        /**
         * Not equal to.
         */
        NE("!="),
        /**
         * Less than.
         */
        LT(Symbol.LT),
        /**
         * Less than or equal to.
         */
        LE("<="),
        /**
         * Greater than.
         */
        GT(Symbol.GT),
        /**
         * Greater than or equal to.
         */
        GE(">="),

        /**
         * LIKE operator for pattern matching.
         */
        LIKE("LIKE");

        /**
         * The string representation of the comparison operator.
         */
        String code;

        /**
         * Constructs a comparison operator.
         *
         * @param code the operator code
         */
        Compare(String code) {
            this.code = code;
        }

    }

    /**
     * Enumeration for request credential types.
     *
     * @author Kimi Liu
     */
    enum Credential {
        /**
         * Access token or bearer token.
         */
        TOKEN,
        /**
         * API key credential.
         */
        API_KEY,

        /**
         * Password credential presented directly by a user or trusted client.
         */
        PASSWORD,

        /**
         * Short-lived authorization code exchanged for tokens or other credentials.
         */
        AUTHORIZATION_CODE,

        /**
         * Signed or otherwise verifiable assertion presented as a credential.
         */
        ASSERTION,

        /**
         * Certificate credential used to authenticate a peer or bind a cryptographic identity.
         */
        CERTIFICATE,

        /**
         * One-time password credential whose value is valid for a single authentication attempt.
         */
        OTP

    }

    /**
     * Content formats shared by configuration, serialization and import/export APIs. This enumeration identifies
     * formats only; parsing and rendering belong to their respective modules.
     *
     * @author Kimi Liu
     */
    enum Format {

        /**
         * Plain text or opaque string content.
         */
        TEXT,

        /**
         * JSON-encoded structured content.
         */
        JSON,

        /**
         * YAML-encoded structured content.
         */
        YAML,

        /**
         * Java properties style key-value content.
         */
        PROPERTIES

    }

    /**
     * Enumeration for gradient directions.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Gradient {
        /**
         * Gradient from top to bottom.
         */
        TOP_BOTTOM,
        /**
         * Gradient from left to right.
         */
        LEFT_RIGHT,
        /**
         * Gradient from top-left to bottom-right.
         */
        LEFT_TOP_TO_RIGHT_BOTTOM,
        /**
         * Gradient from top-right to bottom-left.
         */
        RIGHT_TOP_TO_LEFT_BOTTOM

    }

    /**
     * Enumeration of desensitization types.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Masking {
        /**
         * Full masking. Replaces the entire string with masking characters.
         */
        FULL,
        /**
         * No desensitization.
         */
        NONE,
        /**
         * Default desensitization strategy.
         */
        DEFAUL,

        /**
         * Partial masking. Masks a portion of the string, typically the middle.
         */
        PARTIAL,
        /**
         * For names.
         */
        NAME,
        /**
         * For citizen ID numbers.
         */
        CITIZENID,
        /**
         * For landline phone numbers.
         */
        PHONE,
        /**
         * For mobile phone numbers.
         */
        MOBILE,
        /**
         * For addresses.
         */
        ADDRESS,
        /**
         * For email addresses.
         */
        EMAIL,
        /**
         * For bank card numbers.
         */
        BANK_CARD,
        /**
         * For CNAPS (China National Advanced Payment System) codes.
         */
        CNAPS_CODE,
        /**
         * For payment agreement numbers.
         */
        PAY_SIGN_NO,
        /**
         * For passwords (typically replaces with an empty string).
         */
        PASSWORD,
        /**
         * For generic numbers or codes.
         */
        GENERIC,
        /**
         * Replacement masking. Replaces the string with a fixed replacement string.
         */
        REPLACE,
        /**
         * For user IDs.
         */
        USER_ID,
        /**
         * For Chinese names.
         */
        CHINESE_NAME,
        /**
         * For Mainland China car license plates, including standard and new energy vehicles.
         */
        CAR_LICENSE,
        /**
         * For IPv4 addresses.
         */
        IPV4,
        /**
         * For IPv6 addresses.
         */
        IPV6,
        /**
         * A rule that masks all but the first character.
         */
        FIRST_MASK,
        /**
         * Clears the value to {@code null}.
         */
        CLEAR_TO_NULL,
        /**
         * Clears the value to an empty string ("").
         */
        CLEAR_TO_EMPTY,
        /**
         * For MAC addresses, retaining the first three octets.
         */
        MAC_ADDRESS

    }

    /**
     * Defines the masking mode for desensitization.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Mode {
        /**
         * Masks the beginning of the string.
         */
        HEAD,
        /**
         * Masks the end of the string.
         */
        TAIL,
        /**
         * Masks the middle of the string.
         */
        MIDDLE

    }

    /**
     * Enumeration for Java reflection modifiers.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Modifier {

        /**
         * Public modifier, accessible by all classes.
         */
        PUBLIC(java.lang.reflect.Modifier.PUBLIC),
        /**
         * Private modifier, accessible and modifiable only by the declaring class.
         */
        PRIVATE(java.lang.reflect.Modifier.PRIVATE),
        /**
         * Protected modifier, accessible by the declaring class, subclasses, and classes within the same package.
         */
        PROTECTED(java.lang.reflect.Modifier.PROTECTED),
        /**
         * Static modifier, indicating that a variable is shared by all objects of the class. The variable belongs to
         * the class.
         */
        STATIC(java.lang.reflect.Modifier.STATIC),
        /**
         * Final modifier, indicating that the value of a variable cannot be changed. When applied to a method, it means
         * the method cannot be overridden.
         */
        FINAL(java.lang.reflect.Modifier.FINAL),
        /**
         * Synchronized modifier, used in multi-threaded environments to lock a method before execution to prevent
         * access from other threads, and unlock it after execution.
         */
        SYNCHRONIZED(java.lang.reflect.Modifier.SYNCHRONIZED),
        /**
         * Volatile modifier, indicating that a variable can be controlled and modified by several threads
         * simultaneously.
         */
        VOLATILE(java.lang.reflect.Modifier.VOLATILE),
        /**
         * Transient modifier, indicating that a variable is system-reserved, has no special temporary purpose, and is
         * ignored during serialization.
         */
        TRANSIENT(java.lang.reflect.Modifier.TRANSIENT),
        /**
         * Native modifier, indicating that the method body is written in another language outside the program.
         */
        NATIVE(java.lang.reflect.Modifier.NATIVE),

        /**
         * Abstract modifier, declaring a class as abstract, with unimplemented methods that need to be provided by
         * subclasses.
         */
        ABSTRACT(java.lang.reflect.Modifier.ABSTRACT),
        /**
         * Strictfp modifier. When used to declare a class, interface, or method, all floating-point operations within
         * that scope are precise and conform to the IEEE-754 standard.
         */
        STRICT(java.lang.reflect.Modifier.STRICT);

        /**
         * The integer value of the modifier enum.
         */
        private final int code;

        /**
         * Constructs a reflection modifier.
         *
         * @param code the modifier code
         */
        Modifier(int code) {
            this.code = code;
        }

        /**
         * Performs a bitwise OR operation on multiple modifier types to combine them.
         *
         * @param modifierTypes An array of {@code Modifier} enums. Must not be empty.
         * @return The combined integer modifier value.
         */
        public static int orToInt(final Modifier... modifierTypes) {
            int modifier = modifierTypes[0].getCode();
            for (int i = 1; i < modifierTypes.length; i++) {
                modifier |= modifierTypes[i].getCode();
            }
            return modifier;
        }

        /**
         * Performs a bitwise OR operation on multiple integer modifier values to combine them.
         *
         * @param modifierTypes An array of integer modifier values. Must not be empty.
         * @return The combined integer modifier value.
         */
        public static int orToInt(final int... modifierTypes) {
            int modifier = modifierTypes[0];
            for (int i = 1; i < modifierTypes.length; i++) {
                modifier |= modifierTypes[i];
            }
            return modifier;
        }

    }

    /**
     * Enumeration for different text styles, including naming conventions and text formatting.
     *
     * <p>
     * Defines constants representing various text styles, such as naming conventions (e.g., camelCase, snake_case) and
     * formatting options (e.g., Bold, Italic). These constants can be used to specify a target style for text
     * transformation.
     * </p>
     *
     * @author Kimi Liu
     */
    @Getter
    enum Naming {

        /**
         * Normal text style, no transformation applied.
         * <p>
         * e.g., "get_user_info" remains "get_user_info".
         */
        NORMAL(0, "Normal"),

        /**
         * Bold text style, applies a bold formatting.
         * <p>
         * e.g., "get_user_info" would be displayed as get_user_info.
         */
        BOLD(1, "Bold"),

        /**
         * Faint/de-emphasized text style, reduces the intensity.
         * <p>
         * e.g., "get_user_info" would be displayed with a faint style.
         */
        FAINT(2, "Faint"),

        /**
         * Italic text style, applies an italic slant.
         * <p>
         * e.g., "get_user_info" would be displayed as get_user_info.
         */
        ITALIC(3, "Italic"),

        /**
         * Converts text to all uppercase letters.
         * <p>
         * e.g., "get_user_info" becomes "GET_USER_INFO".
         */
        UPPER_CASE(4, "Uppercase"),

        /**
         * Converts text to all lowercase letters.
         * <p>
         * e.g., "get_user_info" becomes "get_user_info".
         */
        LOWER_CASE(5, "Lowercase"),

        /**
         * Lower camel case naming convention.
         * <p>
         * e.g., "get_user_info" becomes "getUserInfo".
         */
        CAMEL_CASE(6, "Camel Case"),

        /**
         * Pascal case (Upper Camel Case) naming convention.
         * <p>
         * e.g., "get_user_info" becomes "GetUserInfo".
         */
        PASCAL_CASE(7, "Pascal Case"),

        /**
         * Lower snake case naming convention.
         * <p>
         * e.g., "get_user_info" becomes "get_user_info".
         */
        LOWER_SNAKE_CASE(8, "Lower Snake Case"),

        /**
         * Upper snake case naming convention, often used for constants.
         * <p>
         * e.g., "get_user_info" becomes "GET_USER_INFO".
         */
        UPPER_SNAKE_CASE(9, "Upper Snake Case");

        /**
         * The unique code associated with the text style.
         */
        private final long code;

        /**
         * The display name of the text style.
         */
        private final String name;

        /**
         * Constructs a naming style.
         *
         * @param code the style code
         * @param name the display name
         */
        Naming(long code, String name) {
            this.code = code;
            this.name = name;
        }

        /**
         * Gets the text style by its associated code.
         *
         * @param code the code value
         * @return the text style, or {@link #NORMAL} if not found
         */
        public static Naming fromCode(long code) {
            for (Naming naming : values()) {
                if (naming.code == code) {
                    return naming;
                }
            }
            return NORMAL;
        }

        /**
         * Gets the text style by its name (case-insensitive).
         * <p>
         * This method normalizes the input string by converting it to uppercase and replacing hyphens with underscores
         * to match the enum constant names.
         * </p>
         *
         * @param name the text style name
         * @return the text style, or {@link #NORMAL} if not found or if the name is null/empty
         */
        public static Naming fromString(String name) {
            if (name == null || name.isEmpty()) {
                return NORMAL;
            }

            try {
                String normalized = StringKit.toUpperCase(name).replace(Symbol.C_MINUS, Symbol.C_UNDERLINE);
                return valueOf(normalized);
            } catch (IllegalArgumentException e) {
                return NORMAL;
            }
        }

        /**
         * Gets the default naming convention.
         *
         * @return the default naming convention, which is {@link #LOWER_SNAKE_CASE}
         */
        public static Naming getDefault() {
            return LOWER_SNAKE_CASE;
        }

    }

    /**
     * Enumeration for parameter sources in a request.
     *
     * @author Kimi Liu
     */
    enum Params {
        /**
         * Parameter from request header.
         */
        HEADER,
        /**
         * Parameter from request (including form and URL parameters).
         */
        PARAMETER,
        /**
         * Parameter from JSON request body.
         */
        JSON_BODY,
        /**
         * Parameter from Cookie.
         */
        COOKIE,
        /**
         * Parameter from path variable.
         */
        PATH_VARIABLE,
        /**
         * Parameter from multipart file upload.
         */
        MULTIPART,
        /**
         * Parameter from thread context.
         */
        CONTEXT,
        /**
         * Parameter from all sources (priority: Header > Parameter > Path Variable > JSON Body > Cookie > Multipart >
         * Context).
         */
        ALL

    }

    /**
     * Enumeration for probe statuses, often used in health checks or traffic management.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Probe {

        /**
         * Indicates that traffic is refused.
         */
        REFUSE("refuse"),
        /**
         * Indicates that traffic is accepted.
         */
        ACCEPT("accept"),
        /**
         * Indicates a correct or healthy status.
         */
        CORRECT("correct"),
        /**
         * Indicates a broken or unhealthy status.
         */
        BROKEN("broken");

        /**
         * The string value represented by this enum constant.
         */
        private final String value;

        /**
         * Constructs a probe status.
         *
         * @param value the status value
         */
        Probe(String value) {
            this.value = value;
        }

    }

    /**
     * Shared lifecycle phases for resources managed by independent components.
     *
     * @author Kimi Liu
     */
    enum Phase {

        /**
         * The resource is a draft and is not yet active.
         */
        DRAFT(0),
        /**
         * The resource is active and in use.
         */
        ACTIVE(1),
        /**
         * The resource is deprecated but has not been removed.
         */
        DEPRECATED(2),
        /**
         * The resource is disabled.
         */
        DISABLED(3);

        /**
         * Stable integer lifecycle key independent from enum declaration order.
         */
        private final int key;

        /**
         * Creates a lifecycle state with its permanent numeric key.
         *
         * @param key stable numeric key
         */
        Phase(int key) {
            this.key = key;
        }

        /**
         * Returns the permanent lifecycle key for persistence and API transport.
         *
         * @return stable numeric key
         */
        public int key() {
            return key;
        }

        /**
         * Tests a nullable persisted key without relying on enum ordinals.
         *
         * @param key persisted lifecycle key
         * @return whether the key identifies this state
         */
        public boolean matches(Integer key) {
            return key != null && this.key == key;
        }

        /**
         * Resolves one lifecycle state from its stable key.
         *
         * @param key persisted lifecycle key
         * @return matching lifecycle state
         * @throws IllegalArgumentException when the key is null or unknown
         */
        public static Phase fromKey(Integer key) {
            for (Phase state : values()) {
                if (state.matches(key)) {
                    return state;
                }
            }
            throw new IllegalArgumentException("Unknown lifecycle phase key: " + key);
        }

    }

    /**
     * Enumeration for sorting orders.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Sort {

        /**
         * Ascending order.
         */
        ASC("ASC"),
        /**
         * Descending order.
         */
        DESC("DESC");

        /**
         * The code value representing the sort order.
         */
        String code;

        /**
         * Constructs a sort order.
         *
         * @param code the order code
         */
        Sort(String code) {
            this.code = code;
        }

        /**
         * Creates a Sort enum from a string value.
         *
         * @param value the string value to convert
         * @return the Sort enum value
         */
        public static Sort fromString(String value) {
            try {
                return Sort.valueOf(StringKit.toUpperCase(value));
            } catch (Exception e) {
                throw new IllegalArgumentException(String.format(
                        "Invalid value '%s' for orders given; Has to be either 'desc' or 'asc' (case insensitive)",
                        value), e);
            }
        }

        /**
         * Checks if this sort order is ascending.
         *
         * @return true if ascending, false otherwise
         */
        public boolean isAscending() {
            return this.equals(ASC);
        }

        /**
         * Checks if this sort order is descending.
         *
         * @return true if descending, false otherwise
         */
        public boolean isDescending() {
            return this.equals(DESC);
        }

    }

    /**
     * Enumeration for switch states.
     *
     * @author Kimi Liu
     */
    enum Switch {
        /**
         * On state.
         */
        ON,

        /**
         * Off state.
         */
        OFF

    }

    /**
     * Enumeration for image thumbnail scaling methods.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Thumb {

        /**
         * Default scaling algorithm.
         */
        DEFAULT(Image.SCALE_DEFAULT),
        /**
         * Fast scaling algorithm.
         */
        FAST(Image.SCALE_FAST),
        /**
         * Smooth scaling algorithm.
         */
        SMOOTH(Image.SCALE_SMOOTH),
        /**
         * Image scaling algorithm using ReplicateScaleFilter class.
         */
        REPLICATE(Image.SCALE_REPLICATE),
        /**
         * Area Averaging scaling algorithm.
         */
        AREA_AVERAGING(Image.SCALE_AREA_AVERAGING);

        /**
         * The integer code represented by this enum constant.
         */
        private final int code;

        /**
         * Constructs a thumbnail scaling method.
         *
         * @param code the scaling code
         */
        Thumb(int code) {
            this.code = code;
        }

    }

    /**
     * Built-in publication tracks with normalized string keys and custom-track support.
     *
     * @author Kimi Liu
     */
    enum Track {

        /**
         * Stable release track intended for normal production traffic.
         */
        STABLE("stable"),
        /**
         * Beta release track intended for preview validation.
         */
        BETA("beta"),
        /**
         * Canary release track intended for limited rollout validation.
         */
        CANARY("canary");

        /**
         * Normalized storage key for the release track.
         */
        private final String key;

        /**
         * Creates a release track with its normalized storage key.
         *
         * @param key normalized track key
         */
        Track(String key) {
            this.key = key;
        }

        /**
         * Normalizes a raw release track, using the stable track when no value is supplied.
         *
         * @param track raw release track
         * @return normalized release track key
         */
        public static String normalize(String track) {
            return track == null || track.isBlank() ? STABLE.key : StringKit.toLowerCase(track.trim());
        }

        /**
         * Returns the normalized storage key.
         *
         * @return normalized track key
         */
        public String key() {
            return key;
        }

    }

    /**
     * Enum of basic variable types. Basic type enums include primitive types and wrapper types.
     *
     * @author Kimi Liu
     */
    enum Type {

        /**
         * byte primitive type.
         */
        BYTE,
        /**
         * short primitive type.
         */
        SHORT,
        /**
         * int primitive type.
         */
        INT,
        /**
         * {@link Integer} wrapper type.
         */
        INTEGER,
        /**
         * long primitive type.
         */
        LONG,
        /**
         * double primitive type.
         */
        DOUBLE,
        /**
         * float primitive type.
         */
        FLOAT,
        /**
         * boolean primitive type.
         */
        BOOLEAN,
        /**
         * char primitive type.
         */
        CHAR,
        /**
         * {@link Character} wrapper type.
         */
        CHARACTER,
        /**
         * {@link String} type.
         */
        STRING;

        /**
         * A bidirectional map storing the mapping between wrapper types and their corresponding primitive types. For
         * example: Integer.class => int.class. This map is initialized directly using a factory method, making it
         * immutable and thread-safe by construction.
         */
        private static final BiMap<Class<?>, Class<?>> PRIMITIVE_MAP = new BiMap<>(Map.of(
                Boolean.class,
                boolean.class,
                Byte.class,
                byte.class,
                Character.class,
                char.class,
                Double.class,
                double.class,
                Float.class,
                float.class,
                Integer.class,
                int.class,
                Long.class,
                long.class,
                Short.class,
                short.class));

        /**
         * Converts a primitive class to its corresponding wrapper class. If the provided class is not a primitive type,
         * the original class is returned.
         *
         * @param clazz The primitive class to wrap.
         * @return The wrapper class.
         */
        public static Class<?> wrap(final Class<?> clazz) {
            return wrap(clazz, false);
        }

        /**
         * Converts a primitive class to its corresponding wrapper class. If the provided class is not a primitive type,
         * the original class is returned. If {@code errorReturnNull} is {@code true} and no corresponding primitive
         * type is found, {@code null} is returned.
         *
         * @param clazz           The primitive class to wrap.
         * @param errorReturnNull If {@code true}, returns {@code null} if no corresponding primitive type is found;
         *                        otherwise, returns the original class.
         * @return The wrapper class, or {@code null} if {@code errorReturnNull} is {@code true} and no match is found.
         */
        public static Class<?> wrap(final Class<?> clazz, final boolean errorReturnNull) {
            if (null == clazz || !clazz.isPrimitive()) {
                return clazz;
            }
            final Class<?> result = PRIMITIVE_MAP.getInverse().get(clazz);
            return (null == result) ? errorReturnNull ? null : clazz : result;
        }

        /**
         * Converts a wrapper class to its corresponding primitive class. If the provided class is not a wrapper type,
         * the original class is returned.
         *
         * @param clazz The wrapper class to unwrap.
         * @return The primitive class.
         */
        public static Class<?> unWrap(final Class<?> clazz) {
            if (null == clazz || clazz.isPrimitive()) {
                return clazz;
            }
            final Class<?> result = PRIMITIVE_MAP.get(clazz);
            return (null == result) ? clazz : result;
        }

        /**
         * Checks if the given class is a primitive wrapper type (e.g., {@code Integer.class}, {@code Boolean.class}).
         *
         * @param clazz The class to check.
         * @return {@code true} if the class is a primitive wrapper type, {@code false} otherwise.
         */
        public static boolean isPrimitiveWrapper(final Class<?> clazz) {
            if (null == clazz) {
                return false;
            }
            return PRIMITIVE_MAP.containsKey(clazz);
        }

        /**
         * Returns a set of all primitive types (e.g., {@code int.class}, {@code boolean.class}).
         *
         * @return A {@link Set} containing all primitive types.
         */
        public static Set<Class<?>> getPrimitiveSet() {
            return PRIMITIVE_MAP.getInverse().keySet();
        }

        /**
         * Returns a set of all wrapper types (e.g., {@code Integer.class}, {@code Boolean.class}).
         *
         * @return A {@link Set} containing all wrapper types.
         */
        public static Set<Class<?>> getWrapperSet() {
            return PRIMITIVE_MAP.keySet();
        }

    }

    /**
     * Enumeration for logical space variants.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Variant {

        /**
         * Namespace containing configuration and service resources.
         */
        NAMESPACE(1),

        /**
         * Collaborative workspace containing members and workspace-owned resources.
         */
        WORKSPACE(2);

        /**
         * Stable persisted code for the space variant.
         */
        private final int code;

        /**
         * Constructs a logical space variant.
         *
         * @param code stable persisted code
         */
        Variant(int code) {
            this.code = code;
        }

    }

    /**
     * Enumeration for resource visibility boundaries.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Visibility {

        /**
         * Visible only to the owner and explicitly authorized principals.
         */
        PRIVATE(1),

        /**
         * Visible outside the owning tenant when the resource policy permits it.
         */
        PUBLIC(2),

        /**
         * Visible to authorized principals in the owning tenant.
         */
        TENANT(3);

        /**
         * Stable persisted code for the visibility boundary.
         */
        private final int code;

        /**
         * Constructs a resource visibility boundary.
         *
         * @param code stable persisted code
         */
        Visibility(int code) {
            this.code = code;
        }

    }

    /**
     * Enumeration for image zooming/scaling modes.
     *
     * @author Kimi Liu
     */
    @Getter
    enum Zoom {
        /**
         * Original ratio, no scaling.
         */
        ORIGIN,
        /**
         * Specify width, height scales proportionally.
         */
        WIDTH,
        /**
         * Specify height, width scales proportionally.
         */
        HEIGHT,
        /**
         * Custom height and width, forced scaling.
         */
        OPTIONAL

    }

}
