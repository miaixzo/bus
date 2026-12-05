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
package org.miaixz.bus.health.linux.driver.proc;

import java.util.List;

import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.CentralProcessor;
import org.miaixz.bus.health.linux.ProcPath;

/**
 * Reads CPU statistics from {@code /proc/stat}
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class CpuStat {

    /**
     * Constructs a new CpuStat instance.
     */
    public CpuStat() {
        // No initialization required.
    }

    /**
     * Gets the System CPU ticks array from {@code /proc/stat}
     *
     * @return Array of CPU ticks
     */
    public static long[] getSystemCpuLoadTicks() {
        return parseSystemCpuLoadTicks(Builder.readLines(ProcPath.STAT, 1));
    }

    /**
     * Parses the system tick counters from the first proc stat row.
     *
     * @param procStat The proc stat lines.
     * @return The system CPU ticks.
     */
    public static long[] parseSystemCpuLoadTicks(List<String> procStat) {
        long[] ticks = new long[CentralProcessor.TickType.values().length];
        // /proc/stat expected format
        // first line is overall user,nice,system,idle,iowait,irq, etc.
        // cpu 3357 0 4313 1362393 ...
        String tickStr;
        if (procStat.isEmpty()) {
            return ticks;
        }
        tickStr = procStat.get(0);

        // Split the line. Note the first (0) element is "cpu" so remaining
        // elements are offset by 1 from the enum index
        String[] tickArr = Pattern.SPACES_PATTERN.split(tickStr);
        if (tickArr.length <= CentralProcessor.TickType.IDLE.getIndex()) {
            // If ticks don't at least go user/nice/system/idle, abort
            return ticks;
        }
        // Note tickArr is offset by 1 because first element is "cpu".
        // Leave zero defaults when a truncated line runs out of fields.
        for (int i = 0; i < CentralProcessor.TickType.values().length && i + 1 < tickArr.length; i++) {
            ticks[i] = Parsing.parseLongOrDefault(tickArr[i + 1], 0L);
        }
        // Ignore guest or guest_nice, they are included in user/nice
        return ticks;
    }

    /**
     * Gets an array of Processor CPU ticks array from /proc/stat
     *
     * @param logicalProcessorCount The number of logical processors, which corresponds to the number of lines to read
     *                              from the file.
     * @return Array of CPU ticks for each processor
     */
    public static long[][] getProcessorCpuLoadTicks(int logicalProcessorCount) {
        return parseProcessorCpuLoadTicks(Builder.readFile(ProcPath.STAT), logicalProcessorCount);
    }

    /**
     * Parses per-processor tick counters from proc stat.
     *
     * @param procStat              The proc stat lines.
     * @param logicalProcessorCount The maximum number of processor rows.
     * @return The per-processor CPU ticks.
     */
    public static long[][] parseProcessorCpuLoadTicks(List<String> procStat, int logicalProcessorCount) {
        long[][] ticks = new long[logicalProcessorCount][CentralProcessor.TickType.values().length];
        if (logicalProcessorCount == 0) {
            return ticks;
        }
        // /proc/stat expected format
        // first line is overall user,nice,system,idle, etc.
        // cpu 3357 0 4313 1362393 ...
        // per-processor subsequent lines for cpu0, cpu1, etc.
        int cpu = 0;
        for (String stat : procStat) {
            if (stat.startsWith("cpu") && !stat.startsWith("cpu ")) {
                // Split the line. Note the first (0) element is "cpu" so
                // remaining
                // elements are offset by 1 from the enum index
                String[] tickArr = Pattern.SPACES_PATTERN.split(stat);
                if (tickArr.length <= CentralProcessor.TickType.IDLE.getIndex()) {
                    // If ticks don't at least go user/nice/system/idle, abort
                    return ticks;
                }
                // Note tickArr is offset by 1.
                // Leave zero defaults when a truncated line runs out of fields.
                for (int i = 0; i < CentralProcessor.TickType.values().length && i + 1 < tickArr.length; i++) {
                    ticks[cpu][i] = Parsing.parseLongOrDefault(tickArr[i + 1], 0L);
                }
                // Ignore guest or guest_nice, they are included in
                if (++cpu >= logicalProcessorCount) {
                    break;
                }
            }
        }
        return ticks;
    }

    /**
     * Gets the number of context switches from /proc/stat
     *
     * @return The number of context switches if available, -1 otherwise
     */
    public static long getContextSwitches() {
        return parseContextSwitches(Builder.readFile(ProcPath.STAT));
    }

    /**
     * Parses the context-switch count from proc stat.
     *
     * @param procStat The proc stat lines.
     * @return The context-switch count, or zero if unavailable.
     */
    public static long parseContextSwitches(List<String> procStat) {
        for (String stat : procStat) {
            if (stat.startsWith("ctxt ")) {
                String[] ctxtArr = Pattern.SPACES_PATTERN.split(stat);
                if (ctxtArr.length == 2) {
                    return Parsing.parseLongOrDefault(ctxtArr[1], 0);
                }
            }
        }
        return 0L;
    }

    /**
     * Gets the number of interrupts from /proc/stat
     *
     * @return The number of interrupts if available, -1 otherwise
     */
    public static long getInterrupts() {
        return parseInterrupts(Builder.readFile(ProcPath.STAT));
    }

    /**
     * Parses the interrupt count from proc stat.
     *
     * @param procStat The proc stat lines.
     * @return The interrupt count, or zero if unavailable.
     */
    public static long parseInterrupts(List<String> procStat) {
        for (String stat : procStat) {
            if (stat.startsWith("intr ")) {
                String[] intrArr = Pattern.SPACES_PATTERN.split(stat);
                if (intrArr.length >= 2) {
                    return Parsing.parseLongOrDefault(intrArr[1], 0);
                }
            }
        }
        return 0L;
    }

    /**
     * Gets the boot time from /proc/stat
     *
     * @return The boot time if available, 0 otherwise
     */
    public static long getBootTime() {
        // Boot time given by btime variable in /proc/stat.
        List<String> procStat = Builder.readFile(ProcPath.STAT);
        for (String stat : procStat) {
            if (stat.startsWith("btime")) {
                String[] bTime = Pattern.SPACES_PATTERN.split(stat);
                if (bTime.length >= 2) {
                    return Parsing.parseLongOrDefault(bTime[1], 0L);
                }
            }
        }
        return 0;
    }

}
