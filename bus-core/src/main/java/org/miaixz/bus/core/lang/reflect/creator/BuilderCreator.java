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

import java.util.HashMap;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Supplies explicitly registered Builder entry points to framework object creation.
 *
 * @author Kimi Liu
 */
public abstract class BuilderCreator {

    /**
     * Returns the Builder entry points owned by the application.
     *
     * @return suppliers keyed by exact model type
     */
    protected abstract Map<Class<?>, Supplier<?>> creators();

    /**
     * Returns the model types available for Builder-based construction.
     *
     * @return registered model types
     */
    public static Set<Class<?>> types() {
        return Registrations.FACTORIES.keySet();
    }

    /**
     * Resolves the Builder for the exact type requested by the framework.
     *
     * @param <T>  model type
     * @param type requested model class
     * @return registered supplier, or null to use ordinary construction
     */
    public static <T> Supplier<T> find(Class<T> type) {
        var factory = Registrations.FACTORIES.get(type);
        return factory == null ? null : () -> type.cast(factory.get());
    }

    /**
     * Loads application registrations on first use, including before Spring starts.
     */
    private static final class Registrations {

        /**
         * Immutable set of Builder entry points for the application class loader.
         */
        private static final Map<Class<?>, Supplier<?>> FACTORIES = load();

        /**
         * Discovers application factories and validates exclusive ownership of each model type.
         *
         * @return immutable factory map
         */
        private static Map<Class<?>, Supplier<?>> load() {
            Map<Class<?>, Supplier<?>> factories = new HashMap<>();
            for (var provider : ServiceLoader.load(BuilderCreator.class, BuilderCreator.class.getClassLoader())) {
                provider.creators().forEach((type, factory) -> {
                    if (factories.putIfAbsent(type, factory) != null) {
                        throw new IllegalStateException("Multiple Builder factories for " + type.getName());
                    }
                });
            }
            return Map.copyOf(factories);
        }

    }

}
