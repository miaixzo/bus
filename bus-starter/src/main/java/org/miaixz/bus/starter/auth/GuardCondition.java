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
package org.miaixz.bus.starter.auth;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.NoneNestedConditions;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.spring.boot.condition.ConditionalOnEnabled;
import org.miaixz.bus.starter.GeniusBuilder;
import org.miaixz.bus.starter.annotation.EnableVortex;

/**
 * Selects dedicated clients from transport settings without loading any signing material.
 *
 * @author Kimi Liu
 */
public final class GuardCondition implements Condition {

    /**
     * Tests the configuration required by this component.
     *
     * @param context  application binding context
     * @param metadata candidate component metadata
     * @return whether the component should be registered
     */
    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return Binder.get(context.getEnvironment()).bind(GeniusBuilder.AUTH_GUARD, AuthProperties.Guard.class)
                .map(AuthProperties.Guard::client).orElse(false);
    }

    /**
     * Requires one application instance even when a competing bean is marked primary.
     *
     * @param expected   named framework instance
     * @param candidates candidates including parent contexts
     * @param <T>        component type
     * @return the sole component
     */
    public static <T> T unique(T expected, ObjectProvider<T> candidates) {
        var components = candidates.stream().limit(Normal._2).toList();
        if (components.size() != Normal._1 || components.getFirst() != expected) {
            throw new IllegalStateException("Expected exactly one authentication component");
        }
        return components.getFirst();
    }

    /**
     * Honors an explicit root opt-out while preserving the historical annotation precedence for flat properties.
     */
    static final class Auth implements Condition {

        /**
         * Tests the configuration required by this component.
         *
         * @param context  application binding context
         * @param metadata candidate component metadata
         * @return whether the component should be registered
         */
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var environment = context.getEnvironment();
            if (environment.getProperty(GeniusBuilder.AUTH + Symbol.DOT + Normal.ENABLED, Boolean.class, true)) {
                return true;
            }
            return Binder.get(environment).bind(GeniusBuilder.AUTH_GUARD, AuthProperties.Guard.class)
                    .map(AuthProperties.Guard::legacy).orElse(false);
        }

    }

    /**
     * Selects ordinary applications by negating the complete gateway condition.
     */
    public static final class Downstream extends NoneNestedConditions {

        /**
         * Evaluates the role while bean definitions are registered.
         */
        public Downstream() {
            super(ConfigurationPhase.REGISTER_BEAN);
        }

        /**
         * Mirrors the gateway class path and activation annotation.
         */
        @ConditionalOnClass(name = { "org.miaixz.bus.vortex.Context", "reactor.netty.http.server.HttpServer" })
        @ConditionalOnEnabled(annotation = EnableVortex.class, prefix = GeniusBuilder.VORTEX)
        static final class Gateway {
        }

    }

}
