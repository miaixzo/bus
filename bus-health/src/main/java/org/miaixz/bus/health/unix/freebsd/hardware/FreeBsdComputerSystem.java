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
package org.miaixz.bus.health.unix.freebsd.hardware;

import java.util.Map;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.Immutable;
import org.miaixz.bus.core.lang.tuple.Tuple;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.Baseboard;
import org.miaixz.bus.health.builtin.hardware.Firmware;
import org.miaixz.bus.health.builtin.hardware.common.AbstractComputerSystem;
import org.miaixz.bus.health.unix.freebsd.BsdSysctlKit;
import org.miaixz.bus.health.unix.freebsd.driver.Kenv;
import org.miaixz.bus.health.unix.shared.hardware.UnixBaseboard;

/**
 * Hardware data obtained from SMBIOS kernel environment values with {@code dmidecode} fallbacks.
 *
 * @author Kimi Liu
 */
@Immutable
final class FreeBsdComputerSystem extends AbstractComputerSystem {

    /**
     * The manufModelSerialUuidVers value.
     */
    private final SupplierX<Map<String, String>> kenv = Memoizer.memoize(Kenv::queryKenv);

    /**
     * The system manufacturer, model, serial number, UUID and version.
     */
    private final SupplierX<Tuple> manufModelSerialUuidVers = Memoizer.memoize(this::readSmbios);

    /**
     * Reads SMBIOS system values from the kernel environment and fills missing values from {@code dmidecode}.
     *
     * @return the read dmi decode result
     */
    private Tuple readSmbios() {
        Map<String, String> environment = kenv.get();
        String manufacturer = environment.get("smbios.system.maker");
        String model = environment.get("smbios.system.product");
        String serialNumber = environment.get("smbios.system.serial");
        String uuid = environment.get("smbios.system.uuid");
        String version = environment.get("smbios.system.version");

        // $ sudo dmidecode -t system
        // # dmidecode 3.0
        // Scanning /dev/mem for entry point.
        // SMBIOS 2.7 present.
        //
        // Handle 0x0001, DMI type 1, 27 bytes
        // System Information
        // Manufacturer: Parallels Software International Inc.
        // Product Name: Parallels Virtual Platform
        // Version: None
        // Serial Number: Parallels-47 EC 38 2A 33 1B 4C 75 94 0F F7 AF 86 63 C0
        // C4
        // UUID: 2A38EC47-1B33-854C-940F-F7AF8663C0C4
        // Wake-up Type: Power Switch
        // SKU Number: Undefined
        // Family: Parallels VM
        //
        // Handle 0x0016, DMI type 32, 20 bytes
        // System Boot Information
        // Status: No errors detected

        final String manufacturerMarker = "Manufacturer:";
        final String productNameMarker = "Product Name:";
        final String serialNumMarker = "Serial Number:";
        final String uuidMarker = "UUID:";
        final String versionMarker = "Version:";

        if (StringKit.isBlank(manufacturer) || StringKit.isBlank(model) || StringKit.isBlank(serialNumber)
                || StringKit.isBlank(uuid) || StringKit.isBlank(version)) {
            for (String checkLine : Executor.runNative("dmidecode -t system")) {
                if (checkLine.contains(manufacturerMarker) && StringKit.isBlank(manufacturer)) {
                    manufacturer = Parsing.getTextAfterString(checkLine, manufacturerMarker).trim();
                } else if (checkLine.contains(productNameMarker) && StringKit.isBlank(model)) {
                    model = Parsing.getTextAfterString(checkLine, productNameMarker).trim();
                } else if (checkLine.contains(serialNumMarker) && StringKit.isBlank(serialNumber)) {
                    serialNumber = Parsing.getTextAfterString(checkLine, serialNumMarker).trim();
                } else if (checkLine.contains(uuidMarker) && StringKit.isBlank(uuid)) {
                    uuid = Parsing.getTextAfterString(checkLine, uuidMarker).trim();
                } else if (checkLine.contains(versionMarker) && StringKit.isBlank(version)) {
                    version = Parsing.getTextAfterString(checkLine, versionMarker).trim();
                }
            }
        }
        // If we get to end and haven't assigned, use fallback
        if (StringKit.isBlank(serialNumber)) {
            serialNumber = querySystemSerialNumber();
        }
        if (StringKit.isBlank(uuid)) {
            uuid = BsdSysctlKit.sysctl("kern.hostuuid", Normal.UNKNOWN);
        }
        return new Tuple(StringKit.isBlank(manufacturer) ? Normal.UNKNOWN : manufacturer,
                StringKit.isBlank(model) ? Normal.UNKNOWN : model,
                StringKit.isBlank(serialNumber) ? Normal.UNKNOWN : serialNumber,
                StringKit.isBlank(uuid) ? Normal.UNKNOWN : uuid, StringKit.isBlank(version) ? Normal.UNKNOWN : version);
    }

    /**
     * Queries the system serial number.
     *
     * @return the query system serial number result
     */
    private static String querySystemSerialNumber() {
        String marker = "system.hardware.serial =";
        for (String checkLine : Executor.runNative("lshal")) {
            if (checkLine.contains(marker)) {
                return Parsing.getSingleQuoteStringValue(checkLine);
            }
        }
        return Normal.UNKNOWN;
    }

    /**
     * Returns the manufacturer.
     *
     * @return the get manufacturer result
     */
    @Override
    public String getManufacturer() {
        return manufModelSerialUuidVers.get().get(0);
    }

    /**
     * Returns the model.
     *
     * @return the get model result
     */
    @Override
    public String getModel() {
        return manufModelSerialUuidVers.get().get(1);
    }

    /**
     * Returns the serial number.
     *
     * @return the get serial number result
     */
    @Override
    public String getSerialNumber() {
        return manufModelSerialUuidVers.get().get(2);
    }

    /**
     * Returns the hardware uuid.
     *
     * @return the get hardware uuid result
     */
    @Override
    public String getHardwareUUID() {
        return manufModelSerialUuidVers.get().get(3);
    }

    /**
     * Creates the firmware.
     *
     * @return the create firmware result
     */
    @Override
    public Firmware createFirmware() {
        return new FreeBsdFirmware();
    }

    /**
     * Creates the baseboard.
     *
     * @return the create baseboard result
     */
    @Override
    public Baseboard createBaseboard() {
        Map<String, String> environment = kenv.get();
        String manufacturer = Parsing.getStringValueOrEmpty(environment.get("smbios.planar.maker"));
        String model = Parsing.getStringValueOrEmpty(environment.get("smbios.planar.product"));
        String serial = Parsing.getStringValueOrEmpty(environment.get("smbios.planar.serial"));
        String version = Parsing.getStringValueOrEmpty(environment.get("smbios.planar.version"));
        if (manufacturer.isEmpty() || model.isEmpty() || serial.isEmpty() || version.isEmpty()) {
            Tuple system = manufModelSerialUuidVers.get();
            return new UnixBaseboard(Parsing.getStringValueOrDefault(manufacturer, system.get(Normal._0)),
                    Parsing.getStringValueOrDefault(model, system.get(Normal._1)),
                    Parsing.getStringValueOrDefault(serial, system.get(Normal._2)),
                    Parsing.getStringValueOrDefault(version, system.get(Normal._4)));
        }
        return new UnixBaseboard(manufacturer, model, serial, version);
    }

}
