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
package org.miaixz.bus.core.lang.reflect.creator;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Keys;
import org.miaixz.bus.core.lang.exception.InternalException;

/**
 * Discovers a model's public Builder without application registrations.
 *
 * @author Kimi Liu
 */
public class BuilderCreator {

    /**
     * Model names installed by the generated ahead-of-time initializers.
     */
    private static final Set<String> AOT_MODELS = ConcurrentHashMap.newKeySet();

    /**
     * Caches the presence and absence of Builder entry points for JVM classes.
     */
    private static final ClassValue<Optional<Factory>> FACTORIES = new ClassValue<>() {

        /**
         * Finds the conventional Builder entry points declared by the model.
         *
         * @param type model class
         * @return the Builder factory when supported
         */
        @Override
        protected Optional<Factory> computeValue(Class<?> type) {
            return Optional.ofNullable(inspect(type));
        }

    };

    /**
     * Private constructor for static reflective builder creation operations.
     */
    private BuilderCreator() {
        // No initialization required.
    }

    /**
     * Finds the Builder for a concrete model that has no no-argument constructor.
     *
     * @param <T>  model type
     * @param type model class
     * @return factory producing the model or {@code null} when ordinary construction applies
     */
    public static <T> SupplierX<T> find(Class<T> type) {
        if (Keys.IS_GRAALVM_NATIVE && !AOT_MODELS.contains(type.getName())) {
            return null;
        }
        var factory = FACTORIES.get(type).orElse(null);
        return factory == null ? null : () -> type.cast(factory.create());
    }

    /**
     * Installs the model names discovered by a generated application initializer.
     *
     * @param names Builder-backed model classes known to the ahead-of-time build
     */
    public static void registerAotModels(String... names) {
        Collections.addAll(AOT_MODELS, names);
    }

    /**
     * Validates the model's own public static Builder entry point and its result type.
     *
     * @param type concrete model candidate
     * @return validated entry points or {@code null} when the type uses ordinary construction
     */
    private static Factory inspect(Class<?> type) {
        Method builder = builder(type);
        if (builder == null || (!Keys.IS_GRAALVM_NATIVE && hasDefaultConstructor(type))) {
            return null;
        }
        try {
            Method build = builder.getReturnType().getMethod("build");
            if (Modifier.isStatic(build.getModifiers()) || !type.isAssignableFrom(build.getReturnType())) {
                return null;
            }
            return new Factory(builder, build);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    /**
     * Finds a public static Builder owned by the model rather than inherited from a parent.
     *
     * @param type model candidate
     * @return its Builder method or {@code null}
     */
    private static Method builder(Class<?> type) {
        if (!candidate(type)) {
            return null;
        }
        try {
            Method method = type.getDeclaredMethod("builder");
            int modifiers = method.getModifiers();
            return Modifier.isStatic(modifiers) && Modifier.isPublic(modifiers)
                    && method.getReturnType().getDeclaringClass() == type ? method : null;
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    /**
     * Determines whether a type may declare a conventional Builder.
     *
     * @param type model candidate
     * @return whether a Builder lookup can apply to this type
     */
    private static boolean candidate(Class<?> type) {
        return type.getClassLoader() != null && !type.isArray() && !type.isEnum() && !type.isRecord()
                && !Modifier.isAbstract(type.getModifiers()) && !type.isSynthetic();
    }

    /**
     * Detects a no-argument constructor available to the regular object creators.
     *
     * @param type model candidate
     * @return whether the model declares a no-argument constructor
     */
    private static boolean hasDefaultConstructor(Class<?> type) {
        try {
            type.getDeclaredConstructor();
            return true;
        } catch (NoSuchMethodException ignored) {
            return false;
        }
    }

    /**
     * Invokes the validated Builder entry points for one model.
     *
     * @param builder method creating the Builder
     * @param build   method creating the model
     * @author Kimi Liu
     */
    record Factory(Method builder, Method build) {

        /**
         * Creates a model with the Builder's default values.
         *
         * @return fresh model instance
         */
        Object create() {
            try {
                builder.trySetAccessible();
                build.trySetAccessible();
                return build.invoke(builder.invoke(null));
            } catch (ReflectiveOperationException failure) {
                throw new InternalException(failure);
            }
        }

    }

}
