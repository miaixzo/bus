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
package org.miaixz.bus.health;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Locale;

import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.xyz.ByteKit;
import org.miaixz.bus.health.builtin.hardware.DisplayInfo;
import org.miaixz.bus.health.builtin.hardware.DisplayInfoImpl;
import org.miaixz.bus.logger.Logger;

/**
 * Extended display identification data (EDID) parsing and construction.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class Edid {

    /**
     * The EDID byte length.
     */
    private static final int EDID_LENGTH = 128;

    /**
     * The manufacturer ID byte offset.
     */
    private static final int MANUFACTURER_ID_OFFSET = 8;

    /**
     * The product ID byte offset.
     */
    private static final int PRODUCT_ID_OFFSET = 10;

    /**
     * The serial number byte offset.
     */
    private static final int SERIAL_NUMBER_OFFSET = 12;

    /**
     * The manufacture week byte offset.
     */
    private static final int WEEK_OFFSET = 16;

    /**
     * The manufacture year byte offset.
     */
    private static final int YEAR_OFFSET = 17;

    /**
     * The EDID year base.
     */
    private static final int YEAR_BASE = 1990;

    /**
     * The EDID version byte offset.
     */
    private static final int VERSION_OFFSET = 18;

    /**
     * The video parameters byte offset.
     */
    private static final int VIDEO_PARAMS_OFFSET = 20;

    /**
     * The horizontal size byte offset.
     */
    private static final int HORIZONTAL_SIZE_OFFSET = 21;

    /**
     * The vertical size byte offset.
     */
    private static final int VERTICAL_SIZE_OFFSET = 22;

    /**
     * The standard timing byte offset.
     */
    private static final int STD_TIMING_OFFSET = 38;

    /**
     * The descriptor byte offset.
     */
    private static final int DESCRIPTOR_OFFSET = 54;

    /**
     * The descriptor byte length.
     */
    private static final int DESCRIPTOR_LENGTH = 18;

    /**
     * The descriptor count.
     */
    private static final int DESCRIPTOR_COUNT = 4;

    /**
     * The checksum byte offset.
     */
    private static final int CHECKSUM_OFFSET = 127;

    /**
     * The monitor name descriptor type.
     */
    private static final int MONITOR_NAME_TYPE = 0xFC;

    /**
     * The display serial descriptor type.
     */
    private static final int DISPLAY_SERIAL_TYPE = 0xFF;

    /**
     * Creates a new EDID parser instance.
     */
    public Edid() {
        // No initialization required.
    }

    /**
     * Decodes a packed 16-bit manufacturer ID into the EDID three-letter manufacturer code. This is the inverse of
     * {@link #getManufacturerID(byte[])}: three 5-bit values, where {@code 1=A} through {@code 26=Z}, packed into the
     * low 15 bits.
     *
     * @param packed The packed manufacturer ID.
     * @return The three-letter manufacturer code, or {@code null} if any field is outside A-Z.
     */
    public static String decodeManufacturerId(long packed) {
        int value = (int) packed;
        int[] codes = { (value >> 10) & 0x1F, (value >> 5) & 0x1F, value & 0x1F };
        StringBuilder sb = new StringBuilder(3);
        for (int code : codes) {
            if (code < 1 || code > 26) {
                return null;
            }
            sb.append((char) ('A' - 1 + code));
        }
        return sb.toString();
    }

    /**
     * Parses unsigned descriptor range limits, including EDID 1.4 rate offsets.
     *
     * @param desc An 18-byte VESA descriptor.
     * @return A string describing the range limits portion.
     */
    public static String getDescriptorRangeLimits(byte[] desc) {
        int flags = desc[4];
        int vMin = Byte.toUnsignedInt(desc[5]) + ((flags & 0x03) == 0x03 ? Normal._255 : 0);
        int vMax = Byte.toUnsignedInt(desc[6]) + ((flags & 0x02) != 0 ? Normal._255 : 0);
        int hMin = Byte.toUnsignedInt(desc[7]) + ((flags & 0x0c) == 0x0c ? Normal._255 : 0);
        int hMax = Byte.toUnsignedInt(desc[8]) + ((flags & 0x08) != 0 ? Normal._255 : 0);
        return String.format(
                Locale.ROOT,
                "Field Rate %d-%d Hz vertical, %d-%d kHz horizontal, Max clock: %d MHz",
                vMin,
                vMax,
                hMin,
                hMax,
                Byte.toUnsignedInt(desc[9]) * Normal._10);
    }

    /**
     * Gets the VESA descriptors.
     *
     * @param edid The EDID byte array.
     * @return A two-dimensional array containing four 18-byte elements, representing the VESA descriptors.
     */
    public static byte[][] getDescriptors(byte[] edid) {
        byte[][] desc = new byte[DESCRIPTOR_COUNT][DESCRIPTOR_LENGTH];
        for (int i = 0; i < desc.length; i++) {
            System.arraycopy(edid, DESCRIPTOR_OFFSET + DESCRIPTOR_LENGTH * i, desc[i], 0, DESCRIPTOR_LENGTH);
        }
        return desc;
    }

    /**
     * Parses descriptor text.
     *
     * @param desc An 18-byte VESA descriptor.
     * @return The plain text starting from the 4th byte.
     */
    public static String getDescriptorText(byte[] desc) {
        return new String(Arrays.copyOfRange(desc, 4, 18), Charset.US_ASCII).trim();
    }

    /**
     * Gets the VESA descriptor type.
     *
     * @param desc An 18-byte VESA descriptor.
     * @return An integer representing the first four bytes of the VESA descriptor.
     */
    public static int getDescriptorType(byte[] desc) {
        return ByteBuffer.wrap(Arrays.copyOfRange(desc, 0, 4)).getInt();
    }

    /**
     * Gets the monitor width in centimeters.
     *
     * @param edid The EDID byte array.
     * @return The monitor width in centimeters.
     */
    public static int getHcm(byte[] edid) {
        // Byte 21 is horizontal size in cm
        return edid[HORIZONTAL_SIZE_OFFSET] & 0xFF;
    }

    /**
     * Gets the manufacturer ID from bytes 8 and 9, which represent (up to) 3 five-bit characters.
     *
     * @param edid The EDID byte array.
     * @return The manufacturer ID.
     */
    public static String getManufacturerID(byte[] edid) {
        // Bytes 8-9 are manufacturer ID, 3 5-bit characters
        String temp = String
                .format(
                        Locale.ROOT,
                        "%8s%8s",
                        Integer.toBinaryString(edid[MANUFACTURER_ID_OFFSET] & 0xFF),
                        Integer.toBinaryString(edid[MANUFACTURER_ID_OFFSET + 1] & 0xFF))
                .replace(Symbol.C_SPACE, Symbol.C_ZERO);
        Logger.debug(false, "Health", "Manufacurer ID: {}", temp);
        return String.format(
                Locale.ROOT,
                "%s%s%s",
                (char) (64 + Integer.parseInt(temp.substring(1, 6), 2)),
                (char) (64 + Integer.parseInt(temp.substring(6, 11), 2)),
                (char) (64 + Integer.parseInt(temp.substring(11, 16), 2))).replace(Symbol.AT, Normal.EMPTY);
    }

    /**
     * Retrieves the monitor model from the EDID.
     *
     * @param edid The EDID byte array.
     * @return The plain text monitor model.
     */
    public static String getModel(byte[] edid) {
        for (byte[] b : getDescriptors(edid)) {
            if (getDescriptorType(b) == MONITOR_NAME_TYPE) {
                String[] tokens = getDescriptorText(b).split("\\s+");
                return tokens[tokens.length - 1].trim();
            }
        }
        return Normal.EMPTY;
    }

    /**
     * Retrieves the preferred resolution of the monitor (e.g., 1920x1080).
     * <p>
     * This method parses the Detailed Timing Descriptor (DTD) section within the EDID (Extended Display Identification
     * Data) byte array to extract and calculate the preferred resolution of the monitor.
     *
     * @param edid The EDID byte array, containing hardware information about the monitor.
     * @return A string representation of the preferred resolution, in the format "horizontalResolution x
     *         verticalResolution".
     */
    public static String getPreferredResolution(byte[] edid) {
        int dtd = DESCRIPTOR_OFFSET;
        int horizontalRes = (edid[dtd + 4] & 0xF0) << 4 | edid[dtd + 2] & 0xFF;
        int verticalRes = (edid[dtd + 7] & 0xF0) << 4 | edid[dtd + 5] & 0xFF;
        return horizontalRes + "x" + verticalRes;
    }

    /**
     * Gets the product ID, bytes 10 and 11.
     *
     * @param edid The EDID byte array.
     * @return The product ID.
     */
    public static String getProductID(byte[] edid) {
        // Bytes 10-11 are product ID, in hex characters
        return Integer.toHexString(
                ByteBuffer.wrap(Arrays.copyOfRange(edid, PRODUCT_ID_OFFSET, PRODUCT_ID_OFFSET + 2))
                        .order(ByteOrder.LITTLE_ENDIAN).getShort() & 0xffff);
    }

    /**
     * Gets the display product serial number from the serial-number descriptor.
     *
     * @param edid The EDID byte array.
     * @return The serial-number descriptor text, or an empty string if unavailable.
     */
    public static String getProductSerialNumber(byte[] edid) {
        for (byte[] desc : getDescriptors(edid)) {
            if (getDescriptorType(desc) == DISPLAY_SERIAL_TYPE) {
                return getDescriptorText(desc);
            }
        }
        return Normal.EMPTY;
    }

    /**
     * Gets the serial number, bytes 12-15.
     *
     * @param edid The EDID byte array.
     * @return A 4-character string if all 4 bytes represent alphanumeric characters, otherwise a hex string.
     */
    public static String getSerialNo(byte[] edid) {
        // Bytes 12-15 are serial number (last 4 chars)
        if (Logger.isDebugEnabled()) {
            Logger.debug(
                    false,
                    "Health",
                    "Serial number: {}",
                    Arrays.toString(Arrays.copyOfRange(edid, SERIAL_NUMBER_OFFSET, SERIAL_NUMBER_OFFSET + 4)));
        }
        return getAlphaNumericOrHex(edid[SERIAL_NUMBER_OFFSET + Normal._3])
                + getAlphaNumericOrHex(edid[SERIAL_NUMBER_OFFSET + Normal._2])
                + getAlphaNumericOrHex(edid[SERIAL_NUMBER_OFFSET + Normal._1])
                + getAlphaNumericOrHex(edid[SERIAL_NUMBER_OFFSET]);
    }

    /**
     * Parses a detailed timing descriptor.
     *
     * @param desc An 18-byte VESA descriptor.
     * @return A string describing the detailed timing descriptor portion.
     */
    public static String getTimingDescriptor(byte[] desc) {
        int clock = Short.toUnsignedInt(
                ByteBuffer.wrap(Arrays.copyOfRange(desc, 0, 2)).order(ByteOrder.LITTLE_ENDIAN).getShort())
                / Normal._100;
        int hActive = (desc[2] & 0xff) + ((desc[4] & 0xf0) << 4);
        int vActive = (desc[5] & 0xff) + ((desc[7] & 0xf0) << 4);
        return String.format(Locale.ROOT, "Clock %dMHz, Active Pixels %dx%d ", clock, hActive, vActive);
    }

    /**
     * Gets the monitor height in centimeters.
     *
     * @param edid The EDID byte array.
     * @return The monitor height in centimeters.
     */
    public static int getVcm(byte[] edid) {
        // Byte 22 is vertical size in cm
        return edid[VERTICAL_SIZE_OFFSET] & 0xFF;
    }

    /**
     * Returns the EDID version.
     *
     * @param edid The EDID byte array.
     * @return The EDID version.
     */
    public static String getVersion(byte[] edid) {
        // Bytes 18-19 are EDID version
        return edid[VERSION_OFFSET] + Symbol.DOT + edid[VERSION_OFFSET + 1];
    }

    /**
     * Returns the week of manufacture.
     *
     * @param edid The EDID byte array.
     * @return The week of manufacture.
     */
    public static byte getWeek(byte[] edid) {
        // Byte 16 is week of manufacture
        return edid[WEEK_OFFSET];
    }

    /**
     * Returns the year of manufacture.
     *
     * @param edid The EDID byte array.
     * @return The year of manufacture.
     */
    public static int getYear(byte[] edid) {
        // Byte 17 is year of manufacture minus 1990
        int temp = edid[YEAR_OFFSET] & 0xFF;
        Logger.debug(false, "Health", "Year-1990: {}", temp);
        return temp + YEAR_BASE;
    }

    /**
     * Tests if this EDID is for a digital monitor, based on byte 20.
     *
     * @param edid The EDID byte array.
     * @return {@code true} if the EDID indicates a digital monitor, {@code false} otherwise.
     */
    public static boolean isDigital(byte[] edid) {
        // Byte 20 is video input parameter
        return 1 == (edid[VIDEO_PARAMS_OFFSET] & 0xff) >> 7;
    }

    /**
     * Creates a mutable EDID byte array with the fixed header, EDID version 1.4, and unused standard timing slots.
     *
     * @return a new 128-byte EDID template
     */
    public static byte[] newEdidTemplate() {
        byte[] edid = new byte[EDID_LENGTH];
        for (int i = 1; i <= 6; i++) {
            edid[i] = (byte) 0xFF;
        }
        edid[VERSION_OFFSET] = 0x01;
        edid[VERSION_OFFSET + 1] = 0x04;
        for (int i = STD_TIMING_OFFSET; i < DESCRIPTOR_OFFSET; i++) {
            edid[i] = 0x01;
        }
        return edid;
    }

    /**
     * Writes a raw VESA descriptor into one of the descriptor slots.
     *
     * @param edid       The EDID byte array to modify.
     * @param slot       The descriptor slot.
     * @param descriptor The 18-byte descriptor.
     */
    public static void setDescriptor(byte[] edid, int slot, byte[] descriptor) {
        if (slot < 0 || slot >= DESCRIPTOR_COUNT) {
            throw new IllegalArgumentException("Descriptor slot must be 0-" + (DESCRIPTOR_COUNT - 1) + ": " + slot);
        }
        if (descriptor.length != DESCRIPTOR_LENGTH) {
            throw new IllegalArgumentException(
                    "Descriptor must be " + DESCRIPTOR_LENGTH + " bytes: " + descriptor.length);
        }
        System.arraycopy(descriptor, 0, edid, DESCRIPTOR_OFFSET + slot * DESCRIPTOR_LENGTH, DESCRIPTOR_LENGTH);
    }

    /**
     * Writes a text descriptor into one of the descriptor slots.
     *
     * @param edid The EDID byte array to modify.
     * @param slot The descriptor slot.
     * @param type The descriptor type tag.
     * @param text The descriptor text.
     */
    public static void setDescriptorText(byte[] edid, int slot, int type, String text) {
        byte[] desc = new byte[DESCRIPTOR_LENGTH];
        desc[3] = (byte) type;
        byte[] bytes = text.getBytes(Charset.US_ASCII);
        int n = Math.min(13, bytes.length);
        System.arraycopy(bytes, 0, desc, 5, n);
        if (n < 13) {
            desc[5 + n] = 0x0A;
            for (int i = 6 + n; i < DESCRIPTOR_LENGTH; i++) {
                desc[i] = 0x20;
            }
        }
        setDescriptor(edid, slot, desc);
    }

    /**
     * Sets the digital monitor flag.
     *
     * @param edid    The EDID byte array to modify.
     * @param digital Whether the display is digital.
     */
    public static void setDigital(byte[] edid, boolean digital) {
        edid[VIDEO_PARAMS_OFFSET] = (byte) (edid[VIDEO_PARAMS_OFFSET] & 0x7F | (digital ? 0x80 : 0x00));
    }

    /**
     * Sets the monitor width in centimeters.
     *
     * @param edid The EDID byte array to modify.
     * @param hcm  The monitor width in centimeters.
     */
    public static void setHcm(byte[] edid, int hcm) {
        if (hcm < 0 || hcm > 0xFF) {
            throw new IllegalArgumentException("Horizontal size must be in the range 0-255: " + hcm);
        }
        edid[HORIZONTAL_SIZE_OFFSET] = (byte) hcm;
    }

    /**
     * Sets the manufacturer ID in bytes 8 and 9.
     *
     * @param edid           The EDID byte array to modify.
     * @param manufacturerId A three-letter uppercase manufacturer ID.
     */
    public static void setManufacturerID(byte[] edid, String manufacturerId) {
        if (manufacturerId.length() != 3) {
            throw new IllegalArgumentException("Manufacturer ID must be three letters: " + manufacturerId);
        }
        int packed = 0;
        for (int i = 0; i < 3; i++) {
            int c = manufacturerId.charAt(i) - 'A' + 1;
            if (c < 1 || c > 26) {
                throw new IllegalArgumentException("Manufacturer ID must be uppercase A-Z: " + manufacturerId);
            }
            packed = packed << 5 | c;
        }
        edid[MANUFACTURER_ID_OFFSET] = (byte) (packed >> 8 & 0xFF);
        edid[MANUFACTURER_ID_OFFSET + 1] = (byte) (packed & 0xFF);
    }

    /**
     * Sets the monitor model descriptor.
     *
     * @param edid  The EDID byte array to modify.
     * @param model The monitor model.
     */
    public static void setModel(byte[] edid, String model) {
        setDescriptorText(edid, 1, MONITOR_NAME_TYPE, model);
    }

    /**
     * Sets the preferred resolution in the first detailed timing descriptor.
     *
     * @param edid       The EDID byte array to modify.
     * @param resolution The preferred resolution in WIDTHxHEIGHT form.
     */
    public static void setPreferredResolution(byte[] edid, String resolution) {
        if (resolution == null) {
            return;
        }
        int x = resolution.indexOf('x');
        if (x < 0) {
            return;
        }
        int horizontal = Parsing.parseIntOrDefault(resolution.substring(0, x), 0);
        int vertical = Parsing.parseIntOrDefault(resolution.substring(x + 1), 0);
        int dtd = DESCRIPTOR_OFFSET;
        edid[dtd + 2] = (byte) (horizontal & 0xFF);
        edid[dtd + 4] = (byte) (edid[dtd + 4] & 0x0F | horizontal >> 4 & 0xF0);
        edid[dtd + 5] = (byte) (vertical & 0xFF);
        edid[dtd + 7] = (byte) (edid[dtd + 7] & 0x0F | vertical >> 4 & 0xF0);
    }

    /**
     * Sets the product ID in bytes 10 and 11.
     *
     * @param edid      The EDID byte array to modify.
     * @param productId The unsigned 16-bit product ID as a hex string.
     */
    public static void setProductID(byte[] edid, String productId) {
        int value = Parsing.hexStringToInt(productId, -1);
        if (value < 0 || value > 0xFFFF) {
            throw new IllegalArgumentException("Product ID must be a hex value in the range 0-FFFF: " + productId);
        }
        edid[PRODUCT_ID_OFFSET] = (byte) (value & 0xFF);
        edid[PRODUCT_ID_OFFSET + 1] = (byte) (value >> 8 & 0xFF);
    }

    /**
     * Sets the display product serial number descriptor.
     *
     * @param edid         The EDID byte array to modify.
     * @param serialNumber The product serial number text.
     */
    public static void setProductSerialNumber(byte[] edid, String serialNumber) {
        setDescriptorText(edid, 2, DISPLAY_SERIAL_TYPE, serialNumber);
    }

    /**
     * Sets the serial number in bytes 12-15.
     *
     * @param edid     The EDID byte array to modify.
     * @param serialNo A serial number accepted by {@link #getSerialNo(byte[])}.
     */
    public static void setSerialNo(byte[] edid, String serialNo) {
        byte[] bytes;
        if (serialNo.length() == 8) {
            bytes = ByteKit.hexStringToByteArray(serialNo);
        } else if (serialNo.length() == 4) {
            bytes = serialNo.getBytes(Charset.US_ASCII);
        } else {
            bytes = Normal.EMPTY_BYTE_ARRAY;
        }
        if (bytes.length == 4) {
            byte[] candidate = new byte[SERIAL_NUMBER_OFFSET + 4];
            for (int i = 0; i < 4; i++) {
                candidate[SERIAL_NUMBER_OFFSET + 3 - i] = bytes[i];
            }
            if (getSerialNo(candidate).equals(serialNo)) {
                System.arraycopy(candidate, SERIAL_NUMBER_OFFSET, edid, SERIAL_NUMBER_OFFSET, 4);
                return;
            }
        }
        throw new IllegalArgumentException(
                "Serial number must round-trip through getSerialNo (8 uppercase hex digits or 4 alphanumeric characters): "
                        + serialNo);
    }

    /**
     * Sets the numeric ID serial number in bytes 12-15.
     *
     * @param edid   The EDID byte array to modify.
     * @param serial The unsigned 32-bit serial number.
     */
    public static void setSerialNo(byte[] edid, long serial) {
        if (serial < 0 || serial > 0xFFFFFFFFL) {
            throw new IllegalArgumentException(
                    "Serial number must be an unsigned 32-bit value (0-4294967295): " + serial);
        }
        for (int i = 0; i < 4; i++) {
            edid[SERIAL_NUMBER_OFFSET + i] = (byte) (serial >> 8 * i & 0xFF);
        }
    }

    /**
     * Sets the monitor height in centimeters.
     *
     * @param edid The EDID byte array to modify.
     * @param vcm  The monitor height in centimeters.
     */
    public static void setVcm(byte[] edid, int vcm) {
        if (vcm < 0 || vcm > 0xFF) {
            throw new IllegalArgumentException("Vertical size must be in the range 0-255: " + vcm);
        }
        edid[VERTICAL_SIZE_OFFSET] = (byte) vcm;
    }

    /**
     * Sets the EDID version.
     *
     * @param edid    The EDID byte array to modify.
     * @param version The version string.
     */
    public static void setVersion(byte[] edid, String version) {
        String[] parts = version.split("\\.");
        edid[VERSION_OFFSET] = (byte) Parsing.parseIntOrDefault(parts[0], 1);
        edid[VERSION_OFFSET + 1] = (byte) (parts.length > 1 ? Parsing.parseIntOrDefault(parts[1], 0) : 0);
    }

    /**
     * Sets the week of manufacture.
     *
     * @param edid The EDID byte array to modify.
     * @param week The week of manufacture.
     */
    public static void setWeek(byte[] edid, byte week) {
        edid[WEEK_OFFSET] = week;
    }

    /**
     * Sets the year of manufacture.
     *
     * @param edid The EDID byte array to modify.
     * @param year The four-digit year of manufacture.
     */
    public static void setYear(byte[] edid, int year) {
        if (year < YEAR_BASE || year > YEAR_BASE + 0xFF) {
            throw new IllegalArgumentException(
                    "Year must be in the range " + YEAR_BASE + Symbol.MINUS + (YEAR_BASE + 0xFF) + ": " + year);
        }
        edid[YEAR_OFFSET] = (byte) (year - YEAR_BASE);
    }

    /**
     * Builds a synthetic {@link DisplayInfo} from individual display properties for displays that report attributes
     * without providing an EDID. Missing fields are defaulted, and the result is marked synthetic so callers can
     * distinguish it through {@link DisplayInfo#isEdidSynthetic()}.
     *
     * @param legacyManufacturerId The packed manufacturer ID, or {@code null}.
     * @param modelNumber          The 16-bit model or product number, or {@code null}.
     * @param serialNumber         The 32-bit serial number, or {@code null}.
     * @param week                 The week of manufacture, or {@code null}.
     * @param year                 The year of manufacture, or {@code null}.
     * @param model                The product name or model, or {@code null}.
     * @param productSerial        The alphanumeric serial number, or {@code null}.
     * @param displayWidth         The native pixel width, or {@code null}.
     * @param displayHeight        The native pixel height, or {@code null}.
     * @param fallbackName         The fallback display name if {@code model} and {@code displayName} are null.
     * @param screenWidthMm        The physical width in millimeters, or {@code null}.
     * @param screenHeightMm       The physical height in millimeters, or {@code null}.
     * @param displayName          The localized display name, or {@code null}.
     * @return A synthetic {@link DisplayInfo}, or {@code null} if the manufacturer ID can not be decoded.
     */
    public static DisplayInfo synthesizeDisplayInfo(
            Long legacyManufacturerId,
            Integer modelNumber,
            Integer serialNumber,
            Integer week,
            Integer year,
            String model,
            String productSerial,
            Long displayWidth,
            Long displayHeight,
            String fallbackName,
            Double screenWidthMm,
            Double screenHeightMm,
            String displayName) {
        if (legacyManufacturerId == null) {
            return null;
        }
        String manufacturer = decodeManufacturerId(legacyManufacturerId);
        if (manufacturer == null) {
            return null;
        }
        String product = Integer.toHexString(modelNumber == null ? 0 : modelNumber & 0xFFFF);
        byte wk = (byte) (week == null ? 0 : week);
        int yr = year == null ? YEAR_BASE : year;
        String serialNo = serialNumber == null ? "00000000" : String.format(Locale.ROOT, "%08X", serialNumber);
        String resolution = null;
        if (displayWidth != null && displayHeight != null && displayWidth > 0 && displayHeight > 0) {
            resolution = displayWidth + "x" + displayHeight;
        }
        int hcm = screenWidthMm == null ? 0 : (int) Math.round(screenWidthMm / 10.0);
        int vcm = screenHeightMm == null ? 0 : (int) Math.round(screenHeightMm / 10.0);
        String modelName = model;
        if (modelName == null) {
            modelName = displayName;
        }
        if (modelName == null) {
            modelName = fallbackName;
        }
        String serialDescriptor = productSerial;
        if (serialDescriptor == null && serialNumber != null) {
            serialDescriptor = serialNo;
        }
        return new DisplayInfoImpl(manufacturer, product, serialNo, wk, yr, "1.4", true, hcm, vcm, resolution,
                modelName == null ? Normal.EMPTY : modelName,
                serialDescriptor == null ? Normal.EMPTY : serialDescriptor);
    }

    /**
     * Recomputes and stores the EDID checksum.
     *
     * @param edid The EDID byte array to modify.
     */
    public static void updateChecksum(byte[] edid) {
        int sum = 0;
        for (int i = 0; i < CHECKSUM_OFFSET; i++) {
            sum += edid[i] & 0xFF;
        }
        edid[CHECKSUM_OFFSET] = (byte) ((256 - sum % 256) % 256);
    }

    /**
     * Converts a byte to an alphanumeric character or its hex representation.
     *
     * @param b The byte to convert.
     * @return The corresponding character if the byte is a letter or digit; otherwise, a two-digit hex string.
     */
    private static String getAlphaNumericOrHex(byte b) {
        return b >= 0 && Character.isLetterOrDigit(b) ? String.valueOf((char) b)
                : String.format(Locale.ROOT, "%02X", b);
    }

}
