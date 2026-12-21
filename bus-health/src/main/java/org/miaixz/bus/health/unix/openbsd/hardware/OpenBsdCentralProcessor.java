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

import java.util.*;
import java.util.regex.Matcher;

import com.sun.jna.Memory;
import com.sun.jna.Native;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.lang.tuple.Triplet;
import org.miaixz.bus.core.lang.tuple.Tuple;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.CentralProcessor;
import org.miaixz.bus.health.builtin.hardware.CpuStats;
import org.miaixz.bus.health.builtin.hardware.common.AbstractCentralProcessor;
import org.miaixz.bus.health.unix.bsd.Vmstat;
import org.miaixz.bus.health.unix.openbsd.OpenBsdSysctlKit;
import org.miaixz.bus.health.unix.shared.jna.OpenBsdLibc;

/**
 * OpenBSD Central Processor implementation
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class OpenBsdCentralProcessor extends AbstractCentralProcessor {

    /**
     * The DMESG_CPU constant.
     */
    private static final java.util.regex.Pattern DMESG_CPU = java.util.regex.Pattern
            .compile("cpu(\\d+): smt (\\d+), core (\\d+), package (\\d+)");

    /**
     * The vmStats value.
     */
    private final SupplierX<Pair<Long, Long>> vmStats = Memoizer
            .memoize(OpenBsdCentralProcessor::queryVmStats, Memoizer.defaultExpiration());

    /**
     * Creates a new OpenBsdCentralProcessor instance.
     */
    public OpenBsdCentralProcessor() {
        // No initialization required.
    }

    /**
     * Queries the vm stats.
     *
     * @return the query vm stats result
     */
    private static Pair<Long, Long> queryVmStats() {
        return parseVmStats(Vmstat.querySummary());
    }

    /**
     * Extracts context switches and interrupts from a virtual-memory summary.
     *
     * @param vmstat the summary lines
     * @return the context switches and interrupts
     */
    private static Pair<Long, Long> parseVmStats(List<String> vmstat) {
        long contextSwitches = 0L;
        long interrupts = 0L;
        for (String line : vmstat) {
            if (line.endsWith("cpu context switches")) {
                contextSwitches = Parsing.parseLongOrDefault(line.trim().split("\\s+")[0], 0L);
            } else if (line.endsWith("interrupts")) {
                interrupts = Parsing.parseLongOrDefault(line.trim().split("\\s+")[0], 0L);
            }
        }
        return Pair.of(contextSwitches, interrupts);
    }

    /**
     * Opens a CPU statistics session that uses a fresh {@code vmstat -s} summary for event counts.
     *
     * @return a new, open CPU statistics session
     */
    @Override
    public CpuStats createStatsSession() {
        return new QueryingCpuStats() {

            /**
             * Reads the context switch count from a fresh {@code vmstat -s} summary.
             *
             * @return the cumulative context switch count, or {@code 0} if unavailable
             */
            @Override
            protected long queryContextSwitches() {
                return parseVmStats(Vmstat.queryFreshSummary()).getLeft();
            }

            /**
             * Reads the interrupt count from a fresh {@code vmstat -s} summary.
             *
             * @return the cumulative interrupt count, or {@code 0} if unavailable
             */
            @Override
            protected long queryInterrupts() {
                return parseVmStats(Vmstat.queryFreshSummary()).getRight();
            }

        };
    }

    /**
     * Parse memory buffer returned from sysctl kern.cptime or kern.cptime2 to an array of 5 or 6 longs depending on
     * version.
     * <p>
     * Versions 6.4 and later have a 6-element array while earlier versions have only 5 elements. Additionally
     * kern.cptime uses a native-sized long (32- or 64-bit) value while kern.cptime2 is always a 64-bit value.
     *
     * @param m          A buffer containing the array.
     * @param force64bit True if the buffer is filled with 64-bit longs, false if native long sized values
     * @return The array
     */
    private static long[] cpTimeToTicks(Memory m, boolean force64bit) {
        long longBytes = force64bit ? 8L : Native.LONG_SIZE;
        int arraySize = m == null ? 0 : (int) (m.size() / longBytes);
        if (force64bit && m != null) {
            return m.getLongArray(0, arraySize);
        }
        long[] ticks = new long[arraySize];
        for (int i = 0; i < arraySize; i++) {
            ticks[i] = m.getNativeLong(i * longBytes).longValue();
        }
        return ticks;
    }

    /**
     * Queries the processor id.
     *
     * @return the query processor id result
     */
    @Override
    protected CentralProcessor.ProcessorIdentifier queryProcessorId() {
        String cpuVendor = OpenBsdSysctlKit.sysctl("machdep.cpuvendor", Normal.EMPTY);
        int[] mib = new int[2];
        mib[0] = OpenBsdLibc.CTL_HW;
        mib[1] = OpenBsdLibc.HW_MODEL;
        String cpuName = OpenBsdSysctlKit.sysctl(mib, Normal.EMPTY);
        // CPUID: first 32 bits is cpufeature, last 32 bits is cpuid
        int cpuid = Parsing.hexStringToInt(OpenBsdSysctlKit.sysctl("machdep.cpuid", Normal.EMPTY), 0);
        int cpufeature = Parsing.hexStringToInt(OpenBsdSysctlKit.sysctl("machdep.cpufeature", Normal.EMPTY), 0);
        Triplet<Integer, Integer, Integer> cpu = cpuidToFamilyModelStepping(cpuid);
        String cpuFamily = cpu.getLeft().toString();
        String cpuModel = cpu.getMiddle().toString();
        String cpuStepping = cpu.getRight().toString();
        long cpuFreq = Parsing.parseHertz(cpuName);
        if (cpuFreq < 0) {
            cpuFreq = queryMaxFreq();
        }
        mib[1] = OpenBsdLibc.HW_MACHINE;
        String machine = OpenBsdSysctlKit.sysctl(mib, Normal.EMPTY);
        boolean cpu64bit = machine != null && machine.contains("64")
                || Executor.getFirstAnswer("uname -m").trim().contains("64");
        String processorID = String.format(Locale.ROOT, "%08x%08x", cpufeature, cpuid);

        return new CentralProcessor.ProcessorIdentifier(cpuVendor, cpuName, cpuFamily, cpuModel, cpuStepping,
                processorID, cpu64bit, cpuFreq);
    }

    /**
     * Queries the current freq.
     *
     * @return the query current freq result
     */
    @Override
    protected long[] queryCurrentFreq() {
        long[] freq = new long[1];
        int[] mib = new int[2];
        mib[0] = OpenBsdLibc.CTL_HW;
        mib[1] = OpenBsdLibc.HW_CPUSPEED;
        freq[0] = OpenBsdSysctlKit.sysctl(mib, 0) * 1_000_000L;
        return freq;
    }

    /**
     * Get number of context switches
     *
     * @return The context switches
     */
    @Override
    protected long queryContextSwitches() {
        return vmStats.get().getLeft();
    }

    /**
     * Get number of interrupts
     *
     * @return The interrupts
     */
    @Override
    protected long queryInterrupts() {
        return vmStats.get().getRight();
    }

    /**
     * Returns the init processor counts result.
     *
     * @return the init processor counts result
     */
    @Override
    protected Tuple initProcessorCounts() {
        // Iterate dmesg, look for lines:
        // cpu0: smt 0, core 0, package 0
        // cpu1: smt 0, core 1, package 0
        Map<Integer, Integer> coreMap = new HashMap<>();
        Map<Integer, Integer> packageMap = new HashMap<>();
        for (String line : Executor.runNative("dmesg")) {
            Matcher m = DMESG_CPU.matcher(line);
            if (m.matches()) {
                int cpu = Parsing.parseIntOrDefault(m.group(1), 0);
                coreMap.put(cpu, Parsing.parseIntOrDefault(m.group(3), 0));
                packageMap.put(cpu, Parsing.parseIntOrDefault(m.group(4), 0));
            }
        }
        // native call seems to fail here, use fallback
        int logicalProcessorCount = OpenBsdSysctlKit.sysctl("hw.ncpuonline", 1);
        // If we found more procs in dmesg, update
        if (logicalProcessorCount < coreMap.keySet().size()) {
            logicalProcessorCount = coreMap.keySet().size();
        }
        List<CentralProcessor.LogicalProcessor> logProcs = new ArrayList<>(logicalProcessorCount);
        for (int i = 0; i < logicalProcessorCount; i++) {
            logProcs.add(
                    new CentralProcessor.LogicalProcessor(i, coreMap.getOrDefault(i, 0),
                            packageMap.getOrDefault(i, 0)));
        }
        Map<Integer, String> cpuMap = new HashMap<>();
        // cpu0 at mainbus0 mpidr 0: ARM Cortex-A7 r0p5
        // but NOT: cpu0 at mainbus0: apid 0 (boot processor)
        // cpu0: AMD GX-412TC SOC, 998.28 MHz, 16-30-01
        // cpu0: AMD EPYC 7313P 16-Core Processor, 2994.74 MHz, 19-01-01
        // cpu0: Intel(R) Celeron(R) N4000 CPU @ 1.10GHz, 2491.67 MHz, 06-7a-01
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("cpu(\\d+).*: ((ARM|AMD|Intel|Apple).+)");

        Set<CentralProcessor.ProcessorCache> caches = new HashSet<>();
        // cpu0: 48KB 64b/line 12-way D-cache, 32KB 64b/line 8-way I-cache,
        // ... 1MB 64b/line 10-way L2 cache, 24MB 64b/line 12-way L3 cache
        // cpu0: 32KB 64b/line 8-way D-cache, 64KB 64b/line 4-way I-cache,
        // ... 512KB 64b/line 8-way L2 cache, 4MB 64b/line 16-way L3 cache
        // cpu0: 32KB 64b/line 2-way I-cache, 32KB 64b/line 8-way D-cache,
        // ... 2MB 64b/line 16-way L2 cache
        // cpu0: 32KB 64b/line 8-way I-cache, 32KB 64b/line 8-way D-cache,
        // ... 512KB 64b/line 8-way L2 cache
        // cpu0: 256KB 64b/line disabled L2 cache
        // cpu0: 1MB 64b/line 16-way L2 cache
        // --- Mac M1 example ---
        // shows different for icestorm/firestrorm and multiple lines for L1 vs. L2
        // cpu0 at mainbus0 mpidr 0: Apple Icestorm Pro r2p0
        // cpu0: 128KB 64b/line 8-way L1 VIPT I-cache, 64KB 64b/line 8-way L1 D-cache
        // cpu0: 4096KB 128b/line 16-way L2 cache
        // cpu2 at mainbus0 mpidr 10100: Apple Firestorm Pro r2p0
        // cpu2: 192KB 64b/line 6-way L1 VIPT I-cache, 128KB 64b/line 8-way L1 D-cache
        // cpu2: 12288KB 128b/line 12-way L2 cache
        // --- BIG:little example ---
        // shows different for A53/A72 and multiple lines for L1 vs. L2
        // cpu0 at mainbus0 mpidr 0: ARM Cortex-A53 r0p4
        // cpu0: 32KB 64b/line 2-way L1 VIPT I-cache, 32KB 64b/line 4-way L1 D-cache
        // cpu0: 512KB 64b/line 16-way L2 cache
        // cpu4 at mainbus0 mpidr 100: ARM Cortex-A72 r0p2
        // cpu4: 48KB 64b/line 3-way L1 PIPT I-cache, 32KB 64b/line 2-way L1 D-cache
        // cpu4: 1024KB 64b/line 16-way L2 cache
        java.util.regex.Pattern q = java.util.regex.Pattern.compile("cpu(\\d+).*: (.+(I-|D-|L\\d+\\s)cache)");
        Set<String> featureFlags = new LinkedHashSet<>();
        for (String s : Executor.runNative("dmesg")) {
            Matcher m = p.matcher(s);
            if (m.matches()) {
                int coreId = Parsing.parseIntOrDefault(m.group(1), 0);
                cpuMap.put(coreId, m.group(2).trim());
            } else {
                Matcher n = q.matcher(s);
                if (n.matches()) {
                    for (String cacheStr : n.group(2).split(Symbol.COMMA)) {
                        CentralProcessor.ProcessorCache cache = parseCacheStr(cacheStr);
                        if (cache != null) {
                            caches.add(cache);
                        }
                    }
                }
            }
            if (s.startsWith("cpu")) {
                String[] ss = s.trim().split(": ");
                if (ss.length == 2 && ss[1].split(Symbol.COMMA).length > 3) {
                    featureFlags.add(ss[1]);
                }
            }
        }
        List<CentralProcessor.PhysicalProcessor> physProcs = cpuMap.isEmpty() ? null
                : createProcListFromDmesg(logProcs, cpuMap);
        return new Tuple(logProcs, physProcs, orderedProcCaches(caches), new ArrayList<>(featureFlags));
    }

    /**
     * Parses the cache str.
     *
     * @param cacheStr the cache str
     * @return the parse cache str result
     */
    private CentralProcessor.ProcessorCache parseCacheStr(String cacheStr) {
        String[] split = Pattern.SPACES_PATTERN.split(cacheStr.trim());
        if (split.length > 3) {
            switch (split[split.length - 1]) {
                case "I-cache":
                    return new CentralProcessor.ProcessorCache(1, Parsing.getFirstIntValue(split[2]),
                            Parsing.getFirstIntValue(split[1]), Parsing.parseDecimalMemorySizeToBinary(split[0]),
                            CentralProcessor.ProcessorCache.Type.INSTRUCTION);

                case "D-cache":
                    return new CentralProcessor.ProcessorCache(1, Parsing.getFirstIntValue(split[2]),
                            Parsing.getFirstIntValue(split[1]), Parsing.parseDecimalMemorySizeToBinary(split[0]),
                            CentralProcessor.ProcessorCache.Type.DATA);

                default:
                    return new CentralProcessor.ProcessorCache(Parsing.getFirstIntValue(split[3]),
                            Parsing.getFirstIntValue(split[2]), Parsing.getFirstIntValue(split[1]),
                            Parsing.parseDecimalMemorySizeToBinary(split[0]),
                            CentralProcessor.ProcessorCache.Type.UNIFIED);
            }
        }
        return null;
    }

    /**
     * Get the system CPU load ticks
     *
     * @return The system CPU load ticks
     */
    @Override
    protected long[] querySystemCpuLoadTicks() {
        long[] ticks = new long[CentralProcessor.TickType.values().length];
        int[] mib = new int[2];
        mib[0] = OpenBsdLibc.CTL_KERN;
        mib[1] = OpenBsdLibc.KERN_CPTIME;
        try (Memory m = OpenBsdSysctlKit.sysctl(mib)) {
            // array of 5 or 6 native longs
            long[] cpuTicks = cpTimeToTicks(m, false);
            if (cpuTicks.length >= 5) {
                ticks[CentralProcessor.TickType.USER.getIndex()] = cpuTicks[OpenBsdLibc.CP_USER];
                ticks[CentralProcessor.TickType.NICE.getIndex()] = cpuTicks[OpenBsdLibc.CP_NICE];
                ticks[CentralProcessor.TickType.SYSTEM.getIndex()] = cpuTicks[OpenBsdLibc.CP_SYS];
                int offset = cpuTicks.length > 5 ? 1 : 0;
                ticks[CentralProcessor.TickType.IRQ.getIndex()] = cpuTicks[OpenBsdLibc.CP_INTR + offset];
                ticks[CentralProcessor.TickType.IDLE.getIndex()] = cpuTicks[OpenBsdLibc.CP_IDLE + offset];
            }
        }
        return ticks;
    }

    /**
     * Get the processor CPU load ticks
     *
     * @return The processor CPU load ticks
     */
    @Override
    protected long[][] queryProcessorCpuLoadTicks() {
        long[][] ticks = new long[getLogicalProcessorCount()][CentralProcessor.TickType.values().length];
        int[] mib = new int[3];
        mib[0] = OpenBsdLibc.CTL_KERN;
        mib[1] = OpenBsdLibc.KERN_CPTIME2;
        for (int cpu = 0; cpu < getLogicalProcessorCount(); cpu++) {
            mib[2] = cpu;
            try (Memory m = OpenBsdSysctlKit.sysctl(mib)) {
                // array of 5 or 6 longs
                long[] cpuTicks = cpTimeToTicks(m, true);
                if (cpuTicks.length >= 5) {
                    ticks[cpu][CentralProcessor.TickType.USER.getIndex()] = cpuTicks[OpenBsdLibc.CP_USER];
                    ticks[cpu][CentralProcessor.TickType.NICE.getIndex()] = cpuTicks[OpenBsdLibc.CP_NICE];
                    ticks[cpu][CentralProcessor.TickType.SYSTEM.getIndex()] = cpuTicks[OpenBsdLibc.CP_SYS];
                    int offset = cpuTicks.length > 5 ? 1 : 0;
                    ticks[cpu][CentralProcessor.TickType.IRQ.getIndex()] = cpuTicks[OpenBsdLibc.CP_INTR + offset];
                    ticks[cpu][CentralProcessor.TickType.IDLE.getIndex()] = cpuTicks[OpenBsdLibc.CP_IDLE + offset];
                }
            }
        }
        return ticks;
    }

    /**
     * Returns the system load average for the number of elements specified, up to 3, representing 1, 5, and 15 minutes.
     * The system load average is the sum of the number of runnable entities queued to the available processors and the
     * number of runnable entities running on the available processors averaged over a period of time. The way in which
     * the load average is calculated is operating system specific but is typically a damped time-dependent average. If
     * the load average is not available, a negative value is returned. This method is designed to provide a hint about
     * the system load and may be queried frequently.
     * <p>
     * The load average may be unavailable on some platforms (e.g., Windows) where it is expensive to implement this
     * method.
     *
     * @param nelem Number of elements to return.
     * @return an array of the system load averages for 1, 5, and 15 minutes with the size of the array specified by
     *         nelem; or negative values if not available.
     */
    @Override
    public double[] getSystemLoadAverage(int nelem) {
        if (nelem < 1 || nelem > 3) {
            throw new IllegalArgumentException("Must include from one to three elements.");
        }
        double[] average = new double[nelem];
        int retval = OpenBsdLibc.INSTANCE.getloadavg(average, nelem);
        if (retval < nelem) {
            Arrays.fill(average, -1d);
        }
        return average;
    }

}
