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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;

import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.lang.exception.ValidateException;

/**
 * Associates an exact JSON object member vocabulary with a Java record instead of a parallel string declaration.
 * <p>
 * The vocabulary comes from record component names and their {@link Member} overrides. Public record binding uses the
 * same vocabulary as validation; application value types are delegated to the supplied provider.
 * </p>
 *
 * @param <T> record type that owns the JSON object vocabulary
 * @author Kimi Liu
 */
public class JsonRecordVerifier<T extends Record> {

    /**
     * Record class that owns the accepted member names.
     */
    private final Class<T> type;

    /**
     * Component-derived exact JSON members associated with their declared Java types.
     */
    private final Map<String, RecordComponent> members;

    /**
     * Creates an immutable verifier from one explicit record class.
     *
     * @param type record class whose components use exact JSON member names
     */
    public JsonRecordVerifier(final Class<T> type) {
        this.type = Assert.notNull(type, "JSON record verifier type must not be null");
        if (!type.isRecord()) {
            throw new ValidateException("JSON record verifier type must be a record: " + type.getName());
        }
        final Map<String, RecordComponent> derived = new LinkedHashMap<>();
        for (RecordComponent component : type.getRecordComponents()) {
            final Member annotation = component.getAnnotation(Member.class);
            final String member = annotation == null ? component.getName()
                    : Assert.notBlank(annotation.value(), "JSON record verifier member name must not be blank");
            Assert.isTrue(
                    derived.putIfAbsent(member, component) == null,
                    "JSON record verifier contains a duplicate member: {}",
                    member);
        }
        this.members = Collections.unmodifiableMap(derived);
    }

    /**
     * Creates one immutable component-derived verifier.
     *
     * @param type record class whose components use exact JSON member names
     * @param <T>  record type
     * @return immutable record verifier
     */
    public static <T extends Record> JsonRecordVerifier<T> of(final Class<T> type) {
        return new JsonRecordVerifier<>(type);
    }

    /**
     * Instantiates a public record using the verified members in canonical constructor order.
     *
     * @param object   source JSON object
     * @param provider provider for application value types
     * @return decoded public record
     */
    T decode(JsonValue.ObjectValue object, JsonProvider provider) {
        requirePublic();
        validate(object);
        Set<String> visible = provider.recordInputMembers(type);
        Class<?>[] parameterTypes = new Class<?>[members.size()];
        Object[] arguments = new Object[members.size()];
        int index = 0;
        for (var entry : members.entrySet()) {
            RecordComponent component = entry.getValue();
            JsonValue value = object.values().get(entry.getKey());
            if (value != null && JsonFieldPolicy.excludes(type, component.getName())) {
                throw new ValidateException("JSON record member is excluded from input: " + entry.getKey());
            }
            parameterTypes[index] = component.getType();
            arguments[index] = visible.contains(component.getName())
                    ? decodeValue(value, component.getGenericType(), provider)
                    : excludedInputValue(component, provider);
            index++;
        }
        try {
            return type.getConstructor(parameterTypes).newInstance(arguments);
        } catch (ReflectiveOperationException failure) {
            throw new InternalException("Cannot construct JSON record " + type.getName());
        }
    }

    /**
     * Provides the Java default for an excluded input without reading the supplied wire value.
     *
     * @param component excluded component
     * @param provider  provider for an optional target
     * @return primitive zero value, an empty optional, or null
     */
    private static Object excludedInputValue(RecordComponent component, JsonProvider provider) {
        Class<?> target = component.getType();
        if (target.isPrimitive()) {
            return Array.get(Array.newInstance(target, 1), 0);
        }
        return isOptional(target) ? decodeValue(null, component.getGenericType(), provider) : null;
    }

    /**
     * Reads public components under their exact wire names and validates the resulting object.
     *
     * @param record   source record
     * @param provider provider for application value types
     * @return encoded public record
     */
    JsonValue.ObjectValue encode(Record record, JsonProvider provider) {
        requirePublic();
        Map<String, JsonValue> object = new LinkedHashMap<>();
        JsonPropertyFilter filter = JsonWriteOptions.defaults().propertyFilter();
        Set<String> visible = provider.recordOutputMembers(type);
        for (var entry : members.entrySet()) {
            var component = entry.getValue();
            String name = component.getName();
            if (!visible.contains(name) || JsonFieldPolicy.excludes(type, name) || !filter.accept(record, name, null)) {
                continue;
            }
            try {
                object.put(entry.getKey(), encodeValue(component.getAccessor().invoke(record), provider));
            } catch (ReflectiveOperationException failure) {
                throw new InternalException("Cannot read JSON record component " + name);
            }
        }
        return validate(new JsonValue.ObjectValue(object));
    }

    /**
     * Checks the public reflection boundary before invoking any component or constructor.
     */
    private void requirePublic() {
        Assert.isTrue(Modifier.isPublic(type.getModifiers()), "JSON record type must be public: {}", type.getName());
        Module owner = type.getModule();
        Assert.isTrue(
                !owner.isNamed() || owner.isExported(type.getPackageName(), JsonRecordVerifier.class.getModule()),
                "JSON record package must be exported to the provider module: {}",
                type.getName());
    }

    /**
     * Binds an already verified member, preserving neutral values in nested containers.
     *
     * @param value    source member, or null for an absent optional member
     * @param declared declared member type
     * @param provider provider for application value types
     * @return Java member value
     */
    private static Object decodeValue(JsonValue value, Type declared, JsonProvider provider) {
        if (declared instanceof WildcardType wildcard) {
            return decodeValue(value, wildcard.getUpperBounds()[0], provider);
        }
        Class<?> raw = rawType(declared);
        if (isOptional(declared)) {
            Object wrapped = value == null || value instanceof JsonValue.NullValue ? null
                    : decodeValue(value, ((ParameterizedType) declared).getActualTypeArguments()[0], provider);
            return raw == Optional.class ? Optional.ofNullable(wrapped) : java.util.Optional.ofNullable(wrapped);
        }
        if (raw.isInstance(value) && JsonValue.class.isAssignableFrom(raw)) {
            return value;
        }
        if (value instanceof JsonValue.NullValue) {
            return null;
        }
        if (value instanceof JsonValue.NumberValue number) {
            Object converted = decodeNumber(number.value(), raw);
            if (converted != null) {
                return converted;
            }
        }
        if (value instanceof JsonValue.BooleanValue flag) {
            return flag.value();
        }
        if (value instanceof JsonValue.StringValue text) {
            if (raw == String.class || raw == CharSequence.class) {
                return text.value();
            }
            if (raw == char.class || raw == Character.class) {
                return text.value().charAt(0);
            }
            if (raw.isEnum()) {
                return Enum.valueOf((Class) raw, text.value());
            }
        }
        if (raw.isRecord()) {
            return of(raw.asSubclass(Record.class)).decode((JsonValue.ObjectValue) value, provider);
        }
        if (raw.isArray()) {
            Type component = declared instanceof GenericArrayType generic ? generic.getGenericComponentType()
                    : raw.getComponentType();
            List<JsonValue> values = ((JsonValue.ArrayValue) value).values();
            Object array = Array.newInstance(raw.getComponentType(), values.size());
            for (int index = 0; index < values.size(); index++) {
                Array.set(array, index, decodeValue(values.get(index), component, provider));
            }
            return array;
        }
        if (declared instanceof ParameterizedType parameterized) {
            Type[] arguments = parameterized.getActualTypeArguments();
            if (Map.class.isAssignableFrom(raw)) {
                Map<String, Object> map = container(raw, defaultMap(raw));
                ((JsonValue.ObjectValue) value).values()
                        .forEach((key, member) -> map.put(key, decodeValue(member, arguments[1], provider)));
                return map;
            }
            if (Collection.class.isAssignableFrom(raw)) {
                Collection<Object> collection = raw == EnumSet.class
                        ? (Collection<Object>) (Collection<?>) EnumSet.noneOf((Class) rawType(arguments[0]))
                        : container(raw, defaultCollection(raw));
                ((JsonValue.ArrayValue) value).values()
                        .forEach(member -> collection.add(decodeValue(member, arguments[0], provider)));
                return collection;
            }
        }
        return provider.read(provider.writeValue(value), declared);
    }

    /**
     * Chooses a default container matching the declared map contract.
     *
     * @param type declared raw map type
     * @return a mutable candidate map
     */
    private static Map<String, Object> defaultMap(Class<?> type) {
        if (ConcurrentNavigableMap.class.isAssignableFrom(type)) {
            return new ConcurrentSkipListMap<>();
        }
        if (ConcurrentMap.class.isAssignableFrom(type)) {
            return new ConcurrentHashMap<>();
        }
        return SortedMap.class.isAssignableFrom(type) ? new TreeMap<>() : new LinkedHashMap<>();
    }

    /**
     * Chooses an ordered default for a declared collection interface.
     *
     * @param type declared raw collection type
     * @return a mutable candidate container
     */
    private static Collection<Object> defaultCollection(Class<?> type) {
        if (SortedSet.class.isAssignableFrom(type)) {
            return new TreeSet<>();
        }
        if (Queue.class.isAssignableFrom(type)) {
            return new LinkedList<>();
        }
        return type.isAssignableFrom(ArrayList.class) ? new ArrayList<>() : new LinkedHashSet<>();
    }

    /**
     * Converts a validated decimal to a standard Java numeric type without engine coercion.
     *
     * @param number numeric value
     * @param type   target class
     * @return converted number, or null for a provider-specific numeric class
     */
    private static Number decodeNumber(BigDecimal number, Class<?> type) {
        if (type == BigDecimal.class || type == Number.class) {
            return number;
        }
        if (type == BigInteger.class) {
            return number.toBigIntegerExact();
        }
        if (type == byte.class || type == Byte.class) {
            return number.byteValueExact();
        }
        if (type == short.class || type == Short.class) {
            return number.shortValueExact();
        }
        if (type == int.class || type == Integer.class) {
            return number.intValueExact();
        }
        if (type == long.class || type == Long.class) {
            return number.longValueExact();
        }
        if (type == float.class || type == Float.class) {
            return number.floatValue();
        }
        if (type == double.class || type == Double.class) {
            return number.doubleValue();
        }
        return null;
    }

    /**
     * Encodes a member recursively, applying record component names to nested records as well.
     *
     * @param value    Java member value
     * @param provider provider for application value types
     * @return neutral JSON member
     */
    private static JsonValue encodeValue(Object value, JsonProvider provider) {
        return switch (value) {
            case null -> JsonValue.NullValue.instance();
            case JsonValue json -> json;
            case Optional<?> optional -> encodeValue(optional.orElse(null), provider);
            case java.util.Optional<?> optional -> encodeValue(optional.orElse(null), provider);
            case Record record -> of(record.getClass()).encode(record, provider);
            case Enum<?> constant -> new JsonValue.StringValue(constant.name());
            case Map<?, ?> map -> {
                Map<String, JsonValue> members = new LinkedHashMap<>();
                map.forEach((name, member) -> {
                    Assert.isTrue(name instanceof String, "JSON record map key must be a string");
                    members.put((String) name, encodeValue(member, provider));
                });
                yield new JsonValue.ObjectValue(members);
            }
            case Collection<?> collection -> new JsonValue.ArrayValue(
                    collection.stream().map(member -> encodeValue(member, provider)).toList());
            default -> {
                if (value instanceof String || value instanceof Boolean || value instanceof Character
                        || value instanceof Number) {
                    yield JsonKit.toValue(value);
                }
                if (!value.getClass().isArray()) {
                    yield provider.readValue(provider.write(value));
                }
                int length = Array.getLength(value);
                List<JsonValue> values = new ArrayList<>(length);
                for (int index = 0; index < length; index++) {
                    values.add(encodeValue(Array.get(value, index), provider));
                }
                yield new JsonValue.ArrayValue(values);
            }
        };
    }

    /**
     * Resolves a verified member declaration to its raw class.
     *
     * @param declared member declaration
     * @return raw class
     */
    private static Class<?> rawType(Type declared) {
        return switch (declared) {
            case Class<?> raw -> raw;
            case ParameterizedType parameterized -> rawType(parameterized.getRawType());
            case GenericArrayType array -> rawType(array.getGenericComponentType()).arrayType();
            case WildcardType wildcard -> rawType(wildcard.getUpperBounds()[0]);
            default -> throw new ValidateException("JSON record member uses an unresolved type");
        };
    }

    /**
     * Creates a verified container using its public constructor or a compatible default implementation.
     *
     * @param raw      raw container class
     * @param fallback default container implementation
     * @param <C>      container supertype
     * @return mutable Java container
     */
    private static <C> C container(Class<?> raw, C fallback) {
        if (raw.isInstance(fallback)) {
            return fallback;
        }
        try {
            return (C) raw.getConstructor().newInstance();
        } catch (ReflectiveOperationException failure) {
            throw new ValidateException("No public JSON record container constructor for " + raw.getName());
        }
    }

    /**
     * Validates one JSON value against a Java type without performing provider-specific coercion.
     *
     * @param path  member path used in validation failures
     * @param value provider-neutral JSON value
     * @param type  declared record component or generic element type
     * @throws ValidateException if the JSON value does not have the shape required by the declared Java type
     */
    private static void validateValue(final String path, final JsonValue value, final Type type) {
        if (isOptional(type)) {
            if (value instanceof JsonValue.NullValue) {
                return;
            }
            validateValue(path, value, requiredTypeArgument(path, type, 0));
            return;
        }
        if (type instanceof ParameterizedType parameterizedType) {
            validateParameterized(path, value, parameterizedType);
            return;
        }
        if (type instanceof GenericArrayType arrayType) {
            validateArray(path, value, arrayType.getGenericComponentType());
            return;
        }
        if (type instanceof WildcardType wildcardType) {
            final Type[] upperBounds = wildcardType.getUpperBounds();
            Assert.isTrue(
                    upperBounds.length == 1,
                    "JSON record verifier wildcard must declare one upper bound: {}",
                    path);
            validateValue(path, value, upperBounds[0]);
            return;
        }
        if (!(type instanceof Class<?> declaredType)) {
            throw new ValidateException(
                    "JSON record verifier contains an unsupported generic type at " + path + ": " + type);
        }
        validateClass(path, value, declaredType);
    }

    /**
     * Validates a JSON value against a parameterized collection, map, or declared raw type.
     *
     * @param path              member path used in validation failures
     * @param value             provider-neutral JSON value
     * @param parameterizedType declared parameterized type
     * @throws ValidateException if the parameterized declaration or JSON value is unsupported
     */
    private static void validateParameterized(
            final String path,
            final JsonValue value,
            final ParameterizedType parameterizedType) {
        final Type rawType = parameterizedType.getRawType();
        if (!(rawType instanceof Class<?> rawClass)) {
            throw new ValidateException(
                    "JSON record verifier contains an unsupported raw type at " + path + ": " + rawType);
        }
        if (Collection.class.isAssignableFrom(rawClass)) {
            validateArray(path, value, requiredTypeArgument(path, parameterizedType, 0));
            return;
        }
        if (Map.class.isAssignableFrom(rawClass)) {
            final Type keyType = requiredTypeArgument(path, parameterizedType, 0);
            if (keyType != String.class) {
                throw new ValidateException("JSON object map key must be java.lang.String at " + path);
            }
            require(path, value, JsonValue.ObjectValue.class);
            final Type elementType = requiredTypeArgument(path, parameterizedType, 1);
            ((JsonValue.ObjectValue) value).values()
                    .forEach((member, element) -> validateValue(path + Symbol.DOT + member, element, elementType));
            return;
        }
        validateClass(path, value, rawClass);
    }

    /**
     * Validates every member of a JSON array against one declared element type.
     *
     * @param path        member path used in validation failures
     * @param value       provider-neutral JSON value
     * @param elementType declared collection or array element type
     * @throws ValidateException if the value is not an array or an element has an incompatible JSON shape
     */
    private static void validateArray(final String path, final JsonValue value, final Type elementType) {
        require(path, value, JsonValue.ArrayValue.class);
        final var elements = ((JsonValue.ArrayValue) value).values();
        for (int index = 0; index < elements.size(); index++) {
            validateValue(path + Symbol.BRACKET_LEFT + index + Symbol.BRACKET_RIGHT, elements.get(index), elementType);
        }
    }

    /**
     * Validates a JSON value against one non-parameterized Java class.
     *
     * @param path         member path used in validation failures
     * @param value        provider-neutral JSON value
     * @param declaredType declared Java class
     * @throws ValidateException if the declared class is unsupported or the JSON value has an incompatible shape
     */
    private static void validateClass(final String path, final JsonValue value, final Class<?> declaredType) {
        if (value instanceof JsonValue.NullValue) {
            if (declaredType.isPrimitive()) {
                throw new ValidateException("JSON null cannot bind to primitive member at " + path);
            }
            return;
        }
        if (JsonValue.class.isAssignableFrom(declaredType)) {
            require(path, value, declaredType);
        } else if (declaredType.isRecord()) {
            require(path, value, JsonValue.ObjectValue.class);
            JsonRecordVerifier.of((Class<? extends Record>) declaredType).validate((JsonValue.ObjectValue) value);
        } else if (declaredType.isArray()) {
            validateArray(path, value, declaredType.getComponentType());
        } else if (Collection.class.isAssignableFrom(declaredType)) {
            throw new ValidateException("JSON record verifier collection must declare its element type at " + path);
        } else if (Map.class.isAssignableFrom(declaredType)) {
            throw new ValidateException(
                    "JSON record verifier map must declare String keys and its value type at " + path);
        } else if (declaredType == boolean.class || declaredType == Boolean.class) {
            require(path, value, JsonValue.BooleanValue.class);
        } else if (isNumber(declaredType)) {
            require(path, value, JsonValue.NumberValue.class);
            validateNumber(path, ((JsonValue.NumberValue) value).value(), declaredType);
        } else if (declaredType == char.class || declaredType == Character.class) {
            require(path, value, JsonValue.StringValue.class);
            Assert.isTrue(
                    ((JsonValue.StringValue) value).value().length() == 1,
                    "JSON character member must contain exactly one character: {}",
                    path);
        } else if (declaredType.isEnum()) {
            require(path, value, JsonValue.StringValue.class);
            final String enumName = ((JsonValue.StringValue) value).value();
            boolean declared = false;
            for (Object constant : declaredType.getEnumConstants()) {
                if (((Enum<?>) constant).name().equals(enumName)) {
                    declared = true;
                    break;
                }
            }
            Assert.isTrue(declared, "JSON enum member contains an undeclared constant at {}: {}", path, enumName);
        } else if (declaredType == String.class || CharSequence.class.isAssignableFrom(declaredType)) {
            require(path, value, JsonValue.StringValue.class);
        } else if (declaredType == Object.class) {
            throw new ValidateException("JSON record verifier member must not use java.lang.Object at " + path);
        } else {
            require(path, value, JsonValue.StringValue.class);
        }
    }

    /**
     * Rejects numeric values that would be truncated or overflow during record binding.
     *
     * @param path   record member path
     * @param number exact JSON number
     * @param type   declared numeric target type
     * @throws ValidateException if the number cannot be converted within the target type's range
     */
    private static void validateNumber(final String path, final BigDecimal number, final Class<?> type) {
        try {
            if (type == byte.class || type == Byte.class) {
                number.byteValueExact();
            } else if (type == short.class || type == Short.class) {
                number.shortValueExact();
            } else if (type == int.class || type == Integer.class) {
                number.intValueExact();
            } else if (type == long.class || type == Long.class) {
                number.longValueExact();
            } else if (type == BigInteger.class && number.stripTrailingZeros().scale() > 0) {
                throw new ArithmeticException();
            } else if ((type == float.class || type == Float.class) && !Float.isFinite(number.floatValue())) {
                throw new ArithmeticException();
            } else if ((type == double.class || type == Double.class) && !Double.isFinite(number.doubleValue())) {
                throw new ArithmeticException();
            }
        } catch (ArithmeticException failure) {
            throw new ValidateException("JSON number is outside the range of " + type.getSimpleName() + " at " + path);
        }
    }

    /**
     * Determines whether a declared Java type is either the Bus or JDK Optional container.
     *
     * @param type declared Java type
     * @return {@code true} when the type is a supported Optional container
     */
    private static boolean isOptional(final Type type) {
        if (type instanceof ParameterizedType parameterizedType) {
            return isOptional(parameterizedType.getRawType());
        }
        return type == Optional.class || type == java.util.Optional.class;
    }

    /**
     * Returns one mandatory generic type argument from a parameterized declaration.
     *
     * @param path  member path used in validation failures
     * @param type  parameterized declaration
     * @param index zero-based argument index
     * @return declared generic type argument
     * @throws ValidateException if the declaration is raw or does not contain the requested argument
     */
    private static Type requiredTypeArgument(final String path, final Type type, final int index) {
        if (!(type instanceof ParameterizedType parameterizedType)
                || parameterizedType.getActualTypeArguments().length <= index) {
            throw new ValidateException(
                    "JSON record verifier type must declare generic argument " + index + " at " + path);
        }
        return parameterizedType.getActualTypeArguments()[index];
    }

    /**
     * Determines whether a Java class consumes an RFC 8259 number.
     *
     * @param type declared Java class
     * @return {@code true} for primitive and boxed numeric classes
     */
    private static boolean isNumber(final Class<?> type) {
        return type == byte.class || type == short.class || type == int.class || type == long.class
                || type == float.class || type == double.class || Number.class.isAssignableFrom(type)
                || type == BigInteger.class || type == BigDecimal.class;
    }

    /**
     * Requires one provider-neutral JSON value implementation at a member path.
     *
     * @param path         member path used in validation failures
     * @param value        provider-neutral JSON value
     * @param expectedType required JSON value implementation
     * @throws ValidateException if the value is not an instance of the required implementation
     */
    private static void require(final String path, final JsonValue value, final Class<?> expectedType) {
        if (!expectedType.isInstance(value)) {
            throw new ValidateException("JSON member " + path + " requires " + expectedType.getSimpleName()
                    + " but received " + value.getClass().getSimpleName());
        }
    }

    /**
     * Requires the supplied JSON object to match the names, presence rules, and value types declared by the associated
     * record.
     *
     * @param value JSON object to validate
     * @return unchanged validated object
     * @throws IllegalArgumentException if {@code value} is {@code null}
     * @throws ValidateException        if the object contains an unknown member, omits a required member, or supplies a
     *                                  value whose JSON shape conflicts with the declared component type
     */
    public JsonValue.ObjectValue validate(final JsonValue.ObjectValue value) {
        final JsonValue.ObjectValue object = Assert.notNull(value, "JSON record verifier value must not be null");
        for (String member : object.values().keySet()) {
            if (!members.containsKey(member)) {
                throw new ValidateException(
                        "JSON object contains a member not declared by " + type.getName() + ": " + member);
            }
        }
        members.forEach((member, component) -> {
            final JsonValue memberValue = object.values().get(member);
            if (memberValue == null) {
                if (!isOptional(component.getGenericType())) {
                    throw new ValidateException(
                            "JSON object omits required member declared by " + type.getName() + ": " + member);
                }
                return;
            }
            validateValue(type.getName() + Symbol.DOT + member, memberValue, component.getGenericType());
        });
        return object;
    }

    /**
     * Associates a record component with an exact JSON member that is not a legal or suitable Java identifier.
     *
     * @author Kimi Liu
     */
    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.RECORD_COMPONENT)
    public @interface Member {

        /**
         * Returns the exact case-sensitive JSON member name.
         *
         * @return exact JSON member name
         */
        String value();

    }

}
