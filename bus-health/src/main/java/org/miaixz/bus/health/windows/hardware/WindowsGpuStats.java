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
package org.miaixz.bus.health.windows.hardware;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.sun.jna.platform.win32.COM.WbemcliUtil.WmiResult;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.health.builtin.gpu.AdlKit;
import org.miaixz.bus.health.builtin.gpu.NvmlKit;
import org.miaixz.bus.health.builtin.hardware.GpuStats;
import org.miaixz.bus.health.builtin.hardware.GpuTicks;
import org.miaixz.bus.health.windows.WmiKit;
import org.miaixz.bus.health.windows.driver.perfmon.GpuInformation;
import org.miaixz.bus.health.windows.driver.wmi.LhmSensor;
import org.miaixz.bus.logger.Logger;

/**
 * Windows {@link GpuStats} session.
 *
 * <p>
 * Metric source priority by method:
 * <ul>
 * <li>{@code getGpuTicks()}: PDH GPU Engine counters ({@code Running Time} / {@code Running Time_Base}).</li>
 * <li>{@code getGpuUsage()}: NVML, then ADL, then LHM WMI {@code GPU Core} load sensor. Falls back to PDH tick-delta
 * ({@code getGpuTicks()} delta) when the direct sources are unavailable; returns -1 on the first call (priming).</li>
 * <li>{@code getVramUsed()}: PDH GPU Adapter Memory {@code DedicatedUsage}, then LHM {@code GPU Memory Used}.</li>
 * <li>{@code getSharedMemoryUsed()}: PDH GPU Adapter Memory {@code SharedUsage}.</li>
 * <li>{@code getTemperature()}: NVML, then ADL, then LHM {@code GPU Core} temperature.</li>
 * <li>{@code getPowerDraw()}: NVML, then ADL, then LHM {@code GPU Package} / {@code GPU Power}.</li>
 * <li>{@code getCoreClockMhz()}: NVML, then ADL, then LHM {@code GPU Core} clock.</li>
 * <li>{@code getMemoryClockMhz()}: NVML, then ADL, then LHM {@code GPU Memory} clock.</li>
 * <li>{@code getFanSpeedPercent()}: NVML, then ADL, then LHM {@code GPU Fan} / {@code GPU Fan 1}.</li>
 * </ul>
 *
 * <p>
 * PDH metrics require a valid LUID prefix (populated from DXGI). NVML requires an NVIDIA GPU with the NVML library
 * present. ADL requires an AMD GPU with the ADL library present. LHM requires LibreHardwareMonitor to be running.
 *
 * @author Kimi Liu
 */
@ThreadSafe
final class WindowsGpuStats implements GpuStats {

    /**
     * The MB_TO_BYTES constant.
     */
    private static final long MB_TO_BYTES = 1_048_576L;

    /**
     * The luidPrefix value.
     */
    private final String luidPrefix;

    /**
     * The lhmParent value.
     */
    private final String lhmParent;

    /**
     * The pciBusNumber value.
     */
    private final int pciBusNumber;

    /**
     * The pciBusId value.
     */
    private final String pciBusId;

    /**
     * The cardName value.
     */
    private final String cardName;

    /**
     * The closed value.
     */
    private boolean closed;

    /**
     * Cached device lookups; null = not yet resolved, empty = unavailable.
     */
    private String cachedNvmlDevice;

    /**
     * Whether this sampling session owns an NVML reference.
     */
    private boolean nvmlRetained;

    /**
     * Integer.MIN_VALUE = not yet resolved, -1 = unavailable.
     */
    private int cachedAdlIndex = Integer.MIN_VALUE;

    /**
     * The native ADL context reserved for this sampling session.
     */
    private AdlKit.Session adlSession;

    /**
     * Previous tick snapshot for the PDH-based usage fallback; null = not yet sampled.
     */
    private GpuTicks previousUsageTicks;

    /**
     * Creates a new WindowsGpuStats instance.
     *
     * @param luidPrefix   the luid prefix
     * @param lhmParent    the lhm parent
     * @param pciBusNumber the pci bus number
     * @param pciBusId     the pci bus id
     * @param cardName     the card name
     */
    WindowsGpuStats(String luidPrefix, String lhmParent, int pciBusNumber, String pciBusId, String cardName) {
        this.luidPrefix = luidPrefix;
        this.lhmParent = lhmParent;
        this.pciBusNumber = pciBusNumber;
        this.pciBusId = pciBusId;
        this.cardName = cardName;
    }

    /**
     * Closes this resource.
     */
    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            try {
                releaseNvml();
            } finally {
                if (adlSession != null) {
                    adlSession.close();
                    adlSession = null;
                }
            }
        }
    }

    /**
     * Returns whether the closed condition is true.
     *
     * @return the is closed result
     */
    @Override
    public synchronized boolean isClosed() {
        return closed;
    }

    /**
     * Returns the gpu ticks.
     *
     * @return the get gpu ticks result
     */
    @Override
    public synchronized GpuTicks getGpuTicks() {
        checkOpen();
        if (luidPrefix.isEmpty()) {
            return new GpuTicks(0L, 0L);
        }
        Pair<List<String>, Map<GpuInformation.GpuEngineProperty, List<Long>>> engineData = GpuInformation
                .queryGpuEngineCounters();
        List<String> instances = engineData.getLeft();
        Map<GpuInformation.GpuEngineProperty, List<Long>> values = engineData.getRight();
        List<Long> runningTimes = values.get(GpuInformation.GpuEngineProperty.RUNNING_TIME);
        List<Long> runningTimeBases = values.get(GpuInformation.GpuEngineProperty.RUNNING_TIME_BASE);
        if (instances.isEmpty() || runningTimes == null || runningTimeBases == null) {
            return new GpuTicks(0L, 0L);
        }
        Map<String, Long> activeByType = new HashMap<>();
        Map<String, Long> baseByType = new HashMap<>();
        String luidLower = StringKit.toLowerCase(luidPrefix);
        int limit = Math.min(instances.size(), Math.min(runningTimes.size(), runningTimeBases.size()));
        for (int i = 0; i < limit; i++) {
            String inst = StringKit.toLowerCase(instances.get(i));
            if (!inst.contains(luidLower)) {
                continue;
            }
            int engTypeIdx = inst.lastIndexOf("_engtype_");
            String engType = engTypeIdx >= 0 ? inst.substring(engTypeIdx) : inst;
            activeByType.merge(engType, runningTimes.get(i), Long::sum);
            baseByType.merge(engType, runningTimeBases.get(i), Long::sum);
        }
        if (activeByType.isEmpty()) {
            return new GpuTicks(0L, 0L);
        }
        long totalActive = 0L;
        long totalBase = 0L;
        for (String key : activeByType.keySet()) {
            totalActive += activeByType.get(key);
            totalBase += baseByType.getOrDefault(key, 0L);
        }
        long idle = totalBase >= totalActive ? totalBase - totalActive : 0L;
        return new GpuTicks(totalActive, idle);
    }

    /**
     * Returns the GPU usage.
     *
     * @return the GPU usage percentage
     */
    @Override
    public synchronized double getGpuUsage() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            double val = NvmlKit.getGpuUsage(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            double val = adlSession.getGpuUsage(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        if (!lhmParent.isEmpty()) {
            try {
                WmiResult<LhmSensor.LhmSensorProperty> sensors = LhmSensor.querySensors(lhmParent, "Load");
                for (int i = 0; i < sensors.getResultCount(); i++) {
                    if ("GPU Core".equals(WmiKit.getString(sensors, LhmSensor.LhmSensorProperty.NAME, i))) {
                        return WmiKit.getFloat(sensors, LhmSensor.LhmSensorProperty.VALUE, i);
                    }
                }
            } catch (Exception e) {
                Logger.debug(false, "Health", "LHM GPU usage query failed: {}", e.getClass().getSimpleName());
            }
        }
        // Fallback: derive usage from PDH tick counters
        GpuTicks curr = getGpuTicks();
        if (previousUsageTicks != null) {
            long dActive = curr.getActiveTicks() - previousUsageTicks.getActiveTicks();
            long dIdle = curr.getIdleTicks() - previousUsageTicks.getIdleTicks();
            if (dActive < 0 || dIdle < 0) {
                previousUsageTicks = curr;
                return -1d;
            }
            long dTotal = dActive + dIdle;
            previousUsageTicks = curr;
            return dTotal > 0 ? dActive * 100.0 / dTotal : -1d;
        }
        previousUsageTicks = curr;
        return -1d;
    }

    /**
     * Returns the vram used.
     *
     * @return the get vram used result
     */
    @Override
    public synchronized long getVramUsed() {
        checkOpen();
        long pdhResult = queryAdapterMemory(GpuInformation.GpuAdapterMemoryProperty.DEDICATED_USAGE);
        if (pdhResult >= 0) {
            return pdhResult;
        }
        if (!lhmParent.isEmpty()) {
            try {
                WmiResult<LhmSensor.LhmSensorProperty> sensors = LhmSensor.querySensors(lhmParent, "SmallData");
                for (int i = 0; i < sensors.getResultCount(); i++) {
                    if ("GPU Memory Used".equals(WmiKit.getString(sensors, LhmSensor.LhmSensorProperty.NAME, i))) {
                        float mb = WmiKit.getFloat(sensors, LhmSensor.LhmSensorProperty.VALUE, i);
                        return (long) (mb * MB_TO_BYTES);
                    }
                }
            } catch (Exception e) {
                Logger.debug(false, "Health", "LHM GPU memory used query failed: {}", e.getClass().getSimpleName());
            }
        }
        return -1L;
    }

    /**
     * Returns the shared memory used.
     *
     * @return the get shared memory used result
     */
    @Override
    public synchronized long getSharedMemoryUsed() {
        checkOpen();
        if (luidPrefix.isEmpty()) {
            return -1L;
        }
        return queryAdapterMemory(GpuInformation.GpuAdapterMemoryProperty.SHARED_USAGE);
    }

    /**
     * Returns the temperature.
     *
     * @return the get temperature result
     */
    @Override
    public synchronized double getTemperature() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            double val = NvmlKit.getTemperature(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            double val = adlSession.getTemperature(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        return lhmFloatSensor("Temperature", "GPU Core");
    }

    /**
     * Returns the power draw.
     *
     * @return the get power draw result
     */
    @Override
    public synchronized double getPowerDraw() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            double val = NvmlKit.getPowerDraw(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            double val = adlSession.getPowerDraw(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        double lhm = lhmFloatSensor("Power", "GPU Package");
        if (lhm >= 0) {
            return lhm;
        }
        return lhmFloatSensor("Power", "GPU Power");
    }

    /**
     * Returns the core clock mhz.
     *
     * @return the get core clock mhz result
     */
    @Override
    public synchronized long getCoreClockMhz() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            long val = NvmlKit.getCoreClockMhz(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            long val = adlSession.getCoreClockMhz(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        double lhm = lhmFloatSensor("Clock", "GPU Core");
        return lhm >= 0 ? (long) lhm : -1L;
    }

    /**
     * Returns the memory clock mhz.
     *
     * @return the get memory clock mhz result
     */
    @Override
    public synchronized long getMemoryClockMhz() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            long val = NvmlKit.getMemoryClockMhz(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            long val = adlSession.getMemoryClockMhz(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        double lhm = lhmFloatSensor("Clock", "GPU Memory");
        return lhm >= 0 ? (long) lhm : -1L;
    }

    /**
     * Returns the fan speed percent.
     *
     * @return the get fan speed percent result
     */
    @Override
    public synchronized double getFanSpeedPercent() {
        checkOpen();
        String nvmlDevice = findNvmlDevice();
        if (nvmlDevice != null) {
            double val = NvmlKit.getFanSpeedPercent(nvmlDevice);
            if (val >= 0) {
                return val;
            }
        }
        int adlIndex = findAdlIndex();
        if (adlIndex >= 0) {
            double val = adlSession.getFanSpeedPercent(adlIndex);
            if (val >= 0) {
                return val;
            }
        }
        double lhm = lhmFloatSensor("Control", "GPU Fan");
        if (lhm >= 0) {
            return lhm;
        }
        return lhmFloatSensor("Control", "GPU Fan 1");
    }

    /**
     * Handles the check open operation.
     */
    private void checkOpen() {
        if (closed) {
            throw new IllegalStateException(
                    "GpuStats session has been closed. Obtain a new session via GraphicsCard.createStatsSession().");
        }
    }

    /**
     * Queries the adapter memory.
     *
     * @param property the property
     * @return the query adapter memory result
     */
    private long queryAdapterMemory(GpuInformation.GpuAdapterMemoryProperty property) {
        if (luidPrefix.isEmpty()) {
            return -1L;
        }
        Pair<List<String>, Map<GpuInformation.GpuAdapterMemoryProperty, List<Long>>> adapterData = GpuInformation
                .queryGpuAdapterMemoryCounters();
        List<String> instances = adapterData.getLeft();
        List<Long> values = adapterData.getRight().get(property);
        if (values != null) {
            String luidLower = StringKit.toLowerCase(luidPrefix);
            int limit = Math.min(instances.size(), values.size());
            for (int i = 0; i < limit; i++) {
                if (StringKit.toLowerCase(instances.get(i)).contains(luidLower)) {
                    return values.get(i);
                }
            }
        }
        return -1L;
    }

    /**
     * Returns the find nvml device result.
     *
     * @return the find nvml device result
     */
    private String findNvmlDevice() {
        if (cachedNvmlDevice != null) {
            return cachedNvmlDevice.isEmpty() ? null : cachedNvmlDevice;
        }
        if (!NvmlKit.isAvailable()) {
            cachedNvmlDevice = Normal.EMPTY;
            return null;
        }
        nvmlRetained = NvmlKit.retain();
        String id = null;
        try {
            if (!pciBusId.isEmpty()) {
                id = NvmlKit.findDevice(pciBusId);
            }
            if (id == null) {
                id = NvmlKit.findDeviceByName(cardName);
            }
        } finally {
            if (id == null) {
                releaseNvml();
            }
        }
        cachedNvmlDevice = id != null ? id : Normal.EMPTY;
        return id;
    }

    /**
     * Releases the NVML reference owned by this session, if any.
     */
    private void releaseNvml() {
        if (nvmlRetained) {
            nvmlRetained = false;
            NvmlKit.release();
        }
    }

    /**
     * Returns the find adl index result.
     *
     * @return the find adl index result
     */
    private int findAdlIndex() {
        if (cachedAdlIndex != Integer.MIN_VALUE) {
            return cachedAdlIndex;
        }
        if (!AdlKit.isAvailable() || pciBusNumber < 0) {
            cachedAdlIndex = -1;
            return -1;
        }
        AdlKit.Session candidate = AdlKit.openSession();
        if (candidate == null) {
            cachedAdlIndex = Normal.__1;
            return cachedAdlIndex;
        }
        try {
            cachedAdlIndex = candidate.findAdapterIndex(pciBusNumber);
            if (cachedAdlIndex >= Normal._0) {
                adlSession = candidate;
            }
        } finally {
            if (adlSession == null) {
                candidate.close();
            }
        }
        return cachedAdlIndex;
    }

    /**
     * Returns the lhm float sensor result.
     *
     * @param sensorType the sensor type
     * @param sensorName the sensor name
     * @return the lhm float sensor result
     */
    private double lhmFloatSensor(String sensorType, String sensorName) {
        if (lhmParent.isEmpty()) {
            return -1d;
        }
        try {
            WmiResult<LhmSensor.LhmSensorProperty> sensors = LhmSensor.querySensors(lhmParent, sensorType);
            for (int i = 0; i < sensors.getResultCount(); i++) {
                if (sensorName.equals(WmiKit.getString(sensors, LhmSensor.LhmSensorProperty.NAME, i))) {
                    return WmiKit.getFloat(sensors, LhmSensor.LhmSensorProperty.VALUE, i);
                }
            }
        } catch (Exception e) {
            Logger.debug(
                    false,
                    "Health",
                    "LHM {} {} query failed: {}",
                    sensorType,
                    sensorName,
                    e.getClass().getSimpleName());
        }
        return -1d;
    }

}
