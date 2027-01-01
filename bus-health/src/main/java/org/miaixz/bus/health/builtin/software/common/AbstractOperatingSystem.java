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
package org.miaixz.bus.health.builtin.software.common;

import java.util.*;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.miaixz.bus.core.center.function.PredicateX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.Platform;
import org.miaixz.bus.health.builtin.software.ApplicationInfo;
import org.miaixz.bus.health.builtin.software.AvailableUpdates;
import org.miaixz.bus.health.builtin.software.OSProcess;
import org.miaixz.bus.health.builtin.software.OperatingSystem;

/**
 * Common methods for OperatingSystem implementations
 *
 * @author Kimi Liu
 */
public abstract class AbstractOperatingSystem implements OperatingSystem {

    /**
     * Boot timestamp shared by all queries on this instance.
     */
    private final SupplierX<Long> bootTime = Memoizer.memoize(this::querySystemBootTime);

    /**
     * Monotonic lower bound for uptime, independent of wall-clock corrections.
     */
    private final UptimeFloor uptimeFloor = new UptimeFloor();

    /**
     * The USE_WHO_COMMAND constant.
     */
    protected static final boolean USE_WHO_COMMAND = Builder.get(Builder._UNIX_WHOCOMMAND, false);

    /**
     * The manufacturer value.
     */
    private final SupplierX<String> manufacturer = Memoizer.memoize(this::queryManufacturer);

    /**
     * The familyVersionInfo value.
     */
    private final SupplierX<Pair<String, OSVersionInfo>> familyVersionInfo = Memoizer
            .memoize(this::queryFamilyVersionInfo);

    /**
     * The bitness value.
     */
    private final SupplierX<Integer> bitness = Memoizer.memoize(this::queryPlatformBitness);

    /**
     * The immutable installed-application snapshot shared by callers.
     */
    private final SupplierX<List<ApplicationInfo>> installedApps = Memoizer
            .memoize(() -> List.copyOf(queryInstalledApps()), Memoizer.installedAppsExpiration());

    /**
     * Available package updates, cached for the same interval as installed applications.
     */
    private final SupplierX<AvailableUpdates> availableUpdates = Memoizer
            .memoize(this::queryAvailableUpdates, Memoizer.installedAppsExpiration());

    /**
     * Constructs a new AbstractOperatingSystem instance.
     */
    public AbstractOperatingSystem() {
        // No initialization required.
    }

    /**
     * Returns the available package updates from the local package manager. The snapshot is cached for the same
     * interval as the installed-application list.
     *
     * @return the cached snapshot, or {@code AvailableUpdates.NONE} if no update data is available
     */
    @Override
    public final AvailableUpdates getAvailableUpdates() {
        return availableUpdates.get();
    }

    /**
     * Returns the bitness.
     *
     * @return the get bitness result
     */
    @Override
    public int getBitness() {
        return bitness.get();
    }

    /**
     * Returns the child processes.
     *
     * @param parentPid the parent pid
     * @param filter    the filter
     * @param sort      the sort
     * @param limit     the limit
     * @return the get child processes result
     */
    @Override
    public List<OSProcess> getChildProcesses(
            int parentPid,
            PredicateX<OSProcess> filter,
            Comparator<OSProcess> sort,
            int limit) {
        // Get this pid and its children
        List<OSProcess> childProcs = queryChildProcesses(parentPid);
        // Extract the parent from the list
        OSProcess parent = childProcs.stream().filter(p -> p.getProcessID() == parentPid).findAny().orElse(null);
        // Get the parent's start time
        long parentStartTime = parent == null ? 0 : parent.getStartTime();
        // Get children after parent
        return childProcs.stream().filter(filter == null ? ProcessFiltering.ALL_PROCESSES : filter)
                .filter(p -> p.getProcessID() != parentPid && p.getStartTime() >= parentStartTime)
                .sorted(sort == null ? ProcessSorting.NO_SORTING : sort).limit(limit > 0 ? limit : Long.MAX_VALUE)
                .collect(Collectors.toList());
    }

    /**
     * Returns the descendant processes.
     *
     * @param parentPid the parent pid
     * @param filter    the filter
     * @param sort      the sort
     * @param limit     the limit
     * @return the get descendant processes result
     */
    @Override
    public List<OSProcess> getDescendantProcesses(
            int parentPid,
            PredicateX<OSProcess> filter,
            Comparator<OSProcess> sort,
            int limit) {
        // Get this pid and its descendants
        List<OSProcess> descendantProcs = queryDescendantProcesses(parentPid);
        // Extract the parent from the list
        OSProcess parent = descendantProcs.stream().filter(p -> p.getProcessID() == parentPid).findAny().orElse(null);
        // Get the parent's start time
        long parentStartTime = parent == null ? 0 : parent.getStartTime();
        // Get descendants after parent
        return descendantProcs.stream().filter(filter == null ? ProcessFiltering.ALL_PROCESSES : filter)
                .filter(p -> p.getProcessID() != parentPid && p.getStartTime() >= parentStartTime)
                .sorted(sort == null ? ProcessSorting.NO_SORTING : sort).limit(limit > 0 ? limit : Long.MAX_VALUE)
                .collect(Collectors.toList());
    }

    /**
     * Returns the family.
     *
     * @return the get family result
     */
    @Override
    public String getFamily() {
        return familyVersionInfo.get().getLeft();
    }

    /**
     * Returns the cached, unmodifiable list of installed applications.
     *
     * @return the installed applications
     */
    @Override
    public List<ApplicationInfo> getInstalledApplications() {
        return installedApps.get();
    }

    /**
     * Returns the manufacturer.
     *
     * @return the get manufacturer result
     */
    @Override
    public String getManufacturer() {
        return manufacturer.get();
    }

    /**
     * Returns the processes.
     *
     * @param filter the filter
     * @param sort   the sort
     * @param limit  the limit
     * @return the get processes result
     */
    @Override
    public List<OSProcess> getProcesses(PredicateX<OSProcess> filter, Comparator<OSProcess> sort, int limit) {
        return queryAllProcesses().stream().filter(filter == null ? ProcessFiltering.ALL_PROCESSES : filter)
                .sorted(sort == null ? ProcessSorting.NO_SORTING : sort).limit(limit > 0 ? limit : Long.MAX_VALUE)
                .collect(Collectors.toList());
    }

    /**
     * Returns the version info.
     *
     * @return the get version info result
     */
    @Override
    public OSVersionInfo getVersionInfo() {
        return familyVersionInfo.get().getRight();
    }

    /**
     * Returns the to string result.
     *
     * @return the to string result
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(getManufacturer()).append(Symbol.C_SPACE).append(getFamily()).append(Symbol.C_SPACE)
                .append(getVersionInfo());
        return sb.toString();
    }

    /**
     * Filters a complete process list to return the children or descendants of a particular process. The process itself
     * is also returned to more efficiently extract its start time for filtering
     *
     * @param allProcs       A collection of all processes
     * @param parentPid      The process ID whose children or descendants to return
     * @param allDescendants If false, only gets immediate children of this process. If true, gets all descendants.
     * @return Set of children or descendants of parentPid
     */
    protected static Set<Integer> getChildrenOrDescendants(
            Collection<OSProcess> allProcs,
            int parentPid,
            boolean allDescendants) {
        Map<Integer, Integer> parentPidMap = allProcs.stream()
                .collect(Collectors.toMap(OSProcess::getProcessID, OSProcess::getParentProcessID));
        return getChildrenOrDescendants(parentPidMap, parentPid, allDescendants);
    }

    /**
     * Filters a PID-to-parent map to return the children or descendants of a particular process.
     *
     * @param parentPidMap   a map of all processes with processID as key and parentProcessID as value
     * @param parentPid      The process ID whose children or descendants to return
     * @param allDescendants If false, only gets immediate children of this process. If true, gets all descendants.
     * @return Set of children or descendants of parentPid, including the parent
     */
    protected static Set<Integer> getChildrenOrDescendants(
            Map<Integer, Integer> parentPidMap,
            int parentPid,
            boolean allDescendants) {
        Map<Integer, List<Integer>> children = new HashMap<>();
        parentPidMap.forEach((pid, parent) -> {
            if (!pid.equals(parent)) {
                children.computeIfAbsent(parent, key -> new ArrayList<>()).add(pid);
            }
        });
        // Set to hold results
        Set<Integer> descendantPids = new HashSet<>();
        descendantPids.add(parentPid);
        // Queue for BFS algorithm
        Queue<Integer> queue = new ArrayDeque<>();
        queue.add(parentPid);
        // Add children, repeating if recursive
        do {
            for (int pid : children.getOrDefault(queue.poll(), Collections.emptyList())) {
                if (descendantPids.add(pid)) {
                    queue.add(pid);
                }
            }
        } while (allDescendants && !queue.isEmpty());
        return descendantPids;
    }

    /**
     * Queries the all processes.
     *
     * @return the query all processes result
     */
    protected abstract List<OSProcess> queryAllProcesses();

    /**
     * Queries updates from the package manager's existing data.
     *
     * @return the available updates, or {@link AvailableUpdates#NONE} on unsupported platforms
     */
    protected AvailableUpdates queryAvailableUpdates() {
        return AvailableUpdates.NONE;
    }

    /**
     * Backup OS-specific query to determine bitness if previous checks fail
     *
     * @param jvmBitness The bitness of the JVM
     * @return The operating system bitness
     */
    protected abstract int queryBitness(int jvmBitness);

    /**
     * Queries the child processes.
     *
     * @param parentPid the parent pid
     * @return the query child processes result
     */
    protected abstract List<OSProcess> queryChildProcesses(int parentPid);

    /**
     * Queries the descendant processes.
     *
     * @param parentPid the parent pid
     * @return the query descendant processes result
     */
    protected abstract List<OSProcess> queryDescendantProcesses(int parentPid);

    /**
     * Queries the family version info.
     *
     * @return the query family version info result
     */
    protected abstract Pair<String, OSVersionInfo> queryFamilyVersionInfo();

    /**
     * Queries installed applications from this platform's package manager or registry.
     *
     * @return installed applications, or an empty list if unsupported
     */
    protected List<ApplicationInfo> queryInstalledApps() {
        return Collections.emptyList();
    }

    /**
     * Queries the manufacturer.
     *
     * @return the query manufacturer result
     */
    protected abstract String queryManufacturer();

    /**
     * Queries the platform bitness.
     *
     * @return the query platform bitness result
     */
    private int queryPlatformBitness() {
        if (Platform.is64Bit()) {
            return 64;
        }
        // Initialize based on JVM Bitness. Individual OS implementations will test
        // if 32-bit JVM running on 64-bit OS
        int jvmBitness = System.getProperty("os.arch").contains("64") ? 64 : 32;
        return queryBitness(jvmBitness);
    }

    /**
     * Returns the resolved boot time in epoch seconds, or zero if unavailable.
     *
     * <p>
     * The boot time is resolved once, on the first call, by {@link #resolveBootTime}, and every later call returns the
     * same value.
     *
     * @return The stable boot timestamp in seconds.
     */
    @Override
    public long getSystemBootTime() {
        return bootTime.get();
    }

    /**
     * Reports elapsed seconds since boot without moving backwards.
     *
     * <p>
     * The uptime comes from {@link #queryUptime()} where the platform has a source of its own, and otherwise from the
     * current time less {@link #getSystemBootTime()}; once that source has answered, a failed read is not replaced by
     * the second form. It never decreases from one call to the next: when the source reads lower than the last value
     * returned, as the second form does when the clock is set back, the uptime continues from that value by the time
     * elapsed since.
     *
     * @return The monotonic uptime in seconds, or zero if unknown.
     */
    @Override
    public long getSystemUptime() {
        long independentUptime = queryUptime();
        // Computed outside the floor's lock, since resolving the boot time takes the memoizer's lock and then the
        // floor's, and only if the floor would use it, so that a failed read does not fix the boot time needlessly
        long fromBootTime = independentUptime > 0L || !uptimeFloor.needsBootTime() ? 0L : uptimeFromBootTime();
        return uptimeFloor.next(independentUptime, fromBootTime);
    }

    /**
     * Derives elapsed seconds from the cached boot time.
     *
     * @return The wall-clock estimate, or zero if boot time is unknown.
     */
    private long uptimeFromBootTime() {
        long boot = getSystemBootTime();
        return boot > 0L ? System.currentTimeMillis() / Normal._1000 - boot : 0L;
    }

    /**
     * Queries the boot time as the operating system reports it.
     * <p>
     * Implementations report what they read, or 0 if they cannot read it, and leave substitutes to
     * {@link #resolveBootTime}: they should not fall back to the current time.
     *
     * @return the boot time in seconds since the epoch, or 0 if it is unavailable
     */
    protected long queryBootTime() {
        return 0L;
    }

    /**
     * Queries the time since boot from a source that setting the wall clock does not disturb, such as a kernel counter.
     * <p>
     * The default reports none, so that the uptime is computed from the boot time, and a forward clock step that is
     * later corrected leaves it high by the step until the process ends, since it never decreases. A platform that has
     * such a source overrides this, and its value is also the preferred substitute when the boot time cannot be read.
     *
     * @return the time since boot in seconds, or 0 if the platform has no such source or it cannot be read
     */
    protected long queryUptime() {
        return 0L;
    }

    /**
     * Queries the start time of the oldest running process, the last substitute for a boot time that cannot be read.
     * <p>
     * The default reads every process. A start time within the last second is skipped: it is what an implementation
     * reports when it cannot read one, and no running system booted that recently. A platform whose process start times
     * are themselves derived from the boot time overrides this to return 0.
     *
     * @return the start time in seconds since the epoch, or 0 if none is known
     */
    protected long queryOldestProcessStartTime() {
        long cutoff = System.currentTimeMillis() - Normal._1000;
        long oldest = Long.MAX_VALUE;
        for (OSProcess p : queryAllProcesses()) {
            long start = p.getStartTime();
            if (start > 0L && start < cutoff && start < oldest) {
                oldest = start;
            }
        }
        return oldest == Long.MAX_VALUE ? 0L : oldest / Normal._1000;
    }

    /**
     * Computes the uptime from a boot time that the kernel moves whenever the clock is set, as macOS and the BSDs do
     * with {@code kern.boottime}, so that the difference is the kernel's own uptime.
     *
     * @param kernelBootTime the boot time just read from the kernel, in seconds since the epoch, or 0
     * @return the time since boot in seconds, or 0 if the boot time is not after the epoch or is in the future
     */
    protected static long uptimeFromKernelBootTime(long kernelBootTime) {
        long now = System.currentTimeMillis() / Normal._1000;
        return kernelBootTime > 0L && kernelBootTime <= now ? now - kernelBootTime : 0L;
    }

    /**
     * Anchors the independent uptime before resolving the boot timestamp.
     *
     * @return Epoch seconds at boot, or zero if no source is usable.
     */
    private long querySystemBootTime() {
        long uptime = queryUptime();
        // Sampled with the uptime, before a boot time lookup that may be slow, so that now less uptime is not late
        long now = System.currentTimeMillis() / Normal._1000;
        if (uptime > 0L) {
            // Anchor the floor with this reading, so that a failed read that follows continues from it
            uptimeFloor.next(uptime, 0L);
        }
        return resolveBootTime(queryBootTime(), uptime, this::queryOldestProcessStartTime, now);
    }

    /**
     * Chooses a boot time from the sources available, in decreasing order of quality.
     * <p>
     * A reported boot time is used if it is after the epoch and not in the future. Failing that, the current time less
     * an independent uptime, then the start of the oldest process, and finally 0, meaning unknown. The current time
     * alone is never used, since it is certainly wrong.
     *
     * @param reportedBootTime the boot time the operating system reports, in seconds since the epoch, or 0
     * @param uptime           the time since boot from an independent source, in seconds, or 0
     * @param oldestProcess    supplies the start time of the oldest process in seconds since the epoch, or 0; only
     *                         called if neither of the others is usable
     * @param now              the current time in seconds since the epoch
     * @return the boot time in seconds since the epoch, or 0 if it cannot be determined
     */
    protected static long resolveBootTime(long reportedBootTime, long uptime, LongSupplier oldestProcess, long now) {
        if (reportedBootTime > 0L && reportedBootTime <= now) {
            return reportedBootTime;
        }
        if (uptime > 0L && uptime < now) {
            return now - uptime;
        }
        long oldest = oldestProcess.getAsLong();
        return oldest > 0L && oldest <= now ? oldest : 0L;
    }

    /**
     * Keeps an uptime from decreasing. It holds the last value it returned, anchored to {@link System#nanoTime()}, and
     * never returns less than that value plus the time elapsed since. As the elapsed time never runs ahead of real
     * time, this floor never exceeds the true uptime.
     */
    static final class UptimeFloor {

        /**
         * Uptime at the last accepted sample, in nanoseconds.
         */
        private long anchorUptimeNanos;

        /**
         * Monotonic timestamp of the accepted sample.
         */
        private long anchorTicks;

        /**
         * Whether an independent uptime reading has succeeded.
         */
        private boolean independent;

        /**
         * Creates a floor with no previously observed uptime.
         */
        UptimeFloor() {
        }

        /**
         * Whether the next failed read would use the boot-time form, because the independent source has not yet
         * answered. A caller may skip computing that form otherwise; the choice itself is still made by
         * {@link #next(long, long)}.
         *
         * @return {@code true} until the independent source has answered once
         */
        synchronized boolean needsBootTime() {
            return !independent;
        }

        /**
         * Returns the uptime to report. The choice of source, the tick and the update all happen inside the lock, so
         * that concurrent callers are served in order, and nothing outside this class is called while it is held.
         *
         * @param independentUptime the uptime the platform's independent source gives now, in seconds, or 0 or less if
         *                          it has none or the read failed
         * @param fromBootTime      the uptime computed from the boot time, in seconds, or 0; used only until the
         *                          independent source has answered once, after which a failed read continues the floor,
         *                          so that a clock set forward since cannot raise it
         * @return the uptime in seconds, or 0 if none is known
         */
        synchronized long next(long independentUptime, long fromBootTime) {
            return nextAt(independentUptime, fromBootTime, System.nanoTime());
        }

        /**
         * Returns the uptime to report at a given tick.
         *
         * @param independentUptime as for {@link #next(long, long)}
         * @param fromBootTime      as for {@link #next(long, long)}
         * @param ticks             the current {@link System#nanoTime()}
         * @return the uptime in seconds, or 0 if none is known
         */
        synchronized long nextAt(long independentUptime, long fromBootTime, long ticks) {
            long uptime = independentUptime;
            if (uptime > 0L) {
                independent = true;
            } else if (!independent) {
                uptime = fromBootTime;
            }
            long floorNanos = anchorUptimeNanos == 0L ? -1L : anchorUptimeNanos + Math.max(0L, ticks - anchorTicks);
            if (uptime > 0L && uptime * Normal.GIGA >= floorNanos) {
                anchorUptimeNanos = uptime * Normal.GIGA;
                anchorTicks = ticks;
                return uptime;
            }
            return floorNanos < 0L ? 0L : floorNanos / Normal.GIGA;
        }

    }

    /**
     * Runs {@code sysctl -n kern.boottime} and parses its output.
     *
     * @return the boot time in seconds since the epoch, or 0 if it cannot be read
     */
    protected static long queryKernBootTime() {
        return parseBootTime(Executor.getFirstAnswer("sysctl -n kern.boottime"));
    }

    /**
     * Parses the output of {@code sysctl -n kern.boottime}, which is either a timeval with its seconds field named
     * {@code sec}, or the seconds alone.
     *
     * @param output the command's first line of output
     * @return the boot time in seconds since the epoch, or 0 if the output is in neither form
     */
    protected static long parseBootTime(String output) {
        Matcher m = Pattern.compile("\\bsec\\s*=\\s*(\\d+)").matcher(output);
        if (m.find()) {
            return Parsing.parseLongOrDefault(m.group(1), 0L);
        }
        m = Pattern.compile("\\s*(\\d+)\\s*").matcher(output);
        return m.matches() ? Parsing.parseLongOrDefault(m.group(1), 0L) : 0L;
    }

}
