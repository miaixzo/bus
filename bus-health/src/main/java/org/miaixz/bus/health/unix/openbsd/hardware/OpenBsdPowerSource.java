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
package org.miaixz.bus.health.unix.openbsd.hardware;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.PowerSource;
import org.miaixz.bus.health.builtin.hardware.common.AbstractPowerSource;
import org.miaixz.bus.health.unix.bsd.Systat;
import org.miaixz.bus.health.unix.bsd.Systat.BatteryFields;

/**
 * A Power Source
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class OpenBsdPowerSource extends AbstractPowerSource {

    /**
     * Creates a new OpenBsdPowerSource instance.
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
    public OpenBsdPowerSource(String psName, String psDeviceName, double psRemainingCapacityPercent,
            double psTimeRemainingEstimated, double psTimeRemainingInstant, double psPowerUsageRate, double psVoltage,
            double psAmperage, boolean psPowerOnLine, boolean psCharging, boolean psDischarging,
            PowerSource.CapacityUnits psCapacityUnits, int psCurrentCapacity, int psMaxCapacity, int psDesignCapacity,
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
        List<String> sensorLines = Systat.querySensorLines();
        // apm answers every flag from one status reply, so its values agree with each other
        int[] apm = parseApm(Executor.runNative("apm -b -l -m -a"));
        return Systat.parsePowerSourceNames(sensorLines).stream()
                .map(
                        name -> buildPowerSource(
                                name,
                                Systat.parseBatteryFields(name, sensorLines),
                                apm[0],
                                apm[3],
                                apm[2],
                                apm[1]))
                .collect(Collectors.toList());
    }

    /**
     * Parses {@code apm -b -l -m -a}, which prints one value per line in that order whatever the order of the flags:
     * the battery state (0=high, 1=low, 2=critical, 3=charging, 4=absent, 255=unknown), the remaining percent, the
     * minutes to empty or to full while charging (or {@code unknown}), and the A/C state (0=disconnected, 1=connected,
     * 2=backup, 255=unknown).
     *
     * @param lines the command output
     * @return the state, percent, minutes and A/C state, with 255, -1, -1 and 255 for any not reported
     */
    private static int[] parseApm(List<String> lines) {
        int[] values = { Normal._255, -1, -1, Normal._255 };
        if (lines.size() >= values.length) {
            for (int i = 0; i < values.length; i++) {
                values[i] = Parsing.parseIntOrDefault(lines.get(i).trim(), values[i]);
            }
        }
        return values;
    }

    /**
     * Builds a power source from parsed battery fields and the {@code apm} state/A/C/time/life values.
     *
     * @param name  the power source name (e.g. {@code "acpibat0"})
     * @param b     battery sensor fields from {@code systat -ab sensors}
     * @param state {@code apm -b}: 0=high, 1=low, 2=critical, 3=charging, 4=absent, 255=unknown
     * @param ac    {@code apm -a}: 0=disconnected, 1=connected, 2=backup, 255=unknown
     * @param time  {@code apm -m}: estimated minutes to empty, or to full while charging, or negative if unknown
     * @param life  {@code apm -l}: remaining capacity percent, or negative if unknown
     * @return the constructed power source
     */
    private static OpenBsdPowerSource buildPowerSource(
            String name,
            BatteryFields b,
            int state,
            int ac,
            int time,
            int life) {
        String psName = name.startsWith("acpi") ? name.substring(4) : name;
        double psVoltage = b.getVoltage();
        double psAmperage = b.getAmperage();
        double psPowerUsageRate = b.getPowerUsageRate();
        double psTemperature = b.getTemperature();
        int psCurrentCapacity = b.getCurrentCapacity();
        int psMaxCapacity = b.getMaxCapacity();
        int psDesignCapacity = b.getDesignCapacity();
        CapacityUnits psCapacityUnits = b.getCapacityUnits();

        double psRemainingCapacityPercent = 1d;
        int psCycleCount = -1;
        LocalDate psManufactureDate = null;

        // The battery's own state bits, where its driver publishes them; apm's battery state reports only charging,
        // and otherwise the charge level, whether or not A/C is connected
        boolean psCharging;
        boolean psDischarging;
        int bst = b.getState();
        if (bst >= 0) {
            psCharging = (bst & 0x2) != 0;
            psDischarging = (bst & 0x1) != 0;
        } else {
            psCharging = state == Normal._3;
            psDischarging = state < Normal._3 && ac == 0;
        }
        boolean psPowerOnLine = ac == 1 || (ac != 0 && psCharging);

        // apm -m is to full while apm -b reports charging and to empty otherwise, so use it only when apm agrees with
        // the battery about which; time is in minutes
        boolean apmAgrees = (state == Normal._3) == psCharging;
        double psTimeRemainingInstant = (psCharging || psDischarging) && apmAgrees && time >= 0
                ? (double) Normal._60 * time
                : -1d;
        double psTimeRemainingEstimated = -1d; // -1 = unknown, -2 = unlimited
        if (psDischarging) {
            psTimeRemainingEstimated = psTimeRemainingInstant;
        } else if (psPowerOnLine) {
            psTimeRemainingEstimated = -2d;
        }
        // life is in percent
        // apm also reports 0 when it counts no battery
        if (life >= 0 && state < Normal._4) {
            psRemainingCapacityPercent = (double) life / Normal._100;
        }
        if (psMaxCapacity < psDesignCapacity && psMaxCapacity < psCurrentCapacity) {
            psMaxCapacity = psDesignCapacity;
        } else if (psDesignCapacity < psMaxCapacity && psDesignCapacity < psCurrentCapacity) {
            psDesignCapacity = psMaxCapacity;
        }

        // The rate sensor is a power for a battery measured in Wh and a current for one in Ah; derive the other from
        // P = IV
        if (psVoltage > 0) {
            if (psPowerUsageRate == 0d) {
                psPowerUsageRate = psAmperage * psVoltage;
            } else if (psAmperage == 0d) {
                psAmperage = psPowerUsageRate / psVoltage;
            }
        }
        // The sensor is a magnitude; the PowerSource contract reports discharge as negative
        if (psDischarging) {
            psPowerUsageRate = -psPowerUsageRate;
            psAmperage = -psAmperage;
        }

        String psDeviceName = Normal.UNKNOWN;
        String psSerialNumber = Normal.UNKNOWN;
        String psChemistry = Normal.UNKNOWN;
        String psManufacturer = Normal.UNKNOWN;

        return new OpenBsdPowerSource(psName, psDeviceName, psRemainingCapacityPercent, psTimeRemainingEstimated,
                psTimeRemainingInstant, psPowerUsageRate, psVoltage, psAmperage, psPowerOnLine, psCharging,
                psDischarging, psCapacityUnits, psCurrentCapacity, psMaxCapacity, psDesignCapacity, psCycleCount,
                psChemistry, psManufactureDate, psManufacturer, psSerialNumber, psTemperature);
    }

}
