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

import java.util.ArrayList;
import java.util.List;

import com.sun.jna.platform.win32.COM.WbemcliUtil.WmiResult;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Psapi;
import com.sun.jna.platform.win32.VersionHelpers;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.builtin.hardware.PhysicalMemory;
import org.miaixz.bus.health.builtin.hardware.VirtualMemory;
import org.miaixz.bus.health.builtin.hardware.common.AbstractGlobalMemory;
import org.miaixz.bus.health.builtin.jna.Struct;
import org.miaixz.bus.health.windows.WmiKit;
import org.miaixz.bus.health.windows.driver.wmi.Win32PhysicalMemory;
import org.miaixz.bus.logger.Logger;

/**
 * Memory obtained by Performance Info.
 *
 * @author Kimi Liu
 */
@ThreadSafe
final class WindowsGlobalMemory extends AbstractGlobalMemory {

    /**
     * The IS_WINDOWS10_OR_GREATER constant.
     */
    private static final boolean IS_WINDOWS10_OR_GREATER = VersionHelpers.IsWindows10OrGreater();

    /**
     * The availTotalSize value.
     */
    private final SupplierX<MemorySnapshot> availTotalSize = Memoizer
            .memoize(WindowsGlobalMemory::readPerfInfo, Memoizer.defaultExpiration());

    /**
     * The vm value.
     */
    private final SupplierX<VirtualMemory> vm = Memoizer.memoize(this::createVirtualMemory);

    /**
     * Convert memory type number to a human readable string
     *
     * @param type The memory type
     * @return A string describing the type
     */
    private static String memoryType(int type) {
        switch (type) {
            case 0:
                return "Unknown";

            case 1:
                return "Other";

            case 2:
                return "DRAM";

            case 3:
                return "Synchronous DRAM";

            case 4:
                return "Cache DRAM";

            case 5:
                return "EDO";

            case 6:
                return "EDRAM";

            case 7:
                return "VRAM";

            case 8:
                return "SRAM";

            case 9:
                return "RAM";

            case 10:
                return "ROM";

            case 11:
                return "Flash";

            case 12:
                return "EEPROM";

            case 13:
                return "FEPROM";

            case 14:
                return "EPROM";

            case 15:
                return "CDRAM";

            case 16:
                return "3DRAM";

            case 17:
                return "SDRAM";

            case 18:
                return "SGRAM";

            case 19:
                return "RDRAM";

            case 20:
                return "DDR";

            case 21:
                return "DDR2";

            case 22:
                return "BRAM";

            case 23:
                return "DDR FB-DIMM";

            default:
                // values 24 and higher match SMBIOS types
                return smBiosMemoryType(type);
        }
    }

    /**
     * Convert SMBIOS type number to a human readable string
     *
     * @param type The SMBIOS type
     * @return A string describing the type
     */
    private static String smBiosMemoryType(int type) {
        // https://www.dmtf.org/sites/default/files/standards/documents/DSP0134_3.7.0.pdf
        // table 77
        switch (type) {
            case 0x01:
                return "Other";

            case 0x03:
                return "DRAM";

            case 0x04:
                return "EDRAM";

            case 0x05:
                return "VRAM";

            case 0x06:
                return "SRAM";

            case 0x07:
                return "RAM";

            case 0x08:
                return "ROM";

            case 0x09:
                return "FLASH";

            case 0x0A:
                return "EEPROM";

            case 0x0B:
                return "FEPROM";

            case 0x0C:
                return "EPROM";

            case 0x0D:
                return "CDRAM";

            case 0x0E:
                return "3DRAM";

            case 0x0F:
                return "SDRAM";

            case 0x10:
                return "SGRAM";

            case 0x11:
                return "RDRAM";

            case 0x12:
                return "DDR";

            case 0x13:
                return "DDR2";

            case 0x14:
                return "DDR2 FB-DIMM";

            case 0x18:
                return "DDR3";

            case 0x19:
                return "FBD2";

            case 0x1A:
                return "DDR4";

            case 0x1B:
                return "LPDDR";

            case 0x1C:
                return "LPDDR2";

            case 0x1D:
                return "LPDDR3";

            case 0x1E:
                return "LPDDR4";

            case 0x1F:
                return "Logical non-volatile device";

            case 0x20:
                return "HBM";

            case 0x21:
                return "HBM2";

            case 0x22:
                return "DDR5";

            case 0x23:
                return "LPDDR5";

            case 0x24:
                return "HBM3";

            case 0x02:
            default:
                return "Unknown";
        }
    }

    /**
     * Reads the perf info.
     *
     * @return the read perf info result
     */
    private static MemorySnapshot readPerfInfo() {
        try (Struct.CloseablePerformanceInformation performanceInfo = new Struct.CloseablePerformanceInformation()) {
            if (!Psapi.INSTANCE.GetPerformanceInfo(performanceInfo, performanceInfo.size())) {
                Logger.error(
                        false,
                        "Health",
                        "Failed to get Performance Info. Error code: {}",
                        Kernel32.INSTANCE.GetLastError());
                return new MemorySnapshot(0L, 0L, Normal._4096, 0L, 0L);
            }
            long pageSize = performanceInfo.PageSize.longValue();
            long memAvailable = pageSize * performanceInfo.PhysicalAvailable.longValue();
            long memTotal = pageSize * performanceInfo.PhysicalTotal.longValue();
            return new MemorySnapshot(memAvailable, memTotal, pageSize,
                    pageSize * performanceInfo.CommitLimit.longValue(),
                    pageSize * performanceInfo.CommitTotal.longValue());
        }
    }

    /**
     * Returns the available.
     *
     * @return the get available result
     */
    @Override
    public long getAvailable() {
        return availTotalSize.get().available();
    }

    /**
     * Returns the total.
     *
     * @return the get total result
     */
    @Override
    public long getTotal() {
        return availTotalSize.get().total();
    }

    /**
     * Returns the page size.
     *
     * @return the get page size result
     */
    @Override
    public long getPageSize() {
        return availTotalSize.get().pageSize();
    }

    /**
     * Returns the physical and virtual memory data from the same native sample.
     *
     * @return the current memory sample
     */
    MemorySnapshot memorySnapshot() {
        return availTotalSize.get();
    }

    /**
     * One GetPerformanceInfo sample.
     *
     * @param available   available physical bytes
     * @param total       total physical bytes
     * @param pageSize    the page size in bytes
     * @param commitLimit the maximum committed bytes
     * @param commitTotal the current committed bytes
     */
    record MemorySnapshot(long available, long total, long pageSize, long commitLimit, long commitTotal) {
    }

    /**
     * Returns the virtual memory.
     *
     * @return the get virtual memory result
     */
    @Override
    public VirtualMemory getVirtualMemory() {
        return vm.get();
    }

    /**
     * Creates the virtual memory.
     *
     * @return the create virtual memory result
     */
    private VirtualMemory createVirtualMemory() {
        return new WindowsVirtualMemory(this);
    }

    /**
     * Returns the physical memory.
     *
     * @return the get physical memory result
     */
    @Override
    public List<PhysicalMemory> getPhysicalMemory() {
        List<PhysicalMemory> physicalMemoryList = new ArrayList<>();
        if (IS_WINDOWS10_OR_GREATER) {
            WmiResult<Win32PhysicalMemory.PhysicalMemoryProperty> bankMap = Win32PhysicalMemory.queryPhysicalMemory();
            for (int index = 0; index < bankMap.getResultCount(); index++) {
                String bankLabel = WmiKit
                        .getString(bankMap, Win32PhysicalMemory.PhysicalMemoryProperty.BANKLABEL, index);
                long capacity = WmiKit.getUint64(bankMap, Win32PhysicalMemory.PhysicalMemoryProperty.CAPACITY, index);
                long speed = WmiKit.getUint32(bankMap, Win32PhysicalMemory.PhysicalMemoryProperty.SPEED, index)
                        * 1_000_000L;
                String manufacturer = WmiKit
                        .getString(bankMap, Win32PhysicalMemory.PhysicalMemoryProperty.MANUFACTURER, index);
                String memoryType = smBiosMemoryType(
                        WmiKit.getUint32(bankMap, Win32PhysicalMemory.PhysicalMemoryProperty.SMBIOSMEMORYTYPE, index));
                String partNumber = WmiKit
                        .getString(bankMap, Win32PhysicalMemory.PhysicalMemoryProperty.PARTNUMBER, index);
                String serialNumber = WmiKit
                        .getString(bankMap, Win32PhysicalMemory.PhysicalMemoryProperty.SERIALNUMBER, index);
                physicalMemoryList.add(
                        new PhysicalMemory(bankLabel, capacity, speed, manufacturer, memoryType, partNumber,
                                serialNumber));
            }
        } else {
            WmiResult<Win32PhysicalMemory.PhysicalMemoryPropertyWin8> bankMap = Win32PhysicalMemory
                    .queryPhysicalMemoryWin8();
            for (int index = 0; index < bankMap.getResultCount(); index++) {
                String bankLabel = WmiKit
                        .getString(bankMap, Win32PhysicalMemory.PhysicalMemoryPropertyWin8.BANKLABEL, index);
                long capacity = WmiKit
                        .getUint64(bankMap, Win32PhysicalMemory.PhysicalMemoryPropertyWin8.CAPACITY, index);
                long speed = WmiKit.getUint32(bankMap, Win32PhysicalMemory.PhysicalMemoryPropertyWin8.SPEED, index)
                        * 1_000_000L;
                String manufacturer = WmiKit
                        .getString(bankMap, Win32PhysicalMemory.PhysicalMemoryPropertyWin8.MANUFACTURER, index);
                String memoryType = memoryType(
                        WmiKit.getUint16(bankMap, Win32PhysicalMemory.PhysicalMemoryPropertyWin8.MEMORYTYPE, index));
                String partNumber = WmiKit
                        .getString(bankMap, Win32PhysicalMemory.PhysicalMemoryPropertyWin8.PARTNUMBER, index);
                String serialNumber = WmiKit
                        .getString(bankMap, Win32PhysicalMemory.PhysicalMemoryPropertyWin8.SERIALNUMBER, index);
                physicalMemoryList.add(
                        new PhysicalMemory(bankLabel, capacity, speed, manufacturer, memoryType, partNumber,
                                serialNumber));
            }
        }
        return physicalMemoryList;
    }

}
