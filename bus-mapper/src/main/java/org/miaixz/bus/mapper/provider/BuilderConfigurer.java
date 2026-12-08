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
package org.miaixz.bus.mapper.provider;

import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.ibatis.annotations.AutomapConstructor;
import org.apache.ibatis.reflection.Reflector;
import org.apache.ibatis.reflection.ReflectorFactory;
import org.apache.ibatis.reflection.factory.ObjectFactory;
import org.apache.ibatis.session.Configuration;

import org.miaixz.bus.core.lang.reflect.creator.BuilderCreator;

/**
 * Configures Builder-based model creation for MyBatis property mappings.
 *
 * <p>
 * MyBatis continues to use its configured factories for no-argument constructors, explicit constructor mappings, and
 * constructors selected with {@link AutomapConstructor}. A registered Builder supplies the initial object when MyBatis
 * maps properties without constructor arguments.
 * </p>
 *
 * @author Kimi Liu
 */
public final class BuilderConfigurer {

    /**
     * Installs Builder support over the existing object and reflector factories.
     *
     * @param configuration MyBatis configuration being initialized
     */
    public static void configure(Configuration configuration) {
        if (!BuilderCreator.types().isEmpty()) {
            var reflectors = new BuilderReflectors(configuration.getReflectorFactory());
            configuration.setObjectFactory(new BuilderObjects(configuration.getObjectFactory(), reflectors));
            configuration.setReflectorFactory(reflectors);
        }
    }

    /**
     * Selects property mapping for models whose default instance comes from a registered Builder.
     *
     *
     * @param delegate existing reflector factory
     * @param cache    reflective property descriptors for Builder models
     */
    private record BuilderReflectors(ReflectorFactory delegate, ConcurrentHashMap<Type, Reflector> cache)
            implements ReflectorFactory {

        /**
         * Retains the original factory and creates a cache for Builder models.
         *
         * @param delegate existing reflector factory
         */
        private BuilderReflectors(ReflectorFactory delegate) {
            this(delegate, new ConcurrentHashMap<>());
        }

        /**
         * Reports the configured class cache policy.
         *
         * @return whether reflector caching is enabled
         */
        @Override
        public boolean isClassCacheEnabled() {
            return delegate.isClassCacheEnabled();
        }

        /**
         * Updates caching for both ordinary and Builder-backed models.
         *
         * @param enabled whether reflector caching is enabled
         */
        @Override
        public void setClassCacheEnabled(boolean enabled) {
            delegate.setClassCacheEnabled(enabled);
            if (!enabled) {
                cache.clear();
            }
        }

        /**
         * Resolves a property descriptor using the original constructor policy or a registered Builder.
         *
         * @param type mapped type
         * @return descriptor used by the MyBatis result mapper
         */
        @Override
        public Reflector findForClass(Type type) {
            if (!(type instanceof Class<?> model) || !BuilderCreator.types().contains(model)) {
                return delegate.findForClass(type);
            }
            return isClassCacheEnabled() ? cache.computeIfAbsent(type, ignored -> describe(model)) : describe(model);
        }

        /**
         * Retains the configured descriptor when MyBatis should use constructor mapping.
         *
         * @param model mapped class
         * @return original or Builder-backed descriptor
         */
        private Reflector describe(Class<?> model) {
            var original = delegate.findForClass(model);
            if (original.hasDefaultConstructor() || Arrays.stream(model.getDeclaredConstructors())
                    .anyMatch(ctor -> ctor.isAnnotationPresent(AutomapConstructor.class))) {
                return original;
            }
            return new BuilderReflector(model);
        }

    }

    /**
     * Lets MyBatis use its property mappings with a model supplied by the object factory.
     */
    private static final class BuilderReflector extends Reflector {

        /**
         * Inspects the properties of a Builder-backed model.
         *
         * @param type Builder-backed model type
         */
        private BuilderReflector(Type type) {
            super(type);
        }

        /**
         * Signals that the object factory supplies the target without constructor arguments.
         *
         * @return {@code true} for this Builder-backed model
         */
        @Override
        public boolean hasDefaultConstructor() {
            return true;
        }

    }

    /**
     * Creates a result object from the registered Builder or the original constructor factory.
     *
     * @param delegate   configured object factory
     * @param reflectors factory retaining the original constructor descriptors
     */
    private record BuilderObjects(ObjectFactory delegate, BuilderReflectors reflectors) implements ObjectFactory {

        /**
         * Passes factory configuration to the original object factory.
         *
         * @param properties configured factory properties
         */
        @Override
        public void setProperties(Properties properties) {
            delegate.setProperties(properties);
        }

        /**
         * Creates a result target without mapped constructor arguments.
         *
         * @param <T>  target type
         * @param type result class
         * @return created result object
         */
        @Override
        public <T> T create(Class<T> type) {
            if (BuilderCreator.types().contains(type) && reflectors.findForClass(type) instanceof BuilderReflector) {
                return BuilderCreator.find(type).get();
            }
            return delegate.create(type);
        }

        /**
         * Preserves explicit constructor mappings and uses the Builder for argument-free property mappings.
         *
         * @param <T>           target type
         * @param type          result class
         * @param argumentTypes mapped constructor parameter types
         * @param arguments     mapped constructor argument values
         * @return created result object
         */
        @Override
        public <T> T create(Class<T> type, List<Class<?>> argumentTypes, List<Object> arguments) {
            if ((argumentTypes == null || argumentTypes.isEmpty()) && (arguments == null || arguments.isEmpty())
                    && BuilderCreator.types().contains(type)) {
                return create(type);
            }
            return delegate.create(type, argumentTypes, arguments);
        }

        /**
         * Retains the configured handling of collection result types.
         *
         * @param <T>  result type
         * @param type result class
         * @return whether the original factory treats the type as a collection
         */
        @Override
        public <T> boolean isCollection(Class<T> type) {
            return delegate.isCollection(type);
        }

    }

}
