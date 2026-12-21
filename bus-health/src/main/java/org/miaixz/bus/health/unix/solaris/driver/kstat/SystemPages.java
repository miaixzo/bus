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
package org.miaixz.bus.health.unix.solaris.driver.kstat;

import com.sun.jna.platform.unix.solaris.LibKstat.Kstat;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.health.unix.solaris.KstatKit;
import org.miaixz.bus.health.unix.solaris.KstatKit.KstatChain;
import org.miaixz.bus.health.unix.solaris.software.SolarisOperatingSystem;
import org.miaixz.bus.logger.Logger;

/**
 * Queries geom part list
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class SystemPages {

    /**
     * Keeps Solaris kernel page-statistic queries on the static API.
     */
    public SystemPages() {
        // No initialization required.
    }

    /**
     * Queries the {@code system_pages} kstat and returns available and physical memory
     *
     * @return A pair with the available and total memory, in pages. Mutiply by page size for bytes.
     */
    public static Pair<Long, Long> queryAvailableTotal() {
        if (SolarisOperatingSystem.HAS_KSTAT2) {
            // Use Kstat2 implementation
            return queryAvailableTotal2();
        }
        long memAvailable = 0;
        long memTotal = 0;
        // Get first result
        try (KstatChain kc = KstatKit.openChain()) {
            Kstat ksp = kc.lookup(null, -1, "system_pages");
            // Set values
            if (ksp != null && kc.read(ksp)) {
                memAvailable = KstatKit.dataLookupLong(ksp, "availrmem"); // not a typo
                memTotal = KstatKit.dataLookupLong(ksp, "physmem");
            }
        }
        return Pair.of(memAvailable, memTotal);
    }

    /**
     * Queries the available total2.
     *
     * @return the query available total2 result
     */
    private static Pair<Long, Long> queryAvailableTotal2() {
        Object[] results = KstatKit.queryKstat2("kstat:/pages/unix/system_pages", "availrmem", "physmem");
        long avail = results[0] == null ? 0L : (long) results[0];
        long total = results[1] == null ? 0L : (long) results[1];
        return Pair.of(avail, total);
    }

    /**
     * Sums the swap page counters across processor VM kstats.
     *
     * @return the swapped-in and swapped-out pages
     */
    public static Pair<Long, Long> querySwapPagesInOut() {
        long in = Normal._0;
        long out = Normal._0;
        if (SolarisOperatingSystem.HAS_KSTAT2) {
            for (Object[] result : KstatKit.queryKstat2List("kstat:/system/cpu/", "/vm", "pgswapin", "pgswapout")) {
                in += result[Normal._0] instanceof Number value ? value.longValue() : Normal._0;
                out += result[Normal._1] instanceof Number value ? value.longValue() : Normal._0;
            }
        } else {
            try (KstatChain chain = KstatKit.openChain()) {
                for (Kstat item : chain.lookupAll("cpu", -1, "vm")) {
                    if (chain.read(item)) {
                        in += KstatKit.dataLookupLong(item, "pgswapin");
                        out += KstatKit.dataLookupLong(item, "pgswapout");
                    }
                }
            } catch (IllegalStateException e) {
                Logger.debug(false, "Health", "Failed to open the kstat chain for the swap page counters", e);
            }
        }
        return Pair.of(in, out);
    }

}
