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
package org.miaixz.bus.health.mac.driver.net;

import java.util.HashMap;
import java.util.Map;

import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.platform.unix.LibCAPI.size_t;

import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.Immutable;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.builtin.jna.ByRef.CloseableSizeTByReference;
import org.miaixz.bus.health.mac.jna.SystemB;
import org.miaixz.bus.logger.Logger;

/**
 * Queries NetStat on macOS.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class NetStat {

    /**
     * The size of the Darwin ifmibdata record in bytes.
     */
    private static final int IFMIBDATA_SIZE = 180;

    /**
     * Queries the link media status, where the interface supports it.
     *
     * @param name the interface name
     * @return the media status flags, or {@code -1} when unknown
     */
    public static int queryMediaStatus(String name) {
        int fd = SystemB.INSTANCE.socket(Normal._2, Normal._2, Normal._0);
        if (fd < Normal._0) {
            return -1;
        }
        try (Memory request = new Memory(Normal._44)) {
            request.clear();
            byte[] asciiName = name.getBytes(Charset.US_ASCII);
            request.write(Normal._0, asciiName, Normal._0, Math.min(asciiName.length, Normal._15));
            // SIOCGIFMEDIA uses a packed ifmediareq whose status field starts at byte 24.
            return SystemB.INSTANCE.ioctl(fd, new NativeLong(0xc02c6938L), request) < Normal._0 ? -1
                    : request.getInt(Normal._24);
        } finally {
            SystemB.INSTANCE.close(fd);
        }
    }

    /**
     * Constructs a new {@code NetStat} instance.
     */
    public NetStat() {
        // No initialization required.
    }

    /**
     * Retrieves network interface data.
     *
     * @param index If positive, limit the map to only return data for this interface index. If negative, returns data
     *              for all indices.
     * @return A map of {@link IFdata} objects indexed by the interface index, encapsulating the stats.
     */
    public static Map<Integer, IFdata> queryIFdata(int index) {
        Map<Integer, IFdata> data = new HashMap<>();
        long now = System.currentTimeMillis();
        if (index >= Normal._0) {
            addInterfaceRow(data, index, now);
        } else {
            int[] mib = { Normal._4, Normal._18, Normal._0, Normal._1, Normal._1 };
            try (Memory count = new Memory(Integer.BYTES);
                    CloseableSizeTByReference len = new CloseableSizeTByReference(count.size())) {
                if (SystemB.INSTANCE.sysctl(mib, mib.length, count, len, null, size_t.ZERO) != Normal._0) {
                    Logger.error(false, "Health", "Didn't get the interface count");
                    return data;
                }
                for (int row = Normal._1, rows = count.getInt(Normal._0); row > Normal._0 && row <= rows; row++) {
                    addInterfaceRow(data, row, now);
                }
            }
        }
        return data;
    }

    /**
     * Reads the 64-bit counters for one interface from the Darwin interface MIB.
     *
     * @param data the destination map
     * @param row  the interface index
     * @param now  the snapshot timestamp
     */
    private static void addInterfaceRow(Map<Integer, IFdata> data, int row, long now) {
        int[] mib = { Normal._4, Normal._18, Normal._0, Normal._2, row, Normal._1 };
        try (Memory buf = new Memory(IFMIBDATA_SIZE);
                CloseableSizeTByReference len = new CloseableSizeTByReference(buf.size())) {
            if (SystemB.INSTANCE.sysctl(mib, mib.length, buf, len, null, size_t.ZERO) == Normal._0
                    && len.longValue() >= buf.size() && buf.getByte(Normal._0) != Normal._0) {
                // ifmd_data starts at 52; if_data64's counters are eight-byte fields.
                data.put(
                        row,
                        new IFdata(Byte.toUnsignedInt(buf.getByte(Normal._52)), buf.getLong(92), buf.getLong(76),
                                buf.getLong(124), buf.getLong(116), buf.getLong(100), buf.getLong(84), buf.getLong(108),
                                buf.getLong(148), buf.getLong(68), now, buf.getInt(Normal._20) & 0xffff));
            }
        }
    }

    /**
     * Class to encapsulate network interface data for method return.
     *
     * @author Kimi Liu
     */
    @Immutable
    public static class IFdata {

        /**
         * The ifType value.
         */
        private final int ifType;

        /**
         * The low 16 bits of the interface flags.
         */
        private final int flags;

        /**
         * The oPackets value.
         */
        private final long oPackets;

        /**
         * The iPackets value.
         */
        private final long iPackets;

        /**
         * The oBytes value.
         */
        private final long oBytes;

        /**
         * The iBytes value.
         */
        private final long iBytes;

        /**
         * The oErrors value.
         */
        private final long oErrors;

        /**
         * The iErrors value.
         */
        private final long iErrors;

        /**
         * The collisions value.
         */
        private final long collisions;

        /**
         * The iDrops value.
         */
        private final long iDrops;

        /**
         * The speed value.
         */
        private final long speed;

        /**
         * The timeStamp value.
         */
        private final long timeStamp;

        /**
         * Constructs an {@code IFdata} object.
         *
         * @param ifType     The interface type.
         * @param oPackets   The number of outgoing packets.
         * @param iPackets   The number of incoming packets.
         * @param oBytes     The number of outgoing bytes.
         * @param iBytes     The number of incoming bytes.
         * @param oErrors    The number of outgoing errors.
         * @param iErrors    The number of incoming errors.
         * @param collisions The number of collisions.
         * @param iDrops     The number of incoming packet drops.
         * @param speed      The interface speed.
         * @param timeStamp  The timestamp when this data was captured.
         */
        public IFdata(int ifType, // NOSONAR squid:S00107
                long oPackets, long iPackets, long oBytes, long iBytes, long oErrors, long iErrors, long collisions,
                long iDrops, long speed, long timeStamp) {
            this(ifType, oPackets, iPackets, oBytes, iBytes, oErrors, iErrors, collisions, iDrops, speed, timeStamp,
                    Normal._0);
        }

        /**
         * Creates an interface snapshot carrying the kernel flags.
         *
         * @param ifType     the interface type
         * @param oPackets   outgoing packets
         * @param iPackets   incoming packets
         * @param oBytes     outgoing bytes
         * @param iBytes     incoming bytes
         * @param oErrors    outgoing errors
         * @param iErrors    incoming errors
         * @param collisions collisions
         * @param iDrops     incoming drops
         * @param speed      the interface speed
         * @param timeStamp  the time of the snapshot
         * @param flags      the interface flags
         */
        private IFdata(int ifType, long oPackets, long iPackets, long oBytes, long iBytes, long oErrors, long iErrors,
                long collisions, long iDrops, long speed, long timeStamp, int flags) {
            this.ifType = ifType;
            this.flags = flags;
            this.oPackets = oPackets;
            this.iPackets = iPackets;
            this.oBytes = oBytes;
            this.iBytes = iBytes;
            this.oErrors = oErrors;
            this.iErrors = iErrors;
            this.collisions = collisions;
            this.iDrops = iDrops;
            this.speed = speed;
            this.timeStamp = timeStamp;
        }

        /**
         * Gets the interface type.
         *
         * @return The interface type.
         */
        public int getIfType() {
            return ifType;
        }

        /**
         * Returns the kernel interface flags.
         *
         * @return the interface flags
         */
        public int getFlags() {
            return flags;
        }

        /**
         * Gets the number of outgoing packets.
         *
         * @return The number of outgoing packets.
         */
        public long getOPackets() {
            return oPackets;
        }

        /**
         * Gets the number of incoming packets.
         *
         * @return The number of incoming packets.
         */
        public long getIPackets() {
            return iPackets;
        }

        /**
         * Gets the number of outgoing bytes.
         *
         * @return The number of outgoing bytes.
         */
        public long getOBytes() {
            return oBytes;
        }

        /**
         * Gets the number of incoming bytes.
         *
         * @return The number of incoming bytes.
         */
        public long getIBytes() {
            return iBytes;
        }

        /**
         * Gets the number of outgoing errors.
         *
         * @return The number of outgoing errors.
         */
        public long getOErrors() {
            return oErrors;
        }

        /**
         * Gets the number of incoming errors.
         *
         * @return The number of incoming errors.
         */
        public long getIErrors() {
            return iErrors;
        }

        /**
         * Gets the number of collisions.
         *
         * @return The number of collisions.
         */
        public long getCollisions() {
            return collisions;
        }

        /**
         * Gets the number of incoming packet drops.
         *
         * @return The number of incoming packet drops.
         */
        public long getIDrops() {
            return iDrops;
        }

        /**
         * Gets the interface speed.
         *
         * @return The interface speed.
         */
        public long getSpeed() {
            return speed;
        }

        /**
         * Gets the timestamp when this data was captured.
         *
         * @return The timestamp in milliseconds.
         */
        public long getTimeStamp() {
            return timeStamp;
        }

    }

}
