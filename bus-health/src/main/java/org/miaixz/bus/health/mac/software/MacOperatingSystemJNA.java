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
package org.miaixz.bus.health.mac.software;

import java.util.Arrays;
import java.util.List;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.jna.ByRef.CloseableIntByReference;
import org.miaixz.bus.health.builtin.jna.Struct;
import org.miaixz.bus.health.builtin.software.*;
import org.miaixz.bus.health.mac.SysctlKit;
import org.miaixz.bus.health.mac.driver.Who;
import org.miaixz.bus.health.mac.driver.WindowInfo;
import org.miaixz.bus.health.mac.jna.SystemB;

/**
 * macOS, previously Mac OS X and later OS X) is a series of proprietary graphical operating systems developed and
 * marketed by Apple Inc. since 2001. It is the primary operating system for Apple's Mac computers.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class MacOperatingSystemJNA extends MacOperatingSystem {

    /**
     * The BOOTTIME constant.
     */
    private static final long BOOTTIME;

    static {
        try (Struct.CloseableTimeval tv = new Struct.CloseableTimeval()) {
            if (!SysctlKit.sysctl("kern.boottime", tv) || tv.tv_sec.longValue() == 0L) {
                // Usually this works. If it doesn't, fall back to text parsing.
                // Boot time will be the first consecutive string of digits.
                BOOTTIME = Parsing.parseLongOrDefault(
                        Executor.getFirstAnswer("sysctl -n kern.boottime").split(Symbol.COMMA)[0]
                                .replaceAll("\\D", Normal.EMPTY),
                        System.currentTimeMillis() / 1000);
            } else {
                // tv now points to a 64-bit timeval structure for boot time.
                // First 4 bytes are seconds, second 4 bytes are microseconds
                // (we ignore)
                BOOTTIME = tv.tv_sec.longValue();
            }
        }
    }

    /**
     * Creates a new MacOperatingSystemJNA instance.
     */
    public MacOperatingSystemJNA() {
        super(SysctlKit.sysctl("kern.maxproc", 0x1000));
    }

    /**
     * Creates a new MacOperatingSystemJNA instance.
     *
     * @param maxproc the maxproc
     */
    protected MacOperatingSystemJNA(int maxproc) {
        super(maxproc);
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
     * Returns the file system.
     *
     * @return the get file system result
     */
    @Override
    public FileSystem getFileSystem() {
        return new MacFileSystem();
    }

    /**
     * Returns the internet protocol stats.
     *
     * @return the get internet protocol stats result
     */
    @Override
    public InternetProtocolStats getInternetProtocolStats() {
        return new MacInternetProtocolStats(isElevated());
    }

    /**
     * Queries the family version info.
     *
     * @return the query family version info result
     */
    @Override
    public Pair<String, OSVersionInfo> queryFamilyVersionInfo() {
        String family = this.major > 10 || (this.major == 10 && this.minor >= 12) ? "macOS"
                : System.getProperty("os.name");
        String codeName = parseCodeName();
        String buildNumber = SysctlKit.sysctl("kern.osversion", Normal.EMPTY);
        return new Pair<>(family, new OSVersionInfo(this.osXVersion, codeName, buildNumber));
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
     * Queries the all processes.
     *
     * @return the query all processes result
     */
    @Override
    public List<OSProcess> queryAllProcesses() {
        return queryProcesses(Arrays.stream(queryPids(SystemB.PROC_ALL_PIDS, Normal._0)));
    }

    /**
     * Returns the identifiers of the child processes of the given process.
     *
     * @param parentPid the parent process identifier
     * @return the child process identifiers
     */
    @Override
    protected int[] queryChildPids(int parentPid) {
        return queryPids(Normal._6, parentPid);
    }

    /**
     * Lists PIDs using the native size estimate and a small allowance for newly started processes.
     *
     * @param type     The proc_listpids filter type.
     * @param typeInfo The optional filter argument, such as the parent PID.
     * @return The PIDs written by the kernel.
     */
    private static int[] queryPids(int type, int typeInfo) {
        int estimate = SystemB.INSTANCE.proc_listpids(type, typeInfo, null, Normal._0);
        int[] pids = new int[Math.max(Normal._0, estimate / SystemB.INT_SIZE) + Normal._10];
        int count = SystemB.INSTANCE.proc_listpids(type, typeInfo, pids, pids.length * SystemB.INT_SIZE)
                / SystemB.INT_SIZE;
        return Arrays.copyOf(pids, Math.max(Normal._0, Math.min(count, pids.length)));
    }

    /**
     * Returns the process.
     *
     * @param pid the pid
     * @return the get process result
     */
    @Override
    public OSProcess getProcess(int pid) {
        OSProcess proc = new MacOSProcess(pid, this.major, this.minor, this);
        return proc.getState().equals(OSProcess.State.INVALID) ? null : proc;
    }

    /**
     * Returns the process id.
     *
     * @return the get process id result
     */
    @Override
    public int getProcessId() {
        return SystemB.INSTANCE.getpid();
    }

    /**
     * Returns the process count.
     *
     * @return the get process count result
     */
    @Override
    public int getProcessCount() {
        return queryPids(SystemB.PROC_ALL_PIDS, Normal._0).length;
    }

    /**
     * Returns the thread count.
     *
     * @return the get thread count result
     */
    @Override
    public int getThreadCount() {
        int count = queryProcessorSetThreadCount();
        return count >= Normal._0 ? count : sumProcessThreadCounts();
    }

    /**
     * Gets the system-wide thread count from the Mach processor set.
     *
     * @return the thread count, or {@code -1} when unavailable
     */
    private static int queryProcessorSetThreadCount() {
        SystemB lib = SystemB.INSTANCE;
        int host = lib.mach_host_self();
        try (CloseableIntByReference pset = new CloseableIntByReference()) {
            if (lib.processor_set_default(host, pset) != Normal._0) {
                return -1;
            }
            try (CloseableIntByReference count = new CloseableIntByReference(Normal._4)) {
                // PROCESSOR_SET_LOAD_INFO contains the task count, thread count, load average and Mach factor.
                int[] info = new int[Normal._4];
                if (lib.processor_set_statistics(pset.getValue(), Normal._4, info, count) != Normal._0
                        || count.getValue() < Normal._2) {
                    return -1;
                }
                return info[Normal._1];
            } finally {
                lib.mach_port_deallocate(lib.mach_task_self(), pset.getValue());
            }
        } finally {
            lib.mach_port_deallocate(lib.mach_task_self(), host);
        }
    }

    /**
     * Counts threads by enumerating processes when processor-set statistics are unavailable.
     *
     * @return the number of observed threads
     */
    private int sumProcessThreadCounts() {
        int[] pids = queryPids(SystemB.PROC_ALL_PIDS, Normal._0);
        int numberOfThreads = 0;
        try (Struct.CloseableProcTaskInfo taskInfo = new Struct.CloseableProcTaskInfo()) {
            for (int pid : pids) {
                int exit = SystemB.INSTANCE.proc_pidinfo(pid, SystemB.PROC_PIDTASKINFO, 0, taskInfo, taskInfo.size());
                if (exit > 0) {
                    numberOfThreads += taskInfo.pti_threadnum;
                }
            }
        }
        return numberOfThreads;
    }

    /**
     * Returns the network params.
     *
     * @return the get network params result
     */
    @Override
    public NetworkParams getNetworkParams() {
        return new MacNetworkParams();
    }

    /**
     * Returns the desktop windows.
     *
     * @param visibleOnly the visible only
     * @return the get desktop windows result
     */
    @Override
    public List<OSDesktopWindow> getDesktopWindows(boolean visibleOnly) {
        return WindowInfo.queryDesktopWindows(visibleOnly);
    }

}
