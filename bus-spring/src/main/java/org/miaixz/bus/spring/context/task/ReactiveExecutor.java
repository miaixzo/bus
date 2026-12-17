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
package org.miaixz.bus.spring.context.task;

import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.Function;

import org.miaixz.bus.core.lang.Assert;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;
import reactor.util.context.ContextView;

/**
 * Runs blocking operations on virtual threads with a shared concurrency limit. Each invocation stays on one thread for
 * the lifetime of its synchronous transaction.
 *
 * @author Kimi Liu
 */
public class ReactiveExecutor implements AutoCloseable {

    /**
     * Schedules each controller invocation or subscribed operation on a virtual thread.
     */
    private final Scheduler scheduler;

    /**
     * Limits active operations without waiting on the caller's thread.
     */
    private final Semaphore permits;

    /**
     * Opens a thread-local scope for the current subscriber on the worker thread.
     */
    private final Function<ContextView, ? extends AutoCloseable> scope;

    /**
     * Creates an executor with an application-provided context bridge.
     *
     * @param concurrency maximum number of simultaneous operations
     * @param scope       opens the subscriber's context and returns a handle that restores the previous state
     * @throws IllegalArgumentException if the concurrency limit is not positive or the scope function is null
     */
    public ReactiveExecutor(int concurrency, Function<ContextView, ? extends AutoCloseable> scope) {
        if (concurrency <= 0) {
            throw new IllegalArgumentException("Concurrency must be positive");
        }
        this.scope = Assert.notNull(scope);
        this.permits = new Semaphore(concurrency, true);
        this.scheduler = Schedulers.fromExecutorService(Executors.newVirtualThreadPerTaskExecutor());
    }

    /**
     * Schedules a synchronous controller task against the same concurrency limit as deferred operations. Only the
     * worker waits for a permit, leaving the submitting event loop free to process other requests.
     *
     * @param task framework task with the captured request context
     */
    public void dispatch(Runnable task) {
        scheduler.schedule(() -> {
            try {
                permits.acquire();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                task.run();
            } finally {
                permits.release();
            }
        });
    }

    /**
     * Restores the subscriber's request state for a synchronous call. Cancellation interrupts a waiting worker.
     *
     * @param operation synchronous task including any transactional service invocation
     * @param <T>       result type
     * @return a deferred result, empty for a null return value
     */
    public <T> Mono<T> execute(Callable<T> operation) {
        return Mono.deferContextual(view -> Mono.fromCallable(() -> {
            permits.acquire();
            try (var ignored = scope.apply(view)) {
                return operation.call();
            } finally {
                permits.release();
            }
        }).subscribeOn(scheduler));
    }

    /**
     * Shuts down the scheduler and its virtual thread executor.
     */
    @Override
    public void close() {
        scheduler.dispose();
    }

}
