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
package org.miaixz.bus.starter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.lang.model.element.Modifier;

import org.springframework.aot.hint.ExecutableMode;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.ReflectionHints;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.core.type.classreading.SimpleMetadataReaderFactory;
import org.springframework.javapoet.CodeBlock;
import org.springframework.util.ClassUtils;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.reflect.creator.BuilderCreator;

/**
 * Discovers Builder-backed models while Spring generates native runtime metadata.
 *
 * @author Kimi Liu
 */
public class NativeBuilder implements BeanFactoryInitializationAotProcessor {

    /**
     * Generates reflection hints and initializer code from the application's compiled classes.
     *
     * @param beanFactory application bean factory providing the package roots and class loader
     * @return contribution containing the discovered Builder models
     */
    @Override
    public BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!AutoConfigurationPackages.has(beanFactory)) {
            return null;
        }
        Set<String> packages = new LinkedHashSet<>(AutoConfigurationPackages.get(beanFactory));
        packages.add("org.miaixz.bus");
        List<Class<?>> models = models(packages, beanFactory.getBeanClassLoader());
        return (context, code) -> {
            models.forEach(type -> register(context.getRuntimeHints().reflection(), type));
            var names = models.stream().map(Class::getName).sorted().toList();
            for (int first = 0; first < names.size(); first += Normal._200) {
                int end = Math.min(first + Normal._200, names.size());
                var arguments = names.subList(first, end).stream().map(name -> CodeBlock.of("$S", name)).toList();
                var initializer = code.getMethods().add(
                        "registerBuilderModels",
                        method -> method.addModifiers(Modifier.PRIVATE, Modifier.STATIC).addStatement(
                                "$T.registerAotModels($L)",
                                BuilderCreator.class,
                                CodeBlock.join(arguments, ", ")));
                code.addInitializer(initializer.toMethodReference());
            }
        };
    }

    /**
     * Finds Builder contracts in application and framework packages without initializing models.
     *
     * @param packages automatically configured package roots
     * @param loader   application class loader
     * @return Builder-backed models present on the build classpath
     */
    private List<Class<?>> models(Set<String> packages, ClassLoader loader) {
        var resolver = new PathMatchingResourcePatternResolver(loader);
        var reader = new SimpleMetadataReaderFactory(resolver);
        Set<String> candidates = new LinkedHashSet<>();
        try {
            for (String name : packages) {
                String pattern = ResourcePatternResolver.CLASSPATH_ALL_URL_PREFIX
                        + ClassUtils.convertClassNameToResourcePath(name) + "/**/*.class";
                for (var resource : resolver.getResources(pattern)) {
                    var metadata = reader.getMetadataReader(resource).getClassMetadata();
                    if (metadata.isIndependent() && metadata.isConcrete()
                            && metadata.getMemberClassNames().length > 0) {
                        candidates.add(metadata.getClassName());
                    }
                }
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Could not scan Builder model classes for Spring AOT", failure);
        }
        List<Class<?>> found = new ArrayList<>();
        for (String name : candidates) {
            try {
                Class<?> type = Class.forName(name, false, loader);
                if (BuilderCreator.find(type) != null) {
                    found.add(type);
                }
            } catch (ClassNotFoundException | LinkageError ignored) {
                // Optional dependencies can make classes outside the active application unavailable.
            }
        }
        return found;
    }

    /**
     * Registers the Builder entry points and model members used by JSON and bean binding.
     *
     * @param hints reflection registrations for the generated application
     * @param type  Builder-backed model
     */
    private void register(ReflectionHints hints, Class<?> type) {
        try {
            var builder = type.getDeclaredMethod("builder");
            hints.registerMethod(builder, ExecutableMode.INVOKE);
            hints.registerMethod(builder.getReturnType().getMethod("build"), ExecutableMode.INVOKE);
        } catch (NoSuchMethodException failure) {
            throw new IllegalStateException("Builder methods unavailable for " + type.getName(), failure);
        }
        hints.registerType(type, MemberCategory.INVOKE_DECLARED_CONSTRUCTORS);
        for (Class<?> model = type; model != Object.class; model = model.getSuperclass()) {
            hints.registerType(model, MemberCategory.ACCESS_DECLARED_FIELDS, MemberCategory.INVOKE_DECLARED_METHODS);
        }
    }

}
