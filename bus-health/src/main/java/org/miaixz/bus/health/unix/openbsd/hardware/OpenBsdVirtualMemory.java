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
package org.miaixz.bus.health.unix.openbsd.hardware;

import java.util.List;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Triplet;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.common.AbstractVirtualMemory;
import org.miaixz.bus.health.unix.bsd.Vmstat;

/**
 * Memory info on OpenBSD
 *
 * @author Kimi Liu
 */
@ThreadSafe
final class OpenBsdVirtualMemory extends AbstractVirtualMemory {

    /**
     * The global value.
     */
    private final OpenBsdGlobalMemory global;

    /**
     * The usedTotalPgin value.
     */
    private final SupplierX<Triplet<Long, Long, Long>> usedTotalPgin = Memoizer
            .memoize(OpenBsdVirtualMemory::queryVmstat, Memoizer.defaultExpiration());

    /**
     * The pgout value.
     */
    private final SupplierX<Long> pgout = Memoizer
            .memoize(OpenBsdVirtualMemory::queryUvm, Memoizer.defaultExpiration());

    /**
     * Creates a new OpenBsdVirtualMemory instance.
     *
     * @param freeBsdGlobalMemory the free bsd global memory
     */
    OpenBsdVirtualMemory(OpenBsdGlobalMemory freeBsdGlobalMemory) {
        this.global = freeBsdGlobalMemory;
    }

    /**
     * Queries the vmstat.
     *
     * @return the query vmstat result
     */
    private static Triplet<Long, Long, Long> queryVmstat() {
        return parseVmstat(Vmstat.querySummary());
    }

    /**
     * Reads the used and total swap pages and the page-in operation count.
     *
     * @param lines the output of {@code vmstat -s}
     * @return the three swap counters
     */
    static Triplet<Long, Long, Long> parseVmstat(List<String> lines) {
        long used = 0L;
        long total = 0L;
        long swapIn = 0L;
        for (String line : lines) {
            if (line.contains("swap pages in use")) {
                used = parseLeadingCount(line);
            } else if (line.contains("swap pages")) {
                total = parseLeadingCount(line);
            } else if (line.contains("pagein operations")) {
                swapIn = parseLeadingCount(line);
            }
        }
        return Triplet.of(used, total, swapIn);
    }

    /**
     * Queries the uvm.
     *
     * @return the query uvm result
     */
    private static long queryUvm() {
        return parseUvmCounter(Executor.runNative("systat -ab -w 200 uvm"), "pdpageouts");
    }

    /**
     * Reads the value immediately preceding a named counter in batch UVM output.
     *
     * @param lines the batch output
     * @param name  the counter name
     * @return the counter value, or zero when absent or blank
     */
    static long parseUvmCounter(List<String> lines, String name) {
        for (String line : lines) {
            String[] tokens = Pattern.SPACES_PATTERN.split(line.trim());
            for (int index = Normal._0; index < tokens.length; index++) {
                if (tokens[index].equalsIgnoreCase(name)) {
                    return index == Normal._0 ? 0L : Parsing.parseLongOrDefault(tokens[index - Normal._1], 0L);
                }
            }
        }
        return 0L;
    }

    /**
     * Parses a count at the beginning of a vmstat row.
     *
     * @param line the vmstat row
     * @return the count, or zero when unavailable
     */
    private static long parseLeadingCount(String line) {
        return Parsing.parseLongOrDefault(Pattern.SPACES_PATTERN.split(line.trim(), Normal._2)[Normal._0], 0L);
    }

    /**
     * Returns the swap used.
     *
     * @return the get swap used result
     */
    @Override
    public long getSwapUsed() {
        return usedTotalPgin.get().getLeft() * global.getPageSize();
    }

    /**
     * Returns the swap total.
     *
     * @return the get swap total result
     */
    @Override
    public long getSwapTotal() {
        return usedTotalPgin.get().getMiddle() * global.getPageSize();
    }

    /**
     * Returns the virtual max.
     *
     * @return the get virtual max result
     */
    @Override
    public long getVirtualMax() {
        return this.global.getTotal() + getSwapTotal();
    }

    /**
     * Returns the virtual in use.
     *
     * @return the get virtual in use result
     */
    @Override
    public long getVirtualInUse() {
        return this.global.getTotal() - this.global.getAvailable() + getSwapUsed();
    }

    /**
     * Returns the swap pages in.
     *
     * @return the get swap pages in result
     */
    @Override
    public long getSwapPagesIn() {
        return usedTotalPgin.get().getRight();
    }

    /**
     * Returns the swap pages out.
     *
     * @return the get swap pages out result
     */
    @Override
    public long getSwapPagesOut() {
        return pgout.get();
    }

}
