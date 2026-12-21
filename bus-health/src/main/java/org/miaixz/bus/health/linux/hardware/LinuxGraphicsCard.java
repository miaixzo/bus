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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToLongFunction;

import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.Immutable;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.lang.tuple.Triplet;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.gpu.NvmlKit;
import org.miaixz.bus.health.builtin.hardware.GpuStats;
import org.miaixz.bus.health.builtin.hardware.GraphicsCard;
import org.miaixz.bus.health.builtin.hardware.common.AbstractGraphicsCard;
import org.miaixz.bus.health.builtin.hardware.common.AbstractHardwareAbstractionLayer;
import org.miaixz.bus.health.linux.UdevData;
import org.miaixz.bus.health.linux.driver.Devicetree;

/**
 * Graphics card info obtained by lshw
 *
 * @author Kimi Liu
 */
@Immutable
final class LinuxGraphicsCard extends AbstractGraphicsCard {

    /**
     * The DRM_PATH constant.
     */
    private static final String DRM_PATH = "/sys/class/drm/";

    /**
     * Sysfs path for this card's device directory, e.g. /sys/class/drm/card0/device Empty string if this card has no
     * associated DRM sysfs entry.
     */
    private final String drmDevicePath;

    /**
     * Driver name detected from the sysfs driver symlink, e.g. "amdgpu", "i915", "xe", "nvidia".
     */
    private final String driverName;

    /**
     * PCI bus ID string for NVML correlation, e.g. "0000:01:00.0". Empty if unknown.
     */
    private final String pciBusId;

    /**
     * Constructor for LinuxGraphicsCard
     *
     * @param name          The name
     * @param deviceId      The device ID
     * @param vendor        The vendor
     * @param versionInfo   The version info
     * @param vram          The VRAM
     * @param drmDevicePath sysfs device path for this card, or empty string if unavailable
     * @param driverName    non-null driver name (e.g. "amdgpu"), or empty string if unknown
     * @param pciBusId      PCI bus ID for NVML correlation, or empty string if unknown
     * @throws NullPointerException if {@code driverName} is null
     */
    LinuxGraphicsCard(String name, String deviceId, String vendor, String versionInfo, long vram, String drmDevicePath,
            String driverName, String pciBusId) {
        super(name, deviceId, vendor, versionInfo, vram);
        this.drmDevicePath = drmDevicePath;
        this.driverName = Objects.requireNonNull(driverName, "GPU driver name must not be null");
        this.pciBusId = pciBusId;
    }

    /**
     * public method used by {@link AbstractHardwareAbstractionLayer} to access the graphics cards.
     *
     * @return List of {@link LinuxGraphicsCard} objects.
     */
    public static List<GraphicsCard> getGraphicsCards() {
        List<GraphicsCard> cardList = getGraphicsCardsFromLspci();
        if (cardList.isEmpty()) {
            cardList = getGraphicsCardsFromLshw();
        }
        if (cardList.isEmpty()) {
            cardList = getGraphicsCardsFromDrm(LinuxGraphicsCard::createGraphicsCard, DRM_PATH, UdevData.RUN_UDEV_DATA);
        }
        return cardList;
    }

    /**
     * Lists graphics cards directly from Linux DRM sysfs devices.
     *
     * @param factory     creates graphics-card instances from parsed attributes
     * @param drmPath     the DRM class directory, ending with a slash
     * @param udevDataDir the udev database directory, ending with a slash
     * @return graphics cards driven by the DRM subsystem
     */
    static List<GraphicsCard> getGraphicsCardsFromDrm(
            FunctionX<Attrs, GraphicsCard> factory,
            String drmPath,
            String udevDataDir) {
        List<GraphicsCard> cardList = new ArrayList<>();
        File[] cards = new File(drmPath).listFiles(file -> file.getName().matches("card\\d+"));
        if (cards == null) {
            return cardList;
        }
        Arrays.sort(cards, Comparator.comparingInt(file -> Parsing.getFirstIntValue(file.getName())));
        for (File card : cards) {
            String devicePath = card.getAbsolutePath() + "/device";
            String driver = readDriverName(devicePath + "/driver");
            if (driver.isEmpty() || "simple-framebuffer".equals(driver) || "simpledrm".equals(driver)) {
                continue;
            }
            Map<String, String> uevent = Builder.getKeyValueMapFromFile(devicePath + "/uevent", Symbol.EQUAL);
            String slot = uevent.getOrDefault("PCI_SLOT_NAME", Normal.EMPTY);
            String name = Normal.UNKNOWN;
            String deviceId = Normal.UNKNOWN;
            String vendor = Normal.UNKNOWN;
            String versionInfo = Normal.UNKNOWN;
            if (!slot.isEmpty()) {
                Map<String, String> udev = UdevData.queryDevice(udevDataDir, "pci", slot);
                String vendorId = Builder.getStringFromFile(devicePath + "/vendor").trim();
                deviceId = Parsing.getStringValueOrUnknown(Builder.getStringFromFile(devicePath + "/device").trim());
                name = Parsing.getStringValueOrUnknown(udev.get("ID_MODEL_FROM_DATABASE"));
                String vendorName = Parsing.getStringValueOrEmpty(udev.get("ID_VENDOR_FROM_DATABASE")).trim();
                if (!vendorName.isEmpty()) {
                    vendor = vendorId.isEmpty() ? vendorName
                            : vendorName + Symbol.SPACE + Symbol.PARENTHESE_LEFT + vendorId + Symbol.PARENTHESE_RIGHT;
                } else {
                    vendor = Parsing.getStringValueOrUnknown(vendorId);
                }
                String revision = Builder.getStringFromFile(devicePath + "/revision").trim();
                if (revision.startsWith("0x")) {
                    versionInfo = "Rev:\t" + revision.substring(Normal._2);
                }
            } else {
                String compatible = Parsing.getStringValueOrEmpty(uevent.get("OF_COMPATIBLE_0")).trim();
                if (!compatible.isEmpty()) {
                    name = compatible;
                    vendor = Parsing.getStringValueOrUnknown(Devicetree.queryVendor(compatible));
                }
            }
            cardList.add(factory.apply(new Attrs(name, deviceId, vendor, versionInfo, 0L, devicePath, driver, slot)));
        }
        return cardList;
    }

    /**
     * Returns the graphics cards from lspci.
     *
     * @return the get graphics cards from lspci result
     */
    private static List<GraphicsCard> getGraphicsCardsFromLspci() {
        return getGraphicsCardsFromLspci(
                Executor.runNative("lspci -vnnmm"),
                LinuxGraphicsCard::createGraphicsCard,
                slot -> queryLspciMemorySize(Executor.runNative("lspci -v -s " + slot)),
                LinuxGraphicsCard::findDrmInfo);
    }

    /**
     * Creates a graphics card from parsed attributes.
     *
     * @param attrs the parsed graphics card attributes
     * @return the graphics card
     */
    private static GraphicsCard createGraphicsCard(Attrs attrs) {
        return new LinuxGraphicsCard(attrs.getName(), attrs.getDeviceId(), attrs.getVendor(), attrs.getVersionInfo(),
                vram(attrs), attrs.getDrmDevicePath(), attrs.getDriverName(), attrs.getPciBusId());
    }

    /**
     * Returns NVML total VRAM when available, otherwise the parsed lspci VRAM.
     *
     * @param attrs the parsed graphics card attributes
     * @return the best available VRAM total
     */
    private static long vram(Attrs attrs) {
        long total = NvmlKit.getVramTotal(NvmlKit.findDevice(attrs.getPciBusId()));
        return total > Normal._0 ? total : vramTotal(attrs);
    }

    /**
     * Returns the total VRAM from sysfs when the driver publishes it, falling back to parsed lspci or lshw memory.
     *
     * @param attrs the parsed graphics card attributes
     * @return the best available non-NVML VRAM total
     */
    private static long vramTotal(Attrs attrs) {
        if (!attrs.getDrmDevicePath().isEmpty() && "amdgpu".equals(StringKit.toLowerCase(attrs.getDriverName()))) {
            long total = Builder.getLongFromFile(attrs.getDrmDevicePath() + "/mem_info_vram_total", -1L);
            if (total > Normal._0) {
                return total;
            }
        }
        return attrs.getVram();
    }

    /**
     * Parse graphics card information from lspci machine-readable output.
     *
     * @param lspci      output of {@code lspci -vnnmm}
     * @param factory    function that creates a concrete {@link GraphicsCard} from parsed attributes
     * @param vramLookup function to look up VRAM for a PCI slot address
     * @param drmLookup  function to look up DRM info for a PCI slot address
     * @return list of graphics cards
     */
    static List<GraphicsCard> getGraphicsCardsFromLspci(
            List<String> lspci,
            FunctionX<Attrs, GraphicsCard> factory,
            ToLongFunction<String> vramLookup,
            FunctionX<String, Triplet<String, String, String>> drmLookup) {
        List<GraphicsCard> cardList = new ArrayList<>();
        String name = Normal.UNKNOWN;
        String deviceId = Normal.UNKNOWN;
        String vendor = Normal.UNKNOWN;
        List<String> versionInfoList = new ArrayList<>();
        boolean found = false;
        String slot = null;
        String lookupDevice = null;
        for (String line : lspci) {
            String[] split = line.trim().split(Symbol.COLON, 2);
            String prefix = split[0];
            // Skip until the class field identifies a display controller.
            if (prefix.equals("Class") && isDisplayClass(split.length > 1 ? split[1].trim() : Normal.EMPTY)) {
                found = true;
                lookupDevice = slot;
                name = Normal.UNKNOWN;
                deviceId = Normal.UNKNOWN;
                vendor = Normal.UNKNOWN;
                versionInfoList.clear();
            } else if (prefix.equals("Slot") && split.length > 1) {
                // Match the full slot, including the default domain when lspci omits it.
                String pciSlot = split[1].trim();
                slot = pciSlot.indexOf(Symbol.C_COLON) == pciSlot.lastIndexOf(Symbol.C_COLON) ? "0000:" + pciSlot
                        : pciSlot;
            }
            if (found) {
                if (split.length < 2) {
                    // Save previous card
                    Triplet<String, String, String> drmInfo = drmLookup.apply(lookupDevice);
                    cardList.add(
                            factory.apply(
                                    new Attrs(name, deviceId, vendor,
                                            versionInfoList.isEmpty() ? Normal.UNKNOWN
                                                    : String.join(", ", versionInfoList),
                                            lookupDevice != null ? vramLookup.applyAsLong(lookupDevice) : 0L,
                                            drmInfo.getLeft(), drmInfo.getMiddle(), drmInfo.getRight())));
                    versionInfoList.clear();
                    found = false;
                } else {
                    if (prefix.equals("Device")) {
                        Pair<String, String> pair = Parsing.parseLspciMachineReadable(split[1].trim());
                        if (pair != null) {
                            name = pair.getLeft();
                            deviceId = "0x" + pair.getRight();
                        }
                    } else if (prefix.equals("Vendor")) {
                        Pair<String, String> pair = Parsing.parseLspciMachineReadable(split[1].trim());
                        if (pair != null) {
                            vendor = pair.getLeft() + " (0x" + pair.getRight() + Symbol.PARENTHESE_RIGHT;
                        } else {
                            vendor = split[1].trim();
                        }
                    } else if (prefix.equals("Rev")) {
                        versionInfoList.add(line.trim());
                    }
                }
            }
        }
        // If we haven't yet written the last card do so now
        if (found) {
            Triplet<String, String, String> drmInfo = drmLookup.apply(lookupDevice);
            cardList.add(
                    factory.apply(
                            new Attrs(name, deviceId, vendor,
                                    versionInfoList.isEmpty() ? Normal.UNKNOWN : String.join(", ", versionInfoList),
                                    lookupDevice != null ? vramLookup.applyAsLong(lookupDevice) : 0L, drmInfo.getLeft(),
                                    drmInfo.getMiddle(), drmInfo.getRight())));
        }
        return cardList;
    }

    /**
     * Tests whether an lspci {@code Class:} value denotes a display controller.
     *
     * @param classValue the trimmed class field value
     * @return {@code true} if the class denotes a display controller
     */
    static boolean isDisplayClass(String classValue) {
        Pair<String, String> pair = Parsing.parseLspciMachineReadable(classValue);
        if (pair != null && pair.getRight().length() >= 2) {
            return pair.getRight().startsWith("03");
        }
        return classValue.startsWith("VGA compatible controller") || classValue.startsWith("3D controller")
                || classValue.startsWith("Display controller");
    }

    /**
     * Parse prefetchable memory size from lspci verbose output.
     *
     * @param lspciMem output of {@code lspci -v -s <device>}
     * @return total prefetchable memory size in bytes
     */
    static long queryLspciMemorySize(List<String> lspciMem) {
        long vram = 0L;
        for (String mem : lspciMem) {
            if (mem.contains(" prefetchable")) {
                vram += Parsing.parseLspciMemorySize(mem);
            }
        }
        return vram;
    }

    /**
     * Returns the graphics cards from lshw.
     *
     * @return the get graphics cards from lshw result
     */
    private static List<GraphicsCard> getGraphicsCardsFromLshw() {
        List<GraphicsCard> cardList = new ArrayList<>();
        List<String> lshw = Executor.runPrivilegedNative("lshw -C display");
        String name = Normal.UNKNOWN;
        String deviceId = Normal.UNKNOWN;
        String vendor = Normal.UNKNOWN;
        List<String> versionInfoList = new ArrayList<>();
        long vram = 0;
        int cardNum = 0;
        String busInfo = null;
        for (String line : lshw) {
            String[] split = line.trim().split(Symbol.COLON, 2);
            if (split[0].startsWith("*-display")) {
                // Save previous card
                if (cardNum++ > 0) {
                    Triplet<String, String, String> drmInfo = findDrmInfo(busInfo);
                    cardList.add(
                            createGraphicsCard(
                                    new Attrs(name, deviceId, vendor,
                                            versionInfoList.isEmpty() ? Normal.UNKNOWN
                                                    : String.join(", ", versionInfoList),
                                            vram, drmInfo.getLeft(), drmInfo.getMiddle(), drmInfo.getRight())));
                }
                name = Normal.UNKNOWN;
                deviceId = Normal.UNKNOWN;
                vendor = Normal.UNKNOWN;
                vram = 0;
                versionInfoList.clear();
                busInfo = null;
            } else if (split.length == 2) {
                String prefix = split[0];
                if (prefix.equals("product")) {
                    name = split[1].trim();
                } else if (prefix.equals("vendor")) {
                    vendor = split[1].trim();
                } else if (prefix.equals("version")) {
                    versionInfoList.add(line.trim());
                } else if (prefix.startsWith("resources")) {
                    vram = Parsing.parseLshwResourceString(split[1].trim());
                } else if (prefix.equals("bus info")) {
                    // lshw reports PCI slot as "pci@0000:01:00.0"; the value contains multiple
                    // colons so we locate the first colon in the original line to get the full value.
                    int colonIdx = line.indexOf(Symbol.C_COLON);
                    String raw = colonIdx >= 0 ? line.substring(colonIdx + 1).trim() : Normal.EMPTY;
                    busInfo = raw.startsWith("pci@") ? raw.substring(4) : raw;
                }
            }
        }
        if (cardNum > 0) {
            Triplet<String, String, String> drmInfo = findDrmInfo(busInfo);
            cardList.add(
                    createGraphicsCard(
                            new Attrs(name, deviceId, vendor,
                                    versionInfoList.isEmpty() ? Normal.UNKNOWN : String.join(", ", versionInfoList),
                                    vram, drmInfo.getLeft(), drmInfo.getMiddle(), drmInfo.getRight())));
        }
        return cardList;
    }

    /**
     * Finds the sysfs DRM device path, driver name, and PCI bus ID for a GPU by matching against the PCI slot address
     * from the uevent file under each DRM card's device directory.
     *
     * <p>
     * When {@code pciSlot} is non-null, each card's {@code device/uevent} file is read and the {@code PCI_SLOT_NAME}
     * key is compared against the supplied slot (e.g. {@code "0000:01:00.0"} or {@code "01:00.0"}). The first card
     * whose slot matches is returned. If no match is found, or if {@code pciSlot} is null (lshw path), the first card
     * with a non-empty driver symlink is returned as a best-effort fallback.
     *
     * @param pciSlot the PCI slot address from lspci (e.g. {@code "01:00.0"}), or {@code null} to use first-match
     * @return triplet of (drmDevicePath, driverName, pciBusId), all empty strings if not found
     */
    private static Triplet<String, String, String> findDrmInfo(String pciSlot) {
        return findDrmInfo(pciSlot, DRM_PATH);
    }

    /**
     * Finds the sysfs DRM device path, driver name, and PCI bus ID for a GPU.
     * <p>
     * Slower, use as backup.
     *
     * @param pciSlot the PCI slot address, or {@code null} to use first-match
     * @param drmPath the base DRM sysfs directory path
     * @return triplet of (drmDevicePath, driverName, pciBusId), all empty strings if not found
     */
    static Triplet<String, String, String> findDrmInfo(String pciSlot, String drmPath) {
        File drmDir = new File(drmPath);
        File[] cards = drmDir.listFiles(f -> f.getName().matches("card\\d+"));
        if (cards == null) {
            return new Triplet<>(Normal.EMPTY, Normal.EMPTY, Normal.EMPTY);
        }
        Triplet<String, String, String> firstWithDriver = null;
        for (File card : cards) {
            String devicePath = card.getAbsolutePath() + "/device";
            String driver = readDriverName(devicePath + "/driver");
            if (driver.isEmpty()) {
                continue;
            }
            String slotName = readUeventValue(devicePath + "/uevent", "PCI_SLOT_NAME");
            if (firstWithDriver == null) {
                firstWithDriver = new Triplet<>(devicePath, driver, slotName);
            }
            // Attempt PCI slot match via uevent
            if (pciSlot != null && slotName.equalsIgnoreCase(pciSlot)) {
                return new Triplet<>(devicePath, driver, slotName);
            }
        }
        if (pciSlot != null) {
            return new Triplet<>(Normal.EMPTY, Normal.EMPTY, Normal.EMPTY);
        }
        // Fall back to first card with a driver symlink.
        return firstWithDriver != null ? firstWithDriver : new Triplet<>(Normal.EMPTY, Normal.EMPTY, Normal.EMPTY);
    }

    /**
     * Reads a key=value entry from a sysfs uevent file.
     *
     * @param ueventPath absolute path to the uevent file
     * @param key        the key to look up (e.g. {@code "PCI_SLOT_NAME"})
     * @return the value string, or empty string if not found
     */
    static String readUeventValue(String ueventPath, String key) {
        List<String> lines = Builder.readFile(ueventPath);
        String prefix = key + Symbol.EQUAL;
        for (String line : lines) {
            if (line.startsWith(prefix)) {
                return line.substring(prefix.length()).trim();
            }
        }
        return Normal.EMPTY;
    }

    /**
     * Reads the driver name.
     *
     * @param driverSymlink the driver symlink
     * @return the read driver name result
     */
    static String readDriverName(String driverSymlink) {
        String target = Builder.readSymlinkTarget(new File(driverSymlink));
        if (target == null || target.isEmpty()) {
            return Normal.EMPTY;
        }
        // The symlink target resolves to a driver directory,
        // e.g. "../../../bus/pci/drivers/amdgpu"; the last path segment is the driver name.
        String name = new File(target).getName();
        return name.isEmpty() ? target : name;
    }

    /**
     * Creates the stats session.
     *
     * @return the create stats session result
     */
    @Override
    public GpuStats createStatsSession() {
        return new LinuxGpuStats(drmDevicePath, driverName, pciBusId, getName());
    }

    /**
     * Parsed graphics card attributes used to construct graphics card instances.
     */
    static final class Attrs {

        /**
         * The name value.
         */
        private final String name;

        /**
         * The deviceId value.
         */
        private final String deviceId;

        /**
         * The vendor value.
         */
        private final String vendor;

        /**
         * The versionInfo value.
         */
        private final String versionInfo;

        /**
         * The vram value.
         */
        private final long vram;

        /**
         * The drmDevicePath value.
         */
        private final String drmDevicePath;

        /**
         * The driverName value.
         */
        private final String driverName;

        /**
         * The pciBusId value.
         */
        private final String pciBusId;

        /**
         * Creates a new Attrs instance.
         *
         * @param name          the name
         * @param deviceId      the device id
         * @param vendor        the vendor
         * @param versionInfo   the version info
         * @param vram          the vram
         * @param drmDevicePath the drm device path
         * @param driverName    the non-null driver name, or an empty string if unknown
         * @param pciBusId      the pci bus id
         * @throws NullPointerException if {@code driverName} is null
         */
        Attrs(String name, String deviceId, String vendor, String versionInfo, long vram, String drmDevicePath,
                String driverName, String pciBusId) {
            this.name = name;
            this.deviceId = deviceId;
            this.vendor = vendor;
            this.versionInfo = versionInfo;
            this.vram = vram;
            this.drmDevicePath = drmDevicePath;
            this.driverName = Objects.requireNonNull(driverName, "GPU driver name must not be null");
            this.pciBusId = pciBusId;
        }

        /**
         * Returns the name.
         *
         * @return the name
         */
        String getName() {
            return name;
        }

        /**
         * Returns the device id.
         *
         * @return the device id
         */
        String getDeviceId() {
            return deviceId;
        }

        /**
         * Returns the vendor.
         *
         * @return the vendor
         */
        String getVendor() {
            return vendor;
        }

        /**
         * Returns the version info.
         *
         * @return the version info
         */
        String getVersionInfo() {
            return versionInfo;
        }

        /**
         * Returns the vram.
         *
         * @return the vram
         */
        long getVram() {
            return vram;
        }

        /**
         * Returns the drm device path.
         *
         * @return the drm device path
         */
        String getDrmDevicePath() {
            return drmDevicePath;
        }

        /**
         * Returns the driver name.
         *
         * @return the driver name
         */
        String getDriverName() {
            return driverName;
        }

        /**
         * Returns the pci bus id.
         *
         * @return the pci bus id
         */
        String getPciBusId() {
            return pciBusId;
        }

    }

}
