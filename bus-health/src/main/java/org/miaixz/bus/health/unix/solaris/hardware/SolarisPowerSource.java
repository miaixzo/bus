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
package org.miaixz.bus.health.unix.solaris.hardware;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

import com.sun.jna.platform.unix.solaris.LibKstat.Kstat;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.builtin.hardware.PowerSource;
import org.miaixz.bus.health.builtin.hardware.common.AbstractPowerSource;
import org.miaixz.bus.health.unix.solaris.KstatKit;
import org.miaixz.bus.health.unix.solaris.KstatKit.KstatChain;

/**
 * A Power Source
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class SolarisPowerSource extends AbstractPowerSource {

    /**
     * One-time lookup to see which kstat module to use.
     */
    private static final String[] KSTAT_BATT_MOD = { null, "battery", "acpi_drv" };

    /**
     * The KSTAT_BATT_IDX constant.
     */
    private static final int KSTAT_BATT_IDX;

    /**
     * The unsigned 32-bit unknown-capacity sentinel returned by battery kstats.
     */
    private static final long UNKNOWN_CAP = 0xFFFFFFFFL;

    static {
        try (KstatChain kc = KstatKit.openChain()) {
            if (kc.lookup(KSTAT_BATT_MOD[1], 0, null) != null) {
                KSTAT_BATT_IDX = 1;
            } else if (kc.lookup(KSTAT_BATT_MOD[2], 0, null) != null) {
                KSTAT_BATT_IDX = 2;
            } else {
                KSTAT_BATT_IDX = 0;
            }
        }
    }

    /**
     * Creates a new SolarisPowerSource instance.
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
    public SolarisPowerSource(String psName, String psDeviceName, double psRemainingCapacityPercent,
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
     * Gets Battery Information
     *
     * @return A list of PowerSource objects representing batteries, etc.
     */
    public static List<PowerSource> getPowerSources() {
        SolarisPowerSource battery = getPowerSource("BAT0");
        return battery == null ? Collections.emptyList() : Collections.singletonList(battery);
    }

    /**
     * Returns the power source.
     *
     * @param name the name
     * @return the battery, or {@code null} if neither battery kstat is available
     */
    private static SolarisPowerSource getPowerSource(String name) {
        String psName = name;
        String psDeviceName = Normal.UNKNOWN;
        double psRemainingCapacityPercent = 1d;
        double psTimeRemainingEstimated = -1d; // -1 = unknown, -2 = unlimited
        double psTimeRemainingInstant = 0d;
        double psPowerUsageRate = 0d;
        double psVoltage = -1d;
        double psAmperage = 0d;
        boolean psPowerOnLine = false;
        boolean psCharging = false;
        boolean psDischarging = false;
        PowerSource.CapacityUnits psCapacityUnits = PowerSource.CapacityUnits.RELATIVE;
        int psCurrentCapacity = 0;
        int psMaxCapacity = 1;
        int psDesignCapacity = 1;
        int psCycleCount = -1;
        String psChemistry = Normal.UNKNOWN;
        LocalDate psManufactureDate = null;
        String psManufacturer = Normal.UNKNOWN;
        String psSerialNumber = Normal.UNKNOWN;
        double psTemperature = 0d;

        boolean batteryFound = false;
        // If no kstat info, return empty
        if (KSTAT_BATT_IDX > 0) {
            // Get kstat for the battery information
            try (KstatChain kc = KstatKit.openChain()) {
                Kstat ksp = kc.lookup(KSTAT_BATT_MOD[KSTAT_BATT_IDX], 0, "battery BIF0");
                if (ksp != null && kc.read(ksp)) {
                    batteryFound = true;
                    // Predicted battery capacity when fully charged.
                    long energyFull = KstatKit.dataLookupLong(ksp, "bif_last_cap");
                    if (energyFull == UNKNOWN_CAP || energyFull <= 0) {
                        energyFull = KstatKit.dataLookupLong(ksp, "bif_design_cap");
                    }
                    if (energyFull != UNKNOWN_CAP && energyFull > 0) {
                        psMaxCapacity = (int) energyFull;
                    }
                    long unit = KstatKit.dataLookupLong(ksp, "bif_unit");
                    if (unit == 0) {
                        psCapacityUnits = PowerSource.CapacityUnits.MWH;
                    } else if (unit == 1) {
                        psCapacityUnits = PowerSource.CapacityUnits.MAH;
                    }
                    psDeviceName = KstatKit.dataLookupString(ksp, "bif_model");
                    psSerialNumber = KstatKit.dataLookupString(ksp, "bif_serial");
                    psChemistry = KstatKit.dataLookupString(ksp, "bif_type");
                    psManufacturer = KstatKit.dataLookupString(ksp, "bif_oem_info");
                }

                // Get kstat for the battery state
                ksp = kc.lookup(KSTAT_BATT_MOD[KSTAT_BATT_IDX], 0, "battery BST0");
                if (ksp != null && kc.read(ksp)) {
                    batteryFound = true;
                    // estimated remaining battery capacity
                    long energyNow = KstatKit.dataLookupLong(ksp, "bst_rem_cap");
                    if (energyNow >= 0 && energyNow != UNKNOWN_CAP) {
                        psCurrentCapacity = (int) energyNow;
                    }
                    // power or current supplied at battery terminal
                    long powerNow = KstatKit.dataLookupLong(ksp, "bst_rate");
                    if (powerNow == UNKNOWN_CAP) {
                        powerNow = 0L;
                    }
                    psPowerUsageRate = (double) powerNow;
                    // Battery State:
                    // bit 0 = discharging
                    // bit 1 = charging
                    // bit 2 = critical energy state
                    long bstState = KstatKit.dataLookupLong(ksp, "bst_state");
                    psDischarging = (bstState & 0x1) > 0;
                    psCharging = (bstState & 0x2) > 0;

                    if (psDischarging) {
                        psTimeRemainingEstimated = powerNow > 0 ? 3600d * energyNow / powerNow : -1d;
                    }

                    long voltageNow = KstatKit.dataLookupLong(ksp, "bst_voltage");
                    if (voltageNow > 0) {
                        psVoltage = voltageNow / 1000d;
                        psAmperage = psPowerUsageRate * 1000d / voltageNow;
                    }
                }
            }
        }

        return !batteryFound ? null
                : new SolarisPowerSource(psName, psDeviceName, psRemainingCapacityPercent, psTimeRemainingEstimated,
                        psTimeRemainingInstant, psPowerUsageRate, psVoltage, psAmperage, psPowerOnLine, psCharging,
                        psDischarging, psCapacityUnits, psCurrentCapacity, psMaxCapacity, psDesignCapacity,
                        psCycleCount, psChemistry, psManufactureDate, psManufacturer, psSerialNumber, psTemperature);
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

}
