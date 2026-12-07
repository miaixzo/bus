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
package org.miaixz.bus.limiter.nimble;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.xyz.MethodKit;
import org.miaixz.bus.core.xyz.ObjectKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.limiter.Holder;
import org.miaixz.bus.limiter.Provider;
import org.miaixz.bus.limiter.magic.StrategyMode;
import org.miaixz.bus.logger.Logger;

/**
 * Implements the {@link Provider} interface for handling the FALLBACK strategy mode. This provider is responsible for
 * invoking a fallback method when the primary method execution is blocked or fails due to limiting rules.
 *
 * @author Kimi Liu
 */
public class FallbackProvider implements Provider {

    /**
     * Reports fallback resolution and invocation failures while preserving the selected callback contract.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("bus-limiter", "fallback");

    /**
     * A concurrent hash map to cache fallback methods for performance. The key is the generated fallback method name
     * (e.g., "originalMethodNameFallback"), and the value is the {@link Method} object for the fallback method.
     */
    private final Map<String, Method> map = new ConcurrentHashMap<>();

    /**
     * Constructs a new FallbackProvider instance.
     */
    public FallbackProvider() {
        // No initialization required.
    }

    /**
     * Returns the strategy mode supported by this provider, which is {@link StrategyMode#FALLBACK}.
     *
     * @return The {@link StrategyMode#FALLBACK} enum value.
     */
    @Override
    public StrategyMode type() {
        return StrategyMode.FALLBACK;
    }

    /**
     * Processes the method invocation by attempting to find and invoke a fallback method. The fallback method is
     * expected to have the same parameters as the original method and its name should be the original method name
     * appended with "Fallback".
     *
     * @param bean   The target object on which the original method was invoked.
     * @param method The original {@link Method} that was attempted to be executed.
     * @param args   The arguments passed to the original method invocation.
     * @return The result of the fallback method invocation.
     * @throws RuntimeException if a suitable fallback method cannot be found for the given bean and method.
     */
    @Override
    public Object process(Object bean, Method method, Object[] args) {
        // Synthesize the fallback method name
        String fallbackMethodName = StringKit.format("{}Fallback", method.getName());
        if (Holder.load().isLogger()) {
            Logger.debug(
                    true,
                    "Limiter",
                    "Fallback method resolution started: method={}, fallbackMethod={}, targetClass={}, argCount={}",
                    method.getName(),
                    fallbackMethodName,
                    bean.getClass().getName(),
                    args == null ? 0 : args.length);
        }

        Method fallbackMethod;
        // Cache operation
        if (map.containsKey(fallbackMethodName)) {
            fallbackMethod = map.get(fallbackMethodName);
        } else {
            try {
                fallbackMethod = MethodKit.getMethod(bean.getClass(), fallbackMethodName, method.getParameterTypes());
                map.put(fallbackMethodName, fallbackMethod);
            } catch (RuntimeException failure) {
                throw FAILURES.propagate(Errors.Type.CONFIGURATION_FAILURE, failure);
            }
        }

        if (ObjectKit.isNull(fallbackMethod)) {
            if (Holder.load().isLogger()) {
                Logger.warn(
                        false,
                        "Limiter",
                        "Fallback method missing: fallbackMethod={}, targetClass={}",
                        fallbackMethodName,
                        bean.getClass().getName());
            }
            throw FAILURES.propagate(
                    Errors.Type.CONFIGURATION_FAILURE,
                    new RuntimeException(StringKit.format(
                            "Can't find fallback method [{}] in bean [{}]",
                            fallbackMethodName,
                            bean.getClass().getName())));
        }

        Object result;
        try {
            result = MethodKit.invoke(bean, fallbackMethod, args);
        } catch (RuntimeException failure) {
            throw FAILURES.propagate(Errors.Type.CALLBACK_FAILURE, failure);
        }
        if (Holder.load().isLogger()) {
            Logger.info(
                    false,
                    "Limiter",
                    "Fallback method completed: method={}, fallbackMethod={}, resultType={}",
                    method.getName(),
                    fallbackMethodName,
                    result == null ? "null" : result.getClass().getName());
        }
        return result;
    }

}
