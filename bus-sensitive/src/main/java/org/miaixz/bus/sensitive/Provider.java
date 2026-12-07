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
package org.miaixz.bus.sensitive;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.xyz.*;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.sensitive.magic.annotation.*;
import org.miaixz.bus.sensitive.nimble.BuiltInProvider;
import org.miaixz.bus.sensitive.nimble.ConditionProvider;
import org.miaixz.bus.sensitive.nimble.StrategyProvider;

/**
 * A provider for processing sensitive data. It offers object desensitization capabilities, including support for deep
 * cloning and JSON serialization. It is implemented using reflection to ensure flexibility and performance.
 *
 * @param <T> The type of the object to be processed.
 * @author Kimi Liu
 */
public class Provider<T> {

    /**
     * Reports cloning and reflective redaction failures before preserving the original exception conversion.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("bus-sensitive", "redaction-provider");

    /**
     * An array of specific field names to desensitize. If not null, only these fields are considered.
     */
    private String[] value;

    /**
     * Constructs a new Provider instance.
     */
    public Provider() {
        // No initialization required.
    }

    /**
     * Performs a deep copy of a serializable object.
     *
     * @param object The object to clone.
     * @param <T>    The type of the object.
     * @return A deep copy of the object.
     */
    public static <T> T clone(T object) {
        if (object == null) {
            return null;
        }
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
                ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(object);
            try (ByteArrayInputStream bais = new ByteArrayInputStream(baos.toByteArray());
                    ObjectInputStream ois = new ObjectInputStream(bais)) {
                return (T) ois.readObject();
            }
        } catch (Exception e) {
            FAILURES.failed(Errors.Type.SECURITY_FAILURE, e);
            Logger.warn(
                    false,
                    "Sensitive",
                    e,
                    "Sensitive object clone failed: objectClass={}, exception={}",
                    object.getClass().getName(),
                    e.getClass().getSimpleName());
            throw new InternalException("Deep clone failed: " + e.getMessage(), e);
        }
    }

    /**
     * Checks if an object's string representation appears to have already been desensitized (i.e., contains a star
     * '*').
     *
     * @param object The object to check.
     * @return {@code true} if the object's string representation contains a star, {@code false} otherwise.
     */
    public static boolean alreadyBeSentisived(Object object) {
        return object != null && object.toString().contains(Symbol.STAR);
    }

    /**
     * Applies desensitization to the given object.
     *
     * @param object     The original object.
     * @param annotation The annotation providing context for the operation (e.g., {@link Sensitive}).
     * @param clone      If true, a deep copy of the object is created before desensitization.
     * @return The desensitized object.
     */
    public T on(T object, Annotation annotation, boolean clone) {
        if (ObjectKit.isEmpty(object)) {
            return object;
        }
        Logger.debug(
                true,
                "Sensitive",
                "Sensitive object processing started: objectClass={}, annotation={}, clone={}",
                object.getClass().getName(),
                annotation == null ? null : annotation.annotationType().getName(),
                clone);

        if (ObjectKit.isNotEmpty(annotation)) {
            Sensitive sensitive = (Sensitive) annotation;
            this.value = sensitive.field();
        }

        final Context context = new Context();

        T result = clone ? clone(object) : object;
        handleClassField(context, result, result.getClass());
        Logger.debug(
                false,
                "Sensitive",
                "Sensitive object processing completed: objectClass={}, selectedFieldCount={}, clone={}",
                result.getClass().getName(),
                this.value == null ? 0 : this.value.length,
                clone);
        return result;
    }

    /**
     * Serializes the object to a JSON string after applying desensitization.
     *
     * @param object     The object to process and serialize.
     * @param annotation The annotation providing context for the operation (e.g., {@link Sensitive}).
     * @return The desensitized JSON string.
     */
    public String json(T object, Annotation annotation) {
        if (ObjectKit.isEmpty(object)) {
            return JsonKit.toJsonString(null);
        }
        Logger.debug(
                true,
                "Sensitive",
                "Sensitive JSON processing started: objectClass={}, annotation={}",
                object.getClass().getName(),
                annotation == null ? null : annotation.annotationType().getName());

        if (ObjectKit.isNotEmpty(annotation)) {
            Sensitive sensitive = (Sensitive) annotation;
            this.value = sensitive.field();
        }

        final Context context = new Context();
        T copy = clone(object);
        handleClassField(context, copy, copy.getClass());
        String json = JsonKit.toJsonString(copy);
        Logger.debug(
                false,
                "Sensitive",
                "Sensitive JSON processing completed: objectClass={}, jsonChars={}",
                copy.getClass().getName(),
                json == null ? 0 : json.length());
        return json;
    }

    /**
     * Recursively handles desensitization for all fields of a given class.
     *
     * @param context    The current desensitization context.
     * @param copyObject The object to process (may be a clone).
     * @param clazz      The class of the object.
     */
    private void handleClassField(final Context context, final Object copyObject, final Class<?> clazz) {
        if (copyObject == null)
            return;
        List<Field> fieldList = ListKit.of(FieldKit.getFields(clazz));
        context.setAllFieldList(fieldList);
        context.setCurrentObject(copyObject);

        try {
            for (Field field : fieldList) {
                if (ArrayKit.isNotEmpty(this.value) && !Arrays.asList(this.value).contains(field.getName())) {
                    continue;
                }

                field.setAccessible(true);
                final Class<?> fieldTypeClass = field.getType();
                context.setCurrentField(field);

                Entry sensitiveEntry = field.getAnnotation(Entry.class);
                if (ObjectKit.isNotNull(sensitiveEntry)) {
                    Object fieldObject = field.get(copyObject);
                    if (fieldObject == null)
                        continue;

                    if (TypeKit.isJavaBean(fieldTypeClass)) {
                        handleClassField(context, fieldObject, fieldTypeClass);
                    } else if (TypeKit.isArray(fieldTypeClass)) {
                        processArrayField(context, copyObject, field);
                    } else if (TypeKit.isCollection(fieldTypeClass)) {
                        processCollectionField(context, copyObject, field);
                    } else {
                        handleSensitive(context, copyObject, field);
                    }
                } else {
                    handleSensitive(context, copyObject, field);
                }
            }
        } catch (IllegalAccessException e) {
            FAILURES.failed(Errors.Type.SECURITY_FAILURE, e);
            Logger.warn(
                    false,
                    "Sensitive",
                    e,
                    "Sensitive class field processing failed: objectClass={}, currentField={}, exception={}",
                    clazz.getName(),
                    context.getCurrentField() == null ? null : context.getCurrentField().getName(),
                    e.getClass().getSimpleName());
            throw new InternalException("Field access failed: " + e.getMessage(), e);
        }
    }

    /**
     * Processes an array field, applying desensitization to its elements.
     *
     * @param context    The current desensitization context.
     * @param copyObject The parent object containing the array field.
     * @param field      The array field.
     * @throws IllegalAccessException if field access fails.
     */
    private void processArrayField(final Context context, final Object copyObject, final Field field)
            throws IllegalAccessException {
        Object[] arrays = (Object[]) field.get(copyObject);
        if (ArrayKit.isEmpty(arrays)) {
            return;
        }

        Object firstArrayEntry = ArrayKit.firstNonNull(arrays);
        if (firstArrayEntry == null) {
            return;
        }

        final Class<?> entryFieldClass = firstArrayEntry.getClass();
        if (needHandleEntryType(entryFieldClass)) {
            for (Object arrayEntry : arrays) {
                handleClassField(context, arrayEntry, entryFieldClass);
            }
        } else {
            Object newArray = Array.newInstance(entryFieldClass, arrays.length);
            for (int i = 0; i < arrays.length; i++) {
                Object result = handleSensitiveEntry(context, arrays[i], field);
                Array.set(newArray, i, result);
            }
            field.set(copyObject, newArray);
        }
    }

    /**
     * Processes a collection field, applying desensitization to its elements.
     *
     * @param context    The current desensitization context.
     * @param copyObject The parent object containing the collection field.
     * @param field      The collection field.
     * @throws IllegalAccessException if field access fails.
     */
    private void processCollectionField(final Context context, final Object copyObject, final Field field)
            throws IllegalAccessException {
        Collection<Object> entryCollection = (Collection<Object>) field.get(copyObject);
        if (CollKit.isEmpty(entryCollection)) {
            return;
        }

        Object firstCollectionEntry = entryCollection.iterator().next();
        if (firstCollectionEntry == null)
            return;
        Class<?> collectionEntryClass = firstCollectionEntry.getClass();

        if (needHandleEntryType(collectionEntryClass)) {
            for (Object collectionEntry : entryCollection) {
                handleClassField(context, collectionEntry, collectionEntryClass);
            }
        } else {
            List<Object> newResultList = new ArrayList<>(entryCollection.size());
            for (Object entry : entryCollection) {
                newResultList.add(handleSensitiveEntry(context, entry, field));
            }
            // Note: This replaces the original collection.
            field.set(copyObject, newResultList);
        }
    }

    /**
     * Handles desensitization for a single element within a collection or array.
     *
     * @param context The desensitization context.
     * @param entry   The element to process.
     * @param field   The field containing the collection/array.
     * @return The desensitized element.
     */
    private Object handleSensitiveEntry(final Context context, final Object entry, final Field field) {
        try {
            Shield sensitive = field.getAnnotation(Shield.class);
            if (ObjectKit.isNotNull(sensitive)) {
                ConditionProvider condition = ReflectKit.newInstance(sensitive.condition());
                if (condition.valid(context)) {
                    context.setShield(sensitive);
                    StrategyProvider strategy = ReflectKit.newInstance(sensitive.strategy());
                    Logger.debug(
                            false,
                            "Sensitive",
                            "Sensitive entry strategy matched: field={}, annotation=Shield, strategy={}, condition={}",
                            field.getName(),
                            strategy.getClass().getSimpleName(),
                            condition.getClass().getSimpleName());
                    return strategy.build(entry, context);
                }
            }

            Annotation[] annotations = field.getAnnotations();
            if (ArrayKit.isNotEmpty(annotations)) {
                ConditionProvider condition = getCondition(annotations);
                if (ObjectKit.isNull(condition) || condition.valid(context)) {
                    StrategyProvider strategy = getStrategy(annotations);
                    if (ObjectKit.isNotNull(strategy)) {
                        Logger.debug(
                                false,
                                "Sensitive",
                                "Sensitive entry strategy matched: field={}, annotationCount={}, strategy={}",
                                field.getName(),
                                annotations.length,
                                strategy.getClass().getSimpleName());
                        return strategy.build(entry, context);
                    }
                }
            }
            return entry;
        } catch (Exception e) {
            FAILURES.failed(Errors.Type.SECURITY_FAILURE, e);
            Logger.warn(
                    false,
                    "Sensitive",
                    e,
                    "Sensitive entry processing failed: field={}, entryType={}, exception={}",
                    field.getName(),
                    entry == null ? null : entry.getClass().getName(),
                    e.getClass().getSimpleName());
            throw new InternalException("Desensitization failed: " + e.getMessage(), e);
        }
    }

    /**
     * Applies the desensitization logic to a single field.
     *
     * @param context    The desensitization context.
     * @param copyObject The object containing the field.
     * @param field      The field to desensitize.
     */
    private void handleSensitive(final Context context, final Object copyObject, final Field field) {
        try {
            Shield sensitive = field.getAnnotation(Shield.class);
            if (ObjectKit.isNotNull(sensitive)) {
                ConditionProvider condition = ReflectKit.newInstance(sensitive.condition());
                if (condition.valid(context)) {
                    context.setShield(sensitive);
                    StrategyProvider strategy = ReflectKit.newInstance(sensitive.strategy());
                    final Object originalFieldVal = field.get(copyObject);
                    final Object result = strategy.build(originalFieldVal, context);
                    field.set(copyObject, result);
                    Logger.debug(
                            false,
                            "Sensitive",
                            "Sensitive field strategy applied: objectClass={}, field={}, annotation=Shield, strategy={}, condition={}",
                            copyObject.getClass().getName(),
                            field.getName(),
                            strategy.getClass().getSimpleName(),
                            condition.getClass().getSimpleName());
                    return; // Avoid processing other annotations if @Shield is present and applied.
                }
            }

            Annotation[] annotations = field.getAnnotations();
            if (ArrayKit.isNotEmpty(annotations)) {
                ConditionProvider condition = getCondition(annotations);
                if (ObjectKit.isNull(condition) || condition.valid(context)) {
                    StrategyProvider strategy = getStrategy(annotations);
                    if (ObjectKit.isNotNull(strategy)) {
                        final Object originalFieldVal = field.get(copyObject);
                        final Object result = strategy.build(originalFieldVal, context);
                        field.set(copyObject, result);
                        Logger.debug(
                                false,
                                "Sensitive",
                                "Sensitive field strategy applied: objectClass={}, field={}, annotationCount={}, strategy={}",
                                copyObject.getClass().getName(),
                                field.getName(),
                                annotations.length,
                                strategy.getClass().getSimpleName());
                    }
                }
            }
        } catch (IllegalAccessException e) {
            FAILURES.failed(Errors.Type.SECURITY_FAILURE, e);
            Logger.warn(
                    false,
                    "Sensitive",
                    e,
                    "Sensitive field processing failed: objectClass={}, field={}, exception={}",
                    copyObject.getClass().getName(),
                    field.getName(),
                    e.getClass().getSimpleName());
            throw new InternalException(e);
        }
    }

    /**
     * Gets the strategy provider from a field's annotations.
     *
     * @param annotations The array of annotations on a field.
     * @return The appropriate strategy provider, or null if none is found.
     */
    private StrategyProvider getStrategy(final Annotation[] annotations) {
        for (Annotation annotation : annotations) {
            Strategy sensitiveStrategy = annotation.annotationType().getAnnotation(Strategy.class);
            if (ObjectKit.isNotEmpty(sensitiveStrategy)) {
                Class<? extends StrategyProvider> clazz = sensitiveStrategy.value();
                if (BuiltInProvider.class.equals(clazz)) {
                    return Registry.require(annotation.annotationType());
                }
                return ReflectKit.newInstance(clazz);
            }
        }
        return null;
    }

    /**
     * Gets a custom condition provider from a field's annotations.
     *
     * @param annotations The array of annotations on a field.
     * @return The condition provider, or null if none is found.
     */
    private ConditionProvider getCondition(final Annotation[] annotations) {
        for (Annotation annotation : annotations) {
            Condition condition = annotation.annotationType().getAnnotation(Condition.class);
            if (ObjectKit.isNotNull(condition)) {
                return ReflectKit.newInstance(condition.value());
            }
        }
        return null;
    }

    /**
     * Checks if a field type is a complex type that needs recursive handling.
     *
     * @param fieldTypeClass The class of the field type.
     * @return {@code true} if the type should be handled recursively, {@code false} otherwise.
     */
    private boolean needHandleEntryType(final Class<?> fieldTypeClass) {
        return (TypeKit.isJavaBean(fieldTypeClass) || TypeKit.isArray(fieldTypeClass)
                || TypeKit.isCollection(fieldTypeClass)) && !TypeKit.isBase(fieldTypeClass)
                && !TypeKit.isMap(fieldTypeClass);
    }

}
