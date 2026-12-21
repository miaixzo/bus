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
package org.miaixz.bus.health.linux.hardware;

import java.io.File;
import java.io.FileFilter;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.ToIntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.function.UnaryOperatorX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.xyz.FunctionKit;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.common.AbstractSensors;
import org.miaixz.bus.health.linux.SysPath;

/**
 * Sensors from WMI or Open Hardware Monitor
 *
 * @author Kimi Liu
 */
@ThreadSafe
final class LinuxSensors extends AbstractSensors {

    /**
     * Configuration property for prioritizing hwmon temperature sensors by name. Common sensor names include:
     * <ul>
     * <li>coretemp: Intel CPU temperature</li>
     * <li>k10temp: AMD CPU temperature (K10+ cores)</li>
     * <li>zenpower: AMD Zen CPU temperature</li>
     * <li>k8temp: AMD K8 CPU temperature</li>
     * <li>via-cputemp: VIA CPU temperature</li>
     * </ul>
     */
    public static final String HWMON_NAME_PRIORITY_CONFIG = Builder._LINUX_HWMON_NAME_PRIORITY;

    /**
     * The THERMAL_ZONE_TYPE_PRIORITY_CONFIG constant.
     */
    public static final String THERMAL_ZONE_TYPE_PRIORITY_CONFIG = Builder._LINUX_THERMAL_ZONE_TYPE_PRIORITY;

    /**
     * The HWMON_NAME_PRIORITY constant.
     */
    private static final List<String> HWMON_NAME_PRIORITY = Stream.of(
            Builder.get(HWMON_NAME_PRIORITY_CONFIG, "coretemp,k10temp,zenpower,k8temp,via-cputemp,acpitz")
                    .split(Symbol.COMMA))
            .filter(s -> !s.isEmpty()).collect(Collectors.toList());

    /**
     * The THERMAL_ZONE_TYPE_PRIORITY constant.
     */
    private static final List<String> THERMAL_ZONE_TYPE_PRIORITY = Stream
            .of(Builder.get(THERMAL_ZONE_TYPE_PRIORITY_CONFIG, "cpu-thermal,x86_pkg_temp").split(Symbol.COMMA))
            .filter(s -> !s.isEmpty()).collect(Collectors.toList());

    /**
     * The TYPE constant.
     */
    private static final String TYPE = "type";

    /**
     * The NAME constant.
     */
    private static final String NAME = "/name";

    /**
     * Possible sensor types. See sysfs documentation for others, e.g. current.
     */
    private static final String TEMP = "temp";

    /**
     * The FAN constant.
     */
    private static final String FAN = "fan";

    /**
     * The VOLTAGE constant.
     */
    private static final String VOLTAGE = "in";

    /**
     * Compile pattern for "temp&lt;digits&gt;_input".
     */
    private static final String INPUT_SUFFIX = "_input";

    /**
     * The TEMP_INPUT_PATTERN constant.
     */
    private static final Pattern TEMP_INPUT_PATTERN = Pattern
            .compile(Symbol.CARET + TEMP + "\\d+" + INPUT_SUFFIX + Symbol.DOLLAR);

    /**
     * The HWMON constant.
     */
    private static final String HWMON = "hwmon";

    /**
     * The THERMAL_ZONE constant.
     */
    private static final String THERMAL_ZONE = "thermal_zone";

    /**
     * The hwmonPath value.
     */
    private final String hwmonPath;

    /**
     * The thermalZonePath value.
     */
    private final String thermalZonePath;

    /**
     * Runs a Raspberry Pi firmware sensor command.
     */
    private final UnaryOperatorX<String> vcgencmd;

    /**
     * Indicates whether the Raspberry Pi firmware command is available.
     */
    private final SupplierX<Boolean> hasVcgencmd;

    /**
     * Map from sensor to path. Built by constructor, so thread safe.
     */
    private final Map<String, String> sensorsMap = new HashMap<>();

    /**
     * <p>
     * Constructor for LinuxSensors.
     * </p>
     */
    LinuxSensors() {
        this(SysPath.HWMON + HWMON, SysPath.THERMAL + THERMAL_ZONE,
                argument -> Executor.getFirstAnswer("vcgencmd " + argument));
    }

    /**
     * Creates a new LinuxSensors instance.
     *
     * @param hwmonBasePath       the hwmon base path
     * @param thermalZoneBasePath the thermal zone base path
     * @param vcgencmd            runs a {@code vcgencmd} subcommand and returns its first line
     */
    LinuxSensors(String hwmonBasePath, String thermalZoneBasePath, UnaryOperatorX<String> vcgencmd) {
        this.hwmonPath = hwmonBasePath;
        this.thermalZonePath = thermalZoneBasePath;
        this.vcgencmd = vcgencmd;
        this.hasVcgencmd = Memoizer.memoize(() -> queryCpuTemperatureFromVcGenCmd() > 0);
        populateSensorsMapFromHwmon();
        // if no temperature sensor is found in hwmon, try thermal_zone
        if (!this.sensorsMap.containsKey(TEMP)) {
            populateSensorsMapFromThermalZone();
        }
    }

    /**
     * Retrieves temperature from Raspberry Pi
     *
     * @return The temperature on a Pi, 0 otherwise
     */
    private double queryCpuTemperatureFromVcGenCmd() {
        String tempStr = FunctionKit.applyUnaryUnwrapped(vcgencmd, "measure_temp");
        // temp=50.8'C
        if (tempStr.startsWith("temp=")) {
            return Parsing.parseDoubleOrDefault(tempStr.replaceAll("[^\\d|\\.]+", Normal.EMPTY), 0d);
        }
        return 0d;
    }

    /**
     * Retrieves voltage from Raspberry Pi
     *
     * @return The temperature on a Pi, 0 otherwise
     */
    private double queryCpuVoltageFromVcGenCmd() {
        String voltageStr = FunctionKit.applyUnaryUnwrapped(vcgencmd, "measure_volts core");
        // volt=1.20V
        if (voltageStr.startsWith("volt=")) {
            return Parsing.parseDoubleOrDefault(voltageStr.replaceAll("[^\\d|\\.]+", Normal.EMPTY), 0d);
        }
        return 0d;
    }

    /**
     * Find all sensor files in a specific path and adds them to the sensorsMap
     *
     * @param sensorPath       A string containing the sensor path
     * @param sensor           A string containing the sensor
     * @param sensorFileFilter A FileFilter for detecting valid sensor files
     */
    private void getSensorFilesFromPath(String sensorPath, String sensor, FileFilter sensorFileFilter) {
        getSensorFilesFromPath(sensorPath, sensor, sensorFileFilter, files -> 0);
    }

    /**
     * Find all sensor files in a specific path and adds them to the sensorsMap
     *
     * @param sensorPath       A string containing the sensor path
     * @param sensor           A string containing the sensor
     * @param sensorFileFilter A FileFilter for detecting valid sensor files
     * @param prioritizer      A callback to prioritize between multiple sensors
     */
    private void getSensorFilesFromPath(
            String sensorPath,
            String sensor,
            FileFilter sensorFileFilter,
            ToIntFunction<File[]> prioritizer) {
        String selectedPath = null;
        int selectedPriority = Integer.MAX_VALUE;

        int i = 0;
        while (Paths.get(sensorPath + i).toFile().isDirectory()) {
            String path = sensorPath + i;
            File dir = new File(path);
            File[] matchingFiles = dir.listFiles(sensorFileFilter);

            if (matchingFiles != null && matchingFiles.length > 0) {
                int priority = prioritizer.applyAsInt(matchingFiles);

                if (priority < selectedPriority) {
                    selectedPriority = priority;
                    selectedPath = path;
                }
            }
            i++;
        }

        if (selectedPath != null) {
            this.sensorsMap.put(sensor, selectedPath + Symbol.SLASH + sensor);
        }
    }

    /**
     * Handles the populate sensors map from hwmon operation.
     */
    private void populateSensorsMapFromHwmon() {
        String selectedTempPath = null;
        int selectedPriority = Integer.MAX_VALUE;

        int i = 0;
        while (Paths.get(hwmonPath + i).toFile().isDirectory()) {
            String path = hwmonPath + i;

            // Read the name file
            String sensorName = Builder.getStringFromFile(path + NAME).trim();

            // Check if this is a temperature sensor with valid readings
            File dir = new File(path);
            File[] tempInputs = dir.listFiles((d, name) -> TEMP_INPUT_PATTERN.matcher(name).matches());

            if (tempInputs != null && tempInputs.length > 0) {
                int priority = HWMON_NAME_PRIORITY.indexOf(sensorName);
                if (priority >= 0 && priority < selectedPriority) {
                    // Check if we can read at least one valid temperature
                    for (File tempInput : tempInputs) {
                        long temp = Builder.getLongFromFile(tempInput.getPath());
                        if (temp > 0) {
                            selectedPriority = priority;
                            selectedTempPath = path;
                            break;
                        }
                    }
                }
            }

            i++;
        }

        if (selectedTempPath != null) {
            this.sensorsMap.put(TEMP, selectedTempPath + "/temp");
        }

        for (String sensor : new String[] { FAN, VOLTAGE }) {
            final String sensorPrefix = sensor;
            getSensorFilesFromPath(hwmonPath, sensor, f -> {
                try {
                    return f.getName().startsWith(sensorPrefix) && f.getName().endsWith(INPUT_SUFFIX)
                            && Builder.getIntFromFile(f.getCanonicalPath()) > 0;
                } catch (IOException e) {
                    return false;
                }
            });
        }
    }

    /*
     * Iterate over all thermal_zone* directories and look for sensor files, e.g., /sys/class/thermal/thermal_zone0/temp
     */

    /**
     * Handles the populate sensors map from thermal zone operation.
     */
    private void populateSensorsMapFromThermalZone() {
        getSensorFilesFromPath(
                thermalZonePath,
                TEMP,
                f -> f.getName().equals(TYPE) || f.getName().equals(TEMP),
                LinuxSensors::thermalZonePriority);
    }

    /**
     * Ranks readable thermal zones ahead of zones with no current temperature.
     *
     * @param files the zone's type and temperature files
     * @return the selection priority, lowest first
     */
    private static int thermalZonePriority(File[] files) {
        String type = Normal.EMPTY;
        long temperature = Normal._0;
        for (File file : files) {
            if (TYPE.equals(file.getName())) {
                type = Builder.getStringFromFile(file.getPath());
            } else if (TEMP.equals(file.getName())) {
                temperature = Builder.getLongFromFile(file.getPath());
            }
        }
        int last = THERMAL_ZONE_TYPE_PRIORITY.size();
        int index = THERMAL_ZONE_TYPE_PRIORITY.indexOf(type);
        int priority = index < Normal._0 ? last : index;
        return temperature > Normal._0 ? priority : priority + last + Normal._1;
    }

    /**
     * Queries the cpu temperature.
     *
     * @return the query cpu temperature result
     */
    @Override
    public double queryCpuTemperature() {
        double temperature = queryCpuTemperatureFromSysfs();
        if (temperature <= 0 && Boolean.TRUE.equals(hasVcgencmd.get())) {
            return queryCpuTemperatureFromVcGenCmd();
        }
        return temperature;
    }

    /**
     * Queries the CPU temperature from Linux sensor files.
     *
     * @return the temperature in degrees Celsius, or zero when unavailable
     */
    private double queryCpuTemperatureFromSysfs() {
        String tempStr = this.sensorsMap.get(TEMP);
        if (tempStr != null) {
            long millidegrees = 0;
            if (tempStr.contains(HWMON)) {
                // First attempt should be CPU temperature at index 1, if available
                millidegrees = Builder.getLongFromFile(tempStr + Normal._1 + INPUT_SUFFIX);
                // Should return a single line of millidegrees Celsius
                if (millidegrees > 0) {
                    return millidegrees / 1000d;
                }
                // If temp1_input doesn't exist, iterate over temp2..temp6_input
                // and average
                long sum = 0;
                int count = 0;
                for (int i = 2; i <= 6; i++) {
                    millidegrees = Builder
                            .getLongFromFile(String.format(Locale.ROOT, "%s%d%s", tempStr, i, INPUT_SUFFIX));
                    if (millidegrees > 0) {
                        sum += millidegrees;
                        count++;
                    }
                }
                if (count > 0) {
                    return sum / (count * 1000d);
                }
            } else if (tempStr.contains(THERMAL_ZONE)) {
                // If temp2..temp6_input doesn't exist, try thermal_zone0
                millidegrees = Builder.getLongFromFile(tempStr);
                // Should return a single line of millidegrees Celsius
                if (millidegrees > 0) {
                    return millidegrees / 1000d;
                }
            }
        }
        return 0d;
    }

    /**
     * Queries the fan speeds.
     *
     * @return the query fan speeds result
     */
    @Override
    public int[] queryFanSpeeds() {
        String fanStr = this.sensorsMap.get(FAN);
        if (fanStr != null) {
            File parent = new File(fanStr).getParentFile();
            File[] fans = parent == null ? null : parent.listFiles((dir, name) -> FAN_INPUT.matcher(name).matches());
            if (fans != null) {
                // Fan numbers can have gaps; each available input provides one RPM reading.
                return Stream.of(fans).sorted(Comparator.comparingInt(LinuxSensors::fanNumber))
                        .mapToInt(f -> Builder.getIntFromFile(f.getPath())).toArray();
            }
        }
        return Normal.EMPTY_INT_ARRAY;
    }

    /**
     * Matches a numbered fan input in hwmon.
     */
    private static final Pattern FAN_INPUT = Pattern.compile(FAN + "(\\d+)" + INPUT_SUFFIX);

    /**
     * Extracts a fan input index for numeric ordering.
     *
     * @param file the fan input
     * @return the fan index
     */
    private static int fanNumber(File file) {
        Matcher match = FAN_INPUT.matcher(file.getName());
        return match.matches() ? Parsing.parseIntOrDefault(match.group(Normal._1), Normal._0) : Normal._0;
    }

    /**
     * Queries the cpu voltage.
     *
     * @return the query cpu voltage result
     */
    @Override
    public double queryCpuVoltage() {
        String voltageStr = this.sensorsMap.get(VOLTAGE);
        if (voltageStr != null) {
            // Should return a single line of millivolt
            for (int index = Normal._1; index >= Normal._0; index--) {
                double volts = Builder.getIntFromFile(voltageStr + index + INPUT_SUFFIX) / (double) Normal._1000;
                if (volts > Normal._0) {
                    return volts;
                }
            }
        }
        return Boolean.TRUE.equals(hasVcgencmd.get()) ? queryCpuVoltageFromVcGenCmd() : 0d;
    }

}
