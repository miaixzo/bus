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
package org.miaixz.bus.starter.validate;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.function.Consumer;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.annotation.AnnotatedMethod;
import org.springframework.util.ClassUtils;

import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.validate.Builder;
import org.miaixz.bus.validate.Context;
import org.miaixz.bus.validate.Provider;
import org.miaixz.bus.validate.magic.annotation.Valid;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * An AOP advice class that automatically handles parameter validation for intercepted methods.
 * <p>
 * This advice intercepts method executions, extracts the arguments and their corresponding validation annotations, and
 * then uses the {@code bus-validate} framework to perform the validation checks before the actual method logic is
 * executed. It is intended to be used with an {@code @Around} advice.
 *
 * @author Kimi Liu
 */
public class AutoValidateAdvice {

    /**
     * Parameter name discoverer shared by validation invocations.
     */
    private static final DefaultParameterNameDiscoverer PARAMETER_NAME_DISCOVERER = new DefaultParameterNameDiscoverer();

    /**
     * Executor that validates intercepted method arguments.
     */
    private final ValidationExecutor validationExecutor;

    /**
     * Initializes validation advice backed by the standard Bus validation executor.
     */
    public AutoValidateAdvice() {
        this(Builder::on);
    }

    /**
     * Constructs an advice with an explicit validation executor.
     *
     * @param validationExecutor validation executor
     */
    public AutoValidateAdvice(ValidationExecutor validationExecutor) {
        this.validationExecutor = Objects.requireNonNull(validationExecutor, "validationExecutor");
    }

    /**
     * The core advice method that performs automatic parameter validation.
     * <p>
     * It intercepts the method call, resolves the target method (handling interfaces), discovers parameter names and
     * annotations, and then iterates through each argument to apply validation rules using
     * {@link Builder#on(Object, Annotation[], Context, String)}. After validation, it proceeds with the original method
     * execution.
     *
     * @param joinPoint The AOP join point, expected to be a {@link ProceedingJoinPoint} for {@code @Around} advice.
     * @return the value returned by the intercepted method
     * @throws Throwable if an exception occurs during validation or method execution.
     */
    public Object access(JoinPoint joinPoint) throws Throwable {
        Method declared = ((MethodSignature) joinPoint.getSignature()).getMethod();
        Method method = joinPoint.getTarget() == null ? declared
                : AopUtils.getMostSpecificMethod(declared, joinPoint.getTarget().getClass());
        var parameters = new AnnotatedMethod(method).getMethodParameters();
        String[] names = PARAMETER_NAME_DISCOVERER.getParameterNames(method);
        Object[] arguments = joinPoint.getArgs();
        for (int i = 0; i < arguments.length; i++) {
            int index = i;
            String name = names == null ? Integer.toString(index) : names[index];
            Annotation[] annotations = parameters[index].getParameterAnnotations();
            Consumer<Object> validate = value -> validate(method, index, name, annotations, value);
            if (REACTOR && Publishers.supports(arguments[index])) {
                for (Annotation annotation : annotations) {
                    if (annotation instanceof Valid || Provider.isAnnotation(annotation)) {
                        arguments[index] = Publishers.validated(arguments[index], validate);
                        break;
                    }
                }
            } else {
                validate.accept(arguments[index]);
            }
        }
        return proceed(joinPoint, arguments);
    }

    /**
     * Validates one direct argument or one emitted element in an independent validation context.
     *
     * @param method      concrete handler method
     * @param index       parameter index
     * @param name        discovered name or index fallback
     * @param annotations merged parameter annotations
     * @param value       current argument or element
     * @throws ValidateException if a constraint rejects the value
     */
    private void validate(Method method, int index, String name, Annotation[] annotations, Object value) {
        try {
            validationExecutor.validate(value, annotations, Context.newInstance(), name);
        } catch (ValidateException exception) {
            Logger.warn(
                    false,
                    "Starter",
                    "Validation rejected invocation: declaringType={}, method={}, parameterIndex={}, parameterName={}, code={}, exceptionType={}",
                    method.getDeclaringClass().getName(),
                    method.getName(),
                    index,
                    name,
                    exception.getError().getKey(),
                    exception.getClass().getName());
            throw exception;
        }
    }

    /**
     * Indicates whether Reactor types can be resolved on the current classpath.
     */
    private static final boolean REACTOR = ClassUtils
            .isPresent("reactor.core.publisher.Mono", AutoValidateAdvice.class.getClassLoader());

    /**
     * Isolates the optional Reactor dependency and preserves subscription ownership and backpressure.
     */
    private static final class Publishers {

        /**
         * Prevents instantiation of the Reactor adapters.
         */
        private Publishers() {
        }

        /**
         * Checks whether an argument supplies its values through a supported publisher.
         *
         * @param value method argument
         * @return whether the argument is a Mono or Flux
         */
        static boolean supports(Object value) {
            return value instanceof Mono<?> || value instanceof Flux<?>;
        }

        /**
         * Applies validation to each emitted value before the downstream subscriber receives it.
         *
         * @param value    source publisher
         * @param validate constraint check for one element
         * @return a publisher preserving the source cardinality
         */
        static Object validated(Object value, Consumer<Object> validate) {
            return value instanceof Mono<?> single ? single.doOnNext(validate) : ((Flux<?>) value).doOnNext(validate);
        }

    }

    /**
     * Proceeds with the execution of the intercepted method.
     * <p>
     * Ensures that the AOP chain continues. It is designed to work with {@link ProceedingJoinPoint}, which is available
     * in {@code @Around} advice.
     *
     * @param joinPoint The AOP join point.
     * @param arguments The method arguments.
     * @return the value returned by the intercepted method
     * @throws Throwable if an exception is thrown by the intercepted method.
     */
    private Object proceed(JoinPoint joinPoint, Object[] arguments) throws Throwable {
        if (joinPoint instanceof ProceedingJoinPoint) {
            return ((ProceedingJoinPoint) joinPoint).proceed(arguments);
        }
        Logger.warn(
                false,
                "Starter",
                "AutoValidateAdvice used with a non-proceeding join point type: {}. The original method cannot be executed by this advice.",
                joinPoint.getKind());
        return null;
    }

    /**
     * Executes validation without exposing the object being validated to reporting code.
     */
    @FunctionalInterface
    public interface ValidationExecutor {

        /**
         * Validates one intercepted method argument.
         *
         * @param value       intercepted argument value
         * @param annotations validation annotations
         * @param context     validation context
         * @param name        parameter name
         */
        void validate(Object value, Annotation[] annotations, Context context, String name);

    }

}
