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
package org.miaixz.bus.core.convert;

import java.io.Serial;
import java.io.Serializable;
import java.lang.reflect.Type;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.miaixz.bus.core.lang.exception.ConvertException;
import org.miaixz.bus.core.lang.reflect.TypeReference;
import org.miaixz.bus.core.xyz.BeanKit;
import org.miaixz.bus.core.xyz.MapKit;
import org.miaixz.bus.core.xyz.TypeKit;

/**
 * {@link Map} converter that implements:
 * <ul>
 * <li>Map to Map conversion with automatic key and value type conversion</li>
 * <li>Bean to Map conversion with automatic field and value type conversion</li>
 * </ul>
 *
 * @author Kimi Liu
 */
public class MapConverter extends ConverterWithRoot implements MatcherConverter, Serializable {

    @Serial
    private static final long serialVersionUID = 2536262305001L;

    /**
     * Singleton instance
     */
    public static final MapConverter INSTANCE = new MapConverter(CompositeConverter.getInstance());

    /**
     * Constructs a new MapConverter
     *
     * @param rootConverter the root converter for converting map entry values, must be non-{@code null}
     */
    public MapConverter(final Converter rootConverter) {
        super(rootConverter);
    }

    /**
     * Convert method.
     *
     * @param targetType The target type to convert to.
     * @param value      The value to convert.
     * @return the Object value
     * @throws ConvertException if the value cannot be converted to the requested target type
     */
    @Override
    public Object convert(Type targetType, final Object value) throws ConvertException {
        if (targetType instanceof TypeReference) {
            targetType = ((TypeReference<?>) targetType).getType();
        }
        final Type keyType = TypeKit.getTypeArgument(targetType, 0);
        final Type valueType = TypeKit.getTypeArgument(targetType, 1);

        return convert(targetType, keyType, valueType, value);
    }

    /**
     * Match method.
     *
     * @param targetType The target type.
     * @param rawType    The raw class of the target type.
     * @param value      The value to be converted.
     * @return the boolean value
     */
    @Override
    public boolean match(final Type targetType, final Class<?> rawType, final Object value) {
        return Map.class.isAssignableFrom(rawType);
    }

    /**
     * Converts an object to a Map with specified key and value types
     *
     * @param targetType the target Map type
     * @param keyType    the key type
     * @param valueType  the value type
     * @param value      the value to convert
     * @return the converted Map
     * @throws ConvertException if conversion fails or type is unsupported
     */
    public Map<?, ?> convert(final Type targetType, final Type keyType, final Type valueType, final Object value)
            throws ConvertException {
        Map map;
        if (value instanceof Map) {
            final Class<?> valueClass = value.getClass();
            if (valueClass.equals(targetType)) {
                final Type[] typeArguments = TypeKit.getTypeArguments(valueClass);
                if (null != typeArguments && 2 == typeArguments.length && Objects.equals(keyType, typeArguments[0])
                        && Objects.equals(valueType, typeArguments[1])) {
                    // For Map objects with matching key-value types, return directly without conversion
                    return (Map) value;
                }
            }

            final Class<?> mapClass = TypeKit.getClass(targetType);
            final Class<?> keyClass = EnumMap.class == mapClass ? TypeKit.getClass(keyType) : null;
            if (keyClass != null && keyClass.isEnum()) {
                map = new EnumMap(keyClass);
            } else {
                map = MapKit.createMap(mapClass, LinkedHashMap::new);
            }
            convertMapToMap(keyType, valueType, (Map) value, map);
        } else if (BeanKit.isReadableBean(value.getClass())) {
            map = BeanKit.beanToMap(value);
            // Second conversion to convert key-value types
            map = convert(targetType, keyType, valueType, map);
        } else {
            throw new ConvertException("Unsupported to map from [{}] of type: {}", value, value.getClass().getName());
        }
        return map;
    }

    /**
     * Converts Map to Map
     *
     * @param srcMap    the source Map
     * @param targetMap the target Map
     * @param keyType   target map key type
     * @param valueType target map value type
     */
    private void convertMapToMap(
            final Type keyType,
            final Type valueType,
            final Map<?, ?> srcMap,
            final Map targetMap) {
        srcMap.forEach(
                (key, value) -> targetMap.put(
                        TypeKit.isUnknown(keyType) ? key : converter.convert(keyType, key),
                        TypeKit.isUnknown(valueType) ? value : converter.convert(valueType, value)));
    }

}
