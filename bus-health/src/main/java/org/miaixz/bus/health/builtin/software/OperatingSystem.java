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
package org.miaixz.bus.health.builtin.software;

import java.util.*;
import java.util.stream.Collectors;

import org.miaixz.bus.core.center.function.PredicateX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.Immutable;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.health.IdGroup;
import org.miaixz.bus.health.unix.shared.driver.Who;
import org.miaixz.bus.health.unix.shared.driver.Xwininfo;

/**
 * An operating system (OS) is the software on a computer that manages the way different programs use its hardware, and
 * regulates the ways that a user controls the computer.
 * <p>
 * This interface is considered thread-safe, but see remarks for the {@link #getSessions()} method.
 * </p>
 *
 * @author Kimi Liu
 */
@ThreadSafe
public interface OperatingSystem {

    /**
     * Reports updates known to the system package manager without refreshing package indexes. A result with no updates
     * and a zero timestamp can mean that the query failed or is unsupported.
     *
     * @return the cached package updates on Linux, FreeBSD and Solaris, or {@link AvailableUpdates#NONE}
     */
    default AvailableUpdates getAvailableUpdates() {
        return AvailableUpdates.NONE;
    }

    /**
     * Gets the bitness (32 or 64) of the operating system.
     *
     * @return The number of bits supported by the operating system.
     */
    int getBitness();

    /**
     * Retrieves cgroup information for the current process.
     * <p>
     * Linux returns cgroup resource limits and usage metrics when available. Other platforms return a default instance
     * where {@link CgroupInfo#isContainerized()} returns {@code false}.
     *
     * @return A {@link CgroupInfo} object representing cgroup information.
     */
    default CgroupInfo getCgroupInfo() {
        return new CgroupInfo() {
        };
    }

    /**
     * Gets currently running child processes of provided parent PID, optionally filtering, sorting, and limited to the
     * top "N".
     *
     * @param parentPid The Process ID whose children to list.
     * @param filter    An optional {@link PredicateX} limiting the results to the specified filter. Some common
     *                  predicates are available in {@link ProcessSorting}. May be {@code null} for no filtering.
     * @param sort      An optional {@link Comparator} specifying the sorting order. Some common comparators are
     *                  available in {@link ProcessSorting}. May be {@code null} for no sorting.
     * @param limit     Max number of results to return, or 0 to return all results
     * @return A list of {@link org.miaixz.bus.health.builtin.software.OSProcess} objects representing the currently
     *         running child processes of the provided PID, optionally filtered, sorted, and limited to the specified
     *         number.
     *         <p>
     *         The list may contain processes with a state of {@link OSProcess.State#INVALID} if a process terminates
     *         during iteration.
     */
    List<OSProcess> getChildProcesses(
            int parentPid,
            PredicateX<OSProcess> filter,
            Comparator<OSProcess> sort,
            int limit);

    /**
     * Gets the current process.
     * <p>
     * The current process exists by definition. If the platform query fails to return it, this method returns a minimal
     * stand-in reporting the current process ID and a running state. The same stand-in is returned without a query when
     * {@link #getProcessId()} cannot determine the process ID.
     *
     * @return the current process, never {@code null}
     */
    default OSProcess getCurrentProcess() {
        int pid = getProcessId();
        // An unknown PID is 0, which can identify a real kernel or idle process on some platforms.
        OSProcess process = pid > Normal._0 ? getProcess(pid) : null;
        return process == null ? new CurrentProcessStub(pid) : process;
    }

    /**
     * Makes a best effort to get the current thread. May not be useful in a multithreaded environment. The thread
     * returned may have been short-lived and no longer exist.
     * <p>
     * On macOS, returns the oldest thread in the calling process.
     *
     * @return the current thread if known; an invalid thread otherwise.
     */
    OSThread getCurrentThread();

    /**
     * Gets currently running processes of provided parent PID's descendants, including their children, the children's
     * children, etc., optionally filtering, sorting, and limited to the top "N".
     *
     * @param parentPid The Process ID whose children to list.
     * @param filter    An optional {@link PredicateX} limiting the results to the specified filter. Some common
     *                  predicates are available in {@link ProcessSorting}. May be {@code null} for no filtering.
     * @param sort      An optional {@link Comparator} specifying the sorting order. Some common comparators are
     *                  available in {@link ProcessSorting}. May be {@code null} for no sorting.
     * @param limit     Max number of results to return, or 0 to return all results
     * @return A list of {@link org.miaixz.bus.health.builtin.software.OSProcess} objects representing the currently
     *         running descendant processes of the provided PID, optionally filtered, sorted, and limited to the
     *         specified number.
     *         <p>
     *         The list may contain processes with a state of {@link OSProcess.State#INVALID} if a process terminates
     *         during iteration.
     */
    List<OSProcess> getDescendantProcesses(
            int parentPid,
            PredicateX<OSProcess> filter,
            Comparator<OSProcess> sort,
            int limit);

    /**
     * Gets windows on the operating system's GUI desktop.
     * <p>
     * On Unix-like systems, reports X11 windows only, which may be limited to the current display and will not report
     * windows used by other window managers.
     * <p>
     * While not a guarantee, a best effort is made to return windows in foreground-to-background order. This ordering
     * may be used along with {@link OSDesktopWindow#getOrder()} to (probably) determine the frontmost window.
     *
     * @param visibleOnly Whether to restrict the list to only windows visible to the user.
     *                    <p>
     *                    This is a best effort attempt at a reasonable definition of visibility. Visible windows may be
     *                    completely transparent.
     * @return A list of {@link OSDesktopWindow} objects representing the desktop windows.
     */
    default List<OSDesktopWindow> getDesktopWindows(boolean visibleOnly) {
        // Default X11 implementation for Unix-like operating systems.
        // Overridden on Windows and macOS
        return Xwininfo.queryXWindows(visibleOnly);
    }

    /**
     * Get the Operating System family.
     *
     * @return the family
     */
    String getFamily();

    /**
     * Instantiates a {@link FileSystem} object.
     *
     * @return A {@link FileSystem} object.
     */
    FileSystem getFileSystem();

    /**
     * Retrieves a list of installed applications on the system.
     * <p>
     * This method is implemented per OS. If the OS does not support this feature, it returns an empty list.
     *
     * @return A list of installed applications or an empty list if unsupported.
     */
    default List<ApplicationInfo> getInstalledApplications() {
        return Collections.emptyList();
    }

    /**
     * Instantiates a {@link InternetProtocolStats} object.
     *
     * @return a {@link InternetProtocolStats} object.
     */
    InternetProtocolStats getInternetProtocolStats();

    /**
     * Get the Operating System manufacturer.
     *
     * @return the manufacturer
     */
    String getManufacturer();

    /**
     * Instantiates a {@link NetworkParams} object.
     *
     * @return A {@link NetworkParams} object.
     */
    NetworkParams getNetworkParams();

    /**
     * Gets information on a currently running process.
     *
     * @param pid A process ID
     * @return An {@link org.miaixz.bus.health.builtin.software.OSProcess} object for the specified process id if it is
     *         running; null otherwise
     */
    OSProcess getProcess(int pid);

    /**
     * Get the number of processes currently running.
     *
     * @return The number of processes running
     */
    int getProcessCount();

    /**
     * Gets currently running processes. No order is guaranteed.
     *
     * @return A list of {@link org.miaixz.bus.health.builtin.software.OSProcess} objects for the specified number (or
     *         all) of currently running processes, sorted as specified. The list may contain null elements or processes
     *         with a state of {@link OSProcess.State#INVALID} if a process terminates during iteration.
     */
    default List<OSProcess> getProcesses() {
        return getProcesses(null, null, 0);
    }

    /**
     * Gets currently running processes, optionally filtering, sorting, and limited to the top "N".
     *
     * @param filter An optional {@link PredicateX} limiting the results to the specified filter. Some common predicates
     *               are available in {@link ProcessSorting}. May be {@code null} for no filtering.
     * @param sort   An optional {@link Comparator} specifying the sorting order. Some common comparators are available
     *               in {@link ProcessSorting}. May be {@code null} for no sorting.
     * @param limit  Max number of results to return, or 0 to return all results
     * @return A list of {@link org.miaixz.bus.health.builtin.software.OSProcess} objects, optionally filtered, sorted,
     *         and limited to the specified number.
     *         <p>
     *         The list may contain processes with a state of {@link OSProcess.State#INVALID} if a process terminates
     *         during iteration.
     */
    List<OSProcess> getProcesses(PredicateX<OSProcess> filter, Comparator<OSProcess> sort, int limit);

    /**
     * Gets information on a {@link Collection} of currently running processes. This has potentially improved
     * performance vs. iterating individual processes.
     *
     * @param pids A collection of process IDs
     * @return A list of {@link org.miaixz.bus.health.builtin.software.OSProcess} objects for the specified process ids
     *         if it is running
     */
    default List<OSProcess> getProcesses(Collection<Integer> pids) {
        return pids.stream().map(this::getProcess).filter(Objects::nonNull).filter(ProcessFiltering.VALID_PROCESS)
                .collect(Collectors.toList());
    }

    /**
     * Gets the current process ID (PID).
     *
     * @return the process ID of the current process if known, or 0 otherwise
     */
    int getProcessId();

    /**
     * Gets the all services on the system. The definition of what is a service is platform-dependent.
     *
     * @return An array of {@link OSService} objects
     */
    default List<OSService> getServices() {
        return new ArrayList<>();
    }

    /**
     * Gets currently logged in users.
     * <p>
     * On macOS, Linux, and Unix systems, the default implementation uses native code (see {@code man getutxent}) that
     * is not thread safe. OSHI's use of this code is synchronized and may be used in a multi-threaded environment
     * without introducing any additional conflicts. Users should note, however, that other operating system code may
     * access the same native code.
     * <p>
     * The {@link Who#queryWho()} method produces similar output parsing the output of the Posix-standard {@code who}
     * command, and may internally employ reentrant code on some platforms. Users may opt to use this command-line
     * variant by default using the {@code bus.health.unix.whocommand} configuration property.
     *
     * @return A list of {@link OSSession} objects representing logged-in users
     */
    default List<OSSession> getSessions() {
        return Who.queryWho();
    }

    /**
     * Get Unix time of boot.
     *
     * @return The estimated boot time in epoch seconds, or zero if unknown.
     */
    long getSystemBootTime();

    /**
     * Get the System up time (time since boot).
     *
     * @return Nondecreasing seconds since boot, or zero if unknown.
     */
    long getSystemUptime();

    /**
     * Get the number of threads currently running.
     *
     * @return The number of threads running
     */
    int getThreadCount();

    /**
     * Makes a best effort to get the current thread ID (TID). May not be useful in a multithreaded environment. The
     * thread ID returned may have been short-lived and no longer exist.
     * <p>
     * Thread IDs on macOS are not correlated with any other Operating System output.
     *
     * @return the Thread ID of the current thread if known, 0 otherwise.
     */
    int getThreadId();

    /**
     * Get Operating System version information.
     *
     * @return version information
     */
    OSVersionInfo getVersionInfo();

    /**
     * Determine whether the current process has elevated permissions such as sudo / Administrator.
     *
     * @return True if this process has elevated permissions
     */
    default boolean isElevated() {
        return IdGroup.isElevated();
    }

    /**
     * Constants which may be used to filter Process lists in {@link #getProcesses(PredicateX, Comparator, int)},
     * {@link #getChildProcesses(int, PredicateX, Comparator, int)}, and
     * {@link #getDescendantProcesses(int, PredicateX, Comparator, int)}.
     */
    class ProcessFiltering {

        /**
         * No filtering. Returns all processes.
         */
        public static final PredicateX<OSProcess> ALL_PROCESSES = p -> true;

        /**
         * Exclude processes with {@link OSProcess.State#INVALID} process state.
         */
        public static final PredicateX<OSProcess> VALID_PROCESS = p -> !p.getState().equals(OSProcess.State.INVALID);

        /**
         * Exclude child processes. Only include processes which are their own parent.
         */
        public static final PredicateX<OSProcess> NO_PARENT = p -> p.getParentProcessID() == p.getProcessID();

        /**
         * Only include 64-bit processes.
         */
        public static final PredicateX<OSProcess> BITNESS_64 = p -> p.getBitness() == 64;

        /**
         * Only include 32-bit processes.
         */
        public static final PredicateX<OSProcess> BITNESS_32 = p -> p.getBitness() == 32;

        /**
         * Creates a process-filter definition container.
         */
        public ProcessFiltering() {
            // No initialization required.
        }

    }

    /**
     * Constants which may be used to sort Process lists in {@link #getProcesses(PredicateX, Comparator, int)},
     * {@link #getChildProcesses(int, PredicateX, Comparator, int)}, and
     * {@link #getDescendantProcesses(int, PredicateX, Comparator, int)}.
     */
    class ProcessSorting {

        /**
         * No sorting.
         */
        public static final Comparator<OSProcess> NO_SORTING = (p1, p2) -> 0;

        /**
         * Sort by decreasing cumulative CPU percentage.
         */
        public static final Comparator<OSProcess> CPU_DESC = Comparator
                .comparingDouble(OSProcess::getProcessCpuLoadCumulative).reversed();

        /**
         * Sort by decreasing Resident Set Size (RSS).
         */
        public static final Comparator<OSProcess> RSS_DESC = Comparator.comparingLong(OSProcess::getResidentMemory)
                .reversed();

        /**
         * Sort by decreasing private resident memory size
         */
        public static final Comparator<OSProcess> PRIVATE_RSS_DESC = Comparator
                .comparingLong(OSProcess::getPrivateResidentMemory).reversed();

        /**
         * Sort by up time, newest processes first.
         */
        public static final Comparator<OSProcess> UPTIME_ASC = Comparator.comparingLong(OSProcess::getUpTime);

        /**
         * Sort by up time, oldest processes first.
         */
        public static final Comparator<OSProcess> UPTIME_DESC = UPTIME_ASC.reversed();

        /**
         * Sort by Process Id.
         */
        public static final Comparator<OSProcess> PID_ASC = Comparator.comparingInt(OSProcess::getProcessID);

        /**
         * Sort by Parent Process Id.
         */
        public static final Comparator<OSProcess> PARENTPID_ASC = Comparator
                .comparingInt(OSProcess::getParentProcessID);

        /**
         * Sort by Process Name (case-insensitive).
         */
        public static final Comparator<OSProcess> NAME_ASC = Comparator
                .comparing(OSProcess::getName, String.CASE_INSENSITIVE_ORDER);

        /**
         * Creates a process-order definition container.
         */
        public ProcessSorting() {
            // No initialization required.
        }

    }

    /**
     * A class representing the Operating System version details.
     */
    @Immutable
    class OSVersionInfo {

        /**
         * The OS version string.
         */
        private final String version;

        /**
         * The code name of the OS.
         */
        private final String codeName;

        /**
         * The build number of the OS.
         */
        private final String buildNumber;

        /**
         * The string representation of the version info.
         */
        private final String versionStr;

        /**
         * Constructor for OSVersionInfo.
         *
         * @param version     The OS version.
         * @param codeName    The code name.
         * @param buildNumber The build number.
         */
        public OSVersionInfo(String version, String codeName, String buildNumber) {
            this.version = version;
            this.codeName = codeName;
            this.buildNumber = buildNumber;

            // Read the fields rather than the getters: this class is not final, and an override that consulted
            // subclass state would see it uninitialized here.
            StringBuilder sb = new StringBuilder(version != null ? version : Normal.UNKNOWN);
            if (!StringKit.isBlank(codeName)) {
                sb.append(" (").append(codeName).append(Symbol.C_PARENTHESE_RIGHT);
            }
            if (!StringKit.isBlank(buildNumber)) {
                sb.append(" build ").append(buildNumber);
            }
            this.versionStr = sb.toString();
        }

        /**
         * Gets the operating system build number.
         *
         * @return The build number, if any. May be {@code null}.
         */
        public String getBuildNumber() {
            return buildNumber;
        }

        /**
         * Gets the operating system codename.
         *
         * @return The code name, if any. May be {@code null}.
         */
        public String getCodeName() {
            return codeName;
        }

        /**
         * Gets the operating system version.
         *
         * @return The version, if any. May be {@code null}.
         */
        public String getVersion() {
            return version;
        }

        /**
         * Returns the to string result.
         *
         * @return the to string result
         */
        @Override
        public String toString() {
            return this.versionStr;
        }

    }

}
