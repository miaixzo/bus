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
package org.miaixz.bus.auth;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.xyz.FunctionKit;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Represents the closed internal result of an asynchronous authentication operation.
 * <p>
 * {@link Rejected} denotes an expected refusal caused by invalid input, policy, credentials, or protocol state.
 * {@link Failed} denotes an operational failure such as unavailable dependencies or exhausted timeout. Normal
 * authentication failures are values rather than exceptional stage completions; cancellation and unrecoverable
 * programming errors may still complete a {@code CompletionStage} exceptionally.
 * </p>
 * <p>
 * Outcome is an internal orchestration value. Protocol response encoders accept their formal standard response or error
 * models and must never serialize an Outcome directly.
 * </p>
 *
 * @param <T> success value type
 * @author Kimi Liu
 */
public interface Outcome<T> {

    /**
     * Invokes one asynchronous Outcome operation and maps its successful value while closing ordinary invocation,
     * stage, null-value, and mapper failures into a failed Outcome.
     *
     * @param operation asynchronous Outcome supplier
     * @param mapper    successful-value mapper
     * @param <S>       source success type
     * @param <R>       mapped success type
     * @return asynchronous mapped outcome
     */
    static <S, R> CompletionStage<Outcome<R>> mapStage(
            final SupplierX<CompletionStage<Outcome<S>>> operation,
            final FunctionX<? super S, ? extends R> mapper) {
        Assert.notNull(operation, "Outcome operation supplier must not be null");
        Assert.notNull(mapper, "Outcome mapper must not be null");
        final CompletionStage<Outcome<S>> stage;
        try {
            stage = operation.get();
        } catch (RuntimeException failure) {
            return CompletableFuture
                    .completedFuture(operationFailed("Operation failed before returning a stage", failure));
        }
        if (stage == null) {
            return CompletableFuture.completedFuture(operationFailed("Operation returned no stage", null));
        }
        return stage.handle((outcome, cause) -> {
            if (cause != null) {
                return operationFailed("Operation stage failed", cause);
            }
            if (outcome == null) {
                return operationFailed("Operation returned no outcome", null);
            }
            try {
                return outcome.map(
                        value -> Assert.notNull(
                                FunctionKit
                                        .applyUnwrapped(mapper, Assert.notNull(value, "Operation returned no value")),
                                "Outcome mapper returned no value"));
            } catch (RuntimeException failure) {
                return operationFailed("Operation result could not be mapped", failure);
            }
        });
    }

    /**
     * Creates a safe operational failure when outcome transformation itself fails.
     *
     * @param <R>         expected transformed value type
     * @param description safe transformation failure description
     * @param cause       diagnostic cause, or null when the operation returned no result
     * @return failed transformed outcome
     */
    private static <R> Outcome<R> operationFailed(final String description, final Throwable cause) {
        new ComponentFailure(Consts.BUS_AUTH, "outcome").failed(Errors.Type.EXECUTION_FAILURE, cause);
        return Outcome.failed(new Outcome.Failure(ErrorCode._500, description, new JsonValue.ObjectValue(Map.of())));
    }

    /**
     * Creates a successful outcome.
     *
     * @param value success value; {@code null} is permitted for {@link Void} operations
     * @param <T>   success value type
     * @return successful internal outcome
     */
    static <T> Outcome<T> succeeded(final T value) {
        return new Succeeded<>(value);
    }

    /**
     * Creates an expected authentication or protocol rejection and observes it once at creation.
     *
     * @param failure safe structured rejection detail
     * @param <T>     success value type that would have been returned
     * @return rejected internal outcome
     * @throws IllegalArgumentException if the failure is {@code null}
     */
    static <T> Outcome<T> rejected(final Failure failure) {
        Outcome<T> rejected = new Rejected<>(failure);
        String code = failure.error().getKey();
        Errors.Type type = ErrorCode._401.getKey().equals(code) ? Errors.Type.UNAUTHENTICATED
                : ErrorCode._403.getKey().equals(code) ? Errors.Type.FORBIDDEN : Errors.Type.INVALID_REQUEST;
        new ComponentFailure(Consts.BUS_AUTH, "rejection").failed(type, null);
        return rejected;
    }

    /**
     * Creates an operational authentication failure.
     *
     * @param failure safe structured operational failure detail
     * @param <T>     success value type that would have been returned
     * @return failed internal outcome
     * @throws IllegalArgumentException if the failure is {@code null}
     */
    static <T> Outcome<T> failed(final Failure failure) {
        return new Failed<>(failure);
    }

    /**
     * Maps a successful value while preserving rejection and operational failure outcomes.
     *
     * @param mapper successful-value mapper
     * @param <R>    mapped success type
     * @return mapped outcome
     */
    default <R> Outcome<R> map(final FunctionX<? super T, ? extends R> mapper) {
        Assert.notNull(mapper, "Outcome mapper must not be null");
        return switch (this) {
            case Succeeded<T> success -> Outcome.succeeded(FunctionKit.applyUnwrapped(mapper, success.value()));
            case Rejected<T> rejected -> new Rejected<>(rejected.failure());
            case Failed<T> failed -> Outcome.failed(failed.failure());
            default -> operationFailed("Unsupported outcome implementation", null);
        };
    }

    /**
     * Maps a successful value to another Outcome while preserving rejection and operational failure outcomes.
     *
     * @param mapper successful-value outcome mapper
     * @param <R>    mapped success type
     * @return mapped outcome
     */
    default <R> Outcome<R> flatMap(final FunctionX<? super T, ? extends Outcome<R>> mapper) {
        Assert.notNull(mapper, "Outcome mapper must not be null");
        return switch (this) {
            case Succeeded<T> success -> Assert
                    .notNull(FunctionKit.applyUnwrapped(mapper, success.value()), "Outcome mapper returned no outcome");
            case Rejected<T> rejected -> new Rejected<>(rejected.failure());
            case Failed<T> failed -> Outcome.failed(failed.failure());
            default -> operationFailed("Unsupported outcome implementation", null);
        };
    }

    /**
     * Carries a successfully produced internal value.
     *
     * @param value success value; {@code null} is permitted for {@link Void} operations
     * @param <T>   success value type
     */
    record Succeeded<T>(T value) implements Outcome<T> {

    }

    /**
     * Carries an expected authentication, validation, policy, or protocol refusal.
     *
     * @param failure safe structured rejection detail
     * @param <T>     success value type that would have been returned
     */
    record Rejected<T>(Failure failure) implements Outcome<T> {

        /**
         * Creates a rejected outcome.
         *
         * @param failure safe structured rejection detail
         * @throws IllegalArgumentException if the failure is {@code null}
         */
        public Rejected {
            Assert.notNull(failure, "Rejected outcome failure must not be null");
        }

    }

    /**
     * Carries an operational failure that prevented the authentication operation from completing.
     *
     * @param failure safe structured operational failure detail
     * @param <T>     success value type that would have been returned
     */
    record Failed<T>(Failure failure) implements Outcome<T> {

        /**
         * Creates a failed outcome.
         *
         * @param failure safe structured operational failure detail
         * @throws IllegalArgumentException if the failure is {@code null}
         */
        public Failed {
            Assert.notNull(failure, "Failed outcome failure must not be null");
        }

    }

    /**
     * Carries a Bus error and safe structured detail without becoming an exception or defining another error code.
     *
     * @param error           existing Bus error definition
     * @param safeDescription non-sensitive description suitable for framework diagnostics
     * @param details         implementation-neutral non-sensitive structured details
     */
    record Failure(Errors error, String safeDescription, JsonValue.ObjectValue details) {

        /**
         * Creates an immutable safe failure value.
         *
         * @param error           existing Bus error definition
         * @param safeDescription non-sensitive diagnostic description
         * @param details         non-sensitive structured details
         * @throws IllegalArgumentException if a component is {@code null} or the safe description is blank
         */
        public Failure {
            Assert.notNull(error, "Outcome failure error must not be null");
            Assert.notBlank(safeDescription, "Outcome failure description must not be blank");
            Assert.notNull(details, "Outcome failure details must not be null");
            details = new JsonValue.ObjectValue(details.values());
        }

    }

    /**
     * Narrows a delegated outcome through the declared capability response type.
     *
     * @param stage        delegated outcome stage
     * @param responseType declared response class
     * @param <S>          expected successful response type
     * @return type-safe delegated outcome
     */
    static <S> CompletionStage<Outcome<S>> narrow(
            final CompletionStage<? extends Outcome<?>> stage,
            final Class<S> responseType) {
        return stage.thenApply(outcome -> switch (outcome) {
            case Outcome.Succeeded<?> success -> Outcome.succeeded(responseType.cast(success.value()));
            case Outcome.Rejected<?> rejected -> Outcome.rejected(rejected.failure());
            case Outcome.Failed<?> failed -> Outcome.failed(failed.failure());
            default -> throw new IllegalStateException("Unsupported Outcome implementation");
        });
    }

}
