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
package org.miaixz.bus.health.unix.solaris.hardware;

import java.util.*;
import java.util.regex.Matcher;

import com.sun.jna.platform.unix.solaris.LibKstat.Kstat;

import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Tuple;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.CentralProcessor;
import org.miaixz.bus.health.builtin.hardware.CpuStats;
import org.miaixz.bus.health.builtin.hardware.common.AbstractCentralProcessor;
import org.miaixz.bus.health.unix.shared.jna.SolarisLibc;
import org.miaixz.bus.health.unix.solaris.KstatKit;
import org.miaixz.bus.health.unix.solaris.KstatKit.KstatChain;
import org.miaixz.bus.health.unix.solaris.software.SolarisOperatingSystem;
import org.miaixz.bus.logger.Logger;

/**
 * A CPU
 *
 * @author Kimi Liu
 */
@ThreadSafe
final class SolarisCentralProcessor extends AbstractCentralProcessor {

    /**
     * Matches cache properties printed by {@code prtpicl}; SPARC uses decimal values and x86 uses hexadecimal values.
     */
    private static final java.util.regex.Pattern PICL_CACHE_PROPERTY = java.util.regex.Pattern
            .compile("\\s*:l(\\d)-([id]?)cache-(size|line-size|associativity)\\s+(0x\\p{XDigit}+|\\d+)\\s*");

    /**
     * The KSTAT_SYSTEM_CPU constant.
     */
    private static final String KSTAT_SYSTEM_CPU = "kstat:/system/cpu/";

    /**
     * The INFO constant.
     */
    private static final String INFO = "/info";

    /**
     * The SYS constant.
     */
    private static final String SYS = "/sys";

    /**
     * The KSTAT_PM_CPU constant.
     */
    private static final String KSTAT_PM_CPU = "kstat:/pm/cpu/";

    /**
     * The PSTATE constant.
     */
    private static final String PSTATE = "/pstate";

    /**
     * The CPU_INFO constant.
     */
    private static final String CPU_INFO = "cpu_info";

    /**
     * Queries the processor id2.
     *
     * @param cpu64bit the cpu64bit
     * @return the query processor id2 result
     */
    private static CentralProcessor.ProcessorIdentifier queryProcessorId2(boolean cpu64bit) {
        List<Object[]> list = KstatKit.queryKstat2List(
                KSTAT_SYSTEM_CPU,
                INFO,
                "vendor_id",
                "brand",
                "family",
                "model",
                "stepping",
                "clock_MHz");
        Object[] results = list.isEmpty() ? new Object[6] : list.get(0);

        String cpuVendor = results[0] == null ? Normal.EMPTY : (String) results[0];
        String cpuName = results[1] == null ? Normal.EMPTY : (String) results[1];
        String cpuFamily = results[2] == null ? Normal.EMPTY : results[2].toString();
        String cpuModel = results[3] == null ? Normal.EMPTY : results[3].toString();
        String cpuStepping = results[4] == null ? Normal.EMPTY : results[4].toString();
        long cpuFreq = results[5] == null ? 0L : (long) results[5] * 1_000_000L;

        String processorID = getProcessorID(cpuStepping, cpuModel, cpuFamily);
        return new CentralProcessor.ProcessorIdentifier(cpuVendor, cpuName, cpuFamily, cpuModel, cpuStepping,
                processorID, cpu64bit, cpuFreq);
    }

    /**
     * Returns the init processor counts2 result.
     *
     * @param numaNodeMap the numa node map
     * @return the init processor counts2 result
     */
    private static List<CentralProcessor.LogicalProcessor> initProcessorCounts2(Map<Integer, Integer> numaNodeMap) {
        List<CentralProcessor.LogicalProcessor> logProcs = new ArrayList<>();

        List<Object[]> results = KstatKit.queryKstat2List(KSTAT_SYSTEM_CPU, INFO, "chip_id", "core_id");
        for (Object[] result : results) {
            int procId = logProcs.size();
            long chipId = result[0] == null ? 0L : (long) result[0];
            long coreId = result[1] == null ? 0L : (long) result[1];
            CentralProcessor.LogicalProcessor logProc = new CentralProcessor.LogicalProcessor(procId, (int) coreId,
                    (int) chipId, numaNodeMap.getOrDefault(procId, 0));
            logProcs.add(logProc);
        }
        if (logProcs.isEmpty()) {
            logProcs.add(new CentralProcessor.LogicalProcessor(0, 0, 0));
        }
        return logProcs;
    }

    /**
     * Returns the map numa nodes result.
     *
     * @return the map numa nodes result
     */
    private static Map<Integer, Integer> mapNumaNodes() {
        // Get numa node info from lgrpinfo
        Map<Integer, Integer> numaNodeMap = new HashMap<>();
        int lgroup = 0;
        for (String line : Executor.runNative("lgrpinfo -c leaves")) {
            // Format:
            // lgroup 0 (root):
            // CPUs: 0 1
            // CPUs: 0-7
            // CPUs: 0-3 6 7 12 13
            // CPU: 0
            // CPU: 1
            if (line.startsWith("lgroup")) {
                lgroup = Parsing.getFirstIntValue(line);
            } else if (line.contains("CPUs:") || line.contains("CPU:")) {
                for (Integer cpu : Parsing.parseHyphenatedIntList(line.split(Symbol.COLON)[1])) {
                    numaNodeMap.put(cpu, lgroup);
                }
            }
        }
        return numaNodeMap;
    }

    /**
     * Parses distinct processor caches from {@code prtpicl -v -c cpu} output.
     *
     * @param prtpicl the command output
     * @return the processor caches ordered by level and type
     */
    static List<CentralProcessor.ProcessorCache> parsePiclCaches(List<String> prtpicl) {
        Set<CentralProcessor.ProcessorCache> caches = new HashSet<>();
        Map<String, long[]> nodeCaches = new HashMap<>();
        for (String line : prtpicl) {
            Matcher matcher = PICL_CACHE_PROPERTY.matcher(line);
            if (matcher.matches()) {
                long[] values = nodeCaches.computeIfAbsent(
                        matcher.group(Normal._1) + matcher.group(Normal._2),
                        key -> new long[Normal._3]);
                long value = Parsing.parseLastLong(matcher.group(Normal._4), Normal._0);
                switch (matcher.group(Normal._3)) {
                    case "size":
                        values[Normal._0] = value;
                        break;

                    case "line-size":
                        values[Normal._1] = value;
                        break;

                    default:
                        values[Normal._2] = value;
                        break;
                }
            } else if (!line.trim().startsWith(Symbol.COLON)) {
                addPiclCaches(nodeCaches, caches);
            }
        }
        addPiclCaches(nodeCaches, caches);
        return orderedProcCaches(caches);
    }

    /**
     * Converts one CPU node's cache properties into processor cache entries.
     *
     * @param nodeCaches the cache properties keyed by level and type
     * @param caches     the destination cache set
     */
    private static void addPiclCaches(Map<String, long[]> nodeCaches, Set<CentralProcessor.ProcessorCache> caches) {
        for (Map.Entry<String, long[]> entry : nodeCaches.entrySet()) {
            long[] values = entry.getValue();
            if (values[Normal._0] > Normal._0) {
                String key = entry.getKey();
                CentralProcessor.ProcessorCache.Type type = CentralProcessor.ProcessorCache.Type.UNIFIED;
                if (key.endsWith("i")) {
                    type = CentralProcessor.ProcessorCache.Type.INSTRUCTION;
                } else if (key.endsWith("d")) {
                    type = CentralProcessor.ProcessorCache.Type.DATA;
                }
                caches.add(
                        new CentralProcessor.ProcessorCache(key.charAt(Normal._0) - Symbol.C_ZERO,
                                (int) values[Normal._2], (int) values[Normal._1], values[Normal._0], type));
            }
        }
        nodeCaches.clear();
    }

    /**
     * Queries the current freq2.
     *
     * @param processorCount the processor count
     * @return the query current freq2 result
     */
    private static long[] queryCurrentFreq2(int processorCount) {
        long[] freqs = new long[processorCount];
        Arrays.fill(freqs, -1);

        List<Object[]> results = KstatKit.queryKstat2List(KSTAT_SYSTEM_CPU, INFO, "current_clock_Hz");
        int cpu = -1;
        for (Object[] result : results) {
            if (++cpu >= freqs.length) {
                break;
            }
            freqs[cpu] = result[0] == null ? -1L : (long) result[0];
        }
        return freqs;
    }

    /**
     * Queries the max freq2.
     *
     * @return the query max freq2 result
     */
    private static long queryMaxFreq2() {
        long max = -1L;
        List<Object[]> results = KstatKit.queryKstat2List(KSTAT_PM_CPU, PSTATE, "supported_frequencies");
        for (Object[] result : results) {
            for (long freq : result[0] == null ? Normal.EMPTY_LONG_ARRAY : (long[]) result[0]) {
                if (freq > max) {
                    max = freq;
                }
            }
        }
        return max;
    }

    /**
     * Queries the processor cpu load ticks2.
     *
     * @param processorCount the processor count
     * @return the query processor cpu load ticks2 result
     */
    private static long[][] queryProcessorCpuLoadTicks2(int processorCount) {
        long[][] ticks = new long[processorCount][CentralProcessor.TickType.values().length];
        List<Object[]> results = KstatKit
                .queryKstat2List(KSTAT_SYSTEM_CPU, SYS, "cpu_ticks_idle", "cpu_ticks_kernel", "cpu_ticks_user");
        int cpu = -1;
        for (Object[] result : results) {
            if (++cpu >= ticks.length) {
                break;
            }
            ticks[cpu][CentralProcessor.TickType.IDLE.getIndex()] = result[0] == null ? 0L : (long) result[0];
            ticks[cpu][CentralProcessor.TickType.SYSTEM.getIndex()] = result[1] == null ? 0L : (long) result[1];
            ticks[cpu][CentralProcessor.TickType.USER.getIndex()] = result[2] == null ? 0L : (long) result[2];
        }
        return ticks;
    }

    /**
     * Fetches the ProcessorID by encoding the stepping, model, family, and feature flags.
     *
     * @param stepping The stepping
     * @param model    The model
     * @param family   The family
     * @return The Processor ID string
     */
    private static String getProcessorID(String stepping, String model, String family) {
        List<String> isainfo = Executor.runNative("isainfo -v");
        StringBuilder flags = new StringBuilder();
        for (String line : isainfo) {
            if (line.startsWith("32-bit")) {
                break;
            } else if (!line.startsWith("64-bit")) {
                flags.append(Symbol.C_SPACE).append(line.trim());
            }
        }
        return createProcessorID(
                stepping,
                model,
                family,
                Pattern.SPACES_PATTERN.split(StringKit.toLowerCase(flags.toString())));
    }

    /**
     * Queries the context switches2.
     *
     * @return the query context switches2 result
     */
    private static long queryContextSwitches2() {
        long swtch = 0;
        List<Object[]> results = KstatKit.queryKstat2List(KSTAT_SYSTEM_CPU, SYS, "pswitch", "inv_swtch");
        for (Object[] result : results) {
            swtch += result[0] == null ? 0L : (long) result[0];
            swtch += result[1] == null ? 0L : (long) result[1];
        }
        return swtch;
    }

    /**
     * Queries the interrupts2.
     *
     * @return the query interrupts2 result
     */
    private static long queryInterrupts2() {
        long intr = 0;
        List<Object[]> results = KstatKit.queryKstat2List(KSTAT_SYSTEM_CPU, SYS, "intr");
        for (Object[] result : results) {
            intr += result[0] == null ? 0L : (long) result[0];
        }
        return intr;
    }

    /**
     * Queries the processor id.
     *
     * @return the query processor id result
     */
    @Override
    protected CentralProcessor.ProcessorIdentifier queryProcessorId() {
        boolean cpu64bit = "64".equals(Executor.getFirstAnswer("isainfo -b").trim());
        if (SolarisOperatingSystem.HAS_KSTAT2) {
            // Use Kstat2 implementation
            return queryProcessorId2(cpu64bit);
        }
        String cpuVendor = Normal.EMPTY;
        String cpuName = Normal.EMPTY;
        String cpuFamily = Normal.EMPTY;
        String cpuModel = Normal.EMPTY;
        String cpuStepping = Normal.EMPTY;
        long cpuFreq = 0L;

        // Get first result
        try (KstatChain kc = KstatKit.openChain()) {
            Kstat ksp = kc.lookup(CPU_INFO, -1, null);
            // Set values
            if (ksp != null && kc.read(ksp)) {
                cpuVendor = KstatKit.dataLookupString(ksp, "vendor_id");
                cpuName = KstatKit.dataLookupString(ksp, "brand");
                cpuFamily = KstatKit.dataLookupString(ksp, "family");
                cpuModel = KstatKit.dataLookupString(ksp, "model");
                cpuStepping = KstatKit.dataLookupString(ksp, "stepping");
                cpuFreq = KstatKit.dataLookupLong(ksp, "clock_MHz") * 1_000_000L;
            }
        }
        String processorID = getProcessorID(cpuStepping, cpuModel, cpuFamily);

        return new CentralProcessor.ProcessorIdentifier(cpuVendor, cpuName, cpuFamily, cpuModel, cpuStepping,
                processorID, cpu64bit, cpuFreq);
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
        int retval = SolarisLibc.INSTANCE.getloadavg(average, nelem);
        if (retval < nelem) {
            for (int i = Math.max(retval, 0); i < average.length; i++) {
                average[i] = -1d;
            }
        }
        return average;
    }

    /**
     * Returns the init processor counts result.
     *
     * @return the init processor counts result
     */
    @Override
    protected Tuple initProcessorCounts() {
        List<CentralProcessor.LogicalProcessor> logProcs;
        Map<Integer, Integer> numaNodeMap = mapNumaNodes();
        if (SolarisOperatingSystem.HAS_KSTAT2) {
            // Use Kstat2 implementation
            logProcs = initProcessorCounts2(numaNodeMap);
        } else {
            logProcs = new ArrayList<>();
            try (KstatChain kc = KstatKit.openChain()) {
                List<Kstat> kstats = kc.lookupAll(CPU_INFO, -1, null);

                for (Kstat ksp : kstats) {
                    if (ksp != null && kc.read(ksp)) {
                        int procId = logProcs.size(); // 0-indexed
                        String chipId = KstatKit.dataLookupString(ksp, "chip_id");
                        String coreId = KstatKit.dataLookupString(ksp, "core_id");
                        CentralProcessor.LogicalProcessor logProc = new CentralProcessor.LogicalProcessor(procId,
                                Parsing.parseIntOrDefault(coreId, 0), Parsing.parseIntOrDefault(chipId, 0),
                                numaNodeMap.getOrDefault(procId, 0));
                        logProcs.add(logProc);
                    }
                }
            }
        }
        if (logProcs.isEmpty()) {
            logProcs.add(new CentralProcessor.LogicalProcessor(0, 0, 0));
        }
        List<CentralProcessor.ProcessorCache> caches = parsePiclCaches(
                Executor.runNative("/usr/sbin/prtpicl -v -c cpu"));
        Map<Integer, String> dmesg = new HashMap<>();
        // Jan 9 14:04:28 solaris unix: [ID 950921 kern.info] cpu0: Intel(r) Celeron(r)
        // CPU J3455 @ 1.50GHz
        // but NOT: Jan 9 14:04:28 solaris unix: [ID 950921 kern.info] cpu0: x86 (chipid
        // 0x0 GenuineIntel 506C9 family 6 model 92 step 9 clock 1500 MHz)
        java.util.regex.Pattern p = java.util.regex.Pattern.compile(".* cpu(\\\\d+): ((ARM|AMD|Intel).+)");
        for (String s : Executor.runNative("dmesg")) {
            Matcher m = p.matcher(s);
            if (m.matches()) {
                int coreId = Parsing.parseIntOrDefault(m.group(1), 0);
                dmesg.put(coreId, m.group(2).trim());
            }
        }
        List<String> featureFlags = Executor.runNative("isainfo -x");
        return new Tuple(logProcs, dmesg.isEmpty() ? null : createProcListFromDmesg(logProcs, dmesg), caches,
                featureFlags);
    }

    /**
     * Queries the system cpu load ticks.
     *
     * @return the query system cpu load ticks result
     */
    @Override
    public long[] querySystemCpuLoadTicks() {
        return averageTicks(getProcessorCpuLoadTicks());
    }

    /**
     * Averages per-processor ticks into system-wide ticks.
     *
     * @param procTicks the per-processor samples
     * @return the system-wide ticks
     */
    private static long[] averageTicks(long[][] procTicks) {
        long[] ticks = new long[CentralProcessor.TickType.values().length];
        // Average processor ticks
        if (procTicks.length == Normal._0) {
            return ticks;
        }
        for (int i = 0; i < ticks.length; i++) {
            for (long[] procTick : procTicks) {
                ticks[i] += procTick[i];
            }
            ticks[i] /= procTicks.length;
        }
        return ticks;
    }

    /**
     * Queries the current freq.
     *
     * @return the query current freq result
     */
    @Override
    public long[] queryCurrentFreq() {
        if (SolarisOperatingSystem.HAS_KSTAT2) {
            // Use Kstat2 implementation
            return queryCurrentFreq2(getLogicalProcessorCount());
        }
        long[] freqs = new long[getLogicalProcessorCount()];
        Arrays.fill(freqs, -1);
        int cpu = Normal.__1;
        try (KstatChain kc = KstatKit.openChain()) {
            for (Kstat ksp : kc.lookupAll(CPU_INFO, Normal.__1, null)) {
                if (++cpu >= freqs.length) {
                    break;
                }
                if (kc.read(ksp)) {
                    freqs[cpu] = KstatKit.dataLookupLong(ksp, "current_clock_Hz");
                }
            }
        }
        return freqs;
    }

    /**
     * Queries the max freq.
     *
     * @return the query max freq result
     */
    @Override
    public long queryMaxFreq() {
        if (SolarisOperatingSystem.HAS_KSTAT2) {
            // Use Kstat2 implementation
            return queryMaxFreq2();
        }
        long max = -1L;
        try (KstatChain kc = KstatKit.openChain()) {
            for (Kstat ksp : kc.lookupAll(CPU_INFO, Normal.__1, null)) {
                if (kc.read(ksp)) {
                    String suppFreq = KstatKit.dataLookupString(ksp, "supported_frequencies_Hz");
                    if (!suppFreq.isEmpty()) {
                        for (String s : suppFreq.split(Symbol.COLON)) {
                            long freq = Parsing.parseLongOrDefault(s, -1L);
                            if (max < freq) {
                                max = freq;
                            }
                        }
                    }
                }
            }
        }
        return max;
    }

    /**
     * Opens a CPU statistics session that samples Solaris kernel counters directly.
     *
     * @return a new, open CPU statistics session
     */
    @Override
    public CpuStats createStatsSession() {
        return new QueryingCpuStats() {

            /**
             * Reads per-processor ticks and averages them across the logical processors.
             *
             * @return the average cumulative Solaris kernel ticks by tick type
             */
            @Override
            protected long[] querySystemCpuLoadTicks() {
                return averageTicks(queryProcessorCpuLoadTicks());
            }

        };
    }

    /**
     * Queries the processor cpu load ticks.
     *
     * @return the query processor cpu load ticks result
     */
    @Override
    public long[][] queryProcessorCpuLoadTicks() {
        if (SolarisOperatingSystem.HAS_KSTAT2) {
            // Use Kstat2 implementation
            return queryProcessorCpuLoadTicks2(getLogicalProcessorCount());
        }
        long[][] ticks = new long[getLogicalProcessorCount()][CentralProcessor.TickType.values().length];
        int cpu = -1;
        try (KstatChain kc = KstatKit.openChain()) {
            for (Kstat ksp : kc.lookupAll("cpu", -1, "sys")) {
                // This is a new CPU
                if (++cpu >= ticks.length) {
                    // Shouldn't happen
                    break;
                }
                if (kc.read(ksp)) {
                    ticks[cpu][CentralProcessor.TickType.IDLE.getIndex()] = KstatKit
                            .dataLookupLong(ksp, "cpu_ticks_idle");
                    ticks[cpu][CentralProcessor.TickType.SYSTEM.getIndex()] = KstatKit
                            .dataLookupLong(ksp, "cpu_ticks_kernel");
                    ticks[cpu][CentralProcessor.TickType.USER.getIndex()] = KstatKit
                            .dataLookupLong(ksp, "cpu_ticks_user");
                }
            }
        }
        return ticks;
    }

    /**
     * Queries the context switches.
     *
     * @return the query context switches result
     */
    @Override
    public long queryContextSwitches() {
        if (SolarisOperatingSystem.HAS_KSTAT2) {
            // Use Kstat2 implementation
            return queryContextSwitches2();
        }
        long[] switches = sumCpuSys("pswitch", "inv_swtch");
        return switches[Normal._0] + switches[Normal._1];
    }

    /**
     * Queries the interrupts.
     *
     * @return the query interrupts result
     */
    @Override
    public long queryInterrupts() {
        if (SolarisOperatingSystem.HAS_KSTAT2) {
            // Use Kstat2 implementation
            return queryInterrupts2();
        }
        return sumCpuSys("intr")[Normal._0];
    }

    /**
     * Sums the named statistics from each processor's native system counters.
     *
     * @param names the kstat counter names
     * @return totals in the requested order
     */
    private static long[] sumCpuSys(String... names) {
        long[] totals = new long[names.length];
        try (KstatChain chain = KstatKit.openChain()) {
            for (Kstat entry : chain.lookupAll("cpu", Normal.__1, "sys")) {
                if (chain.read(entry)) {
                    for (int i = Normal._0; i < names.length; i++) {
                        totals[i] += KstatKit.dataLookupLong(entry, names[i]);
                    }
                }
            }
        } catch (IllegalStateException e) {
            Logger.debug(
                    false,
                    "Health",
                    "Failed to open the kstat chain for {}: {}",
                    Arrays.toString(names),
                    e.getMessage());
        }
        return totals;
    }

}
