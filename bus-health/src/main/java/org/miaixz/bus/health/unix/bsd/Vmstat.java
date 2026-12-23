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
package org.miaixz.bus.health.unix.bsd;

import java.util.List;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;

/**
 * Supplies the BSD virtual-memory summary.
 *
 * @author Kimi Liu
 */
public final class Vmstat {

    /**
     * Shared snapshot for counters that do not require a fresh reading.
     */
    private static final SupplierX<List<String>> SUMMARY = Memoizer
            .memoize(() -> List.copyOf(queryFreshSummary()), Memoizer.defaultExpiration());

    /**
     * Prevents creation of this utility class.
     */
    private Vmstat() {
        // No initialization required.
    }

    /**
     * Returns a recently sampled summary.
     *
     * @return the summary lines
     */
    public static List<String> querySummary() {
        return SUMMARY.get();
    }

    /**
     * Reads a fresh summary for callers that use a matching native measurement.
     *
     * @return the summary lines
     */
    public static List<String> queryFreshSummary() {
        return Executor.runNative("vmstat -s");
    }

}
