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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.PhysicalMemory;
import org.miaixz.bus.health.builtin.hardware.VirtualMemory;
import org.miaixz.bus.health.builtin.hardware.common.AbstractGlobalMemory;
import org.miaixz.bus.health.unix.solaris.driver.kstat.SystemPages;

/**
 * Memory obtained by kstat
 *
 * @author Kimi Liu
 */
@ThreadSafe
final class SolarisGlobalMemory extends AbstractGlobalMemory {

    /**
     * The availTotal value.
     */
    private final SupplierX<Pair<Long, Long>> availTotal = Memoizer
            .memoize(SystemPages::queryAvailableTotal, Memoizer.defaultExpiration());

    /**
     * The pageSize value.
     */
    private final SupplierX<Long> pageSize = Memoizer.memoize(SolarisGlobalMemory::queryPageSize);

    /**
     * The vm value.
     */
    private final SupplierX<VirtualMemory> vm = Memoizer.memoize(this::createVirtualMemory);

    /**
     * Queries the page size.
     *
     * @return the query page size result
     */
    private static long queryPageSize() {
        return Parsing.parseLongOrDefault(Executor.getFirstAnswer("pagesize"), 4096L);
    }

    /**
     * Returns the available.
     *
     * @return the get available result
     */
    @Override
    public long getAvailable() {
        return availTotal.get().getLeft() * getPageSize();
    }

    /**
     * Returns the total.
     *
     * @return the get total result
     */
    @Override
    public long getTotal() {
        return availTotal.get().getRight() * getPageSize();
    }

    /**
     * Returns the page size.
     *
     * @return the get page size result
     */
    @Override
    public long getPageSize() {
        return pageSize.get();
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
     * Returns installed SMBIOS memory modules. Systems without SMBIOS, including SPARC, return an empty list.
     *
     * @return The installed memory modules.
     */
    @Override
    public List<PhysicalMemory> getPhysicalMemory() {
        return parseSmbiosMemoryDevices(Executor.runNative("smbios -t SMB_TYPE_MEMDEVICE"));
    }

    /**
     * Parses each SMBIOS memory-device record, discarding unpopulated slots.
     *
     * @param lines The output from {@code smbios}.
     * @return The populated memory modules.
     */
    static List<PhysicalMemory> parseSmbiosMemoryDevices(List<String> lines) {
        List<PhysicalMemory> modules = new ArrayList<>();
        Map<String, String> device = new HashMap<>();
        boolean inRecord = false;
        for (String line : lines) {
            if (line.contains("SMB_TYPE_MEMDEVICE")) {
                addInstalledModule(modules, device);
                device.clear();
                inRecord = true;
            } else if (inRecord) {
                int colon = line.indexOf(Symbol.C_COLON);
                if (colon >= Normal._0) {
                    device.put(line.substring(Normal._0, colon).trim(), line.substring(colon + Normal._1).trim());
                }
            }
        }
        addInstalledModule(modules, device);
        return modules;
    }

    /**
     * Adds a module when the parsed record has a positive capacity.
     *
     * @param modules The destination list.
     * @param device  The SMBIOS fields for one slot.
     */
    private static void addInstalledModule(List<PhysicalMemory> modules, Map<String, String> device) {
        String size = device.getOrDefault("Size", Normal.EMPTY);
        long capacity = Parsing.parseLongOrDefault(Pattern.SPACES_PATTERN.split(size, Normal._2)[Normal._0], Normal._0);
        if (capacity <= Normal._0) {
            return;
        }
        String bank = device.getOrDefault("Bank Locator", Normal.EMPTY);
        String locator = device.getOrDefault("Device Locator", Normal.EMPTY);
        String type = device.getOrDefault("Memory Type", Normal.EMPTY);
        int open = type.indexOf(Symbol.C_PARENTHESE_LEFT);
        int close = type.lastIndexOf(Symbol.C_PARENTHESE_RIGHT);
        if (open >= Normal._0 && close > open) {
            type = type.substring(open + Normal._1, close);
        }
        modules.add(
                new PhysicalMemory(
                        Parsing.getStringValueOrUnknown(bank.isEmpty() ? locator : bank + Symbol.SLASH + locator),
                        capacity, Parsing.parseSpeed(device.getOrDefault("Speed", Normal.EMPTY)),
                        Parsing.getStringValueOrUnknown(device.get("Manufacturer")),
                        Parsing.getStringValueOrUnknown(type),
                        Parsing.getStringValueOrUnknown(device.get("Part Number")),
                        Parsing.getStringValueOrUnknown(device.get("Serial Number"))));
    }

    /**
     * Creates the virtual memory.
     *
     * @return the create virtual memory result
     */
    private VirtualMemory createVirtualMemory() {
        return new SolarisVirtualMemory(this);
    }

}
