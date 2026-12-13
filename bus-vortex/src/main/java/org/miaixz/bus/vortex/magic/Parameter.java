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
package org.miaixz.bus.vortex.magic;

import java.io.Serial;
import java.lang.reflect.Array;
import java.util.*;

import org.miaixz.bus.core.center.function.BiConsumerX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.vortex.Holder;

/**
 * Controlled parameter container that centralizes sanitization while preserving the familiar {@link Map} API.
 *
 * @author Kimi Liu
 */
public class Parameter extends AbstractMap<String, Object> {

    /**
     * Internal mutable storage for request parameters.
     */
    private final Map<String, Object> values = new LinkedHashMap<>();

    /**
     * Whether this container accepts only string values.
     */
    private final boolean stringOnly;

    /**
     * Cached unmodifiable string view for string-only containers.
     */
    private final Map<String, String> stringView;

    /**
     * Cached unmodifiable object view.
     */
    private final Map<String, Object> objectView;

    /**
     * Creates a parameter container that accepts general object values.
     */
    public Parameter() {
        this(false);
    }

    /**
     * Creates a parameter container with optional string-only storage semantics.
     *
     * @param stringOnly whether only string values should be retained
     */
    public Parameter(boolean stringOnly) {
        this.stringOnly = stringOnly;
        this.objectView = Collections.unmodifiableMap(this);
        this.stringView = stringOnly ? Collections.unmodifiableMap((Map<String, String>) (Map<?, ?>) this.values)
                : null;
    }

    /**
     * Accepts decoded query or form fields. Each repeated field retains its order and duplicate values. A field without
     * an explicit value is represented by an empty string.
     *
     * @param fields decoded fields grouped by name
     */
    public void ingestFields(Map<?, ?> fields) {
        if (fields == null) {
            return;
        }
        fields.forEach((key, value) -> {
            if (key == null) {
                return;
            }
            String name = key.toString();
            if (value instanceof Collection<?> items) {
                List<String> values = items.stream().map(StringKit::toStringOrEmpty)
                        .filter(item -> sanitizeValue(item) != null).toList();
                if (!values.isEmpty()) {
                    writeSanitized(name, values.size() == 1 ? values.getFirst() : values);
                }
            } else if (value instanceof String text) {
                put(name, text);
            }
        });
    }

    /**
     * Resolves a scalar control field for route selection and signing without flattening the business payload. An exact
     * key takes precedence over an unambiguous case-insensitive match.
     *
     * @param fields   decoded request fields
     * @param name     canonical control name
     * @param repeated whether lists represent repeated HTTP fields
     * @return first field value, or {@code null} if absent
     * @throws ValidateException if case variants supply conflicting values
     */
    public static String value(Map<?, ?> fields, String name, boolean repeated) {
        if (fields == null || fields.isEmpty() || StringKit.isBlank(name)) {
            return null;
        }
        if (fields.containsKey(name)) {
            return scalar(fields.get(name), repeated);
        }
        boolean matched = false;
        String value = null;
        for (var entry : fields.entrySet()) {
            if (entry.getKey() != null && name.equalsIgnoreCase(entry.getKey().toString())) {
                String candidate = scalar(entry.getValue(), repeated);
                if (matched && !Objects.equals(value, candidate)) {
                    throw new ValidateException(ErrorCode._100101);
                }
                matched = true;
                value = candidate;
            }
        }
        return value;
    }

    /**
     * Reads the scalar representation expected by gateway controls.
     *
     * @param value    scalar or ordered field values
     * @param repeated whether lists contain individual HTTP field occurrences
     * @return first submitted value, or {@code null} if empty
     */
    private static String scalar(Object value, boolean repeated) {
        if (repeated && value instanceof List<?> items) {
            value = items.isEmpty() ? null : items.getFirst();
        }
        return Objects.toString(value, null);
    }

    /**
     * Emits individual occurrences for HTTP query, form and multipart writers.
     *
     * @param consumer destination for each field occurrence
     */
    public void forEachValue(BiConsumerX<String, String> consumer) {
        values.forEach((name, value) -> {
            if (value instanceof List<?> list) {
                list.forEach(item -> consumer.accept(name, StringKit.toStringOrEmpty(item)));
            } else {
                consumer.accept(name, StringKit.toStringOrEmpty(value));
            }
        });
    }

    /**
     * Sanitizes a business parameter map.
     *
     * @param source The original parameter map.
     * @return A sanitized copy of the input map.
     */
    public static Map<String, Object> sanitizeParameters(Map<?, ?> source) {
        Parameter sanitized = new Parameter();
        sanitized.ingest(source);
        return new LinkedHashMap<>(sanitized.values);
    }

    /**
     * Sanitizes a query-parameter map and keeps only string values that remain valid after normalization.
     *
     * @param source The original query-parameter map.
     * @return A sanitized string-only copy.
     */
    public static Map<String, String> sanitizeQueryParameters(Map<?, ?> source) {
        Parameter sanitized = new Parameter(true);
        sanitized.ingest(source);
        return new LinkedHashMap<>(sanitized.asStringMap());
    }

    /**
     * Sanitizes a single value.
     *
     * @param value The original value.
     * @return The sanitized value, or {@code null} when the value should be removed.
     */
    public static Object sanitizeValue(Object value) {
        if (!Holder.isSanitizeNullLikeParameters()) {
            return value;
        }
        if (value == null) {
            return null;
        }
        if (value instanceof CharSequence sequence) {
            String text = sequence.toString();
            String normalized = text.trim();
            if (Normal.NULL.equalsIgnoreCase(normalized) || Normal.UNDEFINED.equalsIgnoreCase(normalized)) {
                return null;
            }
            return text;
        }
        if (value instanceof Map<?, ?> map) {
            return sanitizeParameters(map);
        }
        if (value instanceof Iterable<?> iterable) {
            List<Object> sanitized = new ArrayList<>();
            for (Object item : iterable) {
                Object candidate = sanitizeValue(item);
                if (candidate != null) {
                    sanitized.add(candidate);
                }
            }
            return sanitized;
        }
        if (value.getClass().isArray()) {
            List<Object> sanitized = new ArrayList<>();
            int length = Array.getLength(value);
            for (int i = 0; i < length; i++) {
                Object candidate = sanitizeValue(Array.get(value, i));
                if (candidate != null) {
                    sanitized.add(candidate);
                }
            }
            return sanitized;
        }
        return value;
    }

    /**
     * Adds a single value after applying the shared sanitization rules.
     *
     * @param key   The parameter key.
     * @param value The parameter value.
     * @return the previously stored value associated with this key
     */
    @Override
    public Object put(String key, Object value) {
        Object previous = this.values.get(key);
        if (key == null) {
            return previous;
        }
        Object sanitized = sanitizeValue(value);
        if (sanitized == null) {
            this.values.remove(key);
            return previous;
        }
        writeSanitized(key, sanitized);
        return previous;
    }

    /**
     * Adds all values from the given source map after applying the shared sanitization rules.
     *
     * @param source The source parameter map.
     */
    @Override
    public void putAll(Map<? extends String, ?> source) {
        ingest(source);
    }

    /**
     * Replaces the current contents with the sanitized values from the given source map.
     *
     * @param source The source parameter map.
     */
    public void replaceAll(Map<?, ?> source) {
        clear();
        ingest(source);
    }

    /**
     * Returns a read-only live view of the stored parameters.
     *
     * @return An unmodifiable parameter map view.
     */
    public Map<String, Object> asMap() {
        return this.objectView;
    }

    /**
     * Returns a read-only live string view for string-only containers.
     *
     * @return An unmodifiable string map view.
     */
    public Map<String, String> asStringMap() {
        if (!this.stringOnly) {
            return sanitizeQueryParameters(this.values);
        }
        return this.stringView;
    }

    /**
     * Returns a stored value without additional sanitization.
     *
     * @param key parameter key
     * @return stored value or {@code null}
     */
    @Override
    public Object get(Object key) {
        return this.values.get(key);
    }

    /**
     * Checks whether the backing store contains the given key.
     *
     * @param key parameter key
     * @return {@code true} when the key is present
     */
    @Override
    public boolean containsKey(Object key) {
        return this.values.containsKey(key);
    }

    /**
     * Removes a stored value by key.
     *
     * @param key parameter key
     * @return removed value or {@code null}
     */
    @Override
    public Object remove(Object key) {
        return this.values.remove(key);
    }

    /**
     * Clears all stored values from the container.
     */
    @Override
    public void clear() {
        this.values.clear();
    }

    /**
     * Adds values from untyped sources without allocating an intermediate sanitized map.
     *
     * @param source The source parameter map.
     */
    public void ingest(Map<?, ?> source) {
        if (source == null || source.isEmpty()) {
            return;
        }
        source.forEach((key, value) -> {
            if (key == null) {
                return;
            }
            String stringKey = String.valueOf(key);
            Object sanitized = sanitizeValue(value);
            if (sanitized == null) {
                this.values.remove(stringKey);
                return;
            }
            writeSanitized(stringKey, sanitized);
        });
    }

    /**
     * Returns a live entry-set view backed by the sanitized parameter store.
     *
     * @return mutable entry-set view
     */
    @Override
    public Set<Entry<String, Object>> entrySet() {
        return new AbstractSet<>() {

            /**
             * Iterates over the backing store's current keys without copying the parameter map.
             *
             * @return the iterator delegating mutation to the original sanitized store
             */
            @Override
            public Iterator<Entry<String, Object>> iterator() {
                Iterator<String> iterator = values.keySet().iterator();
                return new Iterator<>() {

                    /**
                     * Checks whether another backing key is available.
                     *
                     * @return whether the underlying key iterator has another entry
                     */
                    @Override
                    public boolean hasNext() {
                        return iterator.hasNext();
                    }

                    /**
                     * Reads the next key and its current sanitized value.
                     *
                     * @return the entry whose replacement delegates to the owning parameter store
                     */
                    @Override
                    public Entry<String, Object> next() {
                        String key = iterator.next();
                        return new SimpleEntry<>(key, values.get(key)) {

                            @Serial
                            private static final long serialVersionUID = 2560612500001L;

                            /**
                             * Replaces the backing value using the original parameter sanitization rules.
                             *
                             * @param value the proposed replacement value
                             * @return the value previously stored for this key
                             */
                            @Override
                            public Object setValue(Object value) {
                                return Parameter.this.put(key, value);
                            }

                        };
                    }

                    /**
                     * Removes the last returned key through the original backing iterator.
                     */
                    @Override
                    public void remove() {
                        iterator.remove();
                    }

                };
            }

            /**
             * Reads the current number of backing parameters.
             *
             * @return the actual size of the original sanitized store
             */
            @Override
            public int size() {
                return values.size();
            }

        };
    }

    /**
     * Writes a value that has already passed sanitization into the backing map. For string-only containers, non-string
     * values are ignored to keep the stored representation aligned with the exposed string view.
     *
     * @param key       The parameter key.
     * @param sanitized The sanitized value to store.
     */
    private void writeSanitized(String key, Object sanitized) {
        if (sanitized == null) {
            return;
        }
        if (this.stringOnly) {
            if (sanitized instanceof String stringValue) {
                this.values.put(key, stringValue);
            }
            return;
        }
        this.values.put(key, sanitized);
    }

}
