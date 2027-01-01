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
import java.time.LocalDate;
import java.util.*;

import com.sun.jna.platform.linux.Udev;
import com.sun.jna.platform.linux.Udev.UdevContext;
import com.sun.jna.platform.linux.Udev.UdevDevice;
import com.sun.jna.platform.linux.Udev.UdevEnumerate;
import com.sun.jna.platform.linux.Udev.UdevListEntry;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.PowerSource;
import org.miaixz.bus.health.builtin.hardware.common.AbstractPowerSource;
import org.miaixz.bus.health.linux.SysPath;
import org.miaixz.bus.health.linux.software.LinuxOperatingSystem;

/**
 * A Power Source
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class LinuxPowerSource extends AbstractPowerSource {

    /**
     * Creates a new LinuxPowerSource instance.
     *
     * @param psName                     the ps name
     * @param psDeviceName               the ps device name
     * @param psRemainingCapacityPercent the ps remaining capacity percent
     * @param psTimeRemainingEstimated   the ps time remaining estimated
     * @param psTimeRemainingInstant     the ps time remaining instant
     * @param psPowerUsageRate           the ps power usage rate
     * @param psVoltage                  the ps voltage
     * @param psAmperage                 the ps amperage
     * @param psPowerOnLine              the ps power on line
     * @param psCharging                 the ps charging
     * @param psDischarging              the ps discharging
     * @param psCapacityUnits            the ps capacity units
     * @param psCurrentCapacity          the ps current capacity
     * @param psMaxCapacity              the ps max capacity
     * @param psDesignCapacity           the ps design capacity
     * @param psCycleCount               the ps cycle count
     * @param psChemistry                the ps chemistry
     * @param psManufactureDate          the ps manufacture date
     * @param psManufacturer             the ps manufacturer
     * @param psSerialNumber             the ps serial number
     * @param psTemperature              the ps temperature
     */
    public LinuxPowerSource(String psName, String psDeviceName, double psRemainingCapacityPercent,
            double psTimeRemainingEstimated, double psTimeRemainingInstant, double psPowerUsageRate, double psVoltage,
            double psAmperage, boolean psPowerOnLine, boolean psCharging, boolean psDischarging,
            CapacityUnits psCapacityUnits, int psCurrentCapacity, int psMaxCapacity, int psDesignCapacity,
            int psCycleCount, String psChemistry, LocalDate psManufactureDate, String psManufacturer,
            String psSerialNumber, double psTemperature) {
        super(psName, psDeviceName, psRemainingCapacityPercent, psTimeRemainingEstimated, psTimeRemainingInstant,
                psPowerUsageRate, psVoltage, psAmperage, psPowerOnLine, psCharging, psDischarging, psCapacityUnits,
                psCurrentCapacity, psMaxCapacity, psDesignCapacity, psCycleCount, psChemistry, psManufactureDate,
                psManufacturer, psSerialNumber, psTemperature);
    }

    /**
     * Queries the power sources.
     *
     * @return the query power sources result
     */
    @Override
    protected List<PowerSource> queryPowerSources() {
        return getPowerSources();
    }

    /**
     * Gets Battery Information
     *
     * @return An array of PowerSource objects representing batteries, etc.
     */
    public static List<PowerSource> getPowerSources() {
        List<PowerSource> psList = new ArrayList<>();
        boolean externalOnLine = queryExternalPowerOnLine();
        if (LinuxOperatingSystem.HAS_UDEV) {
            UdevContext udev = Udev.INSTANCE.udev_new();
            if (udev == null) {
                return getPowerSources(SysPath.POWER_SUPPLY);
            }
            try {
                UdevEnumerate enumerate = udev.enumerateNew();
                try {
                    enumerate.addMatchSubsystem("power_supply");
                    enumerate.scanDevices();
                    for (UdevListEntry entry = enumerate.getListEntry(); entry != null; entry = entry.getNext()) {
                        String syspath = entry.getName();
                        String name = syspath.substring(syspath.lastIndexOf(File.separatorChar) + 1);
                        if (!name.startsWith("ADP") && !name.startsWith("AC") && !name.contains("USBC")) {
                            UdevDevice device = udev.deviceNewFromSyspath(syspath);
                            if (device != null) {
                                try {
                                    if (Parsing.parseIntOrDefault(
                                            device.getPropertyValue(Prop.POWER_SUPPLY_PRESENT.name()),
                                            1) > 0) {
                                        Map<Prop, String> props = new EnumMap<>(Prop.class);
                                        for (Prop p : Prop.values()) {
                                            String val = device.getPropertyValue(p.name());
                                            if (val != null) {
                                                props.put(p, val);
                                            }
                                        }
                                        psList.add(buildPowerSource(name, props, externalOnLine));
                                    }
                                } finally {
                                    device.unref();
                                }
                            }
                        }
                    }
                } finally {
                    enumerate.unref();
                }
            } finally {
                udev.unref();
            }
        } else {
            return getPowerSources(SysPath.POWER_SUPPLY);
        }
        return psList;
    }

    /**
     * Reports whether any external supply is delivering power.
     *
     * @return {@code true} when an external supply is online
     */
    protected static boolean queryExternalPowerOnLine() {
        return queryExternalPowerOnLine(SysPath.POWER_SUPPLY);
    }

    /**
     * Builds the power source.
     *
     * @param name           the power-source name
     * @param props          the parsed power-source properties
     * @param externalOnLine whether an external power supply is online
     * @return the build power source result
     */
    static LinuxPowerSource buildPowerSource(String name, Map<Prop, String> props, boolean externalOnLine) {
        String psName = props.getOrDefault(Prop.POWER_SUPPLY_NAME, name);
        String status = props.get(Prop.POWER_SUPPLY_STATUS);
        boolean psCharging = "Charging".equals(status);
        boolean psDischarging = "Discharging".equals(status);
        boolean psPowerOnLine = externalOnLine || psCharging || "Not charging".equals(status);
        double psRemainingCapacityPercent = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_CAPACITY), -100)
                / 100d;

        // Debian/Ubuntu provides Energy (µWh). Fedora/RHEL provides Charge (µAh).
        // Parse raw values in micro-units first, fall back across Energy/Charge, then
        // divide by 1000 at the end to avoid integer division truncating the -1 sentinel.
        int rawNow = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_ENERGY_NOW), -1);
        CapacityUnits psCapacityUnits;
        if (rawNow >= 0) {
            psCapacityUnits = CapacityUnits.MWH;
        } else {
            rawNow = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_CHARGE_NOW), -1);
            psCapacityUnits = CapacityUnits.MAH;
        }
        int psCurrentCapacity = rawNow >= 0 ? rawNow / 1000 : -1;

        int rawFull = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_ENERGY_FULL), -1);
        if (rawFull < 0) {
            rawFull = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_CHARGE_FULL), -1);
        }
        int psMaxCapacity = rawFull >= 0 ? rawFull / 1000 : -1;

        int rawDesign = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_ENERGY_FULL_DESIGN), -1);
        if (rawDesign < 0) {
            rawDesign = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_CHARGE_FULL_DESIGN), -1);
        }
        int psDesignCapacity = rawDesign >= 0 ? rawDesign / 1000 : -1;

        // Debian/Ubuntu provides Voltage and Power. Fedora/RHEL provides Voltage and Current.
        double psVoltage = Parsing.parseDoubleOrDefault(props.get(Prop.POWER_SUPPLY_VOLTAGE_NOW), -1d) / 1_000_000d;
        double psPowerUsageRate = 0d;
        double psAmperage = 0d;
        // From Physics we know P = IV so I = P/V
        // Drivers may return signed readings. Preserve their sign when STATUS is unavailable.
        if (psVoltage > 0) {
            double rawPower = Parsing.parseDoubleOrDefault(props.get(Prop.POWER_SUPPLY_POWER_NOW), Double.NaN);
            double rawCurrent = Parsing.parseDoubleOrDefault(props.get(Prop.POWER_SUPPLY_CURRENT_NOW), Double.NaN);
            if (!Double.isNaN(rawPower)) {
                psPowerUsageRate = signedByStatus(rawPower, psCharging, psDischarging) / Normal._1000;
            }
            if (!Double.isNaN(rawCurrent)) {
                psAmperage = signedByStatus(rawCurrent, psCharging, psDischarging) / Normal._1000;
            }
            if (Double.isNaN(rawPower) && !Double.isNaN(rawCurrent)) {
                psPowerUsageRate = psAmperage * psVoltage;
            } else if (Double.isNaN(rawCurrent) && !Double.isNaN(rawPower)) {
                psAmperage = psPowerUsageRate / psVoltage;
            }
        }

        int psCycleCount = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_CYCLE_COUNT), -1);
        String psChemistry = props.getOrDefault(Prop.POWER_SUPPLY_TECHNOLOGY, Normal.UNKNOWN);
        String psDeviceName = props.getOrDefault(Prop.POWER_SUPPLY_MODEL_NAME, Normal.UNKNOWN);
        String psManufacturer = props.getOrDefault(Prop.POWER_SUPPLY_MANUFACTURER, Normal.UNKNOWN);
        String psSerialNumber = props.getOrDefault(Prop.POWER_SUPPLY_SERIAL_NUMBER, Normal.UNKNOWN);

        // TEMP is in tenths of degrees Celsius
        int rawTemp = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_TEMP), -1);
        double psTemperature = rawTemp >= 0 ? rawTemp / 10d : 0d;

        // TIME_TO_EMPTY_NOW when discharging, TIME_TO_FULL_NOW when charging; both in seconds.
        Prop timeKey = psCharging ? Prop.POWER_SUPPLY_TIME_TO_FULL_NOW : Prop.POWER_SUPPLY_TIME_TO_EMPTY_NOW;
        double psTimeRemainingInstant = Parsing.parseIntOrDefault(props.get(timeKey), -1);
        if (psTimeRemainingInstant < 0 && (psCharging || psDischarging)) {
            psTimeRemainingInstant = timeFromRate(
                    psCharging,
                    psCapacityUnits,
                    psCurrentCapacity,
                    psMaxCapacity,
                    psPowerUsageRate,
                    psAmperage);
        }
        double psTimeRemainingEstimated = -1d;
        if (psDischarging) {
            psTimeRemainingEstimated = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_TIME_TO_EMPTY_AVG), -1);
            if (psTimeRemainingEstimated < 0) {
                psTimeRemainingEstimated = psTimeRemainingInstant;
            }
        } else if (psPowerOnLine) {
            psTimeRemainingEstimated = -2d;
        }

        int year = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_MANUFACTURE_YEAR), -1);
        int month = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_MANUFACTURE_MONTH), -1);
        int day = Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_MANUFACTURE_DAY), -1);
        LocalDate psManufactureDate = (year > 0 && month > 0 && day > 0) ? LocalDate.of(year, month, day) : null;

        return new LinuxPowerSource(psName, psDeviceName, psRemainingCapacityPercent, psTimeRemainingEstimated,
                psTimeRemainingInstant, psPowerUsageRate, psVoltage, psAmperage, psPowerOnLine, psCharging,
                psDischarging, psCapacityUnits, psCurrentCapacity, psMaxCapacity, psDesignCapacity, psCycleCount,
                psChemistry, psManufactureDate, psManufacturer, psSerialNumber, psTemperature);
    }

    /**
     * Returns the power sources.
     *
     * @param powerSupplyPath the power supply path
     * @return the get power sources result
     */
    static List<PowerSource> getPowerSources(String powerSupplyPath) {
        List<PowerSource> psList = new ArrayList<>();
        File psDir = new File(powerSupplyPath);
        File[] psArr = psDir.listFiles();
        if (psArr == null) {
            return Collections.emptyList();
        }
        boolean externalOnLine = queryExternalPowerOnLine(powerSupplyPath);
        for (File ps : psArr) {
            String name = ps.getName();
            if (!name.startsWith("ADP") && !name.startsWith("AC") && !name.contains("USBC")) {
                List<String> psInfo = Builder.readFile(powerSupplyPath + Symbol.SLASH + name + "/uevent", false);
                Map<Prop, String> props = new EnumMap<>(Prop.class);
                for (String line : psInfo) {
                    String[] split = line.split(Symbol.EQUAL, 2);
                    if (split.length > 1 && !split[1].isEmpty()) {
                        Prop p = PropByName.MAP.get(split[0]);
                        if (p != null) {
                            props.put(p, split[1]);
                        }
                    }
                }
                if (Parsing.parseIntOrDefault(props.get(Prop.POWER_SUPPLY_PRESENT), 1) > 0) {
                    psList.add(buildPowerSource(name, props, externalOnLine));
                }
            }
        }
        return psList;
    }

    /**
     * Reports whether any external supply under the given directory is delivering power.
     *
     * @param powerSupplyPath the power-supply directory
     * @return {@code true} when an external supply is online
     */
    static boolean queryExternalPowerOnLine(String powerSupplyPath) {
        File[] supplies = new File(powerSupplyPath).listFiles();
        if (supplies != null) {
            for (File supply : supplies) {
                String path = supply.getPath() + File.separator;
                String type = Builder.getStringFromFile(path + "type");
                if (("Mains".equals(type) || "USB".equals(type) || "Wireless".equals(type))
                        && Builder.getIntFromFile(path + "online") > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Computes the seconds to empty, or the seconds to full while charging, from capacity and rate.
     *
     * @param charging        whether the battery is charging
     * @param units           the capacity units
     * @param currentCapacity the current capacity, or {@code -1} when unknown
     * @param maxCapacity     the full capacity, or {@code -1} when unknown
     * @param powerUsageRate  the signed power in milliwatts
     * @param amperage        the signed current in milliamperes
     * @return the seconds remaining, or {@code -1} when unknown
     */
    private static double timeFromRate(
            boolean charging,
            CapacityUnits units,
            int currentCapacity,
            int maxCapacity,
            double powerUsageRate,
            double amperage) {
        double rate = Math.abs(units == CapacityUnits.MWH ? powerUsageRate : amperage);
        int toGo = charging ? maxCapacity - currentCapacity : currentCapacity;
        if (rate <= 0 || currentCapacity < 0 || (charging && maxCapacity < 0) || toGo < 0) {
            return -1d;
        }
        return 3600d * toGo / rate;
    }

    /**
     * Identifies the Linux power-supply properties read from a device's sysfs uevent file.
     */
    enum Prop {
        /**
         * Human-readable power-source name.
         */
        POWER_SUPPLY_NAME,
        /**
         * Current charging status.
         */
        POWER_SUPPLY_STATUS,
        /**
         * Remaining capacity percentage.
         */
        POWER_SUPPLY_CAPACITY,
        /**
         * Whether the power source is physically present.
         */
        POWER_SUPPLY_PRESENT,
        /**
         * Whether the power source is connected online.
         */
        POWER_SUPPLY_ONLINE,
        /**
         * Currently stored energy.
         */
        POWER_SUPPLY_ENERGY_NOW,
        /**
         * Current electric charge.
         */
        POWER_SUPPLY_CHARGE_NOW,
        /**
         * Full-charge energy capacity.
         */
        POWER_SUPPLY_ENERGY_FULL,
        /**
         * Full-charge electric capacity.
         */
        POWER_SUPPLY_CHARGE_FULL,
        /**
         * Designed full energy capacity.
         */
        POWER_SUPPLY_ENERGY_FULL_DESIGN,
        /**
         * Designed full electric capacity.
         */
        POWER_SUPPLY_CHARGE_FULL_DESIGN,
        /**
         * Current voltage.
         */
        POWER_SUPPLY_VOLTAGE_NOW,
        /**
         * Current power rate.
         */
        POWER_SUPPLY_POWER_NOW,
        /**
         * Current amperage.
         */
        POWER_SUPPLY_CURRENT_NOW,
        /**
         * Completed charge-cycle count.
         */
        POWER_SUPPLY_CYCLE_COUNT,
        /**
         * Battery chemistry or technology.
         */
        POWER_SUPPLY_TECHNOLOGY,
        /**
         * Device model name.
         */
        POWER_SUPPLY_MODEL_NAME,
        /**
         * Device manufacturer.
         */
        POWER_SUPPLY_MANUFACTURER,
        /**
         * Device serial number.
         */
        POWER_SUPPLY_SERIAL_NUMBER,
        /**
         * Current temperature.
         */
        POWER_SUPPLY_TEMP,
        /**
         * Estimated seconds until empty.
         */
        POWER_SUPPLY_TIME_TO_EMPTY_NOW,
        /**
         * Average estimated seconds until empty.
         */
        POWER_SUPPLY_TIME_TO_EMPTY_AVG,
        /**
         * Estimated seconds until fully charged.
         */
        POWER_SUPPLY_TIME_TO_FULL_NOW,
        /**
         * Manufacturing year.
         */
        POWER_SUPPLY_MANUFACTURE_YEAR,
        /**
         * Manufacturing month.
         */
        POWER_SUPPLY_MANUFACTURE_MONTH,
        /**
         * Manufacturing day of month.
         */
        POWER_SUPPLY_MANUFACTURE_DAY

    }

    /**
     * Initialization-on-demand holder: the map is only constructed if the non-udev path is reached, avoiding
     * unnecessary work on systems where udev is available.
     */
    private static final class PropByName {

        /**
         * The MAP constant.
         */
        static final Map<String, Prop> MAP = new HashMap<>();

        static {
            for (Prop p : Prop.values()) {
                MAP.put(p.name(), p);
            }
        }

    }

    /**
     * Applies the direction reported by the battery driver when known.
     *
     * @param value       The raw current or power.
     * @param charging    Whether the battery is charging.
     * @param discharging Whether the battery is discharging.
     * @return The signed reading, negative during discharge.
     */
    private static double signedByStatus(double value, boolean charging, boolean discharging) {
        return charging ? Math.abs(value) : discharging ? -Math.abs(value) : value;
    }

}
