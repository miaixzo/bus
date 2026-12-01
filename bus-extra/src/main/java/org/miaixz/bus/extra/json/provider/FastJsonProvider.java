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
package org.miaixz.bus.extra.json.provider;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import com.alibaba.fastjson2.*;
import com.alibaba.fastjson2.codec.BeanInfo;
import com.alibaba.fastjson2.codec.FieldInfo;
import com.alibaba.fastjson2.filter.Filter;
import com.alibaba.fastjson2.filter.PropertyFilter;
import com.alibaba.fastjson2.filter.ValueFilter;
import com.alibaba.fastjson2.reader.ObjectReader;
import com.alibaba.fastjson2.reader.ObjectReaderProvider;
import com.alibaba.fastjson2.util.TypeUtils;
import com.alibaba.fastjson2.writer.ObjectWriter;
import com.alibaba.fastjson2.writer.ObjectWriterProvider;

import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.xyz.FieldKit;
import org.miaixz.bus.extra.json.JsonAnnotationFilter;
import org.miaixz.bus.extra.json.JsonFieldPolicy;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonPropertyFilter;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.extra.json.JsonWriteOptions;

/**
 * Provides Bus JSON operations through Fastjson2 while confining its mutable containers to this provider.
 * <p>
 * Provider-neutral reads retain the exact decimal token for every number. Typed binding uses Fastjson2's native readers
 * and delegates dynamic values to the shared exact decoder. Its reader and writer metadata are owned by the provider so
 * field exclusions apply to nested objects without changing Fastjson2's global registries.
 * </p>
 *
 * @author Kimi Liu
 */
public class FastJsonProvider extends AbstractJsonProvider {

    /**
     * Writer feature that retains explicit JSON null members in provider-neutral object values.
     */
    private static final JSONWriter.Feature[] VALUE_WRITER_FEATURES = { JSONWriter.Feature.WriteMapNullValue };

    /**
     * Field-based writer features used when null-valued properties must remain in legacy object output.
     */
    private static final JSONWriter.Feature[] WRITER_FEATURES = { JSONWriter.Feature.FieldBased,
            JSONWriter.Feature.WriteMapNullValue, JSONWriter.Feature.WriteNulls };

    /**
     * Field-based writer features used when null-valued properties must be omitted from legacy object output.
     */
    private static final JSONWriter.Feature[] NON_NULL_WRITER_FEATURES = { JSONWriter.Feature.FieldBased };

    /**
     * Identity value filter retained as the base of the legacy per-call filter chain.
     */
    private static final Filter[] FILTERS = { (ValueFilter) (object, name, value) -> value };

    /**
     * Reader metadata scoped to the Bus provider.
     */
    private final ReaderFieldExclusions readers = new ReaderFieldExclusions();

    /**
     * Writer metadata scoped to the Bus provider.
     */
    private final ObjectWriterProvider writers = new WriterFieldExclusions();

    /**
     * Creates a Fastjson2 provider with its own Bus reader and writer metadata.
     */
    public FastJsonProvider() {
        // Field exclusions are installed in the scoped metadata providers.
    }

    /**
     * Resolves visible Java record components using the same field-based metadata as ordinary Fastjson2 output.
     *
     * @param type record class
     * @return component names with a configured field writer
     */
    @Override
    public Set<String> recordOutputMembers(Class<? extends Record> type) {
        Set<String> names = new HashSet<>();
        ObjectWriter<?> objectWriter = writers.getObjectWriter(type, type, true);
        for (var writer : objectWriter.getFieldWriters()) {
            if (writer.field != null) {
                names.add(writer.field.getName());
            } else if (writer.method != null) {
                names.add(writer.method.getName());
            } else {
                names.add(writer.fieldName);
            }
        }
        return names;
    }

    /**
     * Resolves record input exclusions using Fastjson2's configured reader annotations.
     *
     * @param type record class
     * @return Java component names accepted on input
     */
    @Override
    public Set<String> recordInputMembers(Class<? extends Record> type) {
        Set<String> names = new HashSet<>();
        for (var component : type.getRecordComponents()) {
            FieldInfo field = new FieldInfo();
            FieldInfo accessor = new FieldInfo();
            readers.getFieldInfo(field, type, FieldKit.getField(type, component.getName()));
            readers.getFieldInfo(accessor, type, component.getAccessor());
            if (!field.ignore && !accessor.ignore) {
                names.add(component.getName());
            }
        }
        return names;
    }

    /**
     * Reads original number tokens for the neutral JSON model.
     *
     * @param document complete non-empty JSON document
     * @return immutable provider-neutral JSON value
     * @throws InternalException if the document is invalid
     */
    @Override
    protected JsonValue decodeValue(final String document) {
        return decodeExactDocument(document, Integer.MAX_VALUE, false);
    }

    /**
     * Reads the exact value tree while applying the caller's input bounds.
     *
     * @param document             complete JSON document
     * @param maximumDepth         maximum container nesting
     * @param rejectDuplicateNames whether to reject duplicate members
     * @return exact JSON value
     */
    @Override
    protected JsonValue decodeDocument(String document, int maximumDepth, boolean rejectDuplicateNames) {
        return decodeExactDocument(document, maximumDepth, rejectDuplicateNames);
    }

    /**
     * Converts the provider-neutral JSON model into Fastjson2 containers and serializes one complete document.
     *
     * @param value immutable provider-neutral JSON value
     * @return complete JSON document
     * @throws InternalException if Fastjson2 cannot serialize the mapped tree
     */
    @Override
    protected String encodeValue(final JsonValue value) {
        try {
            return JSON.toJSONString(toFastJsonTree(value), VALUE_WRITER_FEATURES);
        } catch (JSONException | IllegalArgumentException cause) {
            throw new InternalException("Fastjson2 cannot serialize the provider-neutral JSON value", cause);
        }
    }

    /**
     * Recursively maps immutable provider-neutral values into Fastjson2 containers and scalar values.
     *
     * @param value immutable provider-neutral JSON value
     * @return Fastjson2-compatible tree value owned by this provider
     * @throws InternalException if an unknown JsonValue implementation reaches the provider boundary
     */
    private Object toFastJsonTree(final JsonValue value) {
        if (value instanceof JsonValue.ObjectValue objectValue) {
            final JSONObject object = new JSONObject(objectValue.values().size());
            objectValue.values().forEach((name, member) -> object.put(name, toFastJsonTree(member)));
            return object;
        }
        if (value instanceof JsonValue.ArrayValue arrayValue) {
            final JSONArray array = new JSONArray(arrayValue.values().size());
            arrayValue.values().forEach(element -> array.add(toFastJsonTree(element)));
            return array;
        }
        if (value instanceof JsonValue.StringValue stringValue) {
            return stringValue.value();
        }
        if (value instanceof JsonValue.NumberValue numberValue) {
            return numberValue.value();
        }
        if (value instanceof JsonValue.BooleanValue booleanValue) {
            return booleanValue.value();
        }
        if (value instanceof JsonValue.NullValue) {
            return null;
        }
        throw new InternalException("Unsupported provider-neutral JSON value: " + value.getClass().getName());
    }

    /**
     * Returns the canonical Fastjson2 provider name used for configuration and discovery.
     *
     * @return {@code fastjson}
     */
    @Override
    public String type() {
        return "fastjson";
    }

    /**
     * Serializes an object with the default Fastjson2 writer features.
     *
     * @param object object accepted by Fastjson2
     * @return JSON document produced by Fastjson2
     * @throws JSONException if Fastjson2 cannot serialize the object
     */
    @Override
    public String toJsonString(Object object) {
        return new String(write(object, JsonWriteOptions.defaults()), Charset.UTF_8);
    }

    /**
     * Serializes an object with the requested Fastjson2 date format while retaining null-valued properties.
     *
     * @param object object accepted by Fastjson2
     * @param format Fastjson2 date format
     * @return JSON document produced by Fastjson2
     * @throws JSONException if Fastjson2 rejects the format or cannot serialize the object
     */
    @Override
    public String toJsonString(Object object, String format) {
        return new String(write(object, new JsonWriteOptions(format, true, JsonPropertyFilter.always())),
                Charset.UTF_8);
    }

    /**
     * Serializes a value with the shared date, null, and property-filtering options.
     *
     * @param object  value to serialize
     * @param options framework-independent serialization options
     * @return UTF-8 JSON bytes
     * @throws JSONException if Fastjson2 rejects an option or cannot serialize the value
     */
    @Override
    public byte[] write(Object object, JsonWriteOptions options) {
        JsonWriteOptions resolved = options == null ? JsonWriteOptions.defaults() : options;
        List<Filter> filters = new ArrayList<>(List.of(FILTERS));
        filters.add(
                (PropertyFilter) (source, name, value) -> (value != null || resolved.writesNullProperty(source))
                        && resolved.propertyFilter().accept(source, name, value));
        JSONWriter.Feature[] features = resolved.writeMapNulls() ? WRITER_FEATURES : NON_NULL_WRITER_FEATURES;
        var context = JSONFactory.createWriteContext(writers, features);
        context.setDateFormat(resolved.dateFormat());
        context.configFilter(filters.toArray(Filter[]::new));
        return JSON.toJSONString(object, context).getBytes(Charset.UTF_8);
    }

    /**
     * Deserializes a JSON object into a concrete Java class through Fastjson2.
     *
     * @param <T>   requested Java value type
     * @param json  JSON object document
     * @param clazz target Java class
     * @return value produced by Fastjson2
     * @throws JSONException if Fastjson2 cannot parse or bind the document
     */
    @Override
    public <T> T toPojo(String json, Class<T> clazz) {
        return toPojo(json, (Type) clazz);
    }

    /**
     * Deserializes JSON into the supplied Java type, including parameterized generic types.
     *
     * @param <T>  target value type
     * @param json JSON document
     * @param type target Java type
     * @return deserialized value
     * @throws JSONException if Fastjson2 cannot parse or bind the document
     */
    @Override
    public <T> T toPojo(String json, Type type) {
        try {
            if (json == null || json.isBlank()) {
                return null;
            }
            if (usesExactValues(type)) {
                return readers.castExactValue(JsonKit.toJavaValue(decodeValue(json)), type);
            }
            return readers.bind(json, type);
        } catch (JSONException | InternalException failure) {
            throw new JSONException("Fastjson2 cannot bind JSON to the requested type");
        }
    }

    /**
     * Checks whether a requested type represents dynamic JSON numbers or a container of such values.
     *
     * @param type declared target type
     * @return whether to use the exact value decoder
     */
    private static boolean usesExactValues(Type type) {
        return switch (type) {
            case Class<?> clazz -> clazz == Object.class || clazz == Number.class || clazz == BigDecimal.class
                    || clazz == Map.class || clazz == List.class || clazz == Collection.class
                    || clazz.isArray() && usesExactValues(clazz.getComponentType());
            case GenericArrayType array -> usesExactValues(array.getGenericComponentType());
            case WildcardType wildcard -> usesExactValues(wildcard.getUpperBounds()[0]);
            case TypeVariable<?> variable -> variable.getBounds()[0] instanceof Class<?> bound
                    && usesExactValues(bound);
            case ParameterizedType parameterized -> {
                Type raw = parameterized.getRawType();
                Type[] arguments = parameterized.getActualTypeArguments();
                yield raw instanceof Class<?> clazz && (Map.class.isAssignableFrom(clazz) && arguments.length == 2
                        && arguments[0] == String.class && usesExactValues(arguments[1])
                        || Collection.class.isAssignableFrom(clazz) && arguments.length == 1
                                && usesExactValues(arguments[0]));
            }
            default -> false;
        };
    }

    /**
     * Converts map entries into a target Java object through a Fastjson2 JSON round trip.
     *
     * @param <T>   target value type
     * @param map   source map
     * @param clazz target Java class
     * @return converted Java value
     * @throws JSONException if Fastjson2 cannot serialize or bind the map
     */
    @Override
    public <T> T toPojo(Map map, Class<T> clazz) {
        return toPojo(JSON.toJSONString(map, JSONFactory.createWriteContext(writers)), clazz);
    }

    /**
     * Deserializes a JSON array into a linked list using Fastjson2's natural value mappings.
     *
     * @param <T>  inferred list element type
     * @param json JSON array document
     * @return linked list populated in wire order
     * @throws JSONException if Fastjson2 cannot parse the array
     */
    @Override
    public <T> List<T> toList(String json) {
        return JSON.parseObject(json, LinkedList.class);
    }

    /**
     * Deserializes a JSON array whose element class is explicitly supplied.
     *
     * @param <T>   list element type
     * @param json  JSON array document
     * @param clazz element Java class
     * @return list populated in wire order
     * @throws JSONException if Fastjson2 cannot parse or bind an element
     */
    @Override
    public <T> List<T> toList(String json, Class<T> clazz) {
        return toPojo(json, TypeReference.collectionType(List.class, clazz));
    }

    /**
     * Deserializes a JSON array using the caller's reflective type token.
     *
     * @param <T>  list element type
     * @param json JSON array document
     * @param type reflective list type consumed by Fastjson2
     * @return list populated in wire order
     * @throws JSONException if Fastjson2 cannot parse or bind the array
     */
    @Override
    public <T> List<T> toList(String json, Type type) {
        return toPojo(json, type);
    }

    /**
     * Deserializes a JSON object into a map using Fastjson2's natural mappings.
     *
     * @param <K>  inferred map key type
     * @param <V>  inferred map value type
     * @param json JSON object document
     * @return map of the object's properties
     * @throws JSONException if Fastjson2 cannot parse the object
     */
    @Override
    public <K, V> Map<K, V> toMap(String json) {
        return JSON.parseObject(json, Map.class);
    }

    /**
     * Converts an object into a map through a Fastjson2 JSON round trip.
     *
     * @param <K>    inferred map key type
     * @param <V>    inferred map value type
     * @param object source object
     * @return map of Fastjson2-visible properties
     * @throws JSONException if Fastjson2 cannot serialize or bind the object
     */
    @Override
    public <K, V> Map<K, V> toMap(Object object) {
        return toMap(JSON.toJSONString(object, JSONFactory.createWriteContext(writers)));
    }

    /**
     * Reads one top-level member from a JSON object through Fastjson2's object container.
     *
     * @param <T>   caller-selected return type
     * @param json  JSON object document
     * @param field top-level member name
     * @return mapped value for the member, or {@code null} when absent
     * @throws JSONException if Fastjson2 cannot parse the object
     */
    @Override
    public <T> T getValue(String json, String field) {
        return (T) JSON.parseObject(json).get(field);
    }

    /**
     * Determines whether Fastjson2 accepts the supplied text as either an object or an array.
     *
     * @param json candidate JSON object or array document
     * @return {@code true} when one container parser accepts the document; otherwise {@code false}
     */
    @Override
    public boolean isJson(String json) {
        try {
            JSON.parseObject(json);
        } catch (RuntimeException ex) {
            try {
                JSON.parseArray(json);
            } catch (RuntimeException ex1) {
                return false;
            }
        }
        return true;
    }

    /**
     * Applies field exclusions to Fastjson2's reader metadata after its native annotation processing.
     *
     * @author Kimi Liu
     */
    private static final class ReaderFieldExclusions extends ObjectReaderProvider {

        /**
         * The exact value reader shared by native paths that resolve a dynamic type directly.
         */
        private final ExactValueReader exactReader = new ExactValueReader();

        /**
         * Native container coercion for values that have already been parsed. These readers do not read text.
         */
        private final ObjectReaderProvider valueConversion = new ObjectReaderProvider();

        /**
         * Source documents for the currently active native binding contexts.
         */
        private final Map<JSONReader.Context, String> sourceDocuments = new ConcurrentHashMap<>();

        /**
         * Supplies exact readers to native paths that resolve the type at runtime, such as getter-only collections.
         *
         * @param type       resolved target type
         * @param fieldBased whether to use field-based bean access
         * @return configured reader
         */
        @Override
        public ObjectReader getObjectReader(Type type, boolean fieldBased) {
            return type != null && usesExactValues(type) ? exactReader : super.getObjectReader(type, fieldBased);
        }

        /**
         * Converts an already parsed JSON value to its declared dynamic type without re-entering a text reader.
         *
         * @param value parsed Java JSON value
         * @param type  declared target type
         * @param <T>   result type
         * @return converted value
         */
        private <T> T castExactValue(Object value, Type type) {
            if (value == null || type == null || type == Object.class) {
                return (T) value;
            }
            if (type instanceof WildcardType wildcard) {
                return castExactValue(value, wildcard.getUpperBounds()[0]);
            }
            if (type instanceof TypeVariable<?> variable) {
                return castExactValue(value, variable.getBounds()[0]);
            }
            return TypeUtils.cast(value, type, valueConversion);
        }

        /**
         * Runs the configured native reader with a character-based cursor and a request-scoped source document.
         *
         * @param json source document
         * @param type declared target type
         * @param <T>  result type
         * @return decoded value
         */
        private <T> T bind(String json, Type type) {
            JSONReader.Context context = JSONFactory.createReadContext(this);
            sourceDocuments.put(context, json);
            try (JSONReader reader = JSONReader.of(json.toCharArray(), context)) {
                ObjectReader<T> binding = context.getObjectReader(type);
                T result = binding.readObject(reader, type, null, 0);
                reader.handleResolveTasks(result);
                if (!reader.isEnd()) {
                    throw new JSONException("JSON input contains trailing content");
                }
                return result;
            } finally {
                sourceDocuments.remove(context);
            }
        }

        /**
         * Removes a transient field from the property readers.
         *
         * @param info  metadata populated by Fastjson2
         * @param type  target type that owns the mapping
         * @param field field being considered
         */
        @Override
        public void getFieldInfo(FieldInfo info, Class type, Field field) {
            super.getFieldInfo(info, type, field);
            if (JsonFieldPolicy.excludes(field)) {
                exclude(info);
            } else {
                useExactReader(info, field.getGenericType());
            }
        }

        /**
         * Excludes an accessor that represents a transient Java field.
         *
         * @param info   metadata populated by Fastjson2
         * @param type   target type that owns the mapping
         * @param method accessor being considered
         */
        @Override
        public void getFieldInfo(FieldInfo info, Class type, Method method) {
            super.getFieldInfo(info, type, method);
            if (JsonFieldPolicy.excludes(type, method)) {
                exclude(info);
            } else if (method.getParameterCount() == 1) {
                useExactReader(info, method.getGenericParameterTypes()[0]);
            }
        }

        /**
         * Applies the exclusion to a constructor parameter mapped to a transient field.
         *
         * @param info        metadata populated by Fastjson2
         * @param type        target type that owns the mapping
         * @param constructor constructor selected for object creation
         * @param index       position of the constructor parameter
         * @param parameter   constructor parameter being considered
         */
        @Override
        public void getFieldInfo(FieldInfo info, Class type, Constructor constructor, int index, Parameter parameter) {
            super.getFieldInfo(info, type, constructor, index, parameter);
            if (JsonFieldPolicy.excludes(type, constructor, index, info.fieldName)) {
                exclude(info);
            } else {
                useExactReader(info, parameter.getParameterizedType());
            }
        }

        /**
         * Applies the exclusion to a factory parameter mapped to a transient field.
         *
         * @param info      metadata populated by Fastjson2
         * @param type      target type that owns the mapping
         * @param factory   factory method selected for object creation
         * @param index     position of the factory parameter
         * @param parameter factory parameter being considered
         */
        @Override
        public void getFieldInfo(FieldInfo info, Class type, Method factory, int index, Parameter parameter) {
            super.getFieldInfo(info, type, factory, index, parameter);
            if (JsonFieldPolicy.excludes(type, factory, index, info.fieldName)) {
                exclude(info);
            } else {
                useExactReader(info, parameter.getParameterizedType());
            }
        }

        /**
         * Installs the exact reader when the member has no application-supplied reader.
         *
         * @param info native property metadata
         * @param type declared property type
         */
        private static void useExactReader(FieldInfo info, Type type) {
            if (!info.ignore && info.readUsing == null && (info.format == null || info.format.isEmpty())
                    && usesExactValues(type)) {
                info.readUsing = ExactValueReader.class;
            }
        }

        /**
         * Excludes a member or supplies an input-discarding reader for an engine-required creator argument.
         *
         * @param info reader metadata for the excluded field or argument
         */
        private static void exclude(FieldInfo info) {
            info.ignore = true;
            info.readUsing = DiscardingReader.class;
            info.alternateNames = null;
            info.defaultValue = null;
            info.features &= ~FieldInfo.VALUE_MASK;
        }

    }

    /**
     * Reads one dynamic subtree from the original tokens while preserving native binding of the enclosing bean.
     */
    public static final class ExactValueReader implements ObjectReader<Object> {

        /**
         * Creates the reader installed in Fastjson2's property metadata.
         */
        public ExactValueReader() {
            // The active native context supplies the source document.
        }

        /**
         * Reads the exact value at the native character cursor and advances past that value.
         *
         * @param reader   native character reader
         * @param type     requested target type
         * @param name     native property name
         * @param features active reader features
         * @return decoded value
         */
        @Override
        public Object readObject(JSONReader reader, Type type, Object name, long features) {
            var context = reader.getContext();
            var provider = (ReaderFieldExclusions) context.getProvider();
            if (type != null && !usesExactValues(type)) {
                // The generic declaration was resolved to a concrete, natively bound Java type.
                return context.getObjectReader(type).readObject(reader, type, name, features);
            }
            String source = provider.sourceDocuments.get(context);
            int start = reader.getOffset() - 1;
            if (source == null || start < 0 || start >= source.length() || source.charAt(start) != reader.current()) {
                throw new JSONException("JSON binding cursor does not match its source");
            }
            Object value = JsonKit.toJavaValue(decodeExactValue(source, start, context.getMaxLevel()));
            reader.skipValue();
            return provider.castExactValue(value, type);
        }

    }

    /**
     * Consumes the input without creating a typed reader for an excluded property. Fastjson2 retains the constructor
     * parameter slot and supplies its default value.
     *
     * @author Kimi Liu
     */
    private static final class DiscardingReader implements ObjectReader<Object> {

        /**
         * Creates the reader used when an excluded constructor argument has a JSON member.
         */
        private DiscardingReader() {
            // No initialization required.
        }

        /**
         * Skips an input member associated with an excluded creator argument.
         *
         * @param reader   active JSON reader
         * @param type     declared parameter type
         * @param name     JSON member name
         * @param features Fastjson2 reader features
         * @return {@code null} so the creator receives the default argument value
         */
        @Override
        public Object readObject(JSONReader reader, Type type, Object name, long features) {
            reader.skipValue();
            return null;
        }

    }

    /**
     * Applies field exclusions to Fastjson2's writer metadata after its native annotation processing.
     *
     * @author Kimi Liu
     */
    private static final class WriterFieldExclusions extends ObjectWriterProvider {

        /**
         * Removes a transient field from the property writers.
         *
         * @param bean  Fastjson2 metadata for the containing type
         * @param info  metadata populated by Fastjson2
         * @param type  type that owns the mapping
         * @param field field being considered
         */
        @Override
        public void getFieldInfo(BeanInfo bean, FieldInfo info, Class type, Field field) {
            super.getFieldInfo(bean, info, type, field);
            info.ignore |= JsonFieldPolicy.excludes(field) || JsonAnnotationFilter.isIgnored(type, field.getName());
        }

        /**
         * Excludes a getter that represents a transient Java field.
         *
         * @param bean   Fastjson2 metadata for the containing type
         * @param info   metadata populated by Fastjson2
         * @param type   type that owns the mapping
         * @param method getter being considered
         */
        @Override
        public void getFieldInfo(BeanInfo bean, FieldInfo info, Class type, Method method) {
            super.getFieldInfo(bean, info, type, method);
            info.ignore |= JsonFieldPolicy.excludes(type, method)
                    || JsonAnnotationFilter.isIgnored(type, JsonFieldPolicy.accessorProperty(method));
        }

    }

}
