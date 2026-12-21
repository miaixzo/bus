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
package org.miaixz.bus.health.linux.hardware;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import com.sun.jna.platform.linux.Udev;
import com.sun.jna.platform.linux.Udev.UdevContext;
import com.sun.jna.platform.linux.Udev.UdevDevice;
import com.sun.jna.platform.linux.Udev.UdevEnumerate;
import com.sun.jna.platform.linux.Udev.UdevListEntry;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Tuple;
import org.miaixz.bus.core.xyz.ObjectKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.Platform;
import org.miaixz.bus.health.builtin.hardware.CentralProcessor;
import org.miaixz.bus.health.builtin.hardware.CpuStats;
import org.miaixz.bus.health.builtin.hardware.common.AbstractCentralProcessor;
import org.miaixz.bus.health.linux.ProcPath;
import org.miaixz.bus.health.linux.SysPath;
import org.miaixz.bus.health.linux.driver.Lshw;
import org.miaixz.bus.health.linux.driver.proc.Auxv;
import org.miaixz.bus.health.linux.driver.proc.CpuInfo;
import org.miaixz.bus.health.linux.driver.proc.CpuStat;
import org.miaixz.bus.health.linux.jna.LinuxLibc;
import org.miaixz.bus.health.linux.software.LinuxOperatingSystem;
import org.miaixz.bus.logger.Logger;

/**
 * A CPU as defined in Linux /proc.
 *
 * @author Kimi Liu
 */
@ThreadSafe
final class LinuxCentralProcessor extends AbstractCentralProcessor {

    /**
     * One snapshot of system and per-CPU counters shared by the proc stat accessors.
     */
    private final SupplierX<List<String>> procStat = Memoizer
            .memoize(() -> Builder.readFile(ProcPath.STAT), Memoizer.defaultExpiration());

    /**
     * Cached sysfs CPU paths, retried when udev returns no devices.
     */
    private static final SupplierX<List<String>> CPU_FREQ_PATHS = Memoizer.memoizeOnceValid(
            LinuxCentralProcessor::queryCpuFrequencyPaths,
            paths -> !paths.isEmpty(),
            Memoizer.defaultExpiration());

    /**
     * Rated capacity, retried at most once per minute until available.
     */
    private static final SupplierX<Long> LSHW_CAPACITY = Memoizer.memoizeOnceValid(
            Lshw::queryCpuCapacity,
            capacity -> capacity > Normal._0,
            TimeUnit.MINUTES.toNanos(Normal._1));

    /**
     * Prefix used by s390 cache records in {@code /proc/cpuinfo}.
     */
    private static final String CPUINFO_CACHE_PREFIX = "cache";

    /**
     * Reads the topology from udev.
     *
     * @return the read topology from udev result
     */
    private static Tuple readTopologyFromUdev() {
        List<CentralProcessor.LogicalProcessor> logProcs = new ArrayList<>();
        Set<CentralProcessor.ProcessorCache> caches = new HashSet<>();
        Map<Integer, Integer> coreEfficiencyMap = new HashMap<>();
        Map<Integer, String> modAliasMap = new HashMap<>();
        // Enumerate CPU topology from sysfs via udev
        UdevContext udev = Udev.INSTANCE.udev_new();
        if (udev == null) {
            return readTopologyFromSysfs();
        }
        try {
            UdevEnumerate enumerate = udev.enumerateNew();
            try {
                enumerate.addMatchSubsystem("cpu");
                enumerate.scanDevices();
                for (UdevListEntry entry = enumerate.getListEntry(); entry != null; entry = entry.getNext()) {
                    String syspath = entry.getName(); // /sys/devices/system/cpu/cpuX
                    UdevDevice device = udev.deviceNewFromSyspath(syspath);
                    String modAlias = null;
                    if (device != null) {
                        try {
                            modAlias = device.getPropertyValue("MODALIAS");
                        } finally {
                            device.unref();
                        }
                    }
                    logProcs.add(
                            getLogicalProcessorFromSyspath(syspath, caches, modAlias, coreEfficiencyMap, modAliasMap));
                }
            } finally {
                enumerate.unref();
            }
        } finally {
            udev.unref();
        }
        return new Tuple(logProcs, orderedProcCaches(caches), coreEfficiencyMap, modAliasMap);
    }

    /**
     * Reads the topology from sysfs.
     *
     * @return the read topology from sysfs result
     */
    private static Tuple readTopologyFromSysfs() {
        List<CentralProcessor.LogicalProcessor> logProcs = new ArrayList<>();
        Set<CentralProcessor.ProcessorCache> caches = new HashSet<>();
        Map<Integer, Integer> coreEfficiencyMap = new HashMap<>();
        Map<Integer, String> modAliasMap = new HashMap<>();
        try {
            try (Stream<Path> cpuFiles = Files.find(
                    Paths.get(SysPath.CPU),
                    Integer.MAX_VALUE,
                    (path, basicFileAttributes) -> path.toFile().getName().matches("cpu\\d+"))) {
                cpuFiles.forEach(cpu -> {
                    String syspath = cpu.toString(); // /sys/devices/system/cpu/cpuX
                    Map<String, String> uevent = Builder.getKeyValueMapFromFile(syspath + "/uevent", Symbol.EQUAL);
                    String modAlias = uevent.get("MODALIAS");
                    // updates caches as a side-effect
                    logProcs.add(
                            getLogicalProcessorFromSyspath(syspath, caches, modAlias, coreEfficiencyMap, modAliasMap));
                });
            }
        } catch (IOException e) {
            // No udev and no cpu info in sysfs? Bad.
            Logger.warn(false, "Health", "Unable to find CPU information in sysfs at path {}", SysPath.CPU);
        }
        return new Tuple(logProcs, orderedProcCaches(caches), coreEfficiencyMap, modAliasMap);
    }

    /**
     * Returns the logical processor from syspath.
     *
     * @param syspath           the syspath
     * @param caches            the caches
     * @param modAlias          the mod alias
     * @param coreEfficiencyMap the core efficiency map
     * @param modAliasMap       the mod alias map
     * @return the get logical processor from syspath result
     */
    private static CentralProcessor.LogicalProcessor getLogicalProcessorFromSyspath(
            String syspath,
            Set<CentralProcessor.ProcessorCache> caches,
            String modAlias,
            Map<Integer, Integer> coreEfficiencyMap,
            Map<Integer, String> modAliasMap) {
        int processor = processorNumber(syspath);
        int coreId = Builder.getIntFromFile(syspath + "/topology/core_id");
        int pkgId = Builder.getIntFromFile(syspath + "/topology/physical_package_id");
        int pkgCoreKey = (pkgId << 16) + coreId;
        // The cpu_capacity value may not exist, this will just store 0
        coreEfficiencyMap.put(pkgCoreKey, Builder.getIntFromFile(syspath + "/cpu_capacity"));
        if (!StringKit.isBlank(modAlias)) {
            modAliasMap.put(pkgCoreKey, modAlias);
        }
        int nodeId = 0;
        final String nodePrefix = Paths.get(syspath, "node").toString();
        try (Stream<Path> path = Files.list(Paths.get(syspath))) {
            Optional<Path> first = path.filter(p -> p.toString().startsWith(nodePrefix)).findFirst();
            if (first.isPresent()) {
                nodeId = Parsing.getFirstIntValue(first.get().getFileName().toString());
            }
        } catch (IOException e) {
            // ignore
        }
        final String cachePath = Paths.get(syspath, "cache").toString();
        final String indexPrefix = Paths.get(cachePath, "index").toString();
        try (Stream<Path> path = Files.list(Paths.get(cachePath))) {
            path.filter(p -> p.toString().startsWith(indexPrefix)).forEach(c -> {
                int level = Builder.getIntFromFile(c + "/level"); // 1
                CentralProcessor.ProcessorCache.Type type = parseCacheType(Builder.getStringFromFile(c + "/type")); // Data
                int associativity = Builder.getIntFromFile(c + "/ways_of_associativity"); // 8
                int lineSize = Builder.getIntFromFile(c + "/coherency_line_size"); // 64
                long size = Parsing.parseDecimalMemorySizeToBinary(Builder.getStringFromFile(c + "/size")); // 32K
                caches.add(new CentralProcessor.ProcessorCache(level, associativity, lineSize, size, type));
            });
        } catch (IOException e) {
            // ignore
        }
        return new CentralProcessor.LogicalProcessor(processor, coreId, pkgId, nodeId);
    }

    /**
     * Parses the cache type.
     *
     * @param type the type
     * @return the parse cache type result
     */
    private static CentralProcessor.ProcessorCache.Type parseCacheType(String type) {
        try {
            return CentralProcessor.ProcessorCache.Type.valueOf(StringKit.toUpperCase(type));
        } catch (IllegalArgumentException e) {
            return CentralProcessor.ProcessorCache.Type.UNIFIED;
        }
    }

    /**
     * Parses cache records emitted in {@code /proc/cpuinfo} on IBM Z systems.
     *
     * @param cpuInfo The lines from {@code /proc/cpuinfo}.
     * @return The parsed processor caches.
     */
    static Set<CentralProcessor.ProcessorCache> parseCachesFromCpuinfo(List<String> cpuInfo) {
        Set<CentralProcessor.ProcessorCache> caches = new HashSet<>();
        for (String line : cpuInfo) {
            String[] splitLine = Pattern.SPACES_COLON_SPACE_PATTERN.split(line, Normal._2);
            if (splitLine.length < Normal._2 || !isCpuInfoCacheKey(splitLine[Normal._0])) {
                continue;
            }
            Map<String, String> fields = new HashMap<>();
            for (String field : Pattern.SPACES_PATTERN.split(splitLine[Normal._1].trim())) {
                int equals = field.indexOf(Symbol.C_EQUAL);
                if (equals > Normal._0) {
                    fields.put(field.substring(Normal._0, equals), field.substring(equals + Normal._1));
                }
            }
            int level = Parsing.parseIntOrDefault(fields.getOrDefault("level", Normal.EMPTY), Normal._0);
            if (level > Normal._0) {
                caches.add(
                        new CentralProcessor.ProcessorCache(level, Parsing
                                .parseIntOrDefault(fields.getOrDefault("associativity", Normal.EMPTY), Normal._0),
                                Parsing.parseIntOrDefault(fields.getOrDefault("line_size", Normal.EMPTY), Normal._0),
                                Parsing.parseDecimalMemorySizeToBinary(fields.getOrDefault("size", Normal.EMPTY)),
                                parseCacheType(fields.getOrDefault("type", Normal.EMPTY))));
            }
        }
        return caches;
    }

    /**
     * Tests whether a cpuinfo key has the {@code cacheN} form.
     *
     * @param key The cpuinfo key.
     * @return {@code true} if the key identifies a cache record.
     */
    private static boolean isCpuInfoCacheKey(String key) {
        if (!key.startsWith(CPUINFO_CACHE_PREFIX) || key.length() == CPUINFO_CACHE_PREFIX.length()) {
            return false;
        }
        for (int i = CPUINFO_CACHE_PREFIX.length(); i < key.length(); i++) {
            if (!Character.isDigit(key.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Adds caches whose level and type are not already represented.
     *
     * @param caches     The caches already found through sysfs or lscpu.
     * @param candidates Additional caches from {@code /proc/cpuinfo}.
     * @return The ordered union of the cache sets.
     */
    static List<CentralProcessor.ProcessorCache> addMissingCaches(
            List<CentralProcessor.ProcessorCache> caches,
            Set<CentralProcessor.ProcessorCache> candidates) {
        Set<CentralProcessor.ProcessorCache> merged = new HashSet<>(caches);
        for (CentralProcessor.ProcessorCache candidate : candidates) {
            if (caches.stream().noneMatch(
                    cache -> cache.getLevel() == candidate.getLevel() && cache.getType() == candidate.getType())) {
                merged.add(candidate);
            }
        }
        return merged.size() == caches.size() ? caches : orderedProcCaches(merged);
    }

    /**
     * Resolves an IBM Z processor name from its machine type.
     *
     * @param machine The machine type.
     * @return The processor name.
     */
    private static String s390Name(String machine) {
        String generation = Builder.readProperties(Builder._ARCHITECTURE_PROPERTIES).getProperty("s390." + machine);
        return StringKit.isBlank(generation) ? "IBM/S390 " + machine : "IBM " + generation;
    }

    /**
     * Reads the topology from cpuinfo.
     *
     * @return the read topology from cpuinfo result
     */
    private static Tuple readTopologyFromCpuinfo() {
        List<CentralProcessor.LogicalProcessor> logProcs = new ArrayList<>();
        Set<CentralProcessor.ProcessorCache> caches = mapCachesFromLscpu();
        Map<Integer, Integer> numaNodeMap = mapNumaNodesFromLscpu();
        Map<Integer, Integer> coreEfficiencyMap = new HashMap<>();

        List<String> procCpu = Builder.readFile(ProcPath.CPUINFO);
        int currentProcessor = 0;
        int currentCore = 0;
        int currentPackage = 0;

        boolean first = true;
        for (String cpu : procCpu) {
            // Count logical processors
            if (cpu.startsWith("processor")) {
                if (first) {
                    first = false;
                } else {
                    // add from the previous iteration
                    logProcs.add(
                            new CentralProcessor.LogicalProcessor(currentProcessor, currentCore, currentPackage,
                                    numaNodeMap.getOrDefault(currentProcessor, 0)));
                    // Count unique combinations of core id and physical id.
                    coreEfficiencyMap.put((currentPackage << 16) + currentCore, 0);
                }
                // start creating for this iteration
                currentProcessor = Parsing.parseLastInt(cpu, 0);
            } else if (cpu.startsWith("core id") || cpu.startsWith("cpu number")) {
                currentCore = Parsing.parseLastInt(cpu, 0);
            } else if (cpu.startsWith("physical id")) {
                currentPackage = Parsing.parseLastInt(cpu, 0);
            }
        }
        logProcs.add(
                new CentralProcessor.LogicalProcessor(currentProcessor, currentCore, currentPackage,
                        numaNodeMap.getOrDefault(currentProcessor, 0)));
        coreEfficiencyMap.put((currentPackage << 16) + currentCore, 0);
        return new Tuple(logProcs, orderedProcCaches(caches), coreEfficiencyMap, Collections.emptyMap());
    }

    /**
     * Returns the map numa nodes from lscpu result.
     *
     * @return the map numa nodes from lscpu result
     */
    private static Map<Integer, Integer> mapNumaNodesFromLscpu() {
        return mapNumaNodesFromLscpu(Executor.runNative("lscpu -p=cpu,node"));
    }

    /**
     * Parse NUMA node mapping from lscpu output.
     *
     * @param lscpu output of {@code lscpu -p=cpu,node}
     * @return a map of logical processor number to NUMA node
     */
    static Map<Integer, Integer> mapNumaNodesFromLscpu(List<String> lscpu) {
        Map<Integer, Integer> numaNodeMap = new HashMap<>();
        // Format:
        // # comment lines starting with #
        // # then comma-delimited cpu,node
        // 0,0
        // 1,0
        for (String line : lscpu) {
            if (!line.startsWith(Symbol.HASH)) {
                int pos = line.indexOf(Symbol.C_COMMA);
                if (pos > 0 && pos < line.length()) {
                    numaNodeMap.put(
                            Parsing.parseIntOrDefault(line.substring(0, pos), 0),
                            Parsing.parseIntOrDefault(line.substring(pos + 1), 0));
                }
            }
        }
        return numaNodeMap;
    }

    /**
     * Returns the map caches from lscpu result.
     *
     * @return the map caches from lscpu result
     */
    private static Set<CentralProcessor.ProcessorCache> mapCachesFromLscpu() {
        return mapCachesFromLscpu(Executor.runNative("lscpu -B -C --json"));
    }

    /**
     * Parse processor cache information from lscpu JSON output.
     *
     * @param lscpu output of {@code lscpu -B -C --json}
     * @return a set of processor caches
     */
    static Set<CentralProcessor.ProcessorCache> mapCachesFromLscpu(List<String> lscpu) {
        Set<CentralProcessor.ProcessorCache> caches = new HashSet<>();
        int level = 0;
        CentralProcessor.ProcessorCache.Type type = null;
        int associativity = 0;
        int lineSize = 0;
        long size = 0L;
        for (String line : lscpu) {
            String s = line.trim();
            if (s.startsWith(Symbol.BRACE_RIGHT)) {
                // done with this entry, save it
                if (level > 0 && type != null) {
                    caches.add(new CentralProcessor.ProcessorCache(level, associativity, lineSize, size, type));
                }
                level = 0;
                type = null;
                associativity = 0;
                lineSize = 0;
                size = 0L;
            } else if (s.contains("one-size")) {
                // "one-size": "65536",
                String[] split = Pattern.NOT_NUMBERS_PATTERN.split(s);
                if (split.length > 1) {
                    size = Parsing.parseLongOrDefault(split[1], 0L);
                }
            } else if (s.contains("ways")) {
                // "ways": null,
                // "ways": 4,
                String[] split = Pattern.NOT_NUMBERS_PATTERN.split(s);
                if (split.length > 1) {
                    associativity = Parsing.parseIntOrDefault(split[1], 0);
                }
            } else if (s.contains("type")) {
                // "type": "Unified",
                String[] split = s.split(Symbol.DOUBLE_QUOTES);
                if (split.length > 2) {
                    type = parseCacheType(split[split.length - 2]);
                }
            } else if (s.contains("level")) {
                // "level": 3,
                String[] split = Pattern.NOT_NUMBERS_PATTERN.split(s);
                if (split.length > 1) {
                    level = Parsing.parseIntOrDefault(split[1], 0);
                }
            } else if (s.contains("coherency-size")) {
                // "coherency-size": 64
                String[] split = Pattern.NOT_NUMBERS_PATTERN.split(s);
                if (split.length > 1) {
                    lineSize = Parsing.parseIntOrDefault(split[1], 0);
                }
            }
        }
        return caches;
    }

    /**
     * Fetches the ProcessorID from dmidecode (if possible with root permissions), the cpuid command (if installed) or
     * by encoding the stepping, model, family, and feature flags.
     *
     * @param vendor   The vendor
     * @param stepping The stepping
     * @param model    The model
     * @param family   The family
     * @param flags    The flags
     * @return The Processor ID string
     */
    private static String getProcessorID(String vendor, String stepping, String model, String family, String[] flags) {
        boolean procInfo = false;
        String marker = "Processor Information";
        for (String checkLine : Executor.runPrivilegedNative("dmidecode -t 4")) {
            if (!procInfo && checkLine.contains(marker)) {
                marker = "ID:";
                procInfo = true;
            } else if (procInfo && checkLine.contains(marker)) {
                return Parsing.getTextAfterString(checkLine, marker).trim();
            }
        }
        // If we've gotten this far, dmidecode failed. Try cpuid.
        String cpuidResult = parseCpuidOutput(Executor.runNative("cpuid -1r"));
        if (cpuidResult != null) {
            return cpuidResult;
        }
        // If we've gotten this far, dmidecode failed. Encode arguments
        if (vendor.startsWith("0x")) {
            return createMIDR(vendor, stepping, model, family) + "00000000";
        }
        return createProcessorID(stepping, model, family, flags, Auxv.queryAuxv().getOrDefault(Auxv.AT_HWCAP, 0L));
    }

    /**
     * Parses the output of {@code cpuid -1r} to extract the processor ID.
     *
     * @param cpuidLines the output lines from {@code cpuid -1r}
     * @return the processor ID string, or {@code null} if not found
     */
    static String parseCpuidOutput(List<String> cpuidLines) {
        for (String checkLine : cpuidLines) {
            if (checkLine.contains("eax=") && checkLine.trim().startsWith("0x00000001")) {
                String eax = Normal.EMPTY;
                String edx = Normal.EMPTY;
                for (String register : Pattern.SPACES_PATTERN.split(checkLine)) {
                    if (register.startsWith("eax=")) {
                        eax = Parsing.removeMatchingString(register, "eax=0x");
                    } else if (register.startsWith("edx=")) {
                        edx = Parsing.removeMatchingString(register, "edx=0x");
                    }
                }
                if (!eax.isEmpty() && !edx.isEmpty()) {
                    return edx + eax;
                }
            }
        }
        return null;
    }

    /**
     * Creates the MIDR, the ARM equivalent of CPUID ProcessorID
     *
     * @param vendor   the CPU implementer
     * @param stepping the "rnpn" variant and revision
     * @param model    the partnum
     * @param family   the architecture
     * @return A 32-bit hex string for the MIDR
     */
    private static String createMIDR(String vendor, String stepping, String model, String family) {
        int midrBytes = 0;
        // Build 32-bit MIDR
        if (stepping.startsWith("r") && stepping.contains("p")) {
            String[] rev = stepping.substring(1).split("p");
            // 3:0 – Revision: last n in rnpn
            midrBytes |= Parsing.parseLastInt(rev[1], 0);
            // 23:20 - Variant: first n in rnpn
            midrBytes |= Parsing.parseLastInt(rev[0], 0) << 20;
        }
        // 15:4 - PartNum = model
        midrBytes |= Parsing.parseLastInt(model, 0) << 4;
        // 19:16 - Architecture = family
        midrBytes |= Parsing.parseLastInt(family, 0) << 16;
        // 31:24 - Implementer = vendor
        midrBytes |= Parsing.parseLastInt(vendor, 0) << 24;

        return String.format(Locale.ROOT, "%08X", midrBytes);
    }

    /**
     * Queries the system load average from proc.
     *
     * @param nelem the nelem
     * @return the query system load average from proc result
     */
    private static double[] querySystemLoadAverageFromProc(int nelem) {
        double[] average = new double[nelem];
        String[] parts = Pattern.SPACES_PATTERN.split(Builder.getStringFromFile(ProcPath.LOADAVG).trim());
        for (int i = 0; i < nelem; i++) {
            average[i] = i < parts.length ? Parsing.parseDoubleOrDefault(parts[i], -1d) : -1d;
        }
        return average;
    }

    /**
     * Queries the current freq from sysfs.
     *
     * @param freqs the freqs
     * @return the query current freq from sysfs result
     */
    private static boolean queryCurrentFreqFromSysfs(long[] freqs) {
        long max = 0L;
        try (Stream<Path> cpuFiles = Files.find(
                Paths.get(SysPath.CPU),
                1,
                (path, basicFileAttributes) -> path.toFile().getName().matches("cpu\\d+"))) {
            for (Path cpu : (Iterable<Path>) cpuFiles::iterator) {
                String syspath = cpu.toString();
                int cpuIdx = processorNumber(syspath);
                if (cpuIdx >= 0 && cpuIdx < freqs.length) {
                    freqs[cpuIdx] = Builder.getLongFromFile(syspath + "/cpufreq/scaling_cur_freq");
                    if (freqs[cpuIdx] == 0) {
                        freqs[cpuIdx] = Builder.getLongFromFile(syspath + "/cpufreq/cpuinfo_cur_freq");
                    }
                    if (max < freqs[cpuIdx]) {
                        max = freqs[cpuIdx];
                    }
                }
            }
        } catch (IOException e) {
            // ignore
        }
        if (max > 0L) {
            for (int i = 0; i < freqs.length; i++) {
                freqs[i] *= 1000L;
            }
            return true;
        }
        return false;
    }

    /**
     * Queries the current freq from cpu info.
     *
     * @param freqs the freqs
     * @return the query current freq from cpu info result
     */
    private static long[] queryCurrentFreqFromCpuInfo(long[] freqs) {
        Arrays.fill(freqs, -1);
        List<String> cpuInfo = Builder.readFile(ProcPath.CPUINFO);
        int proc = 0;
        for (String s : cpuInfo) {
            String line = StringKit.toLowerCase(s);
            if (proc < freqs.length && line.contains("cpu mhz") && !line.contains("cpu mhz static")) {
                freqs[proc] = Math.round(Parsing.parseLastDouble(s, 0d) * 1_000_000d);
                if (++proc >= freqs.length) {
                    break;
                }
            }
        }
        return freqs;
    }

    /**
     * Queries the max freq from sysfs.
     *
     * @return the query max freq from sysfs result
     */
    private static long queryMaxFreqFromSysfs() {
        return queryMaxFreqFromCpuFreqPath(SysPath.CPU.substring(0, SysPath.CPU.length() - 1) + "/cpufreq");
    }

    /**
     * Queries the max freq from cpu freq path.
     *
     * @param cpuFreqPath the cpu freq path
     * @return the query max freq from cpu freq path result
     */
    private static long queryMaxFreqFromCpuFreqPath(String cpuFreqPath) {
        String policyPrefix = Paths.get(cpuFreqPath, "policy").toString();
        try (Stream<Path> path = Files.list(Paths.get(cpuFreqPath))) {
            Optional<Long> maxPolicy = path.filter(p -> p.toString().startsWith(policyPrefix)).map(p -> {
                long freq = Builder.getLongFromFile(p + "/scaling_max_freq");
                if (freq == 0) {
                    freq = Builder.getLongFromFile(p + "/cpuinfo_max_freq");
                }
                return freq;
            }).max(Long::compare);
            if (maxPolicy.isPresent()) {
                return maxPolicy.get() * 1000L;
            }
        } catch (IOException e) {
            // ignore
        }
        return -1L;
    }

    /**
     * Queries the system cpu load ticks.
     *
     * @return the query system cpu load ticks result
     */
    @Override
    public long[] querySystemCpuLoadTicks() {
        return systemCpuLoadTicks(procStat.get());
    }

    /**
     * Converts a procfs system tick sample to milliseconds.
     *
     * @param lines the procfs sample
     * @return the system CPU ticks
     */
    private static long[] systemCpuLoadTicks(List<String> lines) {
        // convert the Linux Jiffies to Milliseconds.
        long[] ticks = CpuStat.parseSystemCpuLoadTicks(lines);
        // In rare cases, /proc/stat reading fails. If so, try again.
        if (LongStream.of(ticks).sum() == 0) {
            ticks = CpuStat.parseSystemCpuLoadTicks(Builder.readFile(ProcPath.STAT));
        }
        long hz = LinuxOperatingSystem.getHz();
        for (int i = 0; i < ticks.length; i++) {
            ticks[i] = ticks[i] * 1000L / hz;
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
        String cpuVendor = Normal.EMPTY;
        String cpuName = Normal.EMPTY;
        String cpuFamily = Normal.EMPTY;
        String cpuModel = Normal.EMPTY;
        String cpuStepping = Normal.EMPTY;
        String processorID;
        long cpuFreq = 0L;
        boolean cpu64bit = false;

        StringBuilder armStepping = new StringBuilder(); // For ARM equivalent
        String s390Version = Normal.EMPTY;
        String s390Ident = Normal.EMPTY;
        String s390Machine = Normal.EMPTY;
        String armArchitecture = Normal.EMPTY;
        String armPart = Normal.EMPTY;
        String[] flags = Normal.EMPTY_STRING_ARRAY;
        List<String> cpuInfo = Builder.readFile(ProcPath.CPUINFO);
        for (String line : cpuInfo) {
            String[] splitLine = Pattern.SPACES_COLON_SPACE_PATTERN.split(line);
            if (splitLine.length < 2) {
                // special case
                if (line.startsWith("CPU architecture: ")) {
                    cpuFamily = line.replace("CPU architecture: ", Normal.EMPTY).trim();
                    armArchitecture = cpuFamily;
                }
                continue;
            }
            switch (StringKit.toLowerCase(splitLine[0])) {
                case "vendor_id":
                case "cpu implementer":
                    cpuVendor = splitLine[1];
                    break;

                case "model name":
                case "processor": // some ARM chips
                    // Ignore processor number
                    if (splitLine[1].isEmpty() || !splitLine[1].chars().allMatch(Character::isDigit)) {
                        cpuName = splitLine[1];
                    }
                    break;

                case "flags":
                    flags = StringKit.toLowerCase(splitLine[1]).split(Symbol.SPACE);
                    for (String flag : flags) {
                        if ("lm".equals(flag)) {
                            cpu64bit = true;
                            break;
                        }
                    }
                    break;

                case "features":
                    if (Arrays.asList(Pattern.SPACES_PATTERN.split(splitLine[1].trim())).contains("zarch")) {
                        cpu64bit = true;
                    }
                    break;

                case "isa":
                    if (splitLine[Normal._1].startsWith("rv64")) {
                        cpu64bit = true;
                    }
                    break;

                case "stepping":
                    cpuStepping = splitLine[1];
                    break;

                case "version":
                    s390Version = splitLine[1];
                    break;

                case "identification":
                    s390Ident = splitLine[1];
                    break;

                case "machine":
                    s390Machine = splitLine[1];
                    break;

                case "cpu variant":
                    if (!armStepping.toString().startsWith("r")) {
                        // CPU variant format always starts with 0x
                        int rev = Parsing.parseLastInt(splitLine[1], 0);
                        armStepping.insert(0, "r" + rev);
                    }
                    break;

                case "cpu revision":
                    if (!armStepping.toString().contains("p")) {
                        armStepping.append('p').append(splitLine[1]);
                    }
                    break;

                case "model":
                    cpuModel = splitLine[1];
                    break;

                case "cpu part":
                    armPart = splitLine[Normal._1];
                    break;

                case "cpu family":
                    cpuFamily = splitLine[1];
                    break;

                case "cpu mhz":
                    cpuFreq = Parsing.parseHertz(splitLine[1]);
                    break;

                case "cpu mhz static":
                    cpuFreq = Parsing.parseHertz(splitLine[Normal._1].trim() + " MHz");
                    break;

                default:
                    // Do nothing
            }
        }
        if (!armPart.isEmpty()) {
            cpuModel = armPart;
        }
        String s390ProcessorId = Normal.EMPTY;
        if (cpuVendor.startsWith("IBM/S390") && !s390Machine.isEmpty()) {
            cpuModel = s390Machine;
            if (cpuName.isEmpty()) {
                cpuName = s390Name(s390Machine);
            }
            if (!s390Version.isEmpty() && !s390Ident.isEmpty()) {
                s390ProcessorId = s390Version + s390Ident + s390Machine;
            }
        }
        if (cpuName.isEmpty()) {
            String core = "0x41".equalsIgnoreCase(cpuVendor) ? Builder.readProperties(Builder._ARCHITECTURE_PROPERTIES)
                    .getProperty(String.format(Locale.ROOT, "arm.0x%03x", Parsing.hexStringToInt(cpuModel, -1))) : null;
            cpuName = core == null ? Builder.getStringFromFile(ProcPath.MODEL).trim() : core;
        }
        if (cpuName.contains("Hz")) {
            // if Name contains CPU vendor frequency, ignore cpuinfo and use it
            cpuFreq = -1L;
        } else {
            // Try lshw and use it in preference to cpuinfo
            long cpuCapacity = LSHW_CAPACITY.get();
            if (cpuCapacity > cpuFreq) {
                cpuFreq = cpuCapacity;
            }
        }
        if (cpuFreq <= Normal._0 && !cpuName.contains("Hz") && cpuVendor.startsWith("0x")) {
            cpuFreq = queryArmVendorFreq(SysPath.CPU + "cpufreq");
        }
        if (cpuStepping.isEmpty()) {
            cpuStepping = armStepping.toString();
        }
        if (!armArchitecture.isEmpty() && isArm64bit(armArchitecture, cpuVendor, cpuModel)) {
            cpu64bit = true;
        }
        processorID = s390ProcessorId.isEmpty() ? getProcessorID(cpuVendor, cpuStepping, cpuModel, cpuFamily, flags)
                : s390ProcessorId;
        if (cpuVendor.startsWith("0x") || cpuModel.isEmpty() || cpuName.isEmpty()) {
            List<String> lscpu = Executor.runNative("lscpu");
            for (String line : lscpu) {
                if (line.startsWith("Vendor ID:") && !cpuVendor.startsWith("0x")) {
                    cpuVendor = line.replace("Vendor ID:", Normal.EMPTY).trim();
                } else if (line.startsWith("Model name:")) {
                    String modelName = line.replace("Model name:", Normal.EMPTY).trim();
                    if (Symbol.MINUS.equals(modelName)) {
                        continue;
                    }
                    cpuModel = cpuModel.isEmpty() ? modelName : cpuModel;
                    cpuName = cpuName.isEmpty() ? modelName : cpuName;
                }
            }
        }
        return new CentralProcessor.ProcessorIdentifier(cpuVendor, Parsing.getStringValueOrUnknown(cpuName), cpuFamily,
                cpuModel, cpuStepping, processorID, cpu64bit || Platform.is64Bit(), cpuFreq);
    }

    /**
     * Tests whether an ARM processor implements AArch64. ARMv8-A and later application cores do so except for the
     * 32-bit-only Cortex-A32.
     *
     * @param architecture the CPU architecture value
     * @param implementer  the CPU implementer value
     * @param part         the CPU part value
     * @return whether the processor is 64-bit capable
     */
    private static boolean isArm64bit(String architecture, String implementer, String part) {
        if ("AArch64".equalsIgnoreCase(architecture)) {
            return true;
        }
        return Parsing.parseIntOrDefault(architecture, Normal._0) >= Normal._8
                && !("0x41".equalsIgnoreCase(implementer) && "0xd01".equalsIgnoreCase(part));
    }

    /**
     * Reads the highest hardware frequency of the ARM CPU frequency policies.
     *
     * @param cpufreq the directory containing the policy directories
     * @return the frequency in hertz, or {@code -1} if unavailable
     */
    static long queryArmVendorFreq(String cpufreq) {
        try (Stream<Path> policies = Files.list(Paths.get(cpufreq))) {
            long khz = policies.filter(p -> p.getFileName().toString().startsWith("policy"))
                    .mapToLong(p -> Builder.getLongFromFile(p.resolve("cpuinfo_max_freq").toString())).max().orElse(0L);
            return khz > Normal._0 ? khz * Normal._1000 : -1L;
        } catch (IOException e) {
            return -1L;
        }
    }

    /**
     * Returns the init processor counts result.
     *
     * @return the init processor counts result
     */
    @Override
    protected Tuple initProcessorCounts() {
        // Attempt to read from sysfs
        Tuple topology = LinuxOperatingSystem.HAS_UDEV ? readTopologyFromUdev() : readTopologyFromSysfs();
        // This sometimes fails so fall back to CPUID
        if (ObjectKit.isEmpty(topology.get(0))) {
            topology = readTopologyFromCpuinfo();
        }
        List<CentralProcessor.LogicalProcessor> logProcs = topology.get(0);
        List<CentralProcessor.ProcessorCache> caches = addMissingCaches(
                topology.get(1),
                parseCachesFromCpuinfo(Builder.readFile(ProcPath.CPUINFO)));
        Map<Integer, Integer> coreEfficiencyMap = topology.get(2);
        Map<Integer, String> modAliasMap = topology.get(3);
        // Failsafe
        if (logProcs.isEmpty()) {
            logProcs.add(new CentralProcessor.LogicalProcessor(0, 0, 0));
        }
        if (coreEfficiencyMap.isEmpty()) {
            coreEfficiencyMap.put(Normal._0, Normal._0);
        }
        applyHybridCoreTypes(coreEfficiencyMap, logProcs, Builder.getStringFromFile(SysPath.HYBRID_PERFORMANCE_CPUS));
        // Sort
        logProcs.sort(Comparator.comparingInt(CentralProcessor.LogicalProcessor::getProcessorNumber));

        List<CentralProcessor.PhysicalProcessor> physProcs = coreEfficiencyMap.entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).map(e -> {
                    int pkgId = e.getKey() >> 16;
                    int coreId = e.getKey() & 0xffff;
                    return new CentralProcessor.PhysicalProcessor(pkgId, coreId, e.getValue(),
                            modAliasMap.getOrDefault(e.getKey(), Normal.EMPTY));
                }).collect(Collectors.toList());
        List<String> featureFlags = CpuInfo.queryFeatureFlags();
        return new Tuple(logProcs, physProcs, caches, featureFlags);
    }

    /**
     * Marks Intel hybrid performance cores when the kernel publishes no per-core capacity values.
     *
     * @param coreEfficiencyMap efficiencies keyed by package and core
     * @param logProcs          the logical processors
     * @param performanceCpus   the performance-core PMU CPU list
     */
    static void applyHybridCoreTypes(
            Map<Integer, Integer> coreEfficiencyMap,
            List<CentralProcessor.LogicalProcessor> logProcs,
            String performanceCpus) {
        if (performanceCpus.isEmpty()
                || coreEfficiencyMap.values().stream().anyMatch(efficiency -> efficiency != Normal._0)) {
            return;
        }
        Set<Integer> performance = new HashSet<>(Parsing.parseHyphenatedIntList(performanceCpus));
        for (CentralProcessor.LogicalProcessor processor : logProcs) {
            if (performance.contains(processor.getProcessorNumber())) {
                coreEfficiencyMap.put(
                        (processor.getPhysicalPackageNumber() << Normal._16) + processor.getPhysicalProcessorNumber(),
                        Normal._1);
            }
        }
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
        int retval = LinuxLibc.INSTANCE.getloadavg(average, nelem);
        if (retval < 0) {
            return querySystemLoadAverageFromProc(nelem);
        }
        if (retval < nelem) {
            for (int i = retval; i < average.length; i++) {
                average[i] = -1d;
            }
        }
        return average;
    }

    /**
     * Queries the processor cpu load ticks.
     *
     * @return the query processor cpu load ticks result
     */
    @Override
    public long[][] queryProcessorCpuLoadTicks() {
        return processorCpuLoadTicks(procStat.get());
    }

    /**
     * Converts a per-CPU procfs sample to milliseconds.
     *
     * @param lines the procfs sample
     * @return the ticks for each logical CPU
     */
    private long[][] processorCpuLoadTicks(List<String> lines) {
        long[][] ticks = CpuStat.parseProcessorCpuLoadTicks(lines, getLogicalProcessorCount());
        // In rare cases, /proc/stat reading fails. If so, try again.
        // In theory we should check all of them, but on failure we can expect all 0's
        // so we only need to check for processor 0
        if (ticks.length > Normal._0 && LongStream.of(ticks[Normal._0]).sum() == Normal._0) {
            ticks = CpuStat.parseProcessorCpuLoadTicks(Builder.readFile(ProcPath.STAT), getLogicalProcessorCount());
        }
        // convert the Linux Jiffies to Milliseconds.
        long hz = LinuxOperatingSystem.getHz();
        for (int i = 0; i < ticks.length; i++) {
            for (int j = 0; j < ticks[i].length; j++) {
                ticks[i][j] = ticks[i][j] * 1000L / hz;
            }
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
        long[] freqs = new long[getLogicalProcessorCount()];
        List<String> paths = CPU_FREQ_PATHS.get();
        if (paths.isEmpty() && queryCurrentFreqFromSysfs(freqs)) {
            return freqs;
        }
        long max = Normal._0;
        for (String path : paths) {
            int cpu = processorNumber(path);
            if (cpu >= Normal._0 && cpu < freqs.length) {
                freqs[cpu] = Builder.getLongFromFile(path + "/cpufreq/scaling_cur_freq");
                if (freqs[cpu] == Normal._0) {
                    freqs[cpu] = Builder.getLongFromFile(path + "/cpufreq/cpuinfo_cur_freq");
                }
                max = Math.max(max, freqs[cpu]);
            }
        }
        if (max > Normal._0) {
            for (int i = Normal._0; i < freqs.length; i++) {
                freqs[i] *= Normal._1000;
            }
            return freqs;
        }
        return queryCurrentFreqFromCpuInfo(freqs);
    }

    /**
     * Enumerates the sysfs CPU paths exposed by udev.
     *
     * @return The available CPU paths.
     */
    private static List<String> queryCpuFrequencyPaths() {
        if (!LinuxOperatingSystem.HAS_UDEV) {
            return Collections.emptyList();
        }
        UdevContext udev = Udev.INSTANCE.udev_new();
        if (udev == null) {
            return Collections.emptyList();
        }
        List<String> paths = new ArrayList<>();
        try {
            UdevEnumerate enumerate = udev.enumerateNew();
            if (enumerate != null) {
                try {
                    enumerate.addMatchSubsystem("cpu");
                    enumerate.scanDevices();
                    for (UdevListEntry entry = enumerate.getListEntry(); entry != null; entry = entry.getNext()) {
                        String path = entry.getName();
                        if (path != null) {
                            paths.add(path);
                        }
                    }
                } finally {
                    enumerate.unref();
                }
            }
        } finally {
            udev.unref();
        }
        return paths;
    }

    /**
     * Queries the maximum rated frequency.
     *
     * @return The maximum rated frequency.
     */
    @Override
    public long queryMaxFreq() {
        List<String> paths = CPU_FREQ_PATHS.get();
        long policyMax = queryMaxFreqFromSysfs();
        if (!paths.isEmpty()) {
            String path = paths.get(Normal._0);
            int slash = path.lastIndexOf(Symbol.C_SLASH);
            if (slash > Normal._0) {
                policyMax = queryMaxFreqFromCpuFreqPath(path.substring(Normal._0, slash) + "/cpufreq");
            }
        }
        // Check lshw as a backup
        long lshwMax = LSHW_CAPACITY.get();
        CentralProcessor.ProcessorIdentifier identifier = getProcessorIdentifier();
        boolean rated = identifier.getName().contains("Hz") || identifier.getVendor().startsWith("IBM/S390");
        long max = LongStream.of(policyMax, lshwMax, rated ? identifier.getVendorFreq() : -1L).max().orElse(-1L);
        return max > Normal._0 ? max : -1L;
    }

    /**
     * Queries the context switches.
     *
     * @return the query context switches result
     */
    @Override
    public long queryContextSwitches() {
        return CpuStat.parseContextSwitches(procStat.get());
    }

    /**
     * Queries the interrupts.
     *
     * @return the query interrupts result
     */
    @Override
    public long queryInterrupts() {
        return CpuStat.parseInterrupts(procStat.get());
    }

    /**
     * Opens a CPU statistics session that reads Linux procfs counters directly on each sample.
     *
     * @return a new, open CPU statistics session
     */
    @Override
    public CpuStats createStatsSession() {
        return new QueryingCpuStats() {

            /**
             * Reads system-wide CPU ticks from a fresh {@code /proc/stat} sample.
             *
             * @return cumulative CPU ticks by tick type, in milliseconds
             */
            @Override
            protected long[] querySystemCpuLoadTicks() {
                return systemCpuLoadTicks(Builder.readFile(ProcPath.STAT));
            }

            /**
             * Reads ticks for each logical processor from a fresh {@code /proc/stat} sample.
             *
             * @return cumulative ticks in milliseconds, indexed by logical processor and tick type
             */
            @Override
            protected long[][] queryProcessorCpuLoadTicks() {
                return processorCpuLoadTicks(Builder.readFile(ProcPath.STAT));
            }

            /**
             * Reads the context switch counter from a fresh {@code /proc/stat} sample.
             *
             * @return the cumulative context switch count, or {@code 0} if unavailable
             */
            @Override
            protected long queryContextSwitches() {
                return CpuStat.parseContextSwitches(Builder.readFile(ProcPath.STAT));
            }

            /**
             * Reads the interrupt counter from a fresh {@code /proc/stat} sample.
             *
             * @return the cumulative interrupt count, or {@code 0} if unavailable
             */
            @Override
            protected long queryInterrupts() {
                return CpuStat.parseInterrupts(Builder.readFile(ProcPath.STAT));
            }

        };
    }

    /**
     * Reads the CPU index from the last component of a sysfs path.
     *
     * @param path the CPU sysfs path
     * @return the CPU index
     */
    private static int processorNumber(String path) {
        return Parsing.getFirstIntValue(path.substring(path.lastIndexOf(Symbol.C_SLASH) + Normal._1));
    }

}
