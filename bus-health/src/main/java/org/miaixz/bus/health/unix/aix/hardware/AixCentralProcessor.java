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
package org.miaixz.bus.health.unix.aix.hardware;

import java.util.*;

import com.sun.jna.Native;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_cpu_total_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_partition_config_t;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.lang.tuple.Tuple;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.CentralProcessor;
import org.miaixz.bus.health.builtin.hardware.CpuStats;
import org.miaixz.bus.health.builtin.hardware.common.AbstractCentralProcessor;
import org.miaixz.bus.health.unix.aix.driver.Lssrad;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatBuffer;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatBuffer.CpuRow;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatConfig;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatCpu;

/**
 * A CPU
 *
 * @author Kimi Liu
 */
@ThreadSafe
final class AixCentralProcessor extends AbstractCentralProcessor {

    /**
     * Jiffies per second, used for process time counters.
     */
    private static final long USER_HZ = Parsing.parseLongOrDefault(Executor.getFirstAnswer("getconf CLK_TCK"), 100L);

    /**
     * The SBITS constant.
     */
    private static final int SBITS = querySbits();

    /**
     * The cpuTotal value.
     */
    private final SupplierX<perfstat_cpu_total_t> cpuTotal = Memoizer
            .memoize(PerfstatCpu::queryCpuTotal, Memoizer.defaultExpiration());

    /**
     * Stable timebase frequency used to convert stolen PURR cycles into elapsed time.
     */
    private final SupplierX<Long> timebaseHz = Memoizer.memoize(() -> queryTimebaseHz(cpuTotal.get()));

    /**
     * Measures the timebase frequency from boot ticks, with the POWER6 and later rate as a fallback.
     *
     * @param total the CPU totals from perfstat
     * @return the timebase frequency in hertz
     */
    private static long queryTimebaseHz(perfstat_cpu_total_t total) {
        long bootTicks = total.lbolt.longValue();
        long hz = bootTicks > Normal._0 && total.tb_last > Normal._0
                ? (long) (total.tb_last * (double) USER_HZ / bootTicks)
                : 0L;
        return hz >= Normal._1000 ? hz : 512_000_000L;
    }

    /**
     * The cpuProc value.
     */
    private final SupplierX<List<CpuRow>> cpuProc = Memoizer
            .memoize(PerfstatBuffer::queryCpuRows, Memoizer.defaultExpiration());

    /**
     * The config value.
     */
    private perfstat_partition_config_t config;

    /**
     * Queries the sbits.
     *
     * @return the query sbits result
     */
    private static int querySbits() {
        // read from /usr/include/sys/proc.h
        for (String s : Builder.readFile("/usr/include/sys/proc.h")) {
            if (s.contains("SBITS") && s.contains("#define")) {
                return Parsing.parseLastInt(s, 16);
            }
        }
        return 16;
    }

    /**
     * Parses the POWER generation from {@code prtconf}'s processor version line.
     *
     * @param prtconf the {@code prtconf} output
     * @return the POWER generation, or 0 if unavailable
     */
    private static int parsePowerVersion(List<String> prtconf) {
        final String versionMarker = "Processor Version:";
        for (String line : prtconf) {
            if (line.startsWith(versionMarker)) {
                return Parsing.getFirstIntValue(line.substring(versionMarker.length()));
            }
        }
        return 0;
    }

    /**
     * Queries the processor id.
     *
     * @return the query processor id result
     */
    @Override
    protected CentralProcessor.ProcessorIdentifier queryProcessorId() {
        String cpuVendor = Normal.UNKNOWN;
        String cpuName = Normal.EMPTY;
        String cpuFamily = Normal.EMPTY;
        boolean cpu64bit = false;

        final String nameMarker = "Processor Type:";
        final String familyMarker = "Processor Version:";
        final String bitnessMarker = "CPU Type:";
        for (final String checkLine : Executor.runNative("prtconf")) {
            if (checkLine.startsWith(nameMarker)) {
                cpuName = checkLine.substring(nameMarker.length()).trim();
                if (cpuName.startsWith("P")) {
                    cpuVendor = "IBM";
                } else if (cpuName.startsWith("I")) {
                    cpuVendor = "Intel";
                }
            } else if (checkLine.startsWith(familyMarker)) {
                cpuFamily = checkLine.substring(familyMarker.length()).trim();
            } else if (checkLine.startsWith(bitnessMarker)) {
                cpu64bit = checkLine.substring(bitnessMarker.length()).contains("64");
            }
        }

        String cpuModel = Normal.EMPTY;
        String cpuStepping = Normal.EMPTY;
        String machineId = Native.toString(config.machineID);
        if (machineId.isEmpty()) {
            machineId = Executor.getFirstAnswer("uname -m");
        }
        // last 4 characters are model ID (often 4C) and submodel (always 00)
        if (machineId.length() > 10) {
            int m = machineId.length() - 4;
            int s = machineId.length() - 2;
            cpuModel = machineId.substring(m, s);
            cpuStepping = machineId.substring(s);
        }

        return new CentralProcessor.ProcessorIdentifier(cpuVendor, cpuName, cpuFamily, cpuModel, cpuStepping, machineId,
                cpu64bit, (long) (config.processorMHz * 1_000_000L));
    }

    /**
     * Returns the init processor counts result.
     *
     * @return the init processor counts result
     */
    @Override
    protected Tuple initProcessorCounts() {
        this.config = PerfstatConfig.queryConfig();

        // Reporting "online" or "active" values can lead to nonsense so we go with max.
        // Prefer vcpus.max as the physical processor count in LPAR environments.
        int physProcs = (int) config.vcpus.max;
        if (physProcs < 1) {
            physProcs = 1;
        }
        int smtThreads = config.smtthreads > 0 ? config.smtthreads : 1;
        int lcpus = physProcs * smtThreads;
        int lpPerPp = lcpus / physProcs;
        // Get node and package mapping
        Map<Integer, Pair<Integer, Integer>> nodePkgMap = Lssrad.queryNodesPackages();
        List<CentralProcessor.LogicalProcessor> logProcs = new ArrayList<>();
        for (int proc = 0; proc < lcpus; proc++) {
            Pair<Integer, Integer> nodePkg = nodePkgMap.get(proc);
            int physProc = proc / lpPerPp;
            logProcs.add(
                    new CentralProcessor.LogicalProcessor(proc, physProc, nodePkg == null ? 0 : nodePkg.getRight(),
                            nodePkg == null ? 0 : nodePkg.getLeft()));
        }
        return new Tuple(logProcs, null, getCachesForModel(physProcs), Collections.emptyList());
    }

    /**
     * Returns the caches for model.
     *
     * @param cores the cores
     * @return the get caches for model result
     */
    private List<CentralProcessor.ProcessorCache> getCachesForModel(int cores) {
        // The only info available in the OS is the L2 size
        // But we can hardcode POWER7, POWER8, and POWER9 configs
        List<CentralProcessor.ProcessorCache> caches = new ArrayList<>();
        int powerVersion = parsePowerVersion(Executor.runNative("prtconf"));
        switch (powerVersion) {
            case 7:
                caches.add(
                        new CentralProcessor.ProcessorCache(3, 8, 128, (2 * 32) << 20,
                                CentralProcessor.ProcessorCache.Type.UNIFIED));
                caches.add(
                        new CentralProcessor.ProcessorCache(2, 8, 128, 256 << 10,
                                CentralProcessor.ProcessorCache.Type.UNIFIED));
                caches.add(
                        new CentralProcessor.ProcessorCache(1, 8, 128, 32 << 10,
                                CentralProcessor.ProcessorCache.Type.DATA));
                caches.add(
                        new CentralProcessor.ProcessorCache(1, 4, 128, 32 << 10,
                                CentralProcessor.ProcessorCache.Type.INSTRUCTION));
                break;

            case 8:
                caches.add(
                        new CentralProcessor.ProcessorCache(4, 8, 128, (16 * 16) << 20,
                                CentralProcessor.ProcessorCache.Type.UNIFIED));
                caches.add(
                        new CentralProcessor.ProcessorCache(3, 8, 128, 40 << 20,
                                CentralProcessor.ProcessorCache.Type.UNIFIED));
                caches.add(
                        new CentralProcessor.ProcessorCache(2, 8, 128, 512 << 10,
                                CentralProcessor.ProcessorCache.Type.UNIFIED));
                caches.add(
                        new CentralProcessor.ProcessorCache(1, 8, 128, 64 << 10,
                                CentralProcessor.ProcessorCache.Type.DATA));
                caches.add(
                        new CentralProcessor.ProcessorCache(1, 8, 128, 32 << 10,
                                CentralProcessor.ProcessorCache.Type.INSTRUCTION));
                break;

            case 9:
                caches.add(
                        new CentralProcessor.ProcessorCache(3, 20, 128, (cores * 10L) << 20,
                                CentralProcessor.ProcessorCache.Type.UNIFIED));
                caches.add(
                        new CentralProcessor.ProcessorCache(2, 8, 128, 512 << 10,
                                CentralProcessor.ProcessorCache.Type.UNIFIED));
                caches.add(
                        new CentralProcessor.ProcessorCache(1, 8, 128, 32 << 10,
                                CentralProcessor.ProcessorCache.Type.DATA));
                caches.add(
                        new CentralProcessor.ProcessorCache(1, 8, 128, 32 << 10,
                                CentralProcessor.ProcessorCache.Type.INSTRUCTION));
                break;

            default:
                // Don't guess
        }
        return caches;
    }

    /**
     * Queries the system cpu load ticks.
     *
     * @return the query system cpu load ticks result
     */
    @Override
    public long[] querySystemCpuLoadTicks() {
        return systemTicks(cpuTotal.get());
    }

    /**
     * Converts the raw perfstat totals to milliseconds.
     *
     * @param perfstat the raw CPU totals
     * @return the system CPU ticks
     */
    private long[] systemTicks(perfstat_cpu_total_t perfstat) {
        long[] ticks = new long[CentralProcessor.TickType.values().length];
        ticks[CentralProcessor.TickType.USER.ordinal()] = perfstat.user * 1000L / USER_HZ;
        // Skip NICE
        ticks[CentralProcessor.TickType.SYSTEM.ordinal()] = perfstat.sys * 1000L / USER_HZ;
        ticks[CentralProcessor.TickType.IDLE.ordinal()] = perfstat.idle * 1000L / USER_HZ;
        ticks[CentralProcessor.TickType.IOWAIT.ordinal()] = perfstat.wait * 1000L / USER_HZ;
        // The interrupt counters are event counts, not time.
        ticks[CentralProcessor.TickType.STEAL.ordinal()] = (perfstat.idle_stolen_purr + perfstat.busy_stolen_purr)
                / (timebaseHz.get() / Normal._1000);
        return ticks;
    }

    /**
     * Queries the max freq.
     *
     * @return the query max freq result
     */
    @Override
    protected long queryMaxFreq() {
        perfstat_cpu_total_t perfstat = cpuTotal.get();
        return perfstat.processorHZ;
    }

    /**
     * Returns the system load average.
     *
     * @param nelem the nelem
     * @return the get system load average result
     */
    @Override
    public double[] getSystemLoadAverage(int nelem) {
        if (nelem < 1 || nelem > 3) {
            throw new IllegalArgumentException("Must include from one to three elements.");
        }
        double[] average = new double[nelem];
        long[] loadavg = cpuTotal.get().loadavg;
        for (int i = 0; i < nelem; i++) {
            average[i] = loadavg[i] / (double) (1L << SBITS);
        }
        return average;
    }

    /**
     * Queries the current freq.
     *
     * @return the query current freq result
     */
    @Override
    public long[] queryCurrentFreq() {
        // $ pmcycles -m
        // CPU 0 runs at 4204 MHz
        // CPU 1 runs at 4204 MHz
        //
        // ~/git/oshi$ pmcycles -m
        // This machine runs at 1000 MHz

        // The lsattr path is preferable when pmcycles requires root access.
        // $ lsattr -El proc0
        // frequency 3425000000 Processor Speed False

        long[] freqs = new long[getLogicalProcessorCount()];
        Arrays.fill(freqs, -1);
        String freqMarker = "runs at";
        int idx = 0;
        for (final String checkLine : Executor.runNative("pmcycles -m")) {
            if (checkLine.contains(freqMarker)) {
                freqs[idx++] = Parsing.parseHertz(Parsing.getTextAfterString(checkLine, freqMarker).trim());
                if (idx >= freqs.length) {
                    break;
                }
            }
        }
        return freqs;
    }

    /**
     * Queries the context switches.
     *
     * @return the query context switches result
     */
    @Override
    public long queryContextSwitches() {
        return cpuTotal.get().pswitch;
    }

    /**
     * Queries the interrupts.
     *
     * @return the query interrupts result
     */
    @Override
    public long queryInterrupts() {
        perfstat_cpu_total_t cpu = cpuTotal.get();
        return cpu.devintrs + cpu.softintrs;
    }

    /**
     * Queries the processor cpu load ticks.
     *
     * @return the query processor cpu load ticks result
     */
    @Override
    public long[][] queryProcessorCpuLoadTicks() {
        return processorTicks(cpuProc.get());
    }

    /**
     * Converts per-processor perfstat ticks to milliseconds.
     *
     * @param cpu the raw CPU snapshots
     * @return the ticks for each logical processor
     */
    private long[][] processorTicks(List<CpuRow> cpu) {
        long timebasePerMillis = timebaseHz.get() / Normal._1000;
        // Keep the array the same length even when perfstat returns fewer rows.
        long[][] ticks = new long[getLogicalProcessorCount()][CentralProcessor.TickType.values().length];
        for (int i = 0; i < cpu.size() && i < ticks.length; i++) {
            CpuRow row = cpu.get(i);
            ticks[i][CentralProcessor.TickType.USER.ordinal()] = row.user() * Normal._1000 / USER_HZ;
            // Skip NICE
            ticks[i][CentralProcessor.TickType.SYSTEM.ordinal()] = row.sys() * Normal._1000 / USER_HZ;
            ticks[i][CentralProcessor.TickType.IDLE.ordinal()] = row.idle() * Normal._1000 / USER_HZ;
            ticks[i][CentralProcessor.TickType.IOWAIT.ordinal()] = row.ioWait() * Normal._1000 / USER_HZ;
            ticks[i][CentralProcessor.TickType.STEAL.ordinal()] = (row.idle_stolen_purr() + row.busy_stolen_purr())
                    / timebasePerMillis;
        }
        return ticks;
    }

    /**
     * Opens a CPU statistics session that samples AIX perfstat counters without using cached snapshots.
     *
     * @return a new, open CPU statistics session
     */
    @Override
    public CpuStats createStatsSession() {
        return new QueryingCpuStats() {

            /**
             * Reads system-wide CPU ticks from the native perfstat CPU totals.
             *
             * @return cumulative CPU ticks by tick type, in milliseconds
             */
            @Override
            protected long[] querySystemCpuLoadTicks() {
                return systemTicks(PerfstatCpu.queryCpuTotal());
            }

            /**
             * Reads native perfstat ticks for each logical processor.
             *
             * @return cumulative ticks in milliseconds, indexed by logical processor and tick type
             */
            @Override
            protected long[][] queryProcessorCpuLoadTicks() {
                return processorTicks(PerfstatBuffer.queryCpuRows());
            }

            /**
             * Reads the system-wide context switch counter from a fresh perfstat sample.
             *
             * @return the cumulative context switch count, or {@code 0} if unavailable
             */
            @Override
            protected long queryContextSwitches() {
                return PerfstatCpu.queryCpuTotal().pswitch;
            }

            /**
             * Reads the device and software interrupt counters from a fresh perfstat sample.
             *
             * @return the sum of the two interrupt counters
             */
            @Override
            protected long queryInterrupts() {
                perfstat_cpu_total_t cpu = PerfstatCpu.queryCpuTotal();
                return cpu.devintrs + cpu.softintrs;
            }

        };
    }

}
