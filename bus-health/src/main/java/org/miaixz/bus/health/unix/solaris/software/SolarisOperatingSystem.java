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
package org.miaixz.bus.health.unix.solaris.software;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.sun.jna.platform.unix.solaris.Kstat2;
import com.sun.jna.platform.unix.solaris.LibKstat.Kstat;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.Platform;
import org.miaixz.bus.health.builtin.software.*;
import org.miaixz.bus.health.builtin.software.common.AbstractOperatingSystem;
import org.miaixz.bus.health.linux.driver.proc.ProcessStat;
import org.miaixz.bus.health.unix.shared.jna.SolarisLibc;
import org.miaixz.bus.health.unix.solaris.KstatKit;
import org.miaixz.bus.health.unix.solaris.KstatKit.KstatChain;
import org.miaixz.bus.health.unix.solaris.driver.PsInfo;
import org.miaixz.bus.health.unix.solaris.driver.Who;

/**
 * Solaris is a non-free Unix operating system originally developed by Sun Microsystems. It superseded the company's
 * earlier SunOS in 1993. In 2010, after the Sun acquisition by Oracle, it was renamed Oracle Solaris.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class SolarisOperatingSystem extends AbstractOperatingSystem {

    /**
     * Queries the packages installed on this operating system.
     *
     * @return the installed applications
     */
    @Override
    protected List<ApplicationInfo> queryInstalledApps() {
        return SolarisInstalledApps.queryInstalledApps();
    }

    /**
     * Queries available updates using the local Solaris Image Packaging System metadata.
     *
     * @return the available package updates, or {@code AvailableUpdates.NONE} if {@code pkg} cannot be queried
     */
    @Override
    protected org.miaixz.bus.health.builtin.software.AvailableUpdates queryAvailableUpdates() {
        return SolarisAvailableUpdates.queryAvailableUpdates();
    }

    /**
     * This static field identifies if the kstat2 library (available in Solaris 11.4 or greater) can be loaded.
     */
    public static final boolean HAS_KSTAT2;

    /**
     * The VERSION constant.
     */
    private static final String VERSION;

    /**
     * The BUILD_NUMBER constant.
     */
    private static final String BUILD_NUMBER;

    /**
     * The ALLOW_KSTAT2 constant.
     */
    private static final boolean ALLOW_KSTAT2 = Builder.get(Builder._UNIX_SOLARIS_ALLOWKSTAT2, true);

    /**
     * The BOOTTIME constant.
     */
    private static final long BOOTTIME = querySystemBootTime();

    static {
        String[] split = Pattern.SPACES_PATTERN.split(Executor.getFirstAnswer("uname -rv"));
        VERSION = split[0];
        BUILD_NUMBER = split.length > 1 ? split[1] : Normal.EMPTY;
    }

    static {
        Kstat2 lib = null;
        try {
            if (ALLOW_KSTAT2
                    && Platform.isSafeToLoad(System.mapLibraryName("kstat2"), System.getProperty("jna.library.path"))) {
                lib = Kstat2.INSTANCE;
            }
        } catch (UnsatisfiedLinkError e) {
            // 11.3 or earlier, no kstat2
        }
        HAS_KSTAT2 = lib != null;
    }

    /**
     * The uptimeSupplier value.
     */
    private final SupplierX<Long> uptimeSupplier = Memoizer
            .memoize(SolarisOperatingSystem::queryUptime, Memoizer.defaultExpiration());

    /**
     * Creates a new SolarisOperatingSystem instance.
     */
    public SolarisOperatingSystem() {
        // No initialization required.
    }

    /**
     * Queries the system boot time.
     *
     * @return the query system boot time result
     */
    private static long querySystemBootTime() {
        if (HAS_KSTAT2) {
            Object[] results = KstatKit.queryKstat2("kstat:/misc/unix/system_misc", "boot_time");
            if (results[0] != null) {
                return (long) results[0];
            }
        }
        try (KstatChain kc = KstatKit.openChain()) {
            Kstat ksp = kc.lookup("unix", 0, "system_misc");
            if (ksp != null && kc.read(ksp)) {
                return KstatKit.dataLookupLong(ksp, "boot_time");
            }
        }
        return System.currentTimeMillis() / 1000L;
    }

    /**
     * Queries the uptime.
     *
     * @return the query uptime result
     */
    private static long queryUptime() {
        if (HAS_KSTAT2) {
            Object[] results = KstatKit.queryKstat2("kstat:/misc/unix/system_misc", "snaptime");
            if (results[0] != null) {
                // Snap Time is in nanoseconds; divide for seconds
                return (long) results[0] / 1_000_000_000L;
            }
        }
        try (KstatChain kc = KstatKit.openChain()) {
            Kstat ksp = kc.lookup("unix", 0, "system_misc");
            if (ksp != null && kc.read(ksp)) {
                // Snap Time is in nanoseconds; divide for seconds
                return ksp.ks_snaptime / 1_000_000_000L;
            }
        }
        return 0L;
    }

    /**
     * Returns the file system.
     *
     * @return the get file system result
     */
    @Override
    public FileSystem getFileSystem() {
        return new SolarisFileSystem();
    }

    /**
     * Returns the internet protocol stats.
     *
     * @return the get internet protocol stats result
     */
    @Override
    public InternetProtocolStats getInternetProtocolStats() {
        return new SolarisInternetProtocolStats();
    }

    /**
     * Returns the sessions.
     *
     * @return the get sessions result
     */
    @Override
    public List<OSSession> getSessions() {
        return USE_WHO_COMMAND ? super.getSessions() : Who.queryUtxent();
    }

    /**
     * Returns the process.
     *
     * @param pid the pid
     * @return the get process result
     */
    @Override
    public OSProcess getProcess(int pid) {
        if (pid < Normal._0) {
            // A negative PID is the internal "all processes" sentinel, not a real process identifier.
            return null;
        }
        List<OSProcess> procs = getProcessListFromProcfs(pid);
        if (procs.isEmpty()) {
            return null;
        }
        return procs.get(0);
    }

    /**
     * Queries the all processes.
     *
     * @return the query all processes result
     */
    @Override
    public List<OSProcess> queryAllProcesses() {
        return queryAllProcessesFromPrStat();
    }

    /**
     * Queries the child processes.
     *
     * @param parentPid the parent pid
     * @return the query child processes result
     */
    @Override
    public List<OSProcess> queryChildProcesses(int parentPid) {
        List<OSProcess> allProcs = queryAllProcessesFromPrStat();
        Set<Integer> descendantPids = getChildrenOrDescendants(allProcs, parentPid, false);
        return allProcs.stream().filter(p -> descendantPids.contains(p.getProcessID())).collect(Collectors.toList());
    }

    /**
     * Queries the descendant processes.
     *
     * @param parentPid the parent pid
     * @return the query descendant processes result
     */
    @Override
    public List<OSProcess> queryDescendantProcesses(int parentPid) {
        List<OSProcess> allProcs = queryAllProcessesFromPrStat();
        Set<Integer> descendantPids = getChildrenOrDescendants(allProcs, parentPid, true);
        return allProcs.stream().filter(p -> descendantPids.contains(p.getProcessID())).collect(Collectors.toList());
    }

    /**
     * Queries the manufacturer.
     *
     * @return the query manufacturer result
     */
    @Override
    public String queryManufacturer() {
        return "Oracle";
    }

    /**
     * Queries the family version info.
     *
     * @return the query family version info result
     */
    @Override
    public Pair<String, OperatingSystem.OSVersionInfo> queryFamilyVersionInfo() {
        return Pair.of("SunOS", new OperatingSystem.OSVersionInfo(VERSION, "Solaris", BUILD_NUMBER));
    }

    /**
     * Returns the process id.
     *
     * @return the get process id result
     */
    @Override
    public int getProcessId() {
        return SolarisLibc.INSTANCE.getpid();
    }

    /**
     * Returns the process count.
     *
     * @return the get process count result
     */
    @Override
    public int getProcessCount() {
        return ProcessStat.getPidFiles().length;
    }

    /**
     * Returns the thread id.
     *
     * @return the get thread id result
     */
    @Override
    public int getThreadId() {
        return SolarisLibc.INSTANCE.thr_self();
    }

    /**
     * Returns the current thread.
     *
     * @return the get current thread result
     */
    @Override
    public OSThread getCurrentThread() {
        return new SolarisOSThread(getProcessId(), getThreadId());
    }

    /**
     * Returns the thread count.
     *
     * @return the get thread count result
     */
    @Override
    public int getThreadCount() {
        int threads = Normal._0;
        for (File pid : ProcessStat.getPidFiles()) {
            SolarisLibc.SolarisPsInfo info = PsInfo.queryPsInfo(Parsing.parseIntOrDefault(pid.getName(), -1));
            if (info != null) {
                threads += info.pr_nlwp;
            }
        }
        if (threads > Normal._0) {
            return threads;
        }
        List<String> threadList = Executor.runNative("ps -eLo pid");
        if (!threadList.isEmpty()) {
            // Subtract 1 for header
            return threadList.size() - 1;
        }
        return getProcessCount();
    }

    /**
     * Returns the system uptime.
     *
     * @return the get system uptime result
     */
    @Override
    public long getSystemUptime() {
        return uptimeSupplier.get();
    }

    /**
     * Queries the bitness.
     *
     * @param jvmBitness the jvm bitness
     * @return the query bitness result
     */
    @Override
    protected int queryBitness(int jvmBitness) {
        if (jvmBitness == 64) {
            return 64;
        }
        return Parsing.parseIntOrDefault(Executor.getFirstAnswer("isainfo -b"), 32);
    }

    /**
     * Returns the system boot time.
     *
     * @return the get system boot time result
     */
    @Override
    public long getSystemBootTime() {
        return BOOTTIME;
    }

    /**
     * Queries the all processes from pr stat.
     *
     * @return the query all processes from pr stat result
     */
    private List<OSProcess> queryAllProcessesFromPrStat() {
        return getProcessListFromProcfs(-1);
    }

    /**
     * Returns the process list from procfs.
     *
     * @param pid the pid
     * @return the get process list from procfs result
     */
    private List<OSProcess> getProcessListFromProcfs(int pid) {
        List<OSProcess> procs = new ArrayList<>();

        File[] numericFiles = null;
        if (pid < 0) {
            // If no pid, get process files in proc
            File directory = new File("/proc");
            numericFiles = directory.listFiles(file -> Pattern.NUMBERS_PATTERN.matcher(file.getName()).matches());
        } else {
            // If pid specified just find that file
            File pidFile = new File("/proc/" + pid);
            if (pidFile.exists()) {
                numericFiles = new File[1];
                numericFiles[0] = pidFile;
            }
        }
        if (numericFiles == null) {
            return procs;
        }

        // Iterate files
        for (File pidFile : numericFiles) {
            int pidNum = Parsing.parseIntOrDefault(pidFile.getName(), 0);
            OSProcess proc = new SolarisOSProcess(pidNum, this);
            if (proc.getState() != OSProcess.State.INVALID) {
                procs.add(proc);
            }
        }
        return procs;
    }

    /**
     * Returns the network params.
     *
     * @return the get network params result
     */
    @Override
    public NetworkParams getNetworkParams() {
        return new SolarisNetworkParams();
    }

    /**
     * Returns the services.
     *
     * @return the get services result
     */
    @Override
    public List<OSService> getServices() {
        // Get legacy RC service name possibilities
        List<String> legacySvcs = new ArrayList<>();
        File dir = new File("/etc/init.d");
        File[] listFiles;
        if (dir.exists() && dir.isDirectory() && (listFiles = dir.listFiles()) != null) {
            for (File f : listFiles) {
                legacySvcs.add(f.getName());
            }
        }
        // Iterate service list
        return parseServices(Executor.runNative("svcs -p"), legacySvcs);
    }

    /**
     * Associates each online SMF service with its first process, if any.
     *
     * @param svcs       the lines from {@code svcs -p}
     * @param legacySvcs the names of legacy init scripts
     * @return services reported by SMF
     */
    static List<OSService> parseServices(List<String> svcs, List<String> legacySvcs) {
        List<OSService> services = new ArrayList<>();
        // -
        // Output:
        // STATE STIME FRMI
        // legacy_run 23:56:49 lrc:/etc/rc2_d/S47pppd
        // legacy_run 23:56:49 lrc:/etc/rc2_d/S81dodatadm_udaplt
        // legacy_run 23:56:49 lrc:/etc/rc2_d/S89PRESERVE
        // online 23:56:25 svc:/system/early-manifest-import:default
        // online 23:56:25 svc:/system/svc/restarter:default
        // 23:56:24 13 svc.startd
        // ...
        String online = null;
        int pid = Normal._0;
        for (String line : svcs) {
            if (line.startsWith(Symbol.SPACE) || line.startsWith("\t")) {
                String[] split = Pattern.SPACES_PATTERN.split(line.trim(), Normal._3);
                if (online != null && pid == Normal._0 && split.length == Normal._3) {
                    pid = Parsing.parseIntOrDefault(split[Normal._1], Normal._0);
                }
                continue;
            }
            if (online != null) {
                services.add(new OSService(online, pid, OSService.State.RUNNING));
                online = null;
                pid = Normal._0;
            }
            if (line.startsWith("online")) {
                int delim = line.lastIndexOf(":/");
                if (delim > 0) {
                    String name = line.substring(delim + 1);
                    if (name.endsWith(":default")) {
                        name = name.substring(0, name.length() - 8);
                    }
                    online = name;
                }
            } else if (line.startsWith("legacy_run")) {
                for (String svc : legacySvcs) {
                    if (line.endsWith(svc)) {
                        services.add(new OSService(svc, 0, OSService.State.STOPPED));
                        break;
                    }
                }
            }
        }
        if (online != null) {
            services.add(new OSService(online, pid, OSService.State.RUNNING));
        }
        return services;
    }

}
