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

import java.beans.ConstructorProperties;
import java.beans.Introspector;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import org.miaixz.bus.core.lang.annotation.Ignore;
import org.miaixz.bus.core.xyz.FieldKit;

/**
 * Defines field exclusions shared by the JSON object-mapping providers.
 * <p>
 * Java {@code transient} and {@code @Ignore(read = true)} exclude the Java property from both reading and writing.
 * Providers consult the rule before building field, accessor, and creator mappings so they can skip excluded value
 * types during discovery. Ordinary {@code @Ignore} continues to filter output through the write options.
 * </p>
 *
 * @author Kimi Liu
 */
public final class JsonFieldPolicy {

    /**
     * Private constructor for static JSON field filtering operations.
     */
    private JsonFieldPolicy() {
        // No initialization required.
    }

    /**
     * Tests whether a Java field is excluded from JSON object mapping.
     *
     * @param field Java field, or null if the property has no backing field
     * @return whether the field declares an exclusion from JSON mapping
     */
    public static boolean excludes(Field field) {
        return field != null
                && (Modifier.isTransient(field.getModifiers()) || ignoresInput(field.getAnnotation(Ignore.class)));
    }

    /**
     * Tests a Java property before provider-specific renaming, using the nearest declaration of its backing field.
     *
     * @param type     concrete type being mapped
     * @param property Java property name
     * @return whether the property is excluded
     */
    public static boolean excludes(Class<?> type, String property) {
        if (property == null) {
            return false;
        }
        for (Field field : FieldKit.getFields(type)) {
            if (property.equals(field.getName())) {
                return excludes(field);
            }
        }
        return false;
    }

    /**
     * Checks whether the nearest declaration of any field is excluded before a provider inspects the type's properties
     * or creators. A subclass field with the same name takes precedence over its inherited counterpart.
     *
     * @param type type being mapped
     * @return whether the type has a property excluded from JSON mapping
     */
    public static boolean hasExclusions(Class<?> type) {
        return FieldKit.getFieldMap(type).values().stream().anyMatch(JsonFieldPolicy::excludes);
    }

    /**
     * Tests a bean accessor using the Java name of its backing field.
     *
     * @param type   concrete type being mapped
     * @param method candidate getter or setter
     * @return whether the accessor represents an excluded property
     */
    public static boolean excludes(Class<?> type, Method method) {
        return excludes(type, accessorProperty(method));
    }

    /**
     * Resolves a method's JavaBean property name independently of names configured in the JSON engine.
     *
     * @param method candidate getter or setter
     * @return the Java property name, or null for other methods
     */
    public static String accessorProperty(Method method) {
        String name = method.getName();
        if (Modifier.isStatic(method.getModifiers())) {
            return null;
        }
        boolean getter = name.startsWith("get") && method.getParameterCount() == 0
                && method.getReturnType() != void.class;
        boolean setter = name.startsWith("set") && method.getParameterCount() == 1;
        if (name.length() > 3 && (getter || setter)) {
            return Introspector.decapitalize(name.substring(3));
        }
        return name.startsWith("is") && name.length() > 2 && method.getParameterCount() == 0
                && (method.getReturnType() == boolean.class || method.getReturnType() == Boolean.class)
                        ? Introspector.decapitalize(name.substring(2))
                        : null;
    }

    /**
     * Tests a creator argument against its declared Java property. Constructor properties and retained parameter names
     * take precedence over names supplied by the engine, which may be renamed JSON properties.
     *
     * @param type       concrete type being mapped
     * @param creator    constructor or static factory
     * @param index      index of the creator argument
     * @param mappedName name supplied by the engine when Java parameter metadata is unavailable
     * @return whether the associated property is excluded from JSON mapping
     */
    public static boolean excludes(Class<?> type, Executable creator, int index, String mappedName) {
        ConstructorProperties properties = creator.getAnnotation(ConstructorProperties.class);
        if (properties != null && index < properties.value().length) {
            return excludes(type, properties.value()[index]);
        }
        var parameter = creator.getParameters()[index];
        return excludes(type, parameter.isNamePresent() ? parameter.getName() : mappedName);
    }

    /**
     * Tests whether an ignore declaration excludes a property during read and write mapping.
     *
     * @param ignore annotation to inspect, or null if absent
     * @return whether the declaration explicitly excludes JSON input
     */
    private static boolean ignoresInput(Ignore ignore) {
        return ignore != null && ignore.read();
    }

}
