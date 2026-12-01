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
package org.miaixz.bus.extra.json;

import java.lang.reflect.Array;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.exception.ValidateException;

/**
 * Serializes and deserializes JSON values, which automatically identifies the underlying JSON provider via SPI. This
 * class acts as a facade, providing static methods for common JSON serialization and deserialization tasks.
 *
 * @author Kimi Liu
 */
public class JsonKit {

    /**
     * Constructs a new JsonKit instance.
     */
    public JsonKit() {
        // No initialization required.
    }

    /**
     * Retrieves the globally available singleton JSON provider instance.
     *
     * @return The singleton {@link JsonProvider} instance.
     */
    public static JsonProvider getProvider() {
        return JsonFactory.get();
    }

    /**
     * Serializes one implementation-neutral JSON value as a complete UTF-8 RFC 8259 document.
     * <p>
     * The selected provider must preserve member order, array order, JSON null, booleans, strings, and arbitrary
     * decimal precision without adding a provider-specific type envelope.
     * </p>
     *
     * @param value immutable JSON value
     * @return newly allocated UTF-8 JSON document
     * @throws IllegalArgumentException if {@code value} is {@code null}
     */
    public static byte[] writeValue(final JsonValue value) {
        return getProvider().writeValue(value);
    }

    /**
     * Parses one complete UTF-8 RFC 8259 document into the implementation-neutral JSON value model.
     * <p>
     * The selected provider rejects malformed input and trailing non-whitespace content, preserves arbitrary decimal
     * precision, and represents JSON {@code null} with {@link JsonValue.NullValue}.
     * </p>
     *
     * @param json complete UTF-8 JSON document
     * @return immutable JSON value
     * @throws IllegalArgumentException if {@code json} is {@code null}
     */
    public static JsonValue readValue(final byte[] json) {
        return getProvider().readValue(json);
    }

    /**
     * Strictly parses one complete UTF-8 RFC 8259 document with explicit structural security limits.
     *
     * @param json                 complete UTF-8 JSON document
     * @param maximumDepth         positive maximum object or array nesting depth
     * @param rejectDuplicateNames whether duplicate object member names must be rejected
     * @return immutable JSON value
     * @throws IllegalArgumentException if {@code json} is {@code null} or {@code maximumDepth} is not positive
     */
    public static JsonValue readValue(final byte[] json, final int maximumDepth, final boolean rejectDuplicateNames) {
        return getProvider().readValue(json, maximumDepth, rejectDuplicateNames);
    }

    /**
     * Extracts the original UTF-8 bytes of one top-level object member without reserializing its value.
     * <p>
     * This operation preserves the exact signed representation required by security protocols while still validating
     * the complete document, root type, requested member, nesting depth, and duplicate-name policy.
     * </p>
     *
     * @param json                 complete UTF-8 JSON object
     * @param member               exact decoded top-level member name
     * @param maximumDepth         positive maximum object or array nesting depth
     * @param rejectDuplicateNames whether duplicate object member names must be rejected
     * @return newly allocated original member-value bytes
     * @throws IllegalArgumentException if an argument is invalid
     */
    public static byte[] extractValue(
            final byte[] json,
            final String member,
            final int maximumDepth,
            final boolean rejectDuplicateNames) {
        return getProvider().extractValue(json, member, maximumDepth, rejectDuplicateNames);
    }

    /**
     * Converts an implementation-neutral JSON object into a public record after exact member-vocabulary validation.
     *
     * @param value JSON object whose members must match the record components
     * @param type  public record class to instantiate
     * @param <T>   target record type
     * @return non-null decoded record
     * @throws IllegalArgumentException if an argument is invalid
     */
    public static <T extends Record> T toRecord(final JsonValue.ObjectValue value, final Class<T> type) {
        return getProvider().toRecord(value, type);
    }

    /**
     * Converts one public record into an implementation-neutral JSON object after exact member-vocabulary validation.
     *
     * @param record public record to encode
     * @param <T>    source record type
     * @return immutable JSON object
     * @throws IllegalArgumentException if {@code record} is invalid
     */
    public static <T extends Record> JsonValue.ObjectValue toObject(final T record) {
        return getProvider().toObject(record);
    }

    /**
     * Converts one provider-supported Java value into the implementation-neutral JSON value model.
     * <p>
     * JSON values, string-keyed maps, collections, arrays and scalars are converted directly. Java objects with no
     * direct JSON representation, such as beans and temporal values, use the selected provider's object mapping.
     * </p>
     *
     * @param value provider-supported Java value, including {@code null}
     * @return immutable implementation-neutral JSON value
     * @throws ValidateException if a JSON container has a cycle, a number is invalid, or the provider returns no
     *                           document
     */
    public static JsonValue toValue(final Object value) {
        return toValue(value, new IdentityHashMap<>());
    }

    /**
     * Converts a value while tracking only its current container ancestry, allowing shared children in a JSON tree.
     *
     * @param value   source value
     * @param parents containers currently being converted
     * @return provider-neutral JSON value
     */
    private static JsonValue toValue(final Object value, final IdentityHashMap<Object, Boolean> parents) {
        return switch (value) {
            case null -> JsonValue.NullValue.instance();
            case JsonValue json -> json;
            case String string -> new JsonValue.StringValue(string);
            case Character character -> new JsonValue.StringValue(character.toString());
            case Boolean flag -> new JsonValue.BooleanValue(flag);
            case BigDecimal number -> new JsonValue.NumberValue(number);
            case Number number -> numberValue(number);
            case Map<?, ?> map -> {
                if (!map.keySet().stream().allMatch(String.class::isInstance)) {
                    yield mappedValue(map);
                }
                enterContainer(map, parents);
                try {
                    final Map<String, JsonValue> members = new LinkedHashMap<>();
                    map.forEach((name, member) -> members.put((String) name, toValue(member, parents)));
                    yield new JsonValue.ObjectValue(members);
                } finally {
                    parents.remove(map);
                }
            }
            case Collection<?> collection -> {
                enterContainer(collection, parents);
                try {
                    final List<JsonValue> elements = new ArrayList<>(collection.size());
                    collection.forEach(element -> elements.add(toValue(element, parents)));
                    yield new JsonValue.ArrayValue(elements);
                } finally {
                    parents.remove(collection);
                }
            }
            default -> value.getClass().isArray() ? arrayValue(value, parents) : mappedValue(value);
        };
    }

    /**
     * Converts a Java number from its decimal representation without first narrowing it to binary floating point.
     *
     * @param number source number
     * @return JSON number with the value represented by the Java number
     */
    private static JsonValue.NumberValue numberValue(final Number number) {
        try {
            return new JsonValue.NumberValue(new BigDecimal(number.toString()));
        } catch (NumberFormatException invalid) {
            throw new ValidateException("Java number has no finite JSON decimal representation");
        }
    }

    /**
     * Converts primitive or reference array elements in their declared order.
     *
     * @param array   source Java array
     * @param parents containers currently being converted
     * @return immutable JSON array
     */
    private static JsonValue.ArrayValue arrayValue(final Object array, final IdentityHashMap<Object, Boolean> parents) {
        enterContainer(array, parents);
        try {
            final int length = Array.getLength(array);
            final List<JsonValue> elements = new ArrayList<>(length);
            for (int index = 0; index < length; index++) {
                elements.add(toValue(Array.get(array, index), parents));
            }
            return new JsonValue.ArrayValue(elements);
        } finally {
            parents.remove(array);
        }
    }

    /**
     * Rejects a repeat of the same container in its own ancestry.
     *
     * @param container source container to enter
     * @param parents   containers currently being converted
     */
    private static void enterContainer(final Object container, final IdentityHashMap<Object, Boolean> parents) {
        if (parents.putIfAbsent(container, Boolean.TRUE) != null) {
            throw new ValidateException("Java container contains a cycle");
        }
    }

    /**
     * Converts a provider-mapped object using its existing serialization rules.
     *
     * @param value source object
     * @return immutable JSON value
     */
    private static JsonValue mappedValue(final Object value) {
        final JsonProvider provider = getProvider();
        final String json = provider.toJsonString(value);
        if (json == null) {
            throw new ValidateException("JSON provider returned no serialized value");
        }
        return provider.readValue(json.getBytes(Charset.UTF_8));
    }

    /**
     * Converts an already bounded neutral JSON tree to detached ordinary Java values without provider coercion. Numbers
     * retain their exact BigDecimal value, JSON null becomes Java null, and containers preserve member order. This
     * entry point does not parse text or change the legacy provider-specific Map conversion behavior.
     *
     * @param value non-null immutable tree whose structural bounds were checked by its caller
     * @return detached maps and lists, exact scalar values, or null for JSON null
     * @throws IllegalArgumentException if the tree reference is null or uses an unsupported implementation
     */
    public static Object toJavaValue(final JsonValue value) {
        Assert.notNull(value, "JSON value must not be null");
        return switch (value) {
            case JsonValue.ObjectValue object -> {
                Map<String, Object> members = new LinkedHashMap<>();
                object.values().forEach((name, child) -> members.put(name, toJavaValue(child)));
                yield members;
            }
            case JsonValue.ArrayValue array -> {
                List<Object> elements = new ArrayList<>(array.values().size());
                array.values().forEach(child -> elements.add(toJavaValue(child)));
                yield elements;
            }
            case JsonValue.StringValue string -> string.value();
            case JsonValue.NumberValue number -> number.value();
            case JsonValue.BooleanValue flag -> flag.value();
            case JsonValue.NullValue ignored -> null;
            default -> throw new IllegalArgumentException("Unsupported JSON value implementation");
        };
    }

    /**
     * Converts a string-keyed Java map into an implementation-neutral JSON object.
     *
     * @param values Java map whose keys become exact JSON member names
     * @return immutable implementation-neutral JSON object
     * @throws IllegalArgumentException if the map, a key, or a converted member is invalid
     * @throws ValidateException        if a member cannot be converted to JSON
     */
    public static JsonValue.ObjectValue toObject(final Map<String, ?> values) {
        Assert.notNull(values, "JSON object source map must not be null");
        for (Object name : values.keySet()) {
            Assert.isTrue(name instanceof String, "JSON object member name must be a string");
        }
        return (JsonValue.ObjectValue) toValue(values);
    }

    /**
     * Converts an object into its JSON string representation.
     *
     * @param object The object to be converted.
     * @return The JSON string representation of the object.
     */
    public static String toJsonString(Object object) {
        return getProvider().toJsonString(object);
    }

    /**
     * Converts an object into its JSON string representation, with a specified date format.
     *
     * @param object The object to be converted.
     * @param format The date format string, e.g., "yyyy-MM-dd HH:mm:ss".
     * @return The JSON string representation of the object.
     */
    public static String toJsonString(Object object, String format) {
        return getProvider().toJsonString(object, format);
    }

    /**
     * Parses a JSON string into an object of the specified class.
     *
     * @param <T>   The type of the target object.
     * @param json  The JSON string to be parsed.
     * @param clazz The class of the target object.
     * @return The parsed object.
     */
    public static <T> T toPojo(String json, Class<T> clazz) {
        return getProvider().toPojo(json, clazz);
    }

    /**
     * Converts a {@link Map} into an object of the specified class.
     *
     * @param <T>   The type of the target object.
     * @param map   The source map.
     * @param clazz The class of the target object.
     * @return The object converted from the map.
     */
    public static <T> T toPojo(Map map, Class<T> clazz) {
        return getProvider().toPojo(map, clazz);
    }

    /**
     * Parses a JSON string into a {@link List}.
     *
     * @param json The JSON string to be parsed.
     * @return The resulting {@link List}.
     */
    public static List toList(String json) {
        return getProvider().toList(json);
    }

    /**
     * Parses a JSON string into a {@link List} of a specific generic type.
     *
     * @param <T>  The generic type of the elements in the list.
     * @param json The JSON string to be parsed.
     * @param type The {@link Type} representing the list's generic type.
     * @return The resulting {@link List}.
     */
    public static <T> List<T> toList(String json, final Type type) {
        return getProvider().toList(json, type);
    }

    /**
     * Parses a JSON string into a {@link List} of objects of the specified class.
     *
     * @param <T>   The type of the elements in the list.
     * @param json  The JSON string to be parsed.
     * @param clazz The class of the elements in the list.
     * @return The resulting {@link List}.
     */
    public static <T> List<T> toList(String json, final Class<T> clazz) {
        return getProvider().toList(json, clazz);
    }

    /**
     * Parses a JSON string into a {@link Map}.
     *
     * @param json The JSON string to be parsed.
     * @return The resulting {@link Map}.
     */
    public static Map toMap(String json) {
        return getProvider().toMap(json);
    }

    /**
     * Converts an object into a {@link Map}.
     *
     * @param object The object to be converted.
     * @return The resulting {@link Map}.
     */
    public static Map toMap(Object object) {
        return getProvider().toMap(object);
    }

    /**
     * Extracts the value of a specific field from a JSON string.
     *
     * @param <T>   The type of the value to be returned.
     * @param json  The JSON string to be parsed.
     * @param field The name of the field whose value is to be extracted.
     * @return The value of the specified field.
     */
    public static <T> T getValue(String json, String field) {
        return getProvider().getValue(json, field);
    }

    /**
     * Checks if a given string is a valid JSON string.
     *
     * @param json The string to be checked.
     * @return {@code true} if the string is a valid JSON, {@code false} otherwise.
     */
    public static boolean isJson(String json) {
        return getProvider().isJson(json);
    }

}
