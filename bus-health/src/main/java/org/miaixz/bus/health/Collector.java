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
package org.miaixz.bus.health;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

import org.miaixz.bus.core.lang.Keys;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.BeanKit;
import org.miaixz.bus.core.xyz.CollKit;
import org.miaixz.bus.core.xyz.DateKit;
import org.miaixz.bus.core.xyz.LambdaKit;
import org.miaixz.bus.core.xyz.NetKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.core.xyz.ThreadKit;
import org.miaixz.bus.health.builtin.*;
import org.miaixz.bus.health.builtin.hardware.*;
import org.miaixz.bus.health.builtin.software.ApplicationInfo;
import org.miaixz.bus.health.builtin.software.AvailableUpdates;
import org.miaixz.bus.health.builtin.software.CgroupInfo;
import org.miaixz.bus.health.builtin.software.FileSystem;
import org.miaixz.bus.health.builtin.software.InternetProtocolStats;
import org.miaixz.bus.health.builtin.software.NetworkParams;
import org.miaixz.bus.health.builtin.software.OSFileStore;
import org.miaixz.bus.health.builtin.software.OSProcess;
import org.miaixz.bus.health.builtin.software.OSService;
import org.miaixz.bus.health.builtin.software.OperatingSystem;

/**
 * Collects local operating-system, hardware, process, JVM, and runtime health information.
 *
 * @author Kimi Liu
 */
public class Collector {

    /**
     * Creates a new Collector instance.
     */
    public Collector() {
        // No initialization required.
    }

    /**
     * Appends system or hardware information to the result map based on the type.
     *
     * @param type The type identifier.
     * @param map  The result map.
     */
    public void append(String type, Map<String, Object> map) {
        switch (StringKit.toLowerCase(type)) {
            case TID.HOST:
                map.put(type, getHost());
                break;

            case TID.CPU:
                map.put(type, getCpu());
                break;

            case TID.DISK:
                map.put(type, getDisk());
                break;

            case TID.JVM:
                map.put(type, getJvm());
                break;

            case TID.MEMORY:
                map.put(type, getMemory());
                break;

            case TID.ALL_DISK:
                appendAllDisk(type, map);
                break;

            case TID.PROCESS:
                appendProcessList(10, type, map);
                break;

            case TID.SYSTEM:
                map.put(type, getComputerSystem());
                break;

            case TID.PROCESSOR:
                map.put(type, getProcessor());
                break;

            case TID.HARDWARE:
                appendHardware(type, map);
                break;

            case TID.POWERSOURCES:
                map.put(type, getPowerSourceInfo());
                break;

            case TID.NETWORKIFS:
                map.put(type, getNetworkInfo());
                break;

            default:
                break;
        }
        map.put("timestamp", DateKit.current());
    }

    /**
     * Appends all disk usage information to the result map.
     *
     * @param type The type identifier.
     * @param map  The result map.
     */
    public void appendAllDisk(String type, Map<String, Object> map) {
        List<Disk> diskList = getDisk();
        if (CollKit.isNotEmpty(diskList)) {
            long usableSpace = 0;
            long totalSpace = 0;
            for (Disk disk : diskList) {
                usableSpace += disk.getUsedSpace();
                totalSpace += disk.getTotalSpace();
            }
            double usedSize = (totalSpace - usableSpace);
            map.put(type, Formats.round((usedSize / totalSpace) * 100));
        }
    }

    /**
     * Appends hardware information to the result map.
     *
     * @param type The type identifier.
     * @param map  The result map.
     */
    public void appendHardware(String type, Map<String, Object> map) {
        HardwareAbstractionLayer hardware = getHardware();
        Map<String, Object> hardwareMap = new HashMap<>();
        hardwareMap.put(TID.MEMORY, memoryDetails(hardware.getMemory()));
        hardwareMap.put(
                LambdaKit.getFieldName(HardwareAbstractionLayer::getSensors),
                sensorDetails(hardware.getSensors()));
        hardwareMap.put(
                LambdaKit.getFieldName(HardwareAbstractionLayer::getLogicalVolumeGroups),
                hardware.getLogicalVolumeGroups().stream().map(Collector::volumeGroupDetails).toList());
        hardwareMap.put(
                LambdaKit.getFieldName(HardwareAbstractionLayer::getSoundCards),
                hardware.getSoundCards().stream().map(Collector::soundCardDetails).toList());
        hardwareMap.put(
                LambdaKit.getFieldName(HardwareAbstractionLayer::getBluetoothDevices),
                hardware.getBluetoothDevices().stream().map(Collector::bluetoothDetails).toList());
        hardwareMap.put(
                LambdaKit.getFieldName(HardwareAbstractionLayer::getGraphicsCards),
                hardware.getGraphicsCards().stream().map(Collector::graphicsDetails).toList());
        hardwareMap.put(
                LambdaKit.getFieldName(HardwareAbstractionLayer::getDisplays),
                hardware.getDisplays().stream().map(Collector::displayDetails).toList());
        hardwareMap.put(
                LambdaKit.getFieldName(HardwareAbstractionLayer::getDiskStores),
                hardware.getDiskStores().stream().map(Collector::diskDetails).toList());
        hardwareMap.put(
                LambdaKit.getFieldName(HardwareAbstractionLayer::getPowerSources),
                hardware.getPowerSources().stream().map(Collector::powerSourceDetails).toList());
        hardwareMap.put(
                LambdaKit.<HardwareAbstractionLayer, List<NetworkIF>>getFieldName(
                        HardwareAbstractionLayer::getNetworkIFs),
                hardware.getNetworkIFs().stream().map(Collector::networkDetails).toList());
        map.put(type, hardwareMap);
    }

    /**
     * Gets a list of processes sorted by CPU usage in descending order.
     *
     * @param limitNumber The maximum number of processes to return.
     * @param type        The type identifier.
     * @param map         The result map.
     */
    public void appendProcessList(Integer limitNumber, String type, Map<String, Object> map) {
        List<OSProcess> processList = getOperatingSystem()
                .getProcesses(null, OperatingSystem.ProcessSorting.CPU_DESC, limitNumber);
        List<Map<String, Object>> processMapList = new ArrayList<>();
        for (OSProcess process : processList) {
            Map<String, Object> processMap = BeanKit.beanToMap(
                    new ProcessSummary(process.getName(), process.getProcessID(),
                            Formats.round(process.getProcessCpuLoadCumulative()), null, null),
                    false,
                    true);
            processMapList.add(processMap);
        }
        map.put(type, processMapList);
    }

    /**
     * Gets system or hardware information based on a list of types.
     *
     * @param list The list of types.
     * @return A map containing the specified types of information.
     */
    public Map<String, Object> get(List<String> list) {
        Map<String, Object> map = new HashMap<>(5);
        for (String type : list) {
            append(type, map);
        }
        return map;
    }

    /**
     * Gets all supported monitoring information for the system.
     *
     * @return A map containing all types of information.
     */
    public Map<String, Object> getAll() {
        return get(TID.ALL_TID);
    }

    /**
     * Builds a human-readable diagnostic report without changing the fields or cost of {@link #getAll()}. The collector
     * reads installed packages and locally available updates, samples CPU counters one second apart and then inspects
     * the hardware and operating system. Command lines and environment variables are not included. The report can
     * contain hardware identifiers, user names and local network addresses.
     *
     * @param progress Receives the name of each section before it is collected.
     * @return The report with each section terminated by a newline.
     */
    public String buildReport(Consumer<String> progress) {
        return buildReport(getHardware(), getOperatingSystem(), progress);
    }

    /**
     * Builds a detailed report from the supplied sources. This form lets callers reuse the same processor, package
     * inventory and operating-system snapshots across reports. Unlike the map returned by {@link #getAll()}, the result
     * is intended for reading, not for parsing.
     *
     * @param hardware The hardware inventory and sensors.
     * @param os       The operating system supplying processes, updates and network counters.
     * @param progress Receives the name of each section as collection begins.
     * @return A newline-terminated diagnostic report.
     */
    public static String buildReport(HardwareAbstractionLayer hardware, OperatingSystem os, Consumer<String> progress) {
        Objects.requireNonNull(progress, "progress");
        List<String> lines = new ArrayList<>();
        printOperatingSystem(lines, os);
        progress.accept("Checking Installed Apps...");
        printInstalledApps(lines, os.getInstalledApplications());
        progress.accept("Checking Available Updates...");
        printAvailableUpdates(lines, os.getAvailableUpdates());

        progress.accept("Checking computer system...");
        printComputerSystem(lines, hardware.getComputerSystem());
        progress.accept("Checking virtualization...");
        printVirtualization(lines, hardware);
        progress.accept("Checking Processor...");
        CentralProcessor processor = hardware.getProcessor();
        printProcessor(lines, processor);
        progress.accept("Checking Memory...");
        GlobalMemory memory = hardware.getMemory();
        printMemory(lines, memory);
        progress.accept("Checking CPU...");
        printCpu(lines, processor);
        progress.accept("Checking Processes...");
        printProcesses(lines, os, memory);
        progress.accept("Checking Services...");
        printServices(lines, os);
        progress.accept("Checking Sensors...");
        printSensors(lines, hardware.getSensors());
        progress.accept("Checking Power sources...");
        printPowerSources(lines, hardware.getPowerSources());
        progress.accept("Checking Disks...");
        printDisks(lines, hardware.getDiskStores());
        progress.accept("Checking Logical Volume Groups ...");
        printLVgroups(lines, hardware.getLogicalVolumeGroups());
        progress.accept("Checking File System...");
        printFileSystem(lines, os.getFileSystem());
        progress.accept("Checking Network interfaces...");
        printNetworkInterfaces(lines, hardware.getNetworkIFs());
        progress.accept("Checking Network parameters...");
        printNetworkParameters(lines, os.getNetworkParams());
        progress.accept("Checking IP statistics...");
        printInternetProtocolStats(lines, os.getInternetProtocolStats());
        progress.accept("Checking Displays...");
        printDisplays(lines, hardware.getDisplays());
        progress.accept("Checking USB Devices...");
        printUsbDevices(lines, hardware.getUsbDevices(true));
        progress.accept("Checking Bluetooth Devices...");
        printBluetoothDevices(lines, hardware.getBluetoothDevices());
        progress.accept("Checking Sound Cards...");
        printSoundCards(lines, hardware.getSoundCards());
        progress.accept("Checking Graphics Cards...");
        printGraphicsCards(lines, hardware.getGraphicsCards());
        progress.accept("Checking Printers...");
        printPrinters(lines, hardware.getPrinters());

        StringBuilder report = new StringBuilder();
        for (String line : lines) {
            report.append(line);
            if (!line.endsWith(Symbol.LF)) {
                report.append(Symbol.LF);
            }
        }
        return report.toString();
    }

    /**
     * Adds a section heading and the items returned by one inventory query.
     *
     * @param lines   The report lines.
     * @param heading Section name.
     * @param items   The items to list in source order.
     */
    private static void appendItems(List<String> lines, String heading, List<?> items) {
        lines.add(heading + Symbol.COLON);
        if (items.isEmpty()) {
            lines.add(" None detected.");
        } else {
            items.forEach(item -> lines.add(Symbol.SPACE + item));
        }
    }

    /**
     * Prints the update count and the first five packages without refreshing a repository.
     *
     * @param lines   The report lines.
     * @param updates The package manager snapshot, including the last check in epoch milliseconds.
     */
    public static void printAvailableUpdates(List<String> lines, AvailableUpdates updates) {
        long checked = updates.getLastChecked();
        lines.add(
                "Available updates: " + updates.getUpdates().size() + " (last checked: "
                        + (checked > 0L ? Instant.ofEpochMilli(checked) : Normal.UNKNOWN) + ")");
        updates.getUpdates().stream().limit(Normal._5).forEach(update -> lines.add(Symbol.SPACE + update));
    }

    /**
     * Samples load one second apart using a single counter session and releases its native handles on exit.
     *
     * @param lines     The report lines.
     * @param processor The processor supplying counters and frequency information.
     */
    public static void printCpu(List<String> lines, CentralProcessor processor) {
        try (CpuStats stats = processor.createStatsSession()) {
            long[] system = stats.getSystemCpuLoadTicks();
            long[][] cores = stats.getProcessorCpuLoadTicks();
            ThreadKit.sleep(Normal._1000);
            double load = processor.getSystemCpuLoadBetweenTicks(system, stats.getSystemCpuLoadTicks());
            double[] loads = processor.getProcessorCpuLoadBetweenTicks(cores, stats.getProcessorCpuLoadTicks());
            lines.add(String.format(Locale.ROOT, "CPU load: %.1f%%", load * Normal._100));
            StringJoiner perCpu = new StringJoiner(", ");
            for (double value : loads) {
                perCpu.add(String.format(Locale.ROOT, "%.1f%%", value * Normal._100));
            }
            lines.add("CPU load per logical processor: " + perCpu);
            lines.add("Context switches: " + stats.getContextSwitches() + ", interrupts: " + stats.getInterrupts());
            lines.add("Current frequencies (Hz): " + Arrays.toString(stats.getCurrentFreq()));
        }
        lines.add("Load averages: " + Arrays.toString(processor.getSystemLoadAverage(Normal._3)));
        lines.add("CPU features: " + processor.getFeatureFlags());
    }

    /**
     * Prints at most five installed applications in the order returned by the system.
     *
     * @param lines                 The report lines.
     * @param installedApplications The cached software inventory.
     */
    public static void printInstalledApps(List<String> lines, List<ApplicationInfo> installedApplications) {
        lines.add("Apps:" + Symbol.SPACE);
        installedApplications.stream().limit(Normal._5).forEach(app -> lines.add(Symbol.SPACE + app));
    }

    /**
     * Prints the boot time in UTC, elapsed uptime, privilege level, sessions and container limits when applicable.
     *
     * @param lines The report lines.
     * @param os    The operating system to inspect.
     */
    public static void printOperatingSystem(List<String> lines, OperatingSystem os) {
        lines.add(String.valueOf(os));
        long boot = os.getSystemBootTime();
        lines.add("Booted: " + (boot > 0L ? Instant.ofEpochSecond(boot) : Normal.UNKNOWN));
        lines.add("Uptime: " + Formats.formatElapsedSecs(os.getSystemUptime()));
        lines.add("Running with" + (os.isElevated() ? Normal.EMPTY : "out") + " elevated permissions.");
        lines.add("Sessions:");
        os.getSessions().forEach(session -> lines.add(Symbol.SPACE + session));
        CgroupInfo group = os.getCgroupInfo();
        if (group.isContainerized()) {
            lines.add("Container: cgroup v" + group.getVersion());
            lines.add(
                    " CPU quota: " + (group.getCpuQuota() == CgroupInfo.UNLIMITED ? "unlimited"
                            : group.getCpuQuota() + " us"));
            lines.add(
                    " Effective CPUs: " + (group.getEffectiveCpus() == CgroupInfo.UNLIMITED_CPUS ? "unlimited"
                            : String.format(Locale.ROOT, "%.2f", group.getEffectiveCpus())));
            lines.add(
                    " Memory limit: " + (group.getMemoryLimit() == CgroupInfo.UNLIMITED_MEMORY ? "unlimited"
                            : Formats.formatBytes(group.getMemoryLimit())));
            lines.add(" Memory usage: " + Formats.formatBytes(group.getMemoryUsage()));
            lines.add(
                    " PID limit: " + (group.getPidLimit() == CgroupInfo.UNLIMITED ? "unlimited" : group.getPidLimit()));
            lines.add(" PID current: " + group.getPidCurrent());
        }
    }

    /**
     * Prints a bounded CPU-sorted process summary without arguments or environment variables.
     *
     * @param lines  The report lines.
     * @param os     The source of process and thread counters.
     * @param memory The memory used as the denominator for each process's resident usage.
     */
    public static void printProcesses(List<String> lines, OperatingSystem os, GlobalMemory memory) {
        lines.add("Processes: " + os.getProcessCount() + ", Threads: " + os.getThreadCount());
        long total = memory.getTotal();
        lines.add("   PID    CPU    MEM       RSS Name");
        for (OSProcess process : os.getProcesses(null, OperatingSystem.ProcessSorting.CPU_DESC, Normal._5)) {
            lines.add(
                    String.format(
                            Locale.ROOT,
                            " %5d %5.1f%% %5.1f%% %9s %s",
                            process.getProcessID(),
                            Normal._100 * process.getProcessCpuLoadCumulative(),
                            total > 0L ? Normal._100 * (double) process.getResidentMemory() / total : 0d,
                            Formats.formatBytes(process.getResidentMemory()),
                            process.getName()));
        }
    }

    /**
     * Prints processor topology and cache descriptions. Cache ordering does not identify the type of core that owns a
     * cache, so only the core-local levels are marked.
     *
     * @param lines     The report lines.
     * @param processor The processor to describe.
     */
    public static void printProcessor(List<String> lines, CentralProcessor processor) {
        lines.add(processor.toString());
        List<CentralProcessor.LogicalProcessor> logical = processor.getLogicalProcessors();
        List<CentralProcessor.PhysicalProcessor> physical = processor.getPhysicalProcessors();
        int maxEfficiency = physical.stream().mapToInt(CentralProcessor.PhysicalProcessor::getEfficiency).max()
                .orElse(0);
        lines.add(" Topology:");
        lines.add("  LogProc  P/E Proc  Pkg NUMA PGrp");
        for (CentralProcessor.PhysicalProcessor core : physical) {
            StringJoiner ids = new StringJoiner(Symbol.COMMA);
            int node = 0;
            int group = 0;
            for (CentralProcessor.LogicalProcessor cpu : logical) {
                if (cpu.getPhysicalPackageNumber() == core.getPhysicalPackageNumber()
                        && cpu.getPhysicalProcessorNumber() == core.getPhysicalProcessorNumber()) {
                    if (ids.length() == 0) {
                        node = cpu.getNumaNode();
                        group = cpu.getProcessorGroup();
                    }
                    ids.add(Integer.toString(cpu.getProcessorNumber()));
                }
            }
            lines.add(
                    String.format(
                            Locale.ROOT,
                            "  %7s %4s %4d %4d %4d %4d",
                            ids,
                            core.getEfficiency() == maxEfficiency ? "P" : "E",
                            core.getPhysicalProcessorNumber(),
                            core.getPhysicalPackageNumber(),
                            node,
                            group));
        }
        List<CentralProcessor.ProcessorCache> caches = processor.getProcessorCaches();
        if (!caches.isEmpty()) {
            lines.add(" Caches:");
            for (CentralProcessor.ProcessorCache cache : caches) {
                lines.add("  " + cache + (cache.getLevel() < Normal._3 ? " (per core)" : Normal.EMPTY));
            }
        }
    }

    /**
     * Gets the computer system information.
     *
     * @return The {@link ComputerSystem}.
     */
    public ComputerSystem getComputerSystem() {
        return getHardware().getComputerSystem();
    }

    /**
     * Prints bluetooth devices for the current inventory.
     *
     * @param lines The report lines.
     * @param items The bluetooth devices to report.
     */
    public static void printBluetoothDevices(List<String> lines, List<BluetoothDevice> items) {
        appendItems(lines, "Bluetooth Devices", items);
    }

    /**
     * Prints computer system and its firmware for the current inventory.
     *
     * @param lines  The report lines.
     * @param system The computer system and its firmware to report.
     */
    public static void printComputerSystem(List<String> lines, ComputerSystem system) {
        lines.add("System: " + system);
        lines.add(" Firmware: " + system.getFirmware());
        lines.add(" Baseboard: " + system.getBaseboard());
    }

    /**
     * Prints disk stores and their partitions for the current inventory.
     *
     * @param lines The report lines.
     * @param disks The disk stores and their partitions to report.
     */
    public static void printDisks(List<String> lines, List<HWDiskStore> disks) {
        lines.add("Disks:");
        for (HWDiskStore disk : disks) {
            lines.add(Symbol.SPACE + disk);
            disk.getPartitions().forEach(part -> lines.add(" |-- " + part));
        }
    }

    /**
     * Prints display identity and active modes for the current inventory.
     *
     * @param lines    The report lines.
     * @param displays The display identity and active modes to report.
     */
    public static void printDisplays(List<String> lines, List<Display> displays) {
        lines.add("Displays:");
        for (Display display : displays) {
            lines.add(Symbol.SPACE + display);
            lines.add("  Device Port: " + display.getDevicePort());
            lines.add("  Built In: " + display.isBuiltIn().map(String::valueOf).orElse(Normal.UNKNOWN));
            lines.add("  Primary: " + display.isPrimary().map(String::valueOf).orElse(Normal.UNKNOWN));
            lines.add("  Current Mode: " + display.getCurrentMode().map(String::valueOf).orElse(Normal.UNKNOWN));
        }
    }

    /**
     * Prints file descriptor usage and local file stores for the current inventory.
     *
     * @param lines The report lines.
     * @param fs    The file descriptor usage and local file stores to report.
     */
    public static void printFileSystem(List<String> lines, FileSystem fs) {
        lines.add("File System:");
        lines.add(" File Descriptors: " + fs.getOpenFileDescriptors() + Symbol.SLASH + fs.getMaxFileDescriptors());
        for (OSFileStore store : fs.getFileStores(true)) {
            long total = store.getTotalSpace();
            long free = store.getUsableSpace();
            String ratio = total > 0L ? String.format(Locale.ROOT, "%.1f%%", (double) free / total * Normal._100)
                    : Normal.UNKNOWN;
            lines.add(
                    " " + store.getName() + " (" + store.getType() + ") " + Formats.formatBytes(free) + " of "
                            + Formats.formatBytes(total) + " free (" + ratio + ") at " + store.getMount());
        }
    }

    /**
     * Prints graphics cards for the current inventory.
     *
     * @param lines The report lines.
     * @param items The graphics cards to report.
     */
    public static void printGraphicsCards(List<String> lines, List<GraphicsCard> items) {
        appendItems(lines, "Graphics Cards", items);
    }

    /**
     * Prints IPv4 and IPv6 transport statistics for the current inventory.
     *
     * @param lines The report lines.
     * @param ip    The IPv4 and IPv6 transport statistics to report.
     */
    public static void printInternetProtocolStats(List<String> lines, InternetProtocolStats ip) {
        lines.add("TCPv4: " + ip.getTCPv4Stats());
        lines.add("TCPv6: " + ip.getTCPv6Stats());
        lines.add("UDPv4: " + ip.getUDPv4Stats());
        lines.add("UDPv6: " + ip.getUDPv6Stats());
    }

    /**
     * Prints logical volume groups for the current inventory.
     *
     * @param lines The report lines.
     * @param items The logical volume groups to report.
     */
    public static void printLVgroups(List<String> lines, List<LogicalVolumeGroup> items) {
        if (!items.isEmpty()) {
            appendItems(lines, "Logical Volume Groups", items);
        }
    }

    /**
     * Prints physical and virtual memory for the current inventory.
     *
     * @param lines  The report lines.
     * @param memory The physical and virtual memory to report.
     */
    public static void printMemory(List<String> lines, GlobalMemory memory) {
        lines.add("Memory: " + memory);
        lines.add("Virtual memory: " + memory.getVirtualMemory());
        appendItems(lines, "Physical memory", memory.getPhysicalMemory());
    }

    /**
     * Prints network interfaces for the current inventory.
     *
     * @param lines The report lines.
     * @param items The network interfaces to report.
     */
    public static void printNetworkInterfaces(List<String> lines, List<NetworkIF> items) {
        if (items.isEmpty()) {
            lines.add("Network Interfaces: Unknown");
        } else {
            appendItems(lines, "Network Interfaces", items);
        }
    }

    /**
     * Prints network parameters for the current inventory.
     *
     * @param lines  The report lines.
     * @param params The network parameters to report.
     */
    public static void printNetworkParameters(List<String> lines, NetworkParams params) {
        lines.add("Network parameters: " + params);
    }

    /**
     * Prints power sources for the current inventory.
     *
     * @param lines The report lines.
     * @param items The power sources to report.
     */
    public static void printPowerSources(List<String> lines, List<PowerSource> items) {
        if (items.isEmpty()) {
            lines.add("Power Sources: Unknown");
        } else {
            appendItems(lines, "Power Sources", items);
        }
    }

    /**
     * Prints printers for the current inventory.
     *
     * @param lines The report lines.
     * @param items The printers to report.
     */
    public static void printPrinters(List<String> lines, List<Printer> items) {
        appendItems(lines, "Printers", items);
    }

    /**
     * Prints sensors for the current inventory.
     *
     * @param lines   The report lines.
     * @param sensors The sensors to report.
     */
    public static void printSensors(List<String> lines, Sensors sensors) {
        lines.add("Sensors: " + sensors);
    }

    /**
     * Prints running and stopped services for the current inventory.
     *
     * @param lines The report lines.
     * @param os    The running and stopped services to report.
     */
    public static void printServices(List<String> lines, OperatingSystem os) {
        List<OSService> services = os.getServices();
        lines.add("Services:" + Symbol.SPACE);
        for (OSService.State state : List.of(OSService.State.RUNNING, OSService.State.STOPPED)) {
            services.stream().filter(service -> service.getState() == state).limit(Normal._5).forEach(
                    service -> lines.add(
                            String.format(
                                    Locale.ROOT,
                                    " %5d  %7s  %s",
                                    service.getProcessID(),
                                    state,
                                    service.getName())));
        }
    }

    /**
     * Prints sound cards for the current inventory.
     *
     * @param lines The report lines.
     * @param items The sound cards to report.
     */
    public static void printSoundCards(List<String> lines, List<SoundCard> items) {
        appendItems(lines, "Sound Cards", items);
    }

    /**
     * Prints usb devices for the current inventory.
     *
     * @param lines The report lines.
     * @param items The usb devices to report.
     */
    public static void printUsbDevices(List<String> lines, List<UsbDevice> items) {
        appendItems(lines, "USB Devices", items);
    }

    /**
     * Prints the virtualization platform only when the hypervisor could be identified.
     *
     * @param lines    The report lines.
     * @param hardware The hardware inventory.
     */
    public static void printVirtualization(List<String> lines, HardwareAbstractionLayer hardware) {
        hardware.getVirtualization().ifPresent(name -> lines.add("Virtualization: " + name));
    }

    /**
     * Gets CPU information.
     *
     * @return A {@link Cpu} object.
     */
    public Cpu getCpu() {
        CentralProcessor centralProcessor = getProcessor();
        long[] prevTicks = centralProcessor.getSystemCpuLoadTicks();
        ThreadKit.sleep(600);
        long[] ticks = centralProcessor.getSystemCpuLoadTicks();
        long nice = ticks[CentralProcessor.TickType.NICE.getIndex()]
                - prevTicks[CentralProcessor.TickType.NICE.getIndex()];
        long irq = ticks[CentralProcessor.TickType.IRQ.getIndex()]
                - prevTicks[CentralProcessor.TickType.IRQ.getIndex()];
        long softirq = ticks[CentralProcessor.TickType.SOFTIRQ.getIndex()]
                - prevTicks[CentralProcessor.TickType.SOFTIRQ.getIndex()];
        long steal = ticks[CentralProcessor.TickType.STEAL.getIndex()]
                - prevTicks[CentralProcessor.TickType.STEAL.getIndex()];
        long sys = ticks[CentralProcessor.TickType.SYSTEM.getIndex()]
                - prevTicks[CentralProcessor.TickType.SYSTEM.getIndex()];
        long user = ticks[CentralProcessor.TickType.USER.getIndex()]
                - prevTicks[CentralProcessor.TickType.USER.getIndex()];
        long ioWait = ticks[CentralProcessor.TickType.IOWAIT.getIndex()]
                - prevTicks[CentralProcessor.TickType.IOWAIT.getIndex()];
        long idle = ticks[CentralProcessor.TickType.IDLE.getIndex()]
                - prevTicks[CentralProcessor.TickType.IDLE.getIndex()];
        long totalCpu = user + nice + sys + idle + ioWait + irq + softirq + steal;
        return Cpu.builder().physicalCores(centralProcessor.getPhysicalProcessorCount())
                .logicalCores(centralProcessor.getLogicalProcessorCount())
                .systemUsage(Formats.round(sys * 100.0 / totalCpu)).userUsage(Formats.round(user * 100.0 / totalCpu))
                .ioWait(Formats.round(ioWait * 100.0 / totalCpu))
                .totalUsage(Formats.round((totalCpu - idle) * 100.0 / totalCpu)).build();
    }

    /**
     * Gets disk usage information.
     *
     * @return A list of {@link Disk} objects.
     */
    public List<Disk> getDisk() {
        OperatingSystem operatingSystem = getOperatingSystem();
        FileSystem fileSystem = operatingSystem.getFileSystem();
        List<Disk> disks = new ArrayList<>();
        Iterable<OSFileStore> fsArray = fileSystem.getFileStores();
        for (OSFileStore fs : fsArray) {
            long total = fs.getTotalSpace();
            long usable = fs.getUsableSpace();
            disks.add(
                    Disk.builder().deviceName(fs.getName()).volumeName(fs.getVolume()).label(fs.getLabel())
                            .logicalVolumeName(fs.getLogicalVolume()).mountPoint(fs.getMount())
                            .description(fs.getDescription()).mountOptions(fs.getOptions()).filesystemType(fs.getType())
                            .uuid(fs.getUUID()).totalSpace(total).usedSpace(total - usable).freeSpace(usable)
                            .usagePercent(total > 0 ? Formats.round((total - usable) * 100.0 / total) : 0.0).build());
        }
        return disks;
    }

    /**
     * Gets the hardware abstraction layer information.
     *
     * @return The {@link HardwareAbstractionLayer}.
     */
    public HardwareAbstractionLayer getHardware() {
        return Platform.INSTANCE.getHardware();
    }

    /**
     * Gets the system host information.
     *
     * @return A {@link Host} object.
     */
    public Host getHost() {
        long rxBytesBegin = 0;
        long txBytesBegin = 0;
        long rxPacketsBegin = 0;
        long txPacketsBegin = 0;
        HardwareAbstractionLayer hal = getHardware();
        List<NetworkIF> listBegin = hal.getNetworkIFs();
        for (NetworkIF net : listBegin) {
            rxBytesBegin += net.getBytesRecv();
            txBytesBegin += net.getBytesSent();
            rxPacketsBegin += net.getPacketsRecv();
            txPacketsBegin += net.getPacketsSent();
        }

        // Pause for 3 seconds to calculate the average
        ThreadKit.sleep(3000);

        long rxBytesEnd = 0;
        long txBytesEnd = 0;
        long rxPacketsEnd = 0;
        long txPacketsEnd = 0;
        List<NetworkIF> listEnd = hal.getNetworkIFs();
        for (NetworkIF net : listEnd) {
            rxBytesEnd += net.getBytesRecv();
            txBytesEnd += net.getBytesSent();
            rxPacketsEnd += net.getPacketsRecv();
            txPacketsEnd += net.getPacketsSent();
        }
        InetAddress inetAddress = NetKit.getLocalhostV4();
        return Host.builder().name(inetAddress.getHostName()).ip(inetAddress.getHostAddress())
                .os(Keys.get(Keys.OS_NAME)).osArch(Keys.get(Keys.OS_ARCH)).userDir(Keys.get(Keys.USER_DIR))
                .rxBytesPerSecond(Formats.round((rxBytesEnd - rxBytesBegin) / 3.0 / 1024))
                .txBytesPerSecond(Formats.round((txBytesEnd - txBytesBegin) / 3.0 / 1024))
                .rxPacketsPerSecond(Formats.round((rxPacketsEnd - rxPacketsBegin) / 3.0))
                .txPacketsPerSecond(Formats.round((txPacketsEnd - txPacketsBegin) / 3.0)).build();
    }

    /**
     * Gets JVM information.
     *
     * @return A {@link Jvm} object.
     */
    public Jvm getJvm() {
        Runtime runtime = Runtime.getRuntime();
        long jvmTotalMemoryByte = runtime.totalMemory();
        long freeMemoryByte = runtime.freeMemory();
        RuntimeMXBean runtimeMXBean = ManagementFactory.getRuntimeMXBean();
        return Jvm.builder().jdkVersion(Keys.get(Keys.JAVA_VERSION)).jdkHome(Keys.get(Keys.JAVA_HOME))
                .jdkName(runtimeMXBean.getVmName()).totalMemory(jvmTotalMemoryByte).maxMemory(runtime.maxMemory())
                .freeMemory(freeMemoryByte).usedMemory(jvmTotalMemoryByte - freeMemoryByte)
                .usagePercent(Formats.round((jvmTotalMemoryByte - freeMemoryByte) * 100.0 / jvmTotalMemoryByte))
                .startTime(runtimeMXBean.getStartTime()).uptime(runtimeMXBean.getUptime()).build();
    }

    /**
     * Retrieves a list of local IPv4 addresses.
     *
     * @return A list of {@link Inet4Address}.
     * @throws SocketException if a socket error occurs.
     */
    public static List<Inet4Address> getLocalIp4() throws SocketException {
        List<Inet4Address> addresses = new ArrayList<>(1);
        Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
        if (e == null) {
            return addresses;
        }
        while (e.hasMoreElements()) {
            NetworkInterface n = e.nextElement();
            if (!isValidInterface(n)) {
                continue;
            }
            Enumeration<InetAddress> ee = n.getInetAddresses();
            while (ee.hasMoreElements()) {
                InetAddress i = ee.nextElement();
                if (isValidAddress(i)) {
                    addresses.add((Inet4Address) i);
                }
            }
        }
        return addresses;
    }

    /**
     * Gets memory usage information.
     *
     * @return A {@link Memory} object.
     */
    public Memory getMemory() {
        GlobalMemory globalMemory = getHardware().getMemory();
        long totalByte = globalMemory.getTotal();
        long availableByte = globalMemory.getAvailable();
        return Memory.builder().total(Formats.formatBytes(totalByte))
                .used(Formats.formatBytes(totalByte - availableByte)).free(Formats.formatBytes(availableByte))
                .usage(Formats.round((totalByte - availableByte) * 100.0 / totalByte)).build();
    }

    /**
     * Gets the network interface information for the current system.
     *
     * @return A map containing network interface information.
     */
    public Map<String, Object> getNetworkInfo() {
        Map<String, Object> map = new HashMap<>(1);
        map.put("networkIFs", getHardware().getNetworkIFs());
        return map;
    }

    /**
     * Gets the operating system information.
     *
     * @return The {@link OperatingSystem}.
     */
    public OperatingSystem getOperatingSystem() {
        return Platform.INSTANCE.getOperatingSystem();
    }

    /**
     * Gets the power source information for the current system.
     *
     * @return A map containing power source information.
     */
    public Map<String, Object> getPowerSourceInfo() {
        Map<String, Object> map = new HashMap<>(1);
        map.put("powerSources", getHardware().getPowerSources());
        return map;
    }

    /**
     * Gets information for a specific process.
     *
     * @param pid The process ID.
     * @return A map containing information about the specified process.
     */
    public Map<String, Object> getProcessById(int pid) {
        OSProcess process = getOperatingSystem().getProcess(pid);
        if (process == null) {
            return new HashMap<>();
        }
        return BeanKit.beanToMap(
                new ProcessSummary(process.getName(), process.getProcessID(),
                        Formats.round(process.getProcessCpuLoadCumulative()), process.getResidentMemory(),
                        process.getState().toString()));
    }

    /**
     * Gets the central processor information.
     *
     * @return The {@link CentralProcessor}.
     */
    public CentralProcessor getProcessor() {
        return getHardware().getProcessor();
    }

    /**
     * Gets system or hardware information for a single type.
     *
     * @param type The type identifier.
     * @return A map containing the specified type of information.
     */
    public Map<String, Object> getSingle(String type) {
        Map<String, Object> map = new HashMap<>(1);
        append(type, map);
        return map;
    }

    /**
     * Returns the type of the operating system.
     *
     * @return The OS type from {@link Platform}.
     */
    public Object type() {
        return Platform.INSTANCE.getOSType();
    }

    /**
     * Reads the Bluetooth device identity and connection status.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> bluetoothDetails(BluetoothDevice value) {
        Map<String, Object> details = BeanKit.beanToMap(
                value,
                BluetoothDevice::getName,
                BluetoothDevice::getAddress,
                BluetoothDevice::getMajorDeviceClass,
                BluetoothDevice::isConnected,
                BluetoothDevice::isPaired,
                BluetoothDevice::getBatteryLevel,
                BluetoothDevice::getAdapterName);
        return details;
    }

    /**
     * Reads the physical disk identity, counters, and partitions.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> diskDetails(HWDiskStore value) {
        Map<String, Object> details = BeanKit.beanToMap(
                value,
                HWDiskStore::getName,
                HWDiskStore::getModel,
                HWDiskStore::getSerial,
                HWDiskStore::getSize,
                HWDiskStore::getReads,
                HWDiskStore::getReadBytes,
                HWDiskStore::getWrites,
                HWDiskStore::getWriteBytes,
                HWDiskStore::getCurrentQueueLength,
                HWDiskStore::getTransferTime,
                HWDiskStore::getTimeStamp);
        details.put(
                LambdaKit.getFieldName(HWDiskStore::getPartitions),
                value.getPartitions().stream().map(Collector::partitionDetails).toList());
        return details;
    }

    /**
     * Reads the public display information derived from the EDID.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> displayDetails(Display value) {
        DisplayInfo info = value.getDisplayInfo();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(LambdaKit.getFieldName(Display::getDisplayInfo), info == null ? null : displayInfoDetails(info));
        return details;
    }

    /**
     * Reads display identity, geometry, and preferred resolution.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> displayInfoDetails(DisplayInfo value) {
        Map<String, Object> details = BeanKit.beanToMap(
                value,
                DisplayInfo::getEdid,
                DisplayInfo::isEdidSynthetic,
                DisplayInfo::getManufacturerID,
                DisplayInfo::getProductID,
                DisplayInfo::getSerialNo,
                DisplayInfo::getWeek,
                DisplayInfo::getYear,
                DisplayInfo::getVersion,
                DisplayInfo::isDigital,
                DisplayInfo::getHcm,
                DisplayInfo::getVcm,
                DisplayInfo::getPreferredResolution,
                DisplayInfo::getModel,
                DisplayInfo::getProductSerialNumber);
        return details;
    }

    /**
     * Omits non-finite sensor values, which JSON cannot represent as numbers.
     *
     * @param value the reported measurement
     * @return the measurement, or {@code null} if it is unavailable
     */
    private static Double finiteMeasurement(double value) {
        return Double.isFinite(value) ? value : null;
    }

    /**
     * Reads the graphics card identity and video memory capacity.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> graphicsDetails(GraphicsCard value) {
        Map<String, Object> details = BeanKit.beanToMap(
                value,
                GraphicsCard::getName,
                GraphicsCard::getDeviceId,
                GraphicsCard::getVendor,
                GraphicsCard::getVersionInfo);
        details.putAll(BeanKit.beanToMap(new VideoMemory(value.getVRam())));
        return details;
    }

    /**
     * Checks if an address is an IPv4, site-local, and not a loopback address.
     *
     * @param address The address to check.
     * @return {@code true} if the address is valid, {@code false} otherwise.
     */
    private static boolean isValidAddress(InetAddress address) {
        return address instanceof Inet4Address && address.isSiteLocalAddress() && !address.isLoopbackAddress();
    }

    /**
     * Filters out loopback, point-to-point, inactive, and virtual network interfaces, and requires the interface name
     * to start with "eth" or "ens".
     *
     * @param ni The network interface.
     * @return {@code true} if the interface meets the criteria, {@code false} otherwise.
     * @throws SocketException if a socket error occurs.
     */
    private static boolean isValidInterface(NetworkInterface ni) throws SocketException {
        return !ni.isLoopback() && !ni.isPointToPoint() && ni.isUp() && !ni.isVirtual()
                && (ni.getName().startsWith("eth") || ni.getName().startsWith("ens"));
    }

    /**
     * Reads physical and virtual memory through the existing memory interface.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> memoryDetails(GlobalMemory value) {
        Map<String, Object> details = BeanKit
                .beanToMap(value, GlobalMemory::getTotal, GlobalMemory::getAvailable, GlobalMemory::getPageSize);
        details.put(
                LambdaKit.getFieldName(GlobalMemory::getVirtualMemory),
                virtualMemoryDetails(value.getVirtualMemory()));
        details.put(
                LambdaKit.getFieldName(GlobalMemory::getPhysicalMemory),
                value.getPhysicalMemory().stream().map(Collector::physicalMemoryDetails).toList());
        return details;
    }

    /**
     * Reads network interface identity, addresses, and traffic counters.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> networkDetails(NetworkIF value) {
        Map<String, Object> details = BeanKit.beanToMap(
                value,
                NetworkIF::getName,
                NetworkIF::getIndex,
                NetworkIF::getDisplayName,
                NetworkIF::getMacaddr,
                NetworkIF::getSubnetMasks,
                NetworkIF::getPrefixLengths,
                NetworkIF::getBytesRecv,
                NetworkIF::getBytesSent,
                NetworkIF::getPacketsRecv,
                NetworkIF::getPacketsSent,
                NetworkIF::getInErrors,
                NetworkIF::getOutErrors,
                NetworkIF::getInDrops,
                NetworkIF::getCollisions,
                NetworkIF::getSpeed,
                NetworkIF::getTimeStamp,
                NetworkIF::isKnownVmMacAddr);
        details.putAll(
                BeanKit.beanToMap(new NetworkAddresses(value.getMTU(), value.getIPv4addr(), value.getIPv6addr())));
        return details;
    }

    /**
     * Reads a disk partition identifier, size, and mount point.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> partitionDetails(HWPartition value) {
        Map<String, Object> details = BeanKit.beanToMap(
                value,
                HWPartition::getIdentification,
                HWPartition::getName,
                HWPartition::getType,
                HWPartition::getUuid,
                HWPartition::getLabel,
                HWPartition::getSize,
                HWPartition::getMajor,
                HWPartition::getMinor,
                HWPartition::getMountPoint);
        return details;
    }

    /**
     * Reads the reported attributes of a physical memory bank.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> physicalMemoryDetails(PhysicalMemory value) {
        Map<String, Object> details = BeanKit.beanToMap(
                value,
                PhysicalMemory::getBankLabel,
                PhysicalMemory::getCapacity,
                PhysicalMemory::getClockSpeed,
                PhysicalMemory::getManufacturer,
                PhysicalMemory::getMemoryType,
                PhysicalMemory::getPartNumber,
                PhysicalMemory::getSerialNumber);
        return details;
    }

    /**
     * Reads battery identity, capacity, charge state, and electrical measurements.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> powerSourceDetails(PowerSource value) {
        Map<String, Object> details = BeanKit.beanToMap(
                value,
                PowerSource::getName,
                PowerSource::getDeviceName,
                PowerSource::isPowerOnLine,
                PowerSource::isCharging,
                PowerSource::isDischarging,
                PowerSource::getCurrentCapacity,
                PowerSource::getMaxCapacity,
                PowerSource::getDesignCapacity,
                PowerSource::getCycleCount,
                PowerSource::getChemistry,
                PowerSource::getSerialNumber,
                PowerSource::getManufacturer);
        details.put(
                LambdaKit.getFieldName(PowerSource::getRemainingCapacityPercent),
                finiteMeasurement(value.getRemainingCapacityPercent()));
        details.put(
                LambdaKit.getFieldName(PowerSource::getTimeRemainingEstimated),
                finiteMeasurement(value.getTimeRemainingEstimated()));
        details.put(
                LambdaKit.getFieldName(PowerSource::getTimeRemainingInstant),
                finiteMeasurement(value.getTimeRemainingInstant()));
        details.put(LambdaKit.getFieldName(PowerSource::getAmperage), finiteMeasurement(value.getAmperage()));
        details.put(
                LambdaKit.getFieldName(PowerSource::getPowerUsageRate),
                finiteMeasurement(value.getPowerUsageRate()));
        details.put(LambdaKit.getFieldName(PowerSource::getVoltage), finiteMeasurement(value.getVoltage()));
        details.put(LambdaKit.getFieldName(PowerSource::getTemperature), finiteMeasurement(value.getTemperature()));
        details.put(
                LambdaKit.getFieldName(PowerSource::getCapacityUnits),
                Objects.toString(value.getCapacityUnits(), null));
        details.put(
                LambdaKit.getFieldName(PowerSource::getManufactureDate),
                Objects.toString(value.getManufactureDate(), null));
        return details;
    }

    /**
     * Reads CPU temperature, voltage, and fan speeds.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> sensorDetails(Sensors value) {
        Map<String, Object> details = BeanKit.beanToMap(value, Sensors::getFanSpeeds);
        details.put(LambdaKit.getFieldName(Sensors::getCpuTemperature), finiteMeasurement(value.getCpuTemperature()));
        details.put(LambdaKit.getFieldName(Sensors::getCpuVoltage), finiteMeasurement(value.getCpuVoltage()));
        return details;
    }

    /**
     * Reads the sound card name, codec, and driver version.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> soundCardDetails(SoundCard value) {
        Map<String, Object> details = BeanKit
                .beanToMap(value, SoundCard::getName, SoundCard::getCodec, SoundCard::getDriverVersion);
        return details;
    }

    /**
     * Reads swap and virtual memory measurements.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> virtualMemoryDetails(VirtualMemory value) {
        Map<String, Object> details = BeanKit.beanToMap(
                value,
                VirtualMemory::getSwapTotal,
                VirtualMemory::getSwapUsed,
                VirtualMemory::getVirtualMax,
                VirtualMemory::getVirtualInUse,
                VirtualMemory::getSwapPagesIn,
                VirtualMemory::getSwapPagesOut);
        return details;
    }

    /**
     * Reads the volume group name and its physical and logical volume assignments.
     *
     * @param value hardware measurement source
     * @return the hardware detail values for the health response
     */
    private static Map<String, Object> volumeGroupDetails(LogicalVolumeGroup value) {
        Map<String, Object> details = BeanKit.beanToMap(
                value,
                LogicalVolumeGroup::getName,
                LogicalVolumeGroup::getPhysicalVolumes,
                LogicalVolumeGroup::getLogicalVolumes);
        return details;
    }

    /**
     * Process response retaining the established public names independently of the operating-system model.
     *
     * @param name   process display name
     * @param pid    operating-system process identity
     * @param cpu    cumulative CPU usage
     * @param memory resident memory, absent from the compact process list
     * @param state  process state, absent from the compact process list
     */
    public record ProcessSummary(String name, int pid, double cpu, Long memory, String state) {

    }

    /**
     * Network address names retained by the health contract when hardware getter capitalization differs.
     *
     * @param mtu      interface maximum transmission unit
     * @param ipv4addr interface IPv4 addresses
     * @param ipv6addr interface IPv6 addresses
     */
    public record NetworkAddresses(long mtu, String[] ipv4addr, String[] ipv6addr) {

    }

    /**
     * Video memory projection retaining the established capitalized response member.
     *
     * @param VRam video memory capacity in bytes
     */
    public record VideoMemory(long VRam) {

    }

}
