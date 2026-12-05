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
package org.miaixz.bus.health.builtin.hardware;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.Immutable;

/**
 * An immutable snapshot of cumulative GPU active and idle tick counters in opaque, platform-native units.
 *
 * <p>
 * Because {@code activeTicks + idleTicks = total elapsed ticks}, callers can compute usage from two snapshots without
 * needing a separate timestamp:
 *
 * <pre>{@code
 *
 * long dActive = curr.getActiveTicks() - prev.getActiveTicks();
 *
 * long dIdle = curr.getIdleTicks() - prev.getIdleTicks();
 *
 * long dTotal = dActive + dIdle;
 *
 * double usage = dTotal > 0 ? dActive * 100.0 / dTotal : -1d;
 * }</pre>
 *
 * <p>
 * Both counters are {@code 0} when tick-level metrics are not available on this platform. Because {@code 0} is also the
 * natural starting value of a real counter, callers cannot distinguish "not available" from "counter just started" —
 * but the {@code dTotal > 0} guard in the usage formula handles both cases correctly.
 *
 * @author Kimi Liu
 */
@Immutable
public class GpuTicks {

    /**
     * The activeTicks value.
     */
    private final long activeTicks;

    /**
     * The idleTicks value.
     */
    private final long idleTicks;

    /**
     * Creates a new snapshot.
     *
     * @param activeTicks cumulative GPU active ticks in platform-native units
     * @param idleTicks   cumulative GPU idle ticks in platform-native units
     */
    public GpuTicks(long activeTicks, long idleTicks) {
        this.activeTicks = activeTicks;
        this.idleTicks = idleTicks;
    }

    /**
     * Returns cumulative GPU active ticks in platform-native units.
     *
     * @return cumulative GPU active ticks in platform-native units
     */
    public long getActiveTicks() {
        return activeTicks;
    }

    /**
     * Returns cumulative GPU idle ticks in platform-native units.
     *
     * @return cumulative GPU idle ticks in platform-native units
     */
    public long getIdleTicks() {
        return idleTicks;
    }

    /**
     * Returns the to string result.
     *
     * @return the to string result
     */
    @Override
    public String toString() {
        return "GpuTicks{activeTicks=" + activeTicks + ", idleTicks=" + idleTicks + Symbol.C_BRACE_RIGHT;
    }

}
