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
package org.miaixz.bus.health.unix.aix.software;

import java.io.File;
import java.util.*;
import java.util.Map.Entry;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntFunction;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

import com.sun.jna.Native;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_partition_config_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_process_t;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.lang.tuple.Tuple;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.software.*;
import org.miaixz.bus.health.builtin.software.common.AbstractOperatingSystem;
import org.miaixz.bus.health.unix.aix.driver.Uptime;
import org.miaixz.bus.health.unix.aix.driver.Who;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatBuffer;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatBuffer.ProcessRow;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatConfig;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatProcess;
import org.miaixz.bus.health.unix.shared.jna.AixLibc;

/**
 * AIX (Advanced Interactive eXecutive) is a series of proprietary Unix operating systems developed and sold by IBM for
 * several of its computer platforms.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class AixOperatingSystem extends AbstractOperatingSystem {

    /**
     * The BOOT_TIME_SECONDS value.
     */
    private static final AtomicLong BOOT_TIME_SECONDS = new AtomicLong(0L);

    /**
     * The config value.
     */
    private final SupplierX<perfstat_partition_config_t> config = Memoizer.memoize(PerfstatConfig::queryConfig);

    /**
     * Shares a recent process table between full scans and bursts of individual lookups.
     */
    private final ProcessTable processTable = new ProcessTable(PerfstatBuffer::queryProcessRows,
            PerfstatBuffer::queryProcessRow, Memoizer.defaultExpiration(), System::nanoTime);

    /**
     * Constructs a new AixOperatingSystem instance.
     */
    public AixOperatingSystem() {
        // No initialization required.
    }

    /**
     * Queries the system boot time millis.
     *
     * @return the query system boot time millis result
     */
    private static long querySystemBootTimeMillis() {
        return resolveBootTimeMillis(Who.queryBootTime(), Uptime.queryUpTime(), System.currentTimeMillis());
    }

    /**
     * Returns the cached boot time, querying it on first use and after a failed query.
     *
     * @return boot time in seconds since the epoch, or {@code 0} if unavailable
     */
    private static long bootTimeSeconds() {
        long cached = BOOT_TIME_SECONDS.get();
        if (cached > 0L) {
            return cached;
        }
        long queried = querySystemBootTimeMillis() / 1000L;
        if (queried > 0L) {
            BOOT_TIME_SECONDS.compareAndSet(0L, queried);
            return BOOT_TIME_SECONDS.get();
        }
        return 0L;
    }

    /**
     * Resolves boot time from uptime duration or {@code who -b}.
     *
     * @param whoBootTimeMillis boot time reported by {@code who -b}, or {@code 0} if unavailable
     * @param upTimeMillis      uptime duration in milliseconds, or {@code 0} if unavailable
     * @param nowMillis         current time in milliseconds since the epoch
     * @return boot time in milliseconds since the epoch, or {@code 0} if unavailable
     */
    static long resolveBootTimeMillis(long whoBootTimeMillis, long upTimeMillis, long nowMillis) {
        if (upTimeMillis > 0L) {
            return nowMillis - upTimeMillis;
        }
        return whoBootTimeMillis >= 1000L ? whoBootTimeMillis : 0L;
    }

    /**
     * Queries the manufacturer.
     *
     * @return the query manufacturer result
     */
    @Override
    public String queryManufacturer() {
        return "IBM";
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
        // 9th bit of conf is 64-bit kernel
        return (config.get().conf & 0x0080_0000) > 0 ? 64 : 32;
    }

    /**
     * Returns the file system.
     *
     * @return the get file system result
     */
    @Override
    public FileSystem getFileSystem() {
        return new AixFileSystem();
    }

    /**
     * Returns the internet protocol stats.
     *
     * @return the get internet protocol stats result
     */
    @Override
    public InternetProtocolStats getInternetProtocolStats() {
        return new AixInternetProtocolStats();
    }

    /**
     * Queries the all processes.
     *
     * @return the query all processes result
     */
    @Override
    public List<OSProcess> queryAllProcesses() {
        return getProcessListFromProcfs(-1);
    }

    /**
     * Queries the child processes.
     *
     * @param parentPid the parent pid
     * @return the query child processes result
     */
    @Override
    public List<OSProcess> queryChildProcesses(int parentPid) {
        List<OSProcess> allProcs = queryAllProcesses();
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
        List<OSProcess> allProcs = queryAllProcesses();
        Set<Integer> descendantPids = getChildrenOrDescendants(allProcs, parentPid, true);
        return allProcs.stream().filter(p -> descendantPids.contains(p.getProcessID())).collect(Collectors.toList());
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
            return null;
        }
        ProcessRow stat = processTable.get(pid);
        if (stat == null) {
            return null;
        }
        OSProcess process = new AixOSProcess(pid, cpuMem(stat), this, () -> {
            ProcessRow refreshed = processTable.get(pid);
            return refreshed == null ? null : cpuMem(refreshed);
        });
        return process.getState() == OSProcess.State.INVALID ? null : process;
    }

    /**
     * Returns the process list from procfs.
     *
     * @param pid the pid
     * @return the get process list from procfs result
     */
    private List<OSProcess> getProcessListFromProcfs(int pid) {
        List<OSProcess> procs = new ArrayList<>();
        // Fetch user/system times from perfstat
        List<ProcessRow> perfstat = processTable.getAll();
        Map<Integer, Tuple> cpuMemMap = new HashMap<>();
        for (ProcessRow stat : perfstat) {
            int statpid = (int) stat.pid();
            if (pid < 0 || statpid == pid) {
                cpuMemMap.put(statpid, cpuMem(stat));
            }
        }

        // Keys of this map are pids
        for (Entry<Integer, Tuple> entry : cpuMemMap.entrySet()) {
            int currentPid = entry.getKey();
            OSProcess proc = new AixOSProcess(currentPid, entry.getValue(), this, () -> {
                ProcessRow refreshed = processTable.get(currentPid);
                return refreshed == null ? null : cpuMem(refreshed);
            });
            if (proc.getState() != OSProcess.State.INVALID) {
                procs.add(proc);
            }
        }
        return procs;
    }

    /**
     * Converts native process CPU and memory counters to milliseconds and bytes.
     *
     * @param stat the native process record
     * @return the user time, system time, resident bytes and private resident bytes
     */
    static Tuple cpuMem(perfstat_process_t stat) {
        return Tuple.of(
                (long) stat.ucpu_time,
                (long) stat.scpu_time,
                stat.real_inuse * Normal._1024,
                (stat.proc_real_mem_data + stat.proc_real_mem_text) * Normal._1024);
    }

    /**
     * Converts the selectively decoded process counters to milliseconds and bytes.
     *
     * @param stat the process record
     * @return the user time, system time, resident bytes and private resident bytes
     */
    private static Tuple cpuMem(ProcessRow stat) {
        return Tuple.of(
                (long) stat.ucpu_time(),
                (long) stat.scpu_time(),
                stat.real_inuse() * Normal.BYTES_PER_KB,
                (stat.proc_real_mem_data() + stat.proc_real_mem_text()) * Normal.BYTES_PER_KB);
    }

    /**
     * Reads one process directly unless a recent table is available or the caller is walking many processes.
     */
    @ThreadSafe
    static final class ProcessTable {

        /**
         * Source of full-table snapshots.
         */
        private final SupplierX<List<ProcessRow>> queryAll;
        /**
         * Source of individual process records.
         */
        private final IntFunction<ProcessRow> queryOne;
        /**
         * How long a table or lookup window lasts, in nanoseconds.
         */
        private final long ttl;
        /**
         * Monotonic clock for cache expiration.
         */
        private final LongSupplier clock;
        /**
         * Latest full-table sample, or {@code null} before the first read.
         */
        private List<ProcessRow> table;
        /**
         * Time of the last full-table read.
         */
        private long sampledAt;
        /**
         * Start of the current lookup window.
         */
        private long windowStart;
        /**
         * Number of individual queries in the lookup window.
         */
        private int singleQueries;

        /**
         * Creates a process table with the given sources and expiration policy.
         *
         * @param queryAll the full-table source
         * @param queryOne the per-process source
         * @param ttl      the validity interval in nanoseconds, or negative for no expiration
         * @param clock    the monotonic clock
         */
        ProcessTable(SupplierX<List<ProcessRow>> queryAll, IntFunction<ProcessRow> queryOne, long ttl,
                LongSupplier clock) {
            this.queryAll = queryAll;
            this.queryOne = queryOne;
            this.ttl = ttl;
            this.clock = clock;
        }

        /**
         * Returns the current process table, loading it if necessary.
         *
         * @return the process records
         */
        synchronized List<ProcessRow> getAll() {
            long now = clock.getAsLong();
            return isFresh(now) ? table : readAll(now);
        }

        /**
         * Returns one process, favoring a per-PID read during sparse polling.
         *
         * @param pid the process ID
         * @return the record, or {@code null} if unavailable
         */
        synchronized ProcessRow get(int pid) {
            long now = clock.getAsLong();
            if (!isFresh(now)) {
                if (singleQueries == Normal._0 || ttl >= Normal._0 && now - windowStart >= ttl) {
                    windowStart = now;
                    singleQueries = Normal._0;
                }
                if (singleQueries < Normal._16) {
                    singleQueries++;
                    return queryOne.apply(pid);
                }
                readAll(now);
            }
            for (ProcessRow process : table) {
                if ((int) process.pid() == pid) {
                    return process;
                }
            }
            return null;
        }

        /**
         * Tests whether the current table is still within the configured validity interval.
         *
         * @param now the current monotonic time
         * @return whether the table can be reused
         */
        private boolean isFresh(long now) {
            return table != null && (ttl < Normal._0 || now - sampledAt < ttl);
        }

        /**
         * Replaces the current sample.
         *
         * @param now the time at which the read began
         * @return the new process records
         */
        private List<ProcessRow> readAll(long now) {
            table = queryAll.get();
            sampledAt = now;
            return table;
        }

    }

    /**
     * Returns the process id.
     *
     * @return the get process id result
     */
    @Override
    public int getProcessId() {
        return AixLibc.INSTANCE.getpid();
    }

    /**
     * Returns the process count.
     *
     * @return the get process count result
     */
    @Override
    public int getProcessCount() {
        return PerfstatProcess.queryProcessCount();
    }

    /**
     * Returns the thread id.
     *
     * @return the get thread id result
     */
    @Override
    public int getThreadId() {
        // OSThread.getThreadId() is int, so narrow at the API boundary.
        return AixLibc.INSTANCE.thread_self().intValue();
    }

    /**
     * Returns the current thread.
     *
     * @return the get current thread result
     */
    @Override
    public OSThread getCurrentThread() {
        OSProcess proc = getCurrentProcess();
        final int tid = getThreadId();
        return proc.getThreadDetails().stream().filter(t -> t.getThreadId() == tid).findFirst()
                .orElseGet(() -> new AixOSThread(proc.getProcessID(), tid));
    }

    /**
     * Returns the thread count.
     *
     * @return the get thread count result
     */
    @Override
    public int getThreadCount() {
        long tc = 0L;
        for (ProcessRow proc : processTable.getAll()) {
            tc += proc.num_threads();
        }
        return (int) tc;
    }

    /**
     * Returns the system uptime.
     *
     * @return the get system uptime result
     */
    @Override
    public long getSystemUptime() {
        long bootTime = bootTimeSeconds();
        return bootTime > 0L ? System.currentTimeMillis() / 1000L - bootTime : 0L;
    }

    /**
     * Returns the system boot time.
     *
     * @return the get system boot time result
     */
    @Override
    public long getSystemBootTime() {
        return bootTimeSeconds();
    }

    /**
     * Queries the family version info.
     *
     * @return the query family version info result
     */
    @Override
    public Pair<String, OperatingSystem.OSVersionInfo> queryFamilyVersionInfo() {
        perfstat_partition_config_t cfg = config.get();

        String systemName = System.getProperty("os.name");
        String archName = System.getProperty("os.arch");
        String versionNumber = System.getProperty("os.version");
        if (StringKit.isBlank(versionNumber)) {
            versionNumber = Executor.getFirstAnswer("oslevel");
        }
        String releaseNumber = Native.toString(cfg.OSBuild);
        if (StringKit.isBlank(releaseNumber)) {
            releaseNumber = Executor.getFirstAnswer("oslevel -s");
        } else {
            // strip leading date
            int idx = releaseNumber.lastIndexOf(Symbol.C_SPACE);
            if (idx > 0 && idx < releaseNumber.length()) {
                releaseNumber = releaseNumber.substring(idx + 1);
            }
        }
        return Pair.of(systemName, new OperatingSystem.OSVersionInfo(versionNumber, archName, releaseNumber));
    }

    /**
     * Returns the network params.
     *
     * @return the get network params result
     */
    @Override
    public NetworkParams getNetworkParams() {
        return new AixNetworkParams();
    }

    /**
     * Returns the services.
     *
     * @return the get services result
     */
    @Override
    public List<OSService> getServices() {
        List<OSService> services = new ArrayList<>();
        // Get system services from lssrc command
        // -
        // Output:
        // Subsystem Group PID Status
        // platform_agent 2949214 active
        // cimsys 2490590 active
        // snmpd tcpip 2883698 active
        // syslogd ras 2359466 active
        // sendmail mail 3145828 active
        // portmap portmap 2818188 active
        // inetd tcpip 2752656 active
        // lpd spooler inoperative
        // ...
        List<String> systemServicesInfoList = Executor.runNative("lssrc -a");
        if (systemServicesInfoList.size() > 1) {
            boolean header = true;
            for (String systemService : systemServicesInfoList) {
                if (header) {
                    header = false;
                    continue;
                }
                String[] serviceSplit = Pattern.SPACES_PATTERN.split(systemService.trim());
                if (systemService.contains("active")) {
                    if (serviceSplit.length == 4) {
                        services.add(
                                new OSService(serviceSplit[0], Parsing.parseIntOrDefault(serviceSplit[2], 0),
                                        OSService.State.RUNNING));
                    } else if (serviceSplit.length == 3) {
                        services.add(
                                new OSService(serviceSplit[0], Parsing.parseIntOrDefault(serviceSplit[1], 0),
                                        OSService.State.RUNNING));
                    }
                } else if (systemService.contains("inoperative")) {
                    services.add(new OSService(serviceSplit[0], 0, OSService.State.STOPPED));
                }
            }
        }
        // Get installed services from /etc/rc.d/init.d
        File dir = new File("/etc/rc.d/init.d");
        File[] listFiles;
        if (dir.exists() && dir.isDirectory() && (listFiles = dir.listFiles()) != null) {
            for (File file : listFiles) {
                String installedService = Executor.getFirstAnswer(file.getAbsolutePath() + " status");
                // Apache httpd daemon is running with PID 3997858.
                if (installedService.contains("running")) {
                    services.add(
                            new OSService(file.getName(), Parsing.parseLastInt(installedService, 0),
                                    OSService.State.RUNNING));
                } else {
                    services.add(new OSService(file.getName(), 0, OSService.State.STOPPED));
                }
            }
        }
        return services;
    }

    /**
     * Returns the installed applications.
     *
     * @return the get installed applications result
     */
    @Override
    protected List<ApplicationInfo> queryInstalledApps() {
        return AixInstalledApps.queryInstalledApps();
    }

}
