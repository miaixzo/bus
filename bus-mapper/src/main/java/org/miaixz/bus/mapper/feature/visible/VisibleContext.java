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
package org.miaixz.bus.mapper.feature.visible;

import org.miaixz.bus.core.center.function.RunnableX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.xyz.FunctionKit;

/**
 * Visibility context for managing row visibility filtering state.
 *
 * <p>
 * This class provides a thread-local context for temporarily disabling visibility filtering. It is useful in scenarios
 * where you need to bypass row visibility checks, such as:
 * </p>
 * <ul>
 * <li>Administrative operations</li>
 * <li>System-level queries</li>
 * <li>Batch operations</li>
 * <li>Background jobs</li>
 * </ul>
 *
 * <p>
 * Usage examples:
 * </p>
 *
 * <pre>{@code
 * // Method 1: Using try-with-resources (recommended)
 * try (VisibleContext.Ignore ignored = VisibleContext.ignore()) {
 *     List<Order> allOrders = orderMapper.selectAll(); // No visibility filtering
 * }
 *
 * // Method 2: Using runIgnore
 * List<Order> allOrders = VisibleContext.runIgnore(() -> orderMapper.selectAll());
 *
 * // Method 3: Manual control
 * VisibleContext.setIgnore(true);
 * try {
 *     List<Order> allOrders = orderMapper.selectAll();
 * } finally {
 *     VisibleContext.clear();
 * }
 * }</pre>
 *
 * @author Kimi Liu
 */
public class VisibleContext {

    /**
     * Thread-local storage for ignore flag.
     */
    private static final ThreadLocal<Boolean> IGNORE_PERMISSION = ThreadLocal.withInitial(() -> false);

    /**
     * Creates a visibility context facade over the current thread state.
     */
    public VisibleContext() {
        // No initialization required.
    }

    /**
     * Check if visibility filtering should be ignored.
     *
     * @return true if visibility filtering should be ignored, false otherwise
     */
    public static boolean isIgnore() {
        return IGNORE_PERMISSION.get();
    }

    /**
     * Set whether to ignore visibility filtering.
     *
     * @param ignore true to ignore visibility filtering, false otherwise
     */
    public static void setIgnore(boolean ignore) {
        IGNORE_PERMISSION.set(ignore);
    }

    /**
     * Clear the ignore flag.
     */
    public static void clear() {
        IGNORE_PERMISSION.remove();
    }

    /**
     * Create an ignore scope that automatically restores the previous state.
     *
     * <p>
     * This method is designed to be used with try-with-resources for automatic cleanup:
     * </p>
     *
     * <pre>{@code
     * try (VisibleContext.Ignore ignored = VisibleContext.ignore()) {
     *     // Visibility filtering is disabled here
     *     List<Order> allOrders = orderMapper.selectAll();
     * }
     * // Visibility filtering is automatically restored here
     * }</pre>
     *
     * @return an AutoCloseable that restores the previous ignore state
     */
    public static Ignore ignore() {
        boolean previousState = IGNORE_PERMISSION.get();
        IGNORE_PERMISSION.set(true);
        return () -> IGNORE_PERMISSION.set(previousState);
    }

    /**
     * Execute a task with visibility filtering disabled.
     *
     * <p>
     * This method temporarily disables visibility filtering for the duration of the task execution, then automatically
     * restores the previous state.
     * </p>
     *
     * <pre>{@code
     *
     * List<Order> allOrders = VisibleContext.runIgnore(() -> orderMapper.selectAll());
     * }</pre>
     *
     * @param task the task to execute
     * @param <T>  the return type
     * @return the result of the task execution
     */
    public static <T> T runIgnore(SupplierX<T> task) {
        try (Ignore ignored = ignore()) {
            return task.get();
        }
    }

    /**
     * Execute a task with visibility filtering disabled (no return value).
     *
     * <p>
     * This method temporarily disables visibility filtering for the duration of the task execution, then automatically
     * restores the previous state.
     * </p>
     *
     * <pre>{@code
     * VisibleContext.runIgnore(() -> {
     *     orderMapper.deleteAll();
     * });
     * }</pre>
     *
     * @param task the task to execute
     */
    public static void runIgnore(RunnableX task) {
        try (Ignore ignored = ignore()) {
            FunctionKit.runUnwrapped(task);
        }
    }

    /**
     * AutoCloseable interface for automatic state restoration.
     *
     * @author Kimi Liu
     */
    @FunctionalInterface
    public interface Ignore extends AutoCloseable {

        /**
         * Restores the previous visibility ignore state.
         */
        @Override
        void close();

    }

}
