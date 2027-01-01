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

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.platform.win32.*;
import com.sun.jna.win32.W32APITypeMapper;

import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.builtin.hardware.PowerSource;
import org.miaixz.bus.health.builtin.hardware.common.AbstractPowerSource;
import org.miaixz.bus.health.builtin.jna.ByRef;
import org.miaixz.bus.health.builtin.jna.Struct;
import org.miaixz.bus.health.windows.jna.Kernel32;
import org.miaixz.bus.health.windows.jna.PowrProf;

/**
 * A Power Source
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class WindowsPowerSource extends AbstractPowerSource {

    /**
     * The GUID_DEVCLASS_BATTERY constant.
     */
    private static final Guid.GUID GUID_DEVCLASS_BATTERY = Guid.GUID
            .fromString("{72631E54-78A4-11D0-BCF7-00AA00B7B32A}");

    /**
     * The CHAR_WIDTH constant.
     */
    private static final int CHAR_WIDTH = W32APITypeMapper.DEFAULT == W32APITypeMapper.UNICODE ? 2 : 1;

    /**
     * The X64 constant.
     */
    private static final boolean X64 = Platform.is64Bit();

    /**
     * The BATTERY_SYSTEM_BATTERY constant.
     */
    private static final int BATTERY_SYSTEM_BATTERY = 0x80000000;

    /**
     * The BATTERY_IS_SHORT_TERM constant.
     */
    private static final int BATTERY_IS_SHORT_TERM = 0x20000000;

    /**
     * The BATTERY_POWER_ON_LINE constant.
     */
    private static final int BATTERY_POWER_ON_LINE = 0x00000001;

    /**
     * The BATTERY_DISCHARGING constant.
     */
    private static final int BATTERY_DISCHARGING = 0x00000002;

    /**
     * The BATTERY_CHARGING constant.
     */
    private static final int BATTERY_CHARGING = 0x00000004;

    /**
     * The BATTERY_CAPACITY_RELATIVE constant.
     */
    private static final int BATTERY_CAPACITY_RELATIVE = 0x40000000;

    /**
     * The IOCTL_BATTERY_QUERY_TAG constant.
     */
    private static final int IOCTL_BATTERY_QUERY_TAG = 0x294040;

    /**
     * The IOCTL_BATTERY_QUERY_STATUS constant.
     */
    private static final int IOCTL_BATTERY_QUERY_STATUS = 0x29404c;

    /**
     * The IOCTL_BATTERY_QUERY_INFORMATION constant.
     */
    private static final int IOCTL_BATTERY_QUERY_INFORMATION = 0x294044;

    /**
     * Creates a new WindowsPowerSource instance.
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
    public WindowsPowerSource(String psName, String psDeviceName, double psRemainingCapacityPercent,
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
     * Gets Battery Information.
     *
     * @return A list of PowerSource objects representing batteries, etc.
     */
    public static List<PowerSource> getPowerSources() {
        List<PowerSource> batteries = new ArrayList<>();

        // CallNtPowerInformation(SystemBatteryState) no longer returns accurate data
        // on newer Windows 11 builds, so source battery information from DeviceIoControl.
        //
        // Enumerate batteries and ask each one for information
        // Ported from:
        // https://docs.microsoft.com/en-us/windows/win32/power/enumerating-battery-devices

        WinNT.HANDLE hdev = SetupApi.INSTANCE.SetupDiGetClassDevs(
                GUID_DEVCLASS_BATTERY,
                null,
                null,
                SetupApi.DIGCF_PRESENT | SetupApi.DIGCF_DEVICEINTERFACE);
        if (!WinBase.INVALID_HANDLE_VALUE.equals(hdev)) {
            try {
                // Limit search to 100 batteries max
                for (int idev = Normal._0; idev < Normal._100; idev++) {
                    try (Struct.CloseableSpDeviceInterfaceData did = new Struct.CloseableSpDeviceInterfaceData();
                            ByRef.CloseableIntByReference requiredSize = new ByRef.CloseableIntByReference();
                            ByRef.CloseableIntByReference dwWait = new ByRef.CloseableIntByReference();
                            ByRef.CloseableIntByReference dwTag = new ByRef.CloseableIntByReference();
                            ByRef.CloseableIntByReference dwOut = new ByRef.CloseableIntByReference()) {
                        did.cbSize = did.size();
                        if (SetupApi.INSTANCE
                                .SetupDiEnumDeviceInterfaces(hdev, null, GUID_DEVCLASS_BATTERY, idev, did)) {
                            SetupApi.INSTANCE.SetupDiGetDeviceInterfaceDetail(hdev, did, null, 0, requiredSize, null);
                            if (WinError.ERROR_INSUFFICIENT_BUFFER == Kernel32.INSTANCE.GetLastError()) {
                                // PSP_DEVICE_INTERFACE_DETAIL_DATA: int size + TCHAR array
                                try (Memory pdidd = new Memory(requiredSize.getValue())) {
                                    // pdidd->cbSize is defined as sizeof(*pdidd)
                                    // On 64 bit, cbSize is 8. On 32-bit it's 5 or 6 based on char size
                                    // This must be set properly for the method to work but is otherwise ignored
                                    pdidd.setInt(0, Integer.BYTES + (X64 ? 4 : CHAR_WIDTH));
                                    // Regardless of this setting the string portion starts after one byte
                                    if (SetupApi.INSTANCE.SetupDiGetDeviceInterfaceDetail(
                                            hdev,
                                            did,
                                            pdidd,
                                            (int) pdidd.size(),
                                            requiredSize,
                                            null)) {
                                        // Enumerated a battery. Ask it for information.
                                        String devicePath = CHAR_WIDTH > 1 ? pdidd.getWideString(Integer.BYTES)
                                                : pdidd.getString(Integer.BYTES);
                                        WinNT.HANDLE hBattery = Kernel32.INSTANCE.CreateFile(
                                                devicePath, // pdidd->DevicePath
                                                WinNT.GENERIC_READ | WinNT.GENERIC_WRITE,
                                                WinNT.FILE_SHARE_READ | WinNT.FILE_SHARE_WRITE,
                                                null,
                                                WinNT.OPEN_EXISTING,
                                                WinNT.FILE_ATTRIBUTE_NORMAL,
                                                null);
                                        if (!WinBase.INVALID_HANDLE_VALUE.equals(hBattery)) {
                                            try (PowrProf.BATTERY_QUERY_INFORMATION bqi = new PowrProf.BATTERY_QUERY_INFORMATION();
                                                    PowrProf.BATTERY_INFORMATION bi = new PowrProf.BATTERY_INFORMATION();
                                                    PowrProf.BATTERY_WAIT_STATUS bws = new PowrProf.BATTERY_WAIT_STATUS();
                                                    PowrProf.BATTERY_STATUS bs = new PowrProf.BATTERY_STATUS();
                                                    PowrProf.BATTERY_MANUFACTURE_DATE bmd = new PowrProf.BATTERY_MANUFACTURE_DATE()) {
                                                // Ask the battery for its tag.
                                                if (Kernel32.INSTANCE.DeviceIoControl(
                                                        hBattery,
                                                        IOCTL_BATTERY_QUERY_TAG,
                                                        dwWait.getPointer(),
                                                        Integer.BYTES,
                                                        dwTag.getPointer(),
                                                        Integer.BYTES,
                                                        dwOut,
                                                        null)) {
                                                    bqi.BatteryTag = dwTag.getValue();
                                                    if (bqi.BatteryTag > 0) {
                                                        // With the tag, you can query the battery info.
                                                        bqi.InformationLevel = PowrProf.BATTERY_QUERY_INFORMATION_LEVEL.BatteryInformation
                                                                .ordinal();
                                                        bqi.write();

                                                        if (Kernel32.INSTANCE.DeviceIoControl(
                                                                hBattery,
                                                                IOCTL_BATTERY_QUERY_INFORMATION,
                                                                bqi.getPointer(),
                                                                bqi.size(),
                                                                bi.getPointer(),
                                                                bi.size(),
                                                                dwOut,
                                                                null)) {
                                                            // Only non-UPS system batteries count
                                                            bi.read();
                                                            if (0 == (bi.Capabilities & BATTERY_SYSTEM_BATTERY)
                                                                    || 0 != (bi.Capabilities & BATTERY_IS_SHORT_TERM)) {
                                                                continue;
                                                            }
                                                            String psName = batteries.isEmpty() ? "System Battery"
                                                                    : "System Battery "
                                                                            + (batteries.size() + Normal._1);
                                                            String psDeviceName = Normal.UNKNOWN;
                                                            double psRemainingCapacityPercent = 1d;
                                                            double psTimeRemainingEstimated = -1d; // -1 = unknown, -2 =
                                                                                                   // unlimited
                                                            double psTimeRemainingInstant = 0d;
                                                            int psPowerUsageRate = 0;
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
                                                            int maxCapacitySafe = Normal._1;
                                                            if (0 != (bi.Capabilities & BATTERY_SYSTEM_BATTERY)
                                                                    && 0 == (bi.Capabilities & BATTERY_IS_SHORT_TERM)) {
                                                                // Capabilities flags non-mWh units
                                                                if (0 == (bi.Capabilities
                                                                        & BATTERY_CAPACITY_RELATIVE)) {
                                                                    psCapacityUnits = PowerSource.CapacityUnits.MWH;
                                                                }
                                                                psChemistry = Native
                                                                        .toString(bi.Chemistry, Charset.US_ASCII);
                                                                psDesignCapacity = bi.DesignedCapacity;
                                                                psMaxCapacity = bi.FullChargedCapacity;
                                                                psCycleCount = bi.CycleCount;
                                                                if (psMaxCapacity > 0) {
                                                                    maxCapacitySafe = psMaxCapacity;
                                                                } else if (psDesignCapacity > 0) {
                                                                    maxCapacitySafe = psDesignCapacity;
                                                                } else {
                                                                    maxCapacitySafe = 1;
                                                                }

                                                                // Query the battery status.
                                                                bws.BatteryTag = bqi.BatteryTag;
                                                                bws.write();
                                                                if (Kernel32.INSTANCE.DeviceIoControl(
                                                                        hBattery,
                                                                        IOCTL_BATTERY_QUERY_STATUS,
                                                                        bws.getPointer(),
                                                                        bws.size(),
                                                                        bs.getPointer(),
                                                                        bs.size(),
                                                                        dwOut,
                                                                        null)) {
                                                                    bs.read();
                                                                    if (0 != (bs.PowerState & BATTERY_POWER_ON_LINE)) {
                                                                        psPowerOnLine = true;
                                                                    }
                                                                    if (0 != (bs.PowerState & BATTERY_DISCHARGING)) {
                                                                        psDischarging = true;
                                                                    }
                                                                    if (0 != (bs.PowerState & BATTERY_CHARGING)) {
                                                                        psCharging = true;
                                                                        psTimeRemainingEstimated = -2d;
                                                                    }
                                                                    if (bs.Capacity != -1) {
                                                                        psCurrentCapacity = bs.Capacity;
                                                                        psRemainingCapacityPercent = Math.min(
                                                                                1d,
                                                                                (double) psCurrentCapacity
                                                                                        / maxCapacitySafe);
                                                                    }
                                                                    psVoltage = bs.Voltage > 0 ? bs.Voltage / 1000d
                                                                            : bs.Voltage;
                                                                    psPowerUsageRate = bs.Rate == Integer.MIN_VALUE ? 0
                                                                            : bs.Rate;
                                                                    if (psVoltage > 0) {
                                                                        psAmperage = psPowerUsageRate / psVoltage;
                                                                    }

                                                                }
                                                            }

                                                            psDeviceName = batteryQueryString(
                                                                    hBattery,
                                                                    dwTag.getValue(),
                                                                    PowrProf.BATTERY_QUERY_INFORMATION_LEVEL.BatteryDeviceName
                                                                            .ordinal());
                                                            psManufacturer = batteryQueryString(
                                                                    hBattery,
                                                                    dwTag.getValue(),
                                                                    PowrProf.BATTERY_QUERY_INFORMATION_LEVEL.BatteryManufactureName
                                                                            .ordinal());
                                                            psSerialNumber = batteryQueryString(
                                                                    hBattery,
                                                                    dwTag.getValue(),
                                                                    PowrProf.BATTERY_QUERY_INFORMATION_LEVEL.BatterySerialNumber
                                                                            .ordinal());

                                                            bqi.InformationLevel = PowrProf.BATTERY_QUERY_INFORMATION_LEVEL.BatteryManufactureDate
                                                                    .ordinal();
                                                            bqi.write();

                                                            if (Kernel32.INSTANCE.DeviceIoControl(
                                                                    hBattery,
                                                                    IOCTL_BATTERY_QUERY_INFORMATION,
                                                                    bqi.getPointer(),
                                                                    bqi.size(),
                                                                    bmd.getPointer(),
                                                                    bmd.size(),
                                                                    dwOut,
                                                                    null)) {
                                                                bmd.read();
                                                                // If failed, returns -1 for each field
                                                                if (bmd.Year > 1900 && bmd.Month >= 1 && bmd.Month <= 12
                                                                        && bmd.Day >= 1 && bmd.Day <= 31) {
                                                                    try {
                                                                        psManufactureDate = LocalDate
                                                                                .of(bmd.Year, bmd.Month, bmd.Day);
                                                                    } catch (DateTimeException ignored) {
                                                                        // malformed firmware date; leave it unknown
                                                                    }
                                                                }
                                                            }

                                                            bqi.InformationLevel = PowrProf.BATTERY_QUERY_INFORMATION_LEVEL.BatteryTemperature
                                                                    .ordinal();
                                                            bqi.write();
                                                            try (ByRef.CloseableIntByReference tempK = new ByRef.CloseableIntByReference()) {
                                                                // 1/10 degree K
                                                                if (Kernel32.INSTANCE.DeviceIoControl(
                                                                        hBattery,
                                                                        IOCTL_BATTERY_QUERY_INFORMATION,
                                                                        bqi.getPointer(),
                                                                        bqi.size(),
                                                                        tempK.getPointer(),
                                                                        Integer.BYTES,
                                                                        dwOut,
                                                                        null)) {
                                                                    psTemperature = tempK.getValue() / 10d - 273.15;
                                                                }
                                                            }

                                                            // Put last because we change the AtRate field
                                                            bqi.InformationLevel = PowrProf.BATTERY_QUERY_INFORMATION_LEVEL.BatteryEstimatedTime
                                                                    .ordinal();
                                                            if (psPowerUsageRate != 0) {
                                                                bqi.AtRate = psPowerUsageRate;
                                                            }
                                                            bqi.write();
                                                            try (ByRef.CloseableIntByReference tr = new ByRef.CloseableIntByReference()) {
                                                                if (Kernel32.INSTANCE.DeviceIoControl(
                                                                        hBattery,
                                                                        IOCTL_BATTERY_QUERY_INFORMATION,
                                                                        bqi.getPointer(),
                                                                        bqi.size(),
                                                                        tr.getPointer(),
                                                                        Integer.BYTES,
                                                                        dwOut,
                                                                        null)) {
                                                                    psTimeRemainingInstant = tr.getValue();
                                                                }
                                                            }
                                                            // Fallback if BatteryEstimatedTime query failed
                                                            if (psTimeRemainingInstant <= 0 && psPowerUsageRate != 0) {
                                                                psTimeRemainingInstant = Math.max(
                                                                        0d,
                                                                        (psDischarging ? psCurrentCapacity
                                                                                : maxCapacitySafe - psCurrentCapacity)
                                                                                * 3600d / Math.abs(psPowerUsageRate));
                                                            }
                                                            if (psDischarging && psTimeRemainingInstant > 0) {
                                                                psTimeRemainingEstimated = psTimeRemainingInstant;
                                                            }
                                                            batteries.add(
                                                                    new WindowsPowerSource(psName, psDeviceName,
                                                                            psRemainingCapacityPercent,
                                                                            psTimeRemainingEstimated,
                                                                            psTimeRemainingInstant, psPowerUsageRate,
                                                                            psVoltage, psAmperage, psPowerOnLine,
                                                                            psCharging, psDischarging, psCapacityUnits,
                                                                            psCurrentCapacity, psMaxCapacity,
                                                                            psDesignCapacity, psCycleCount, psChemistry,
                                                                            psManufactureDate, psManufacturer,
                                                                            psSerialNumber, psTemperature));
                                                        }
                                                    }
                                                }
                                            } finally {
                                                Kernel32.INSTANCE.CloseHandle(hBattery);
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (WinError.ERROR_NO_MORE_ITEMS == Kernel32.INSTANCE.GetLastError()) {
                            break; // Enumeration failed - perhaps we're out of items
                        }
                    }
                }
            } finally {
                SetupApi.INSTANCE.SetupDiDestroyDeviceInfoList(hdev);
            }
        }

        return batteries;
    }

    /**
     * Returns the battery query string result.
     *
     * @param hBattery  the h battery
     * @param tag       the tag
     * @param infoLevel the info level
     * @return the battery query string result
     */
    private static String batteryQueryString(WinNT.HANDLE hBattery, int tag, int infoLevel) {
        try (PowrProf.BATTERY_QUERY_INFORMATION bqi = new PowrProf.BATTERY_QUERY_INFORMATION();
                ByRef.CloseableIntByReference dwOut = new ByRef.CloseableIntByReference();
                Memory nameBuf = new Memory(1024)) {
            bqi.BatteryTag = tag;
            bqi.InformationLevel = infoLevel;
            bqi.write();
            if (!Kernel32.INSTANCE.DeviceIoControl(
                    hBattery,
                    IOCTL_BATTERY_QUERY_INFORMATION,
                    bqi.getPointer(),
                    bqi.size(),
                    nameBuf,
                    (int) nameBuf.size(),
                    dwOut,
                    null)) {
                return Normal.UNKNOWN;
            }
            String name = CHAR_WIDTH > 1 ? nameBuf.getWideString(0) : nameBuf.getString(0);
            return name.isEmpty() ? Normal.UNKNOWN : name;
        }
    }

}
