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
package org.miaixz.bus.health.builtin.gpu;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToIntFunction;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.builtin.jna.Adl;
import org.miaixz.bus.logger.Logger;

/**
 * Optional runtime binding to the AMD Display Library (ADL) on Windows. All methods return sentinel values ({@code -1}
 * or {@code -1L}) when ADL is unavailable or a specific query fails.
 *
 * <p>
 * Only Overdrive N (Radeon RX 400 series and newer) is supported. Older Overdrive versions return -1.
 *
 * <p>
 * The native library is loaded once at class initialization. Each metric call pairs {@code ADL2_Main_Control_Create}
 * with {@code ADL2_Main_Control_Destroy} to correctly manage ADL's internal reference count, ensuring OSHI does not
 * interfere with other code in the same process that may also be managing the ADL lifecycle.
 *
 * <p>
 * Adapter bus-number-to-index mappings are enumerated once on first successful init and cached thereafter.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class AdlKit {

    /**
     * The ENUM_LOCK constant.
     */
    private static final Object ENUM_LOCK = new Object();

    /**
     * Lazy adapter enumeration state — written once, read-only thereafter.
     */
    private static final AtomicReference<Map<Integer, Integer>> BUS_TO_INDEX = new AtomicReference<>(
            Collections.emptyMap());

    /**
     * The adaptersEnumerated value.
     */
    private static volatile boolean adaptersEnumerated = false;

    /**
     * Creates a new AdlKit instance.
     */
    public AdlKit() {
        // No initialization required.
    }

    /**
     * Calls {@code ADL2_Main_Control_Create}, incrementing ADL's internal reference count. Every successful call must
     * be paired with exactly one call to {@link #adlUninit(Pointer)}, which decrements the same counter. This ensures
     * OSHI does not permanently hold a reference that would interfere with other code in the process managing the ADL
     * lifecycle.
     *
     * @return the ADL context pointer if initialization succeeded, or {@code null} if it failed
     */
    private static Pointer adlInit() {
        if (!Holder.LIBRARY_LOADED) {
            return null;
        }
        PointerByReference ctxRef = new PointerByReference();
        int ret = Holder.LIB.ADL2_Main_Control_Create(Holder.MALLOC_CB, 1, ctxRef);
        if (ret == Adl.ADL_OK) {
            return ctxRef.getValue();
        }
        Logger.debug(false, "Health", "ADL2_Main_Control_Create failed with code {}", ret);
        return null;
    }

    /**
     * Calls {@code ADL2_Main_Control_Destroy}, decrementing the same internal reference count that {@link #adlInit()}
     * incremented. Must be called exactly once for each successful call to {@link #adlInit()}.
     *
     * @param context the ADL context pointer returned by {@link #adlInit()}
     */
    private static void adlUninit(Pointer context) {
        Holder.LIB.ADL2_Main_Control_Destroy(context);
    }

    /**
     * Enumerates adapter mappings on first call after a successful init. Subsequent calls are no-ops. Must be called
     * while ADL is initialized (i.e. between adlInit and adlUninit).
     *
     * @param context the ADL context pointer
     */
    private static void ensureAdaptersEnumerated(Pointer context) {
        if (adaptersEnumerated) {
            return;
        }
        synchronized (ENUM_LOCK) {
            if (adaptersEnumerated) {
                return;
            }
            Map<Integer, Integer> result = enumerateAdapters(context);
            if (result != null) {
                BUS_TO_INDEX.set(result);
                adaptersEnumerated = true;
                Logger.debug(false, "Health", "ADL enumerated {} adapter(s)", BUS_TO_INDEX.get().size());
            } else {
                Logger.debug(false, "Health", "ADL adapter enumeration failed; will retry on next call");
            }
        }
    }

    /**
     * Returns the enumerate adapters result.
     *
     * @param ctx the ctx
     * @return the enumerate adapters result
     */
    private static Map<Integer, Integer> enumerateAdapters(Pointer ctx) {
        IntByReference numRef = new IntByReference();
        if (Holder.LIB.ADL2_Adapter_NumberOfAdapters_Get(ctx, numRef) != Adl.ADL_OK) {
            return null;
        }
        int num = numRef.getValue();
        if (num <= 0) {
            return Collections.emptyMap();
        }
        Adl.AdapterInfo[] infos = (Adl.AdapterInfo[]) new Adl.AdapterInfo().toArray(num);
        for (Adl.AdapterInfo info : infos) {
            info.iSize = info.size();
        }
        if (Holder.LIB.ADL2_Adapter_AdapterInfo_Get(ctx, infos, infos[0].size() * num) != Adl.ADL_OK) {
            return null;
        }
        Map<Integer, Integer> map = new HashMap<>();
        for (Adl.AdapterInfo info : infos) {
            if (info.iPresent != 0) {
                map.put(info.iBusNumber, info.iAdapterIndex);
            }
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * Returns the supports overdrive n result.
     *
     * @param context      the context
     * @param adapterIndex the adapter index
     * @return the supports overdrive n result
     */
    private static boolean supportsOverdriveN(Pointer context, int adapterIndex) {
        return supportsOverdriveVersion(context, adapterIndex, Adl.ADL_OVERDRIVE_VERSION_N);
    }

    /**
     * Returns the supports overdrive 6 result.
     *
     * @param context      the context
     * @param adapterIndex the adapter index
     * @return the supports overdrive 6 result
     */
    private static boolean supportsOverdrive6(Pointer context, int adapterIndex) {
        return supportsOverdriveVersion(context, adapterIndex, Adl.ADL_OVERDRIVE_VERSION_6);
    }

    /**
     * Returns the supports overdrive version result.
     *
     * @param context      the context
     * @param adapterIndex the adapter index
     * @param minVersion   the minimum overdrive version
     * @return the supports overdrive version result
     */
    private static boolean supportsOverdriveVersion(Pointer context, int adapterIndex, int minVersion) {
        IntByReference supported = new IntByReference();
        IntByReference enabled = new IntByReference();
        IntByReference version = new IntByReference();
        if (Holder.LIB.ADL2_Overdrive_Caps(context, adapterIndex, supported, enabled, version) == Adl.ADL_OK) {
            return supported.getValue() != 0 && version.getValue() >= minVersion;
        }
        return false;
    }

    /**
     * Reads one field from the OverdriveN performance status.
     *
     * @param adapterIndex the ADL adapter index
     * @param field        the selected field reader
     * @return the raw field value, or {@code -1}
     */
    private static int performanceStatusField(int adapterIndex, ToIntFunction<Adl.ADLODNPerformanceStatus> field) {
        Pointer ctx = adlInit();
        if (ctx == null) {
            return Normal.__1;
        }
        try {
            return performanceStatusFieldOnContext(ctx, adapterIndex, field);
        } finally {
            adlUninit(ctx);
        }
    }

    /**
     * Reads the requested adapter metric using an open ADL context.
     *
     * @param ctx          the open ADL context
     * @param adapterIndex the adapter index
     * @param field        the selected performance field
     * @return the value, or a negative sentinel if unavailable
     */
    private static int performanceStatusFieldOnContext(
            Pointer ctx,
            int adapterIndex,
            ToIntFunction<Adl.ADLODNPerformanceStatus> field) {
        if (adapterIndex < Normal._0) {
            return Normal.__1;
        }
        if (!supportsOverdriveN(ctx, adapterIndex)) {
            return Normal.__1;
        }
        Adl.ADLODNPerformanceStatus perf = new Adl.ADLODNPerformanceStatus();
        if (Holder.LIB.ADL2_OverdriveN_PerformanceStatus_Get(ctx, adapterIndex, perf) == Adl.ADL_OK) {
            perf.read();
            return field.applyAsInt(perf);
        }
        return Normal.__1;
    }

    /**
     * Reads one clock from the OverdriveN performance status in MHz.
     *
     * @param adapterIndex the ADL adapter index
     * @param clock        the selected clock reader
     * @return the clock in MHz, or {@code -1}
     */
    private static long performanceClockMhz(int adapterIndex, ToIntFunction<Adl.ADLODNPerformanceStatus> clock) {
        int raw = performanceStatusField(adapterIndex, clock);
        return raw < Normal._0 ? Normal.__1 : raw / Normal._100;
    }

    /**
     * Returns whether the ADL native library was successfully loaded. Does not indicate whether any AMD GPU is present
     * or whether {@code ADL2_Main_Control_Create} will succeed.
     *
     * @return true if the ADL library is available
     */
    public static boolean isAvailable() {
        return Holder.LIBRARY_LOADED;
    }

    /**
     * Finds the ADL adapter index for the given PCI bus number.
     *
     * @param pciBusNumber PCI bus number
     * @return adapter index, or -1 if not found or ADL unavailable
     */
    public static int findAdapterIndex(int pciBusNumber) {
        Pointer ctx = adlInit();
        if (ctx == null) {
            return Normal.__1;
        }
        try {
            return findAdapterIndexOnContext(ctx, pciBusNumber);
        } finally {
            adlUninit(ctx);
        }
    }

    /**
     * Reads the adapter index using an open ADL context.
     *
     * @param ctx          the open ADL context
     * @param pciBusNumber the PCI bus number
     * @return the value, or a negative sentinel if unavailable
     */
    private static int findAdapterIndexOnContext(Pointer ctx, int pciBusNumber) {
        ensureAdaptersEnumerated(ctx);
        return BUS_TO_INDEX.get().getOrDefault(pciBusNumber, -1);
    }

    /**
     * Returns GPU temperature in degrees Celsius, or -1 if unavailable.
     *
     * @param adapterIndex ADL adapter index from {@link #findAdapterIndex(int)}
     * @return temperature in °C or -1
     */
    public static double getTemperature(int adapterIndex) {
        Pointer ctx = adlInit();
        if (ctx == null) {
            return -1d;
        }
        try {
            return getTemperatureOnContext(ctx, adapterIndex);
        } finally {
            adlUninit(ctx);
        }
    }

    /**
     * Reads the requested adapter metric using an open ADL context.
     *
     * @param ctx          the open ADL context
     * @param adapterIndex the adapter index
     * @return the value, or a negative sentinel if unavailable
     */
    private static double getTemperatureOnContext(Pointer ctx, int adapterIndex) {
        if (adapterIndex < Normal._0) {
            return -1d;
        }
        if (!supportsOverdriveN(ctx, adapterIndex)) {
            return -1d;
        }
        IntByReference temp = new IntByReference();
        if (Holder.LIB.ADL2_OverdriveN_Temperature_Get(
                ctx,
                adapterIndex,
                Adl.ADL_OVERDRIVE_TEMPERATURE_EDGE,
                temp) == Adl.ADL_OK) {
            return temp.getValue() / 1000.0;
        }
        return -1d;
    }

    /**
     * Returns GPU core usage as a percentage from 0 to 100, or -1 if unavailable.
     *
     * @param adapterIndex ADL adapter index
     * @return GPU core usage percentage, or -1
     */
    public static double getGpuUsage(int adapterIndex) {
        return performanceStatusField(adapterIndex, perf -> perf.iGPUActivityPercent);
    }

    /**
     * Returns GPU core clock speed in MHz, or -1 if unavailable. ADL reports clocks in 10 kHz units.
     *
     * @param adapterIndex ADL adapter index
     * @return core clock in MHz or -1
     */
    public static long getCoreClockMhz(int adapterIndex) {
        return performanceClockMhz(adapterIndex, perf -> perf.iCoreClock);
    }

    /**
     * Returns GPU memory clock speed in MHz, or -1 if unavailable.
     *
     * @param adapterIndex ADL adapter index
     * @return memory clock in MHz or -1
     */
    public static long getMemoryClockMhz(int adapterIndex) {
        return performanceClockMhz(adapterIndex, perf -> perf.iMemoryClock);
    }

    /**
     * Returns GPU power draw in watts, or -1 if unavailable. Uses Overdrive 6 power API. Power is reported in units of
     * 1/256 watts.
     *
     * @param adapterIndex ADL adapter index
     * @return power in watts or -1
     */
    public static double getPowerDraw(int adapterIndex) {
        Pointer ctx = adlInit();
        if (ctx == null) {
            return -1d;
        }
        try {
            return getPowerDrawOnContext(ctx, adapterIndex);
        } finally {
            adlUninit(ctx);
        }
    }

    /**
     * Reads the requested adapter metric using an open ADL context.
     *
     * @param ctx          the open ADL context
     * @param adapterIndex the adapter index
     * @return the value, or a negative sentinel if unavailable
     */
    private static double getPowerDrawOnContext(Pointer ctx, int adapterIndex) {
        if (adapterIndex < Normal._0) {
            return -1d;
        }
        if (!supportsOverdrive6(ctx, adapterIndex)) {
            return -1d;
        }
        IntByReference power = new IntByReference();
        if (Holder.LIB.ADL2_Overdrive6_CurrentPower_Get(ctx, adapterIndex, 0, power) == Adl.ADL_OK) {
            return power.getValue() / 256.0;
        }
        return -1d;
    }

    /**
     * Returns GPU fan speed as a percentage (0–100), or -1 if unavailable.
     *
     * @param adapterIndex ADL adapter index
     * @return fan speed percentage or -1
     */
    public static double getFanSpeedPercent(int adapterIndex) {
        Pointer ctx = adlInit();
        if (ctx == null) {
            return -1d;
        }
        try {
            return getFanSpeedPercentOnContext(ctx, adapterIndex);
        } finally {
            adlUninit(ctx);
        }
    }

    /**
     * Reads the requested adapter metric using an open ADL context.
     *
     * @param ctx          the open ADL context
     * @param adapterIndex the adapter index
     * @return the value, or a negative sentinel if unavailable
     */
    private static double getFanSpeedPercentOnContext(Pointer ctx, int adapterIndex) {
        if (adapterIndex < Normal._0) {
            return -1d;
        }
        if (!supportsOverdriveN(ctx, adapterIndex)) {
            return -1d;
        }
        Adl.ADLODNFanControl fan = new Adl.ADLODNFanControl();
        if (Holder.LIB.ADL2_OverdriveN_FanControl_Get(ctx, adapterIndex, fan) == Adl.ADL_OK) {
            fan.read();
            if (fan.iFanControlMode == Adl.ADL_FAN_SPEED_MODE_PERCENT) {
                return fan.iCurrentFanSpeed;
            }
            // RPM mode: no max available here, return -1
        }
        return -1d;
    }

    /**
     * Loads the AMD Display Library on first use and keeps its native allocation callback reachable.
     */
    private static final class Holder {

        /**
         * The LIB constant.
         */
        static final Adl.AdlLibrary LIB;

        /**
         * The LIBRARY_LOADED constant.
         */
        static final boolean LIBRARY_LOADED;

        /**
         * Strong reference prevents GC of the callback while ADL holds a native function pointer to it. Uses raw
         * Pointer (not Memory) because ADL frees the native allocation directly via C free(). Memory's destructor would
         * double-free the same address.
         */
        static final Adl.AdlMallocCallback MALLOC_CB;

        static {
            Adl.AdlLibrary lib = null;
            boolean loaded = false;
            Adl.AdlMallocCallback cb = null;
            try {
                try {
                    lib = Native.load("atiadlxx", Adl.AdlLibrary.class);
                } catch (UnsatisfiedLinkError e) {
                    lib = Native.load("atiadlxy", Adl.AdlLibrary.class);
                }
                cb = size -> {
                    if (size <= 0) {
                        return Pointer.NULL;
                    }
                    long addr = Native.malloc(size);
                    return addr == 0L ? Pointer.NULL : new Pointer(addr);
                };
                loaded = true;
                Logger.debug(false, "Health", "ADL library loaded");
            } catch (UnsatisfiedLinkError | NoClassDefFoundError e) {
                Logger.debug(false, "Health", "ADL library not available: {}", e.getClass().getSimpleName());
            }
            LIB = lib;
            LIBRARY_LOADED = loaded;
            MALLOC_CB = cb;
        }

    }

    /**
     * Opens one ADL context for repeated GPU sampling.
     *
     * @return a session, or {@code null} if ADL is unavailable
     */
    public static Session openSession() {
        Pointer context = adlInit();
        return context == null ? null : new Session(context);
    }

    /**
     * Holds an ADL context for repeated metric reads.
     */
    public static final class Session implements AutoCloseable {

        /**
         * Native context; cleared once released.
         */
        private Pointer context;

        /**
         * Takes ownership of a context.
         *
         * @param context the native context
         */
        private Session(Pointer context) {
            this.context = context;
        }

        /**
         * Closes the native context once.
         */
        @Override
        public synchronized void close() {
            if (context != null) {
                Pointer current = context;
                context = null;
                adlUninit(current);
            }
        }

        /**
         * Finds the adapter for a PCI bus.
         *
         * @param bus the PCI bus number
         * @return the adapter index, or {@code -1}
         */
        public synchronized int findAdapterIndex(int bus) {
            return context == null ? Normal.__1 : findAdapterIndexOnContext(context, bus);
        }

        /**
         * Reads GPU temperature in degrees Celsius.
         *
         * @param index the adapter index
         * @return the temperature, or {@code -1}
         */
        public synchronized double getTemperature(int index) {
            return context == null ? -1d : getTemperatureOnContext(context, index);
        }

        /**
         * Reads GPU utilization.
         *
         * @param index the adapter index
         * @return the percentage, or {@code -1}
         */
        public synchronized double getGpuUsage(int index) {
            return context == null ? -1d : performanceStatusFieldOnContext(context, index, p -> p.iGPUActivityPercent);
        }

        /**
         * Reads the GPU clock.
         *
         * @param index the adapter index
         * @return the clock in megahertz, or {@code -1}
         */
        public synchronized long getCoreClockMhz(int index) {
            int raw = context == null ? Normal.__1 : performanceStatusFieldOnContext(context, index, p -> p.iCoreClock);
            return raw < Normal._0 ? Normal.__1 : raw / Normal._100;
        }

        /**
         * Reads the memory clock.
         *
         * @param index the adapter index
         * @return the clock in megahertz, or {@code -1}
         */
        public synchronized long getMemoryClockMhz(int index) {
            int raw = context == null ? Normal.__1
                    : performanceStatusFieldOnContext(context, index, p -> p.iMemoryClock);
            return raw < Normal._0 ? Normal.__1 : raw / Normal._100;
        }

        /**
         * Reads GPU power.
         *
         * @param index the adapter index
         * @return power in watts, or {@code -1}
         */
        public synchronized double getPowerDraw(int index) {
            return context == null ? -1d : getPowerDrawOnContext(context, index);
        }

        /**
         * Reads fan speed.
         *
         * @param index the adapter index
         * @return the percentage, or {@code -1}
         */
        public synchronized double getFanSpeedPercent(int index) {
            return context == null ? -1d : getFanSpeedPercentOnContext(context, index);
        }

    }

}
