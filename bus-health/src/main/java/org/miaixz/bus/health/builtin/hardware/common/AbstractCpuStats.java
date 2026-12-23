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
package org.miaixz.bus.health.builtin.hardware.common;

import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.builtin.hardware.CpuStats;

/**
 * A {@link CpuStats} session's lifecycle. Every read and {@link #close()} hold the session's lock, so a read never runs
 * against resources that another thread has released.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public abstract class AbstractCpuStats implements CpuStats {

    /**
     * Whether the session has released its resources.
     */
    private boolean closed;

    /**
     * Creates an open sampling session.
     */
    protected AbstractCpuStats() {
        // No initialization required.
    }

    @Override
    public final synchronized void close() {
        if (!closed) {
            closed = true;
            release();
        }
    }

    @Override
    public final synchronized boolean isClosed() {
        return closed;
    }

    @Override
    public final synchronized long[] getSystemCpuLoadTicks() {
        checkOpen();
        return querySystemCpuLoadTicks();
    }

    @Override
    public final synchronized long[][] getProcessorCpuLoadTicks() {
        checkOpen();
        return queryProcessorCpuLoadTicks();
    }

    @Override
    public final synchronized long[] getCurrentFreq() {
        checkOpen();
        return queryCurrentFreq();
    }

    @Override
    public final synchronized long getContextSwitches() {
        checkOpen();
        return queryContextSwitches();
    }

    @Override
    public final synchronized long getInterrupts() {
        checkOpen();
        return queryInterrupts();
    }

    /**
     * Rejects reads after the session has been closed.
     */
    private void checkOpen() {
        if (closed) {
            throw new IllegalStateException("CpuStats session is closed; open a new one with createStatsSession()");
        }
    }

    /**
     * Reads the system-wide CPU load ticks.
     *
     * @return the ticks
     */
    protected abstract long[] querySystemCpuLoadTicks();

    /**
     * Reads each logical processor's CPU load ticks.
     *
     * @return the ticks
     */
    protected abstract long[][] queryProcessorCpuLoadTicks();

    /**
     * Reads each logical processor's current frequency.
     *
     * @return the frequencies
     */
    protected abstract long[] queryCurrentFreq();

    /**
     * Reads the number of context switches.
     *
     * @return the count
     */
    protected abstract long queryContextSwitches();

    /**
     * Reads the number of interrupts.
     *
     * @return the count
     */
    protected abstract long queryInterrupts();

    /**
     * Releases the session's resources. Called once, by the first {@link #close()}; does nothing unless overridden.
     */
    protected void release() {
        // Nothing to release
    }

}
