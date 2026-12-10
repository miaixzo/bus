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
package org.miaixz.bus.metrics.bridge;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

import org.miaixz.bus.core.center.function.RunnableX;
import org.miaixz.bus.core.xyz.FunctionKit;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.metrics.Metrics;

/**
 * Records bus-tempus job execution metrics. Wrap {@code AbstractActivityHandler.execute()} calls to get job SLA
 * tracking.
 *
 * @author Kimi Liu
 */
public class TempusMetrics {

    /**
     * Keeps Tempus metric bridging on the static API.
     */
    public TempusMetrics() {
        // No initialization required.
    }

    /**
     * Record a completed job execution.
     *
     * @param jobName    logical job name (used as tag)
     * @param durationMs measured execution duration in milliseconds
     * @param success    true if job completed normally
     * @throws IllegalArgumentException if the job name is blank or the duration is negative
     */
    public static void recordExecution(String jobName, long durationMs, boolean success) {
        requireJobName(jobName);
        if (durationMs < 0) {
            throw new IllegalArgumentException("Job duration must be non-negative");
        }
        Logger.debug(
                true,
                "Metrics",
                "Tempus job metrics recording started: durationMs={}, success={}",
                durationMs,
                success);
        Metrics.timer("tempus.job.duration", "job", jobName).record(durationMs, TimeUnit.MILLISECONDS);
        Metrics.meter("tempus.job.executions", "job", jobName, "result", success ? "success" : "fail").increment();
        Logger.debug(
                false,
                "Metrics",
                "Tempus job metrics recording finished: durationMs={}, success={}",
                durationMs,
                success);
    }

    /**
     * Convenience wrapper that times an execution block.
     *
     * @param jobName the job name
     * @param action  the action to run and measure
     */
    public static void timed(String jobName, RunnableX action) {
        requireJobName(jobName);
        Objects.requireNonNull(action, "Action must not be null");
        long start = System.nanoTime();
        boolean success = false;
        Logger.debug(true, "Metrics", "Tempus timed metrics block started");
        try {
            FunctionKit.runUnwrapped(action);
            success = true;
        } finally {
            long elapsedNanos = System.nanoTime() - start;
            recordExecution(jobName, TimeUnit.NANOSECONDS.toMillis(elapsedNanos), success);
            Logger.debug(
                    false,
                    "Metrics",
                    "Tempus timed metrics block finished: success={}, elapsedMs={}",
                    success,
                    TimeUnit.NANOSECONDS.toMillis(elapsedNanos));
        }
    }

    /**
     * Requires a non-blank job name.
     *
     * @param jobName job name to validate
     */
    private static void requireJobName(String jobName) {
        if (jobName == null || jobName.isBlank()) {
            throw new IllegalArgumentException("Job name must not be blank");
        }
    }

}
