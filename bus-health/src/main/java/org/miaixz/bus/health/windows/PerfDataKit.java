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
package org.miaixz.bus.health.windows;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import com.sun.jna.Memory;
import com.sun.jna.platform.win32.BaseTSD.DWORD_PTR;
import com.sun.jna.platform.win32.PdhMsg;
import com.sun.jna.platform.win32.VersionHelpers;
import com.sun.jna.platform.win32.WinDef.DWORD;
import com.sun.jna.platform.win32.WinDef.DWORDByReference;
import com.sun.jna.platform.win32.WinError;
import com.sun.jna.platform.win32.WinNT.HANDLEByReference;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.Immutable;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.xyz.ThreadKit;
import org.miaixz.bus.health.Formats;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.jna.ByRef.CloseableLONGLONGByReference;
import org.miaixz.bus.health.builtin.jna.Struct.CloseablePdhRawCounter;
import org.miaixz.bus.health.windows.jna.Pdh;
import org.miaixz.bus.health.windows.jna.Pdh.PDH_RAW_COUNTER_ITEM;
import org.miaixz.bus.logger.Logger;

/**
 * Centralizes PDH counter setup so applications can add, query, and remove counters.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class PerfDataKit {

    /**
     * The PZERO constant.
     */
    private static final DWORD_PTR PZERO = new DWORD_PTR(0);

    /**
     * The PDH_FMT_RAW constant.
     */
    private static final DWORDByReference PDH_FMT_RAW = new DWORDByReference(new DWORD(Pdh.PDH_FMT_RAW));

    /**
     * The PDH constant.
     */
    private static final Pdh PDH = Pdh.INSTANCE;

    /**
     * The IS_VISTA_OR_GREATER constant.
     */
    private static final boolean IS_VISTA_OR_GREATER = VersionHelpers.IsWindowsVistaOrGreater();

    /**
     * Keeps Windows performance-data parsing on the static API.
     */
    public PerfDataKit() {
        // No initialization required.
    }

    /**
     * Update a query and get the timestamp
     *
     * @param query The query to update all counters in
     * @return The update timestamp of the first counter in the query
     */
    public static long updateQueryTimestamp(HANDLEByReference query) {
        try (CloseableLONGLONGByReference pllTimeStamp = new CloseableLONGLONGByReference()) {
            int ret = IS_VISTA_OR_GREATER ? PDH.PdhCollectQueryDataWithTime(query.getValue(), pllTimeStamp)
                    : PDH.PdhCollectQueryData(query.getValue());
            // Due to race condition, initial update may fail with PDH_NO_DATA.
            int retries = 0;
            while (ret == PdhMsg.PDH_NO_DATA && retries++ < 3) {
                // Exponential fallback.
                ThreadKit.sleep(1L << retries);
                ret = IS_VISTA_OR_GREATER ? PDH.PdhCollectQueryDataWithTime(query.getValue(), pllTimeStamp)
                        : PDH.PdhCollectQueryData(query.getValue());
            }
            if (ret != WinError.ERROR_SUCCESS) {
                if (Logger.isWarnEnabled()) {
                    Logger.warn(
                            false,
                            "Health",
                            "Failed to update counter. Error code: {}",
                            String.format(Locale.ROOT, Formats.formatError(ret)));
                }
                return 0L;
            }
            // Perf Counter timestamp is in local time
            return IS_VISTA_OR_GREATER ? Parsing.filetimeToUtcMs(pllTimeStamp.getValue().longValue(), true)
                    : System.currentTimeMillis();
        }
    }

    /**
     * Create a Performance Counter
     *
     * @param object   The object/path for the counter
     * @param instance The instance of the counter, or null if no instance
     * @param counter  The counter name
     * @return A PerfCounter object encapsulating the object, instance, and counter
     */
    public static PerfCounter createCounter(String object, String instance, String counter) {
        return new PerfCounter(object, instance, counter);
    }

    /**
     * Open a pdh query
     *
     * @param q pointer to the query
     * @return true if successful
     */
    public static boolean openQuery(HANDLEByReference q) {
        int ret = PDH.PdhOpenQuery(null, PZERO, q);
        if (ret != WinError.ERROR_SUCCESS) {
            if (Logger.isErrorEnabled()) {
                Logger.error(
                        false,
                        "Health",
                        "Failed to open PDH Query. Error code: {}",
                        String.format(Locale.ROOT, Formats.formatError(ret)));
            }
            return false;
        }
        return true;
    }

    /**
     * Get value of pdh counter
     *
     * @param counter The counter to get the value of
     * @return long value of the counter, or negative value representing an error code
     */
    public static long queryCounter(HANDLEByReference counter) {
        try (CloseablePdhRawCounter counterValue = new CloseablePdhRawCounter()) {
            int ret = PDH.PdhGetRawCounterValue(counter.getValue(), PDH_FMT_RAW, counterValue);
            if (ret != WinError.ERROR_SUCCESS) {
                if (Logger.isWarnEnabled()) {
                    Logger.warn(
                            false,
                            "Health",
                            "Failed to get counter. Error code: {}",
                            String.format(Locale.ROOT, Formats.formatError(ret)));
                }
                return ret;
            }
            return counterValue.FirstValue;
        }
    }

    /**
     * Close a pdh query
     *
     * @param q pointer to the query
     * @return true if successful
     */
    public static boolean closeQuery(HANDLEByReference q) {
        return WinError.ERROR_SUCCESS == PDH.PdhCloseQuery(q.getValue());
    }

    /**
     * Reads a valid sample for a held-open single-instance counter.
     *
     * @param counter the native counter handle
     * @param base    whether to read the second raw value
     * @return the sample, or {@code null} if PDH could not read a valid value
     */
    static Long queryValidCounter(HANDLEByReference counter, boolean base) {
        try (CloseablePdhRawCounter value = new CloseablePdhRawCounter()) {
            int result = PDH.PdhGetRawCounterValue(counter.getValue(), PDH_FMT_RAW, value);
            if (result != WinError.ERROR_SUCCESS) {
                Logger.warn(false, "Health", "Failed to get counter. Error code: {}", Formats.formatError(result));
                return null;
            }
            return isValidStatus(value.CStatus) ? (base ? value.SecondValue : value.FirstValue) : null;
        }
    }

    /**
     * Tests whether PDH considers the returned data valid.
     *
     * @param status the status embedded in the raw sample
     * @return whether the value can be used
     */
    private static boolean isValidStatus(int status) {
        return status == PdhMsg.PDH_CSTATUS_VALID_DATA || status == PdhMsg.PDH_CSTATUS_NEW_DATA;
    }

    /**
     * Get value of pdh counter's second value (base counters)
     *
     * @param counter The counter to get the value of
     * @return long value of the counter's second value, or negative value representing an error code
     */
    public static long querySecondCounter(HANDLEByReference counter) {
        try (CloseablePdhRawCounter counterValue = new CloseablePdhRawCounter()) {
            int ret = PDH.PdhGetRawCounterValue(counter.getValue(), PDH_FMT_RAW, counterValue);
            if (ret != WinError.ERROR_SUCCESS) {
                if (Logger.isWarnEnabled()) {
                    Logger.warn(
                            false,
                            "Health",
                            "Failed to get counter. Error code: {}",
                            String.format(Locale.ROOT, Formats.formatError(ret)));
                }
                return ret;
            }
            return counterValue.SecondValue;
        }
    }

    /**
     * Adds a pdh counter to a query
     *
     * @param query Pointer to the query to add the counter
     * @param path  String name of the PerfMon counter. For Vista+, must be in English. Must localize this path for
     *              pre-Vista.
     * @param p     Pointer to the counter
     * @return true if successful
     */
    public static boolean addCounter(HANDLEByReference query, String path, HANDLEByReference p) {
        int ret = IS_VISTA_OR_GREATER ? PDH.PdhAddEnglishCounter(query.getValue(), path, PZERO, p)
                : PDH.PdhAddCounter(query.getValue(), path, PZERO, p);
        if (ret != WinError.ERROR_SUCCESS) {
            if (Logger.isWarnEnabled()) {
                Logger.warn(
                        false,
                        "Health",
                        "Failed to add PDH Counter: {}, Error code: {}",
                        path,
                        String.format(Locale.ROOT, Formats.formatError(ret)));
            }
            return false;
        }
        return true;
    }

    /**
     * Remove a pdh counter
     *
     * @param p pointer to the counter
     * @return true if successful
     */
    public static boolean removeCounter(HANDLEByReference p) {
        return WinError.ERROR_SUCCESS == PDH.PdhRemoveCounter(p.getValue());
    }

    /**
     * Encapsulates the three string components of a performance counter
     */
    @Immutable
    public static class PerfCounter {

        /**
         * Suffix appended to counter names to indicate that the SecondValue (base) should be read.
         */
        public static final String BASE_SUFFIX = "_Base";

        /**
         * The object value.
         */
        private final String object;

        /**
         * The instance value.
         */
        private final String instance;

        /**
         * The counter value.
         */
        private final String counter;

        /**
         * The baseCounter value.
         */
        private final boolean baseCounter;

        /**
         * Creates a new PerfCounter instance.
         *
         * @param objectName   the object name
         * @param instanceName the instance name
         * @param counterName  the counter name
         */
        public PerfCounter(String objectName, String instanceName, String counterName) {
            this.object = objectName;
            this.instance = instanceName;
            this.baseCounter = isBase(counterName);
            this.counter = stripBaseSuffix(counterName);
        }

        /**
         * Strips the {@link #BASE_SUFFIX} from a counter name if present.
         *
         * @param counterName The counter name, possibly ending with {@code _Base}.
         * @return The counter name without the suffix, or the original name if the suffix is not present.
         */
        public static String stripBaseSuffix(String counterName) {
            if (isBase(counterName)) {
                return counterName.substring(0, counterName.length() - BASE_SUFFIX.length());
            }
            return counterName;
        }

        /**
         * Tests whether a counter name has the {@link #BASE_SUFFIX}.
         *
         * @param counterName The counter name to test.
         * @return true if the counter name ends with {@code _Base}.
         */
        public static boolean isBase(String counterName) {
            return counterName.endsWith(BASE_SUFFIX);
        }

        /**
         * Executes the object. operation.
         *
         * @return Returns the object.
         */
        public String getObject() {
            return object;
        }

        /**
         * Executes the instance. operation.
         *
         * @return Returns the instance.
         */
        public String getInstance() {
            return instance;
        }

        /**
         * Executes the counter. operation.
         *
         * @return Returns the counter.
         */
        public String getCounter() {
            return counter;
        }

        /**
         * Executes the counter operation.
         *
         * @return Returns whether the counter is a base counter
         */
        public boolean isBaseCounter() {
            return baseCounter;
        }

        /**
         * Returns the path for this counter
         *
         * @return A string representing the counter path
         */
        public String getCounterPath() {
            StringBuilder sb = new StringBuilder();
            sb.append(Symbol.C_BACKSLASH).append(object);
            if (instance != null) {
                sb.append(Symbol.C_PARENTHESE_LEFT).append(instance).append(Symbol.C_PARENTHESE_RIGHT);
            }
            sb.append(Symbol.C_BACKSLASH).append(counter);
            return sb.toString();
        }

        /**
         * Returns the equals result.
         *
         * @param o the o
         * @return the equals result
         */
        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof PerfCounter)) {
                return false;
            }
            PerfCounter other = (PerfCounter) o;
            return baseCounter == other.baseCounter && Objects.equals(object, other.object)
                    && Objects.equals(instance, other.instance) && Objects.equals(counter, other.counter);
        }

        /**
         * Returns whether the h code value is present.
         *
         * @return the hash code result
         */
        @Override
        public int hashCode() {
            return Objects.hash(object, instance, counter, baseCounter);
        }

    }

    /**
     * Reads the instances of a wildcard counter in one native call after sizing its buffer.
     *
     * @param counter the wildcard counter handle
     * @param base    whether to read the counter's second value
     * @return the instance names and values, or {@code null} on failure
     */
    static List<CounterSample> queryCounterArray(HANDLEByReference counter, boolean base) {
        DWORDByReference size = new DWORDByReference();
        DWORDByReference count = new DWORDByReference();
        int status = PDH.PdhGetRawCounterArray(counter.getValue(), size, count, null);
        for (int attempt = Normal._0; status == PdhMsg.PDH_MORE_DATA && attempt < Normal._3; attempt++) {
            long bytes = size.getValue().longValue();
            if (bytes <= Normal._0) {
                return null;
            }
            try (Memory memory = new Memory(bytes)) {
                status = PDH.PdhGetRawCounterArray(counter.getValue(), size, count, memory);
                if (status == WinError.ERROR_SUCCESS) {
                    int entries = count.getValue().intValue();
                    if (entries == Normal._0) {
                        return List.of();
                    }
                    int stride = new PDH_RAW_COUNTER_ITEM().size();
                    if (entries < Normal._0 || (long) entries * stride > bytes) {
                        return null;
                    }
                    return readCounterSamples(memory, entries, base);
                }
            }
        }
        return status == WinError.ERROR_SUCCESS ? List.of() : null;
    }

    /**
     * Decodes the PDH array while its backing memory is still open.
     *
     * @param memory  the native result buffer
     * @param entries the validated number of array elements
     * @param base    whether to read the counter's second value
     * @return the sampled instances
     */
    private static List<CounterSample> readCounterSamples(Memory memory, int entries, boolean base) {
        if (entries == Normal._0) {
            return List.of();
        }
        var first = new PDH_RAW_COUNTER_ITEM(memory);
        List<CounterSample> samples = new ArrayList<>(entries);
        for (PDH_RAW_COUNTER_ITEM item : (PDH_RAW_COUNTER_ITEM[]) first.toArray(entries)) {
            String name = item.szName == null ? Normal.EMPTY : item.szName.getWideString(Normal._0);
            long value = base ? item.RawValue.SecondValue : item.RawValue.FirstValue;
            samples.add(new CounterSample(name, isValidStatus(item.RawValue.CStatus) ? value : Normal._0));
        }
        return samples;
    }

    /**
     * One row from a wildcard counter.
     *
     * @param name  the instance name
     * @param value the raw counter value
     */
    record CounterSample(String name, long value) {
    }

}
