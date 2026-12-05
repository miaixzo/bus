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
package org.miaixz.bus.health.windows.hardware;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.*;
import com.sun.jna.platform.win32.COM.WbemcliUtil.WmiResult;
import com.sun.jna.platform.win32.PowrProf.POWER_INFORMATION_LEVEL;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.lang.tuple.Triplet;
import org.miaixz.bus.core.lang.tuple.Tuple;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.CentralProcessor;
import org.miaixz.bus.health.builtin.hardware.common.AbstractCentralProcessor;
import org.miaixz.bus.health.builtin.jna.Struct;
import org.miaixz.bus.health.windows.WmiKit;
import org.miaixz.bus.health.windows.driver.LogicalProcessorInformation;
import org.miaixz.bus.health.windows.driver.perfmon.LoadAverage;
import org.miaixz.bus.health.windows.driver.perfmon.ProcessorInformation;
import org.miaixz.bus.health.windows.driver.perfmon.ProcessorInformation.*;
import org.miaixz.bus.health.windows.driver.perfmon.SystemInformation;
import org.miaixz.bus.health.windows.driver.perfmon.SystemInformation.ContextSwitchProperty;
import org.miaixz.bus.health.windows.driver.wmi.Win32Processor;
import org.miaixz.bus.health.windows.driver.wmi.Win32Processor.ProcessorIdProperty;
import org.miaixz.bus.health.windows.jna.Kernel32;
import org.miaixz.bus.health.windows.jna.PowrProf;
import org.miaixz.bus.logger.Logger;

/**
 * A CPU, representing all of a system's processors. It may contain multiple individual Physical and Logical processors.
 *
 * @author Kimi Liu
 */
@ThreadSafe
final class WindowsCentralProcessor extends AbstractCentralProcessor {

    /**
     * Whether to use Processor counters rather than sum up Processor Information counters.
     */
    private static final boolean USE_LEGACY_SYSTEM_COUNTERS = Builder
            .get(Builder._WINDOWS_LEGACY_SYSTEM_COUNTERS, false);

    /**
     * Whether to match Task Manager by using the processor usage counters.
     */
    private static final boolean USE_CPU_USAGE_COUNTERS = VersionHelpers.IsWindows8OrGreater()
            && Builder.get(Builder._WINDOWS_CPU_USAGE_COUNTERS, false);

    /**
     * Whether to start a daemon thread to calculate load average.
     */
    private static final boolean USE_LOAD_AVERAGE = Builder.get(Builder._WINDOWS_LOADAVERAGE, false);

    static {
        if (USE_LOAD_AVERAGE) {
            LoadAverage.startDaemon();
        }
    }

    /**
     * This tick query is memoized to enforce a minimum elapsed time for determining the capacity base multiplier.
     */
    private final SupplierX<Pair<List<String>, Map<ProcessorUsageTickCountProperty, List<Long>>>> processorUsageCounters = USE_CPU_USAGE_COUNTERS
            ? Memoizer
                    .memoize(WindowsCentralProcessor::queryProcessorUsageCounters, TimeUnit.MILLISECONDS.toNanos(300L))
            : null;

    /**
     * Populated by initProcessorCounts called by the parent constructor.
     */
    private final AtomicReference<Map<ProcessorUsageTickCountProperty, List<Long>>> initialUsageCounters = new AtomicReference<>(
            USE_CPU_USAGE_COUNTERS ? processorUsageCounters.get().getRight() : null);

    /**
     * Maps NUMA node and processor identifiers to logical processor indexes.
     */
    private volatile Map<String, Integer> numaNodeProcToLogicalProcMap;

    /**
     * Multiplier that converts the processor usage counter base to elapsed clock ticks.
     */
    private Long usageBaseMultiplier = null;

    /**
     * Parses identifier string
     *
     * @param identifier the full identifier string
     * @param key        the key to retrieve
     * @return the string following id
     */
    private static String parseIdentifier(String identifier, String key) {
        String[] idSplit = Pattern.SPACES_PATTERN.split(identifier);
        boolean found = false;
        for (String s : idSplit) {
            // If key string found, return next value
            if (found) {
                return s;
            }
            found = s.equals(key);
        }
        // If key string not found, return empty string
        return Normal.EMPTY;
    }

    /**
     * Queries the processor usage counters.
     *
     * @return processor instance names and their usage counter samples
     */
    private static Pair<List<String>, Map<ProcessorUsageTickCountProperty, List<Long>>> queryProcessorUsageCounters() {
        return ProcessorInformation.queryProcessorCapacityCounters();
    }

    /**
     * Reports whether every counter list was read and holds at least {@code size} values.
     *
     * @param size  the number of processor instances to index
     * @param lists the counter lists to check
     * @return {@code true} if all lists are present and long enough
     */
    @SafeVarargs
    private static boolean hasAll(int size, List<Long>... lists) {
        for (List<Long> list : lists) {
            if (list == null || list.size() < size) {
                return false;
            }
        }
        return true;
    }

    /**
     * Enumerates a registry key's subkeys, yielding none rather than throwing if it cannot be read.
     *
     * @param path The key to enumerate.
     * @return The subkey names, or an empty array.
     */
    private static String[] registryGetKeys(String path) {
        try {
            return Advapi32Util.registryGetKeys(WinReg.HKEY_LOCAL_MACHINE, path);
        } catch (Win32Exception e) {
            Logger.debug(false, "Health", "Failed to enumerate registry key {}", path, e);
            return Normal.EMPTY_STRING_ARRAY;
        }
    }

    /**
     * Reads a registry string, yielding an empty string rather than throwing if it is absent.
     *
     * @param path      The key holding the value.
     * @param valueName The value to read.
     * @return The value, or an empty string.
     */
    private static String registryGetString(String path, String valueName) {
        try {
            return Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, path, valueName);
        } catch (Win32Exception e) {
            Logger.debug(false, "Health", "Failed to read registry string {} in {}", valueName, path, e);
            return Normal.EMPTY;
        }
    }

    /**
     * Reads a registry DWORD, yielding zero rather than throwing if it is absent.
     *
     * @param path      The key holding the value.
     * @param valueName The value to read.
     * @return The value, or zero.
     */
    private static long registryGetDword(String path, String valueName) {
        try {
            return Advapi32Util.registryGetIntValue(WinReg.HKEY_LOCAL_MACHINE, path, valueName);
        } catch (Win32Exception e) {
            Logger.debug(false, "Health", "Failed to read registry DWORD {} in {}", valueName, path, e);
            return 0L;
        }
    }

    /**
     * Returns whether the legacy system counter path should be used.
     *
     * @return true if the legacy system counter path should be used
     */
    protected boolean useLegacySystemCounters() {
        return USE_LEGACY_SYSTEM_COUNTERS;
    }

    /**
     * Initializes Class variables
     *
     * @return processor identity and capability information
     */
    @Override
    protected CentralProcessor.ProcessorIdentifier queryProcessorId() {
        String cpuVendor = Normal.EMPTY;
        String cpuName = Normal.EMPTY;
        String cpuIdentifier = Normal.EMPTY;
        String cpuFamily = Normal.EMPTY;
        String cpuModel = Normal.EMPTY;
        String cpuStepping = Normal.EMPTY;
        long cpuVendorFreq = 0L;
        String cpuRegistryPath = Normal.EMPTY;
        long midr = 0L;
        String processorID;
        boolean cpu64bit = false;

        final String cpuRegistryRoot = "HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\";
        String[] processorIds = registryGetKeys(cpuRegistryRoot);
        if (processorIds.length > 0) {
            cpuRegistryPath = cpuRegistryRoot + processorIds[0];
            cpuVendor = registryGetString(cpuRegistryPath, "VendorIdentifier");
            cpuName = registryGetString(cpuRegistryPath, "ProcessorNameString");
            cpuIdentifier = registryGetString(cpuRegistryPath, "Identifier");
            cpuVendorFreq = registryGetDword(cpuRegistryPath, "~MHz") * 1_000_000L;
        }
        if (!cpuIdentifier.isEmpty()) {
            cpuFamily = parseIdentifier(cpuIdentifier, "Family");
            cpuModel = parseIdentifier(cpuIdentifier, "Model");
            cpuStepping = parseIdentifier(cpuIdentifier, "Stepping");
        }
        try (Struct.CloseableSystemInfo sysinfo = new Struct.CloseableSystemInfo()) {
            Kernel32.INSTANCE.GetNativeSystemInfo(sysinfo);
            int processorArchitecture = sysinfo.processorArchitecture.pi.wProcessorArchitecture.intValue();
            if (processorArchitecture == Normal._12 && !cpuRegistryPath.isEmpty()) {
                midr = queryArmMidr(cpuRegistryPath);
                if (cpuStepping.isEmpty()) {
                    cpuStepping = midr == 0L ? parseIdentifier(cpuIdentifier, "Revision")
                            : String.format(Locale.ROOT, "r%dp%d", (midr >>> Normal._20) & 0xf, midr & 0xf);
                }
            }
            if (processorArchitecture == 9 // PROCESSOR_ARCHITECTURE_AMD64
                    || processorArchitecture == 12 // PROCESSOR_ARCHITECTURE_ARM64
                    || processorArchitecture == 6) { // PROCESSOR_ARCHITECTURE_IA64
                cpu64bit = true;
            }
        }
        WmiResult<ProcessorIdProperty> processorId = Win32Processor.queryProcessorId();
        if (processorId.getResultCount() > 0) {
            processorID = WmiKit.getString(processorId, ProcessorIdProperty.PROCESSORID, 0);
        } else {
            processorID = Normal.EMPTY;
        }
        if (processorID.isEmpty() || processorID.chars().allMatch(c -> c == Symbol.C_ZERO)) {
            if (midr != 0L) {
                processorID = String.format(Locale.ROOT, "%08X00000000", midr & 0xffff_ffffL);
            } else {
                processorID = createProcessorID(
                        cpuStepping,
                        cpuModel,
                        cpuFamily,
                        cpu64bit ? new String[] { "ia64" } : Normal.EMPTY_STRING_ARRAY);
            }
        }
        String architecture = ((midr >>> Normal._24) & 0xff) == 0x41
                ? Builder.readProperties(Builder._ARCHITECTURE_PROPERTIES).getProperty(
                        String.format(Locale.ROOT, "arm.0x%03x", (midr >>> Normal._4) & 0xfff))
                : null;
        return new CentralProcessor.ProcessorIdentifier(cpuVendor, cpuName, cpuFamily, cpuModel, cpuStepping,
                processorID, cpu64bit, cpuVendorFreq, architecture);
    }

    /**
     * Reads the ARM Main ID Register recorded by Windows.
     *
     * @param path the processor registry key
     * @return the register value, or zero if not published
     */
    private static long queryArmMidr(String path) {
        try {
            return Advapi32Util.registryGetLongValue(WinReg.HKEY_LOCAL_MACHINE, path, "CP 4000");
        } catch (Win32Exception e) {
            Logger.debug(false, "Health", "Failed to read registry QWORD {} in {}", "CP 4000", path, e);
            return 0L;
        }
    }

    /**
     * Returns the init processor counts result.
     *
     * @return the init processor counts result
     */
    @Override
    protected Tuple initProcessorCounts() {
        Triplet<List<CentralProcessor.LogicalProcessor>, List<CentralProcessor.PhysicalProcessor>, List<CentralProcessor.ProcessorCache>> lpi;
        if (VersionHelpers.IsWindows7OrGreater()) {
            lpi = LogicalProcessorInformation.getLogicalProcessorInformationEx();
            // Save numaNode,Processor lookup for future PerfCounter instance lookup
            // The processor number is based on the Processor Group, so we keep a separate
            // index by NUMA node.
            Map<Integer, Integer> nextProcIndexByNode = new HashMap<>();
            // 0-indexed list of all lps for array lookup
            int lp = 0;
            Map<String, Integer> numaMap = new HashMap<>();
            for (CentralProcessor.LogicalProcessor logProc : lpi.getLeft()) {
                int node = logProc.getNumaNode();
                int procNum = nextProcIndexByNode.getOrDefault(node, 0);
                numaMap.put(String.format(Locale.ROOT, "%d,%d", node, procNum), lp++);
                nextProcIndexByNode.put(node, procNum + 1);
            }
            this.numaNodeProcToLogicalProcMap = numaMap;
        } else {
            lpi = LogicalProcessorInformation.getLogicalProcessorInformation();
        }
        List<String> featureFlags = Arrays.stream(Kernel32.ProcessorFeature.values())
                .filter(f -> Kernel32.INSTANCE.IsProcessorFeaturePresent(f.value()))
                .map(Kernel32.ProcessorFeature::name).collect(Collectors.toList());
        return new Tuple(lpi.getLeft(), lpi.getMiddle(), lpi.getRight(), featureFlags);
    }

    /**
     * Queries the system cpu load ticks.
     *
     * @return the query system cpu load ticks result
     */
    @Override
    public long[] querySystemCpuLoadTicks() {
        long[] ticks = new long[TickType.values().length];
        if (useLegacySystemCounters()) {
            WinBase.FILETIME lpIdleTime = new WinBase.FILETIME();
            WinBase.FILETIME lpKernelTime = new WinBase.FILETIME();
            WinBase.FILETIME lpUserTime = new WinBase.FILETIME();
            if (!Kernel32.INSTANCE.GetSystemTimes(lpIdleTime, lpKernelTime, lpUserTime)) {
                Logger.error(
                        false,
                        "Health",
                        "Failed to update system idle/kernel/user times. Error code: {}",
                        Native.getLastError());
                return ticks;
            }
            // IOwait:
            // Windows does not measure IOWait.

            // IRQ and ticks:
            // Percent time raw value is cumulative 100NS-ticks
            // Divide by 10_000 to get milliseconds
            Map<ProcessorInformation.SystemTickCountProperty, Long> valueMap = ProcessorInformation
                    .querySystemCounters();
            ticks[TickType.IRQ.getIndex()] = valueMap
                    .getOrDefault(ProcessorInformation.SystemTickCountProperty.PERCENTINTERRUPTTIME, 0L) / 10_000L;
            ticks[TickType.SOFTIRQ.getIndex()] = valueMap
                    .getOrDefault(ProcessorInformation.SystemTickCountProperty.PERCENTDPCTIME, 0L) / 10_000L;

            ticks[TickType.IDLE.getIndex()] = lpIdleTime.toDWordLong().longValue() / 10_000L;
            ticks[TickType.SYSTEM.getIndex()] = lpKernelTime.toDWordLong().longValue() / 10_000L
                    - ticks[TickType.IDLE.getIndex()];
            ticks[TickType.USER.getIndex()] = lpUserTime.toDWordLong().longValue() / 10_000L;
            // Additional decrement to avoid double counting in the total array
            ticks[TickType.SYSTEM.getIndex()] -= ticks[TickType.IRQ.getIndex()] + ticks[TickType.SOFTIRQ.getIndex()];
            return ticks;
        }
        // To get load in processor group scenario, we need perfmon counters, but the
        // _Total instance is an average rather than total (scaled) number of ticks
        // which matches GetSystemTimes() results. We can just query the per-processor
        // ticks and add them up. Calling the get() method gains the benefit of
        // synchronizing this output with the memoized result of per-processor ticks as
        // well.
        // Sum processor ticks
        long[][] procTicks = getProcessorCpuLoadTicks();
        for (int i = 0; i < ticks.length; i++) {
            for (long[] procTick : procTicks) {
                ticks[i] += procTick[i];
            }
        }
        return ticks;
    }

    /**
     * Queries the max freq.
     *
     * @return the query max freq result
     */
    @Override
    public long queryMaxFreq() {
        long[] freqs = queryNTPower(1); // Max is field index 1
        return Arrays.stream(freqs).max().orElse(-1L);
    }

    /**
     * Queries the current freq.
     *
     * @return the query current freq result
     */
    @Override
    public long[] queryCurrentFreq() {
        if (VersionHelpers.IsWindows7OrGreater()) {
            long maxFreq = this.getMaxFreq();
            if (maxFreq > 0) {
                Pair<List<String>, Map<ProcessorPerformanceProperty, List<Long>>> performancePair = ProcessorInformation
                        .queryProcessorPerformanceCounters();
                List<Long> performanceList = performancePair.getRight()
                        .get(ProcessorPerformanceProperty.PERCENTPROCESSORPERFORMANCE);
                long[] freqs = mapPercentToFreqs(performancePair.getLeft(), performanceList, maxFreq);
                if (freqs != null) {
                    return freqs;
                }
                Pair<List<String>, Map<ProcessorFrequencyProperty, List<Long>>> frequencyPair = ProcessorInformation
                        .queryFrequencyCounters();
                List<Long> percentMaxList = frequencyPair.getRight()
                        .get(ProcessorFrequencyProperty.PERCENTOFMAXIMUMFREQUENCY);
                freqs = mapPercentToFreqs(frequencyPair.getLeft(), percentMaxList, maxFreq);
                if (freqs != null) {
                    return freqs;
                }
            }
        }
        // If <Win7 or anything failed in PDH/WMI, use the native call
        return queryNTPower(2); // Current is field index 2
    }

    /**
     * Maps percentage counter values to logical processor frequencies.
     *
     * @param instances   the counter instance names
     * @param percentList the percentage values
     * @param maxFreq     the maximum frequency
     * @return the frequency array, or {@code null} if no values were populated
     */
    private long[] mapPercentToFreqs(List<String> instances, List<Long> percentList, long maxFreq) {
        if (instances.isEmpty() || percentList == null) {
            return null;
        }
        long[] freqs = new long[getLogicalProcessorCount()];
        boolean populated = false;
        for (int i = 0; i < instances.size(); i++) {
            String instance = instances.get(i);
            int cpu;
            if (instance.contains(Symbol.COMMA)) {
                if (!numaNodeProcToLogicalProcMap.containsKey(instance)) {
                    continue;
                }
                cpu = numaNodeProcToLogicalProcMap.get(instance);
            } else {
                cpu = Parsing.parseIntOrDefault(instance, -1);
            }
            if (cpu < 0 || cpu >= getLogicalProcessorCount() || i >= percentList.size()) {
                continue;
            }
            freqs[cpu] = percentList.get(i) * maxFreq / 100L;
            if (freqs[cpu] > 0) {
                populated = true;
            }
        }
        return populated ? freqs : null;
    }

    /**
     * Call CallNTPowerInformation for Processor information and return an array of the specified index
     *
     * @param fieldIndex The field
     * @return The array of values.
     */
    private long[] queryNTPower(int fieldIndex) {
        PowrProf.ProcessorPowerInformation ppi = new PowrProf.ProcessorPowerInformation();
        PowrProf.ProcessorPowerInformation[] ppiArray = (PowrProf.ProcessorPowerInformation[]) ppi
                .toArray(getLogicalProcessorCount());
        long[] freqs = new long[getLogicalProcessorCount()];
        if (0 != PowrProf.INSTANCE.CallNtPowerInformation(
                POWER_INFORMATION_LEVEL.ProcessorInformation,
                null,
                0,
                ppiArray[0].getPointer(),
                ppi.size() * ppiArray.length)) {
            Logger.error(false, "Health", "Unable to get Processor Information");
            Arrays.fill(freqs, -1L);
            return freqs;
        }
        for (int i = 0; i < freqs.length; i++) {
            // CallNtPowerInformation writes through a raw pointer; read each structure back into Java.
            ppiArray[i].read();
            if (fieldIndex == 1) { // Max
                freqs[i] = ppiArray[i].maxMhz * 1_000_000L;
            } else if (fieldIndex == 2) { // Current
                freqs[i] = ppiArray[i].currentMhz * 1_000_000L;
            } else {
                freqs[i] = -1L;
            }
            // In Win11 23H2 CallNtPowerInformation returns all 0's so use vendor freq
            if (freqs[i] == 0) {
                freqs[i] = getProcessorIdentifier().getVendorFreq();
            }
        }
        return freqs;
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
        return LoadAverage.queryLoadAverage(nelem);
    }

    /**
     * Lazily calculate the capacity tick multiplier once.
     *
     * @param deltaBase The difference in base ticks.
     * @param deltaT    The difference in elapsed 100NS time
     * @return The ratio of elapsed time to base ticks
     */
    private synchronized long lazilyCalculateMultiplier(long deltaBase, long deltaT) {
        if (usageBaseMultiplier == null) {
            // If too much time has elapsed from class instantiation, re-initialize the
            // ticks and return without calculating. Approx 7 minutes for 100NS counter to
            // exceed max unsigned int.
            if (deltaT >> 32 > 0) {
                initialUsageCounters.set(processorUsageCounters.get().getRight());
                return 0L;
            }
            // Base counter wraps approximately every 115 minutes
            // If deltaBase is nonpositive assume it has wrapped
            if (deltaBase <= 0) {
                deltaBase += 1L << 32;
            }
            long multiplier = Math.round((double) deltaT / deltaBase);
            // If not enough time has elapsed, return the value this one time but don't
            // persist. 5000 ms = 50 million 100NS ticks
            if (deltaT < 50_000_000L) {
                return multiplier;
            }
            usageBaseMultiplier = multiplier;
        }
        return usageBaseMultiplier;
    }

    /**
     * Queries the processor cpu load ticks.
     *
     * @return the query processor cpu load ticks result
     */
    @Override
    public long[][] queryProcessorCpuLoadTicks() {
        // These are used in all cases
        List<String> instances;
        List<Long> systemList;
        List<Long> userList;
        List<Long> irqList;
        List<Long> softIrqList;
        List<Long> idleList;
        // These are only used with USE_CPU_USAGE_COUNTERS
        List<Long> baseList = null;
        List<Long> privilegedUsageTicks = null;
        List<Long> processorUsageTicks = null;
        List<Long> processorUsageBaseTicks = null;
        List<Long> initSystemList = null;
        List<Long> initUserList = null;
        List<Long> initBase = null;
        List<Long> initialPrivilegedUsageTicks = null;
        List<Long> initialProcessorUsageTicks = null;
        List<Long> initialProcessorUsageBaseTicks = null;
        if (USE_CPU_USAGE_COUNTERS) {
            Pair<List<String>, Map<ProcessorUsageTickCountProperty, List<Long>>> instanceValuePair = processorUsageCounters
                    .get();
            instances = instanceValuePair.getLeft();
            Map<ProcessorUsageTickCountProperty, List<Long>> valueMap = instanceValuePair.getRight();
            systemList = valueMap.get(ProcessorUsageTickCountProperty.PERCENTPRIVILEGEDTIME);
            userList = valueMap.get(ProcessorUsageTickCountProperty.PERCENTUSERTIME);
            irqList = valueMap.get(ProcessorUsageTickCountProperty.PERCENTINTERRUPTTIME);
            softIrqList = valueMap.get(ProcessorUsageTickCountProperty.PERCENTDPCTIME);
            // % Processor Time is actually Idle time
            idleList = valueMap.get(ProcessorUsageTickCountProperty.PERCENTPROCESSORTIME);
            baseList = valueMap.get(ProcessorUsageTickCountProperty.TIMESTAMP_SYS100NS);
            // Optional processor usage counter samples
            privilegedUsageTicks = valueMap.get(ProcessorUsageTickCountProperty.PERCENTPRIVILEGEDUSAGE);
            processorUsageTicks = valueMap.get(ProcessorUsageTickCountProperty.PERCENTPROCESSORUSAGE);
            processorUsageBaseTicks = valueMap.get(ProcessorUsageTickCountProperty.PERCENTPROCESSORUSAGE_BASE);

            Map<ProcessorUsageTickCountProperty, List<Long>> initialCounters = initialUsageCounters.get();
            initSystemList = initialCounters.get(ProcessorUsageTickCountProperty.PERCENTPRIVILEGEDTIME);
            initUserList = initialCounters.get(ProcessorUsageTickCountProperty.PERCENTUSERTIME);
            initBase = initialCounters.get(ProcessorUsageTickCountProperty.TIMESTAMP_SYS100NS);
            // Optional initial processor usage counter samples
            initialPrivilegedUsageTicks = initialCounters.get(ProcessorUsageTickCountProperty.PERCENTPRIVILEGEDUSAGE);
            initialProcessorUsageTicks = initialCounters.get(ProcessorUsageTickCountProperty.PERCENTPROCESSORUSAGE);
            initialProcessorUsageBaseTicks = initialCounters
                    .get(ProcessorUsageTickCountProperty.PERCENTPROCESSORUSAGE_BASE);
        } else {
            Pair<List<String>, Map<ProcessorTickCountProperty, List<Long>>> instanceValuePair = ProcessorInformation
                    .queryProcessorCounters();
            instances = instanceValuePair.getLeft();
            Map<ProcessorTickCountProperty, List<Long>> valueMap = instanceValuePair.getRight();
            systemList = valueMap.get(ProcessorTickCountProperty.PERCENTPRIVILEGEDTIME);
            userList = valueMap.get(ProcessorTickCountProperty.PERCENTUSERTIME);
            irqList = valueMap.get(ProcessorTickCountProperty.PERCENTINTERRUPTTIME);
            softIrqList = valueMap.get(ProcessorTickCountProperty.PERCENTDPCTIME);
            // % Processor Time is actually Idle time
            idleList = valueMap.get(ProcessorTickCountProperty.PERCENTPROCESSORTIME);
        }

        int ncpu = getLogicalProcessorCount();
        long[][] ticks = new long[ncpu][CentralProcessor.TickType.values().length];
        int size = instances.size();
        if (instances.isEmpty() || !hasAll(size, systemList, userList, irqList, softIrqList, idleList)) {
            return ticks;
        }
        if (USE_CPU_USAGE_COUNTERS && !hasAll(
                size,
                baseList,
                privilegedUsageTicks,
                processorUsageTicks,
                processorUsageBaseTicks,
                initSystemList,
                initUserList,
                initBase,
                initialPrivilegedUsageTicks,
                initialProcessorUsageTicks,
                initialProcessorUsageBaseTicks)) {
            return ticks;
        }
        for (int i = 0; i < size; i++) {
            String instance = instances.get(i);
            int cpu;
            if (instance.contains(Symbol.COMMA)) {
                if (!numaNodeProcToLogicalProcMap.containsKey(instance)) {
                    continue;
                }
                cpu = numaNodeProcToLogicalProcMap.get(instance);
            } else {
                cpu = Parsing.parseIntOrDefault(instance, -1);
            }
            if (cpu < 0 || cpu >= ncpu) {
                continue;
            }
            ticks[cpu][CentralProcessor.TickType.SYSTEM.getIndex()] = systemList.get(i);
            ticks[cpu][CentralProcessor.TickType.USER.getIndex()] = userList.get(i);
            ticks[cpu][CentralProcessor.TickType.IRQ.getIndex()] = irqList.get(i);
            ticks[cpu][CentralProcessor.TickType.SOFTIRQ.getIndex()] = softIrqList.get(i);
            ticks[cpu][CentralProcessor.TickType.IDLE.getIndex()] = idleList.get(i);

            // If users want Task Manager output we have to do some math to get there
            if (USE_CPU_USAGE_COUNTERS) {
                // We have two new capacity numbers, processor (all but idle) and system
                // (included in processor). To further complicate matters, these are in percent
                // units so must be divided by 100.

                // The 100NS elapsed time counter is a constant multiple of the capacity base
                // counter. By enforcing a memoized pause we'll either have zero elapsed time or
                // sufficient delay to determine this offset reliably once and not have to
                // recalculate it

                // Get elapsed time in 100NS
                long deltaT = baseList.get(i) - initBase.get(i);
                if (deltaT > 0) {
                    // Calculate the elapsed usage-counter base
                    long deltaBase = processorUsageBaseTicks.get(i) - initialProcessorUsageBaseTicks.get(i);
                    // The ratio of elapsed clock ticks to the elapsed counter base is an integer constant.
                    // We can calculate a conversion factor to ensure a consistent application of
                    // correction. Because the counter reports a percentage, this is 100 times the true
                    // multiplier but is at the level where the integer calculation is precise
                    long multiplier = lazilyCalculateMultiplier(deltaBase, deltaT);

                    // 0 multiplier means we just re-initialized ticks
                    if (multiplier > 0) {
                        // Calculate the processor usage delta
                        long deltaProc = processorUsageTicks.get(i) - initialProcessorUsageTicks.get(i);
                        long deltaSys = privilegedUsageTicks.get(i) - initialPrivilegedUsageTicks.get(i);

                        // Calculate new target ticks
                        // Correct for the 100x multiplier at the end
                        long newUser = initUserList.get(i) + multiplier * (deltaProc - deltaSys) / 100;
                        long newSystem = initSystemList.get(i) + multiplier * deltaSys / 100;

                        // Adjust user to new, saving the delta
                        long delta = newUser - ticks[cpu][CentralProcessor.TickType.USER.getIndex()];
                        ticks[cpu][CentralProcessor.TickType.USER.getIndex()] = newUser;
                        // Do the same for system
                        delta += newSystem - ticks[cpu][CentralProcessor.TickType.SYSTEM.getIndex()];
                        ticks[cpu][CentralProcessor.TickType.SYSTEM.getIndex()] = newSystem;
                        // Subtract delta from idle
                        ticks[cpu][CentralProcessor.TickType.IDLE.getIndex()] -= delta;
                    }
                }
            }

            // Decrement IRQ from system to avoid double counting in the total array
            ticks[cpu][CentralProcessor.TickType.SYSTEM
                    .getIndex()] -= ticks[cpu][CentralProcessor.TickType.IRQ.getIndex()]
                            + ticks[cpu][CentralProcessor.TickType.SOFTIRQ.getIndex()];

            // Raw value is cumulative 100NS-ticks
            // Divide by 10_000 to get milliseconds
            ticks[cpu][CentralProcessor.TickType.SYSTEM.getIndex()] /= 10_000L;
            ticks[cpu][CentralProcessor.TickType.USER.getIndex()] /= 10_000L;
            ticks[cpu][CentralProcessor.TickType.IRQ.getIndex()] /= 10_000L;
            ticks[cpu][CentralProcessor.TickType.SOFTIRQ.getIndex()] /= 10_000L;
            ticks[cpu][CentralProcessor.TickType.IDLE.getIndex()] /= 10_000L;
        }
        // Skipping nice and IOWait, they'll stay 0
        return ticks;
    }

    /**
     * Queries the context switches.
     *
     * @return the query context switches result
     */
    @Override
    public long queryContextSwitches() {
        return SystemInformation.queryContextSwitchCounters()
                .getOrDefault(ContextSwitchProperty.CONTEXTSWITCHESPERSEC, 0L);
    }

    /**
     * Queries the interrupts.
     *
     * @return the query interrupts result
     */
    @Override
    public long queryInterrupts() {
        return ProcessorInformation.queryInterruptCounters().getOrDefault(InterruptsProperty.INTERRUPTSPERSEC, 0L);
    }

}
