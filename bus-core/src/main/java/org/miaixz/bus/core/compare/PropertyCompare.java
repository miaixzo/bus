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
package org.miaixz.bus.core.compare;

import java.io.Serial;
import java.io.Serializable;
import java.util.Map;

import org.miaixz.bus.core.bean.path.BeanPath;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.loader.LazyFunLoader;
import org.miaixz.bus.core.xyz.StringKit;

/**
 * A comparator for sorting beans by a specified property. Supports reading properties from multiple levels of a bean.
 * Direct instances serialize their configuration and rebuild the property reader on deserialization. Subclasses with
 * additional comparison state must define their own serialization strategy; the private serialization proxy
 * deliberately does not replace subclasses with base-class instances.
 *
 * @param <T> the type of the bean to be compared.
 * @author Kimi Liu
 */
public class PropertyCompare<T> extends FunctionCompare<T> {

    @Serial
    private static final long serialVersionUID = 2536162951858L;

    /**
     * Property expression retained independently of the lazily parsed reader.
     */
    private final String property;

    /**
     * Whether equal property values are resolved by comparing the beans themselves.
     */
    private final boolean compareSelf;

    /**
     * Constructs a new {@code PropertyCompare}, with {@code null} values placed at the end (ascending order).
     *
     * @param property the name of the property to compare by.
     */
    public PropertyCompare(final String property) {
        this(property, true);
    }

    /**
     * Constructs a new {@code PropertyCompare}.
     *
     * @param property      the name of the property to compare by.
     * @param isNullGreater whether {@code null} values should be placed at the end (for ascending order).
     */
    public PropertyCompare(final String property, final boolean isNullGreater) {
        this(property, true, isNullGreater);
    }

    /**
     * Constructs a new {@code PropertyCompare}.
     *
     * @param property      the name of the property to compare by.
     * @param compareSelf   if {@code true}, and the property values are equal, the objects themselves will be compared.
     *                      This prevents objects with the same sort key from being treated as equal, which can avoid
     *                      deduplication.
     * @param isNullGreater whether {@code null} values should be placed at the end (for ascending order).
     */
    public PropertyCompare(final String property, final boolean compareSelf, final boolean isNullGreater) {
        super(isNullGreater, compareSelf, propertyReader(property));
        this.property = property;
        this.compareSelf = compareSelf;
    }

    /**
     * Serializes only configuration, excluding comparator lambdas and cached non-serializable bean paths.
     *
     * @return A serialized form that recreates a cold property reader.
     */
    @Serial
    private Object writeReplace() {
        return new SerializedForm(property, compareSelf, nullGreater);
    }

    /**
     * Stable configuration-only serialization of a property comparator.
     *
     * @param property    The property expression.
     * @param compareSelf Whether beans break property-value ties.
     * @param nullGreater Whether null beans sort after non-null beans.
     */
    private record SerializedForm(String property, boolean compareSelf, boolean nullGreater) implements Serializable {

        /**
         * Serialization version of the comparator configuration.
         */
        @Serial
        private static final long serialVersionUID = 2536164000001L;

        /**
         * Rebuilds the comparator without retaining any previously accessed beans or parsed paths.
         *
         * @return A comparator with the original configuration.
         */
        @Serial
        private Object readResolve() {
            return new PropertyCompare<>(property, compareSelf, nullGreater);
        }

    }

    /**
     * Creates a reader that reuses a lazily parsed property path and honors literal map keys.
     *
     * @param property The property expression.
     * @param <T>      The bean type.
     * @return A property reader.
     */
    private static <T> FunctionX<T, Comparable<?>> propertyReader(final String property) {
        if (StringKit.isBlank(property)) {
            return bean -> null;
        }
        final LazyFunLoader<BeanPath<Object>> path = LazyFunLoader.of(() -> BeanPath.of(property));
        return bean -> {
            if (bean instanceof Map<?, ?> map && map.containsKey(property)) {
                return (Comparable<?>) map.get(property);
            }
            return (Comparable<?>) path.get().getValue(bean);
        };
    }

}
