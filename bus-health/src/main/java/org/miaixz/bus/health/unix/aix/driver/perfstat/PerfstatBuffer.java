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
package org.miaixz.bus.health.unix.aix.driver.perfstat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_cpu_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_disk_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_id_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_netinterface_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_process_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_protocol_t;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_protocol_t.AnonymousStructTCP;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_protocol_t.AnonymousStructUDP;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.health.builtin.software.InternetProtocolStats.TcpStats;
import org.miaixz.bus.health.builtin.software.InternetProtocolStats.UdpStats;
import org.miaixz.bus.health.unix.shared.jna.AixPerfstat;

/**
 * Selectively decodes bulk AIX performance counters from native buffers instead of marshalling whole structure arrays.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public final class PerfstatBuffer {

    /**
     * Size of a native perfstat identifier.
     */
    private static final int ID_SIZE = new perfstat_id_t().size();

    /**
     * Utility class.
     */
    private PerfstatBuffer() {
        // No initialization required.
    }

    /**
     * Reads a list of records by first asking the native query for its current count.
     *
     * @param <T>    the decoded row type
     * @param query  the native query
     * @param size   the native size of one row
     * @param reader the selective row decoder
     * @return the rows, or an empty list if the read fails
     */
    private static <T> List<T> queryAll(Query query, int size, RowReader<T> reader) {
        return readRows(query, size, Normal.EMPTY, query.call(null, null, size, Normal._0), reader);
    }

    /**
     * Fills and decodes a native buffer, releasing it before returning.
     *
     * @param <T>    the decoded row type
     * @param query  the native query
     * @param size   the native size of one row
     * @param first  the name of the first row, or empty to start at the beginning
     * @param count  the maximum number of rows
     * @param reader the selective row decoder
     * @return the decoded rows
     */
    private static <T> List<T> readRows(Query query, int size, String first, int count, RowReader<T> reader) {
        if (count <= Normal._0) {
            return List.of();
        }
        try (Memory name = new Memory(ID_SIZE); Memory data = new Memory((long) size * count)) {
            name.clear();
            byte[] id = first.getBytes(StandardCharsets.US_ASCII);
            name.write(Normal._0, id, Normal._0, Math.min(id.length, ID_SIZE - Normal._1));
            int found = Math.min(count, query.call(name, data, size, count));
            if (found <= Normal._0) {
                return List.of();
            }
            List<T> result = new ArrayList<>(found);
            for (int i = Normal._0; i < found; i++) {
                result.add(reader.read(data, (long) i * size));
            }
            return result;
        }
    }

    /**
     * Reads the process records used by Bus, allowing for growth between counting and reading.
     *
     * @return the process rows
     */
    public static List<ProcessRow> queryProcessRows() {
        Query query = AixPerfstat.INSTANCE::perfstat_process;
        int size = ProcessLayout.SIZE;
        int count = query.call(null, null, size, Normal._0);
        for (int attempt = Normal._0; count > Normal._0; attempt++) {
            int padded = count + Math.max(Normal._64, count / Normal._10);
            List<ProcessRow> rows = readRows(query, size, Normal.EMPTY, padded, ProcessLayout::read);
            if (rows.size() < padded || attempt >= Normal._3) {
                return rows;
            }
            count = query.call(null, null, size, Normal._0);
            if (count <= Normal._0) {
                return rows;
            }
        }
        return List.of();
    }

    /**
     * Reads the process counters for one PID.
     *
     * @param pid the process ID
     * @return the counters, or {@code null} if the process no longer exists
     */
    public static ProcessRow queryProcessRow(int pid) {
        List<ProcessRow> rows = readRows(
                AixPerfstat.INSTANCE::perfstat_process,
                ProcessLayout.SIZE,
                Integer.toString(pid),
                Normal._1,
                ProcessLayout::read);
        return rows.isEmpty() || rows.getFirst().pid() != pid ? null : rows.getFirst();
    }

    /**
     * A native bulk perfstat operation.
     */
    @FunctionalInterface
    private interface Query {

        /**
         * Invokes the native query with an optional starting identifier and output buffer.
         *
         * @param name   the starting identifier
         * @param buffer the output buffer
         * @param size   the size of one row
         * @param count  the number of rows requested
         * @return the native result
         */
        int call(Pointer name, Pointer buffer, int size, int count);

    }

    /**
     * Selectively reads one row from the native buffer.
     *
     * @param <T> the row type
     */
    @FunctionalInterface
    private interface RowReader<T> {

        /**
         * Decodes a row.
         *
         * @param data   the native buffer
         * @param offset the byte offset of the row
         * @return the decoded row
         */
        T read(Pointer data, long offset);

    }

    /**
     * The fields used by Bus from a native cpu record.
     *
     * @param user             ticks in user mode
     * @param sys              ticks in kernel mode
     * @param idle             idle ticks
     * @param ioWait           I/O wait ticks
     * @param idle_stolen_purr stolen idle cycles
     * @param busy_stolen_purr stolen busy cycles
     */
    public record CpuRow(long user, long sys, long idle, long ioWait, long idle_stolen_purr, long busy_stolen_purr) {
    }

    /**
     * Reads the cpu counters used by Bus.
     *
     * @return the counters for each native cpu record
     */
    public static List<CpuRow> queryCpuRows() {
        return queryAll(AixPerfstat.INSTANCE::perfstat_cpu, CpuLayout.SIZE, CpuLayout::read);
    }

    /**
     * Exposes the offsets JNA computes for the cpu counters.
     */
    public static final class CpuLayout extends perfstat_cpu_t {

        /**
         * Native layout used only to determine field offsets.
         */
        private static final CpuLayout LAYOUT = new CpuLayout();
        /**
         * The native size of one record.
         */
        private static final int SIZE = LAYOUT.size();
        /**
         * Offset of {@code user}.
         */
        private static final int USER = LAYOUT.fieldOffset("user");
        /**
         * Offset of {@code sys}.
         */
        private static final int SYS = LAYOUT.fieldOffset("sys");
        /**
         * Offset of {@code idle}.
         */
        private static final int IDLE = LAYOUT.fieldOffset("idle");
        /**
         * Offset of {@code wait}.
         */
        private static final int WAIT = LAYOUT.fieldOffset("wait");
        /**
         * Offset of {@code idle_stolen_purr}.
         */
        private static final int IDLE_STOLEN_PURR = LAYOUT.fieldOffset("idle_stolen_purr");
        /**
         * Offset of {@code busy_stolen_purr}.
         */
        private static final int BUSY_STOLEN_PURR = LAYOUT.fieldOffset("busy_stolen_purr");

        /**
         * Creates a layout instance accessible to JNA.
         */
        public CpuLayout() {
            // No initialization required.
        }

        /**
         * Reads only the counters exposed by this row.
         *
         * @param data   the native rows
         * @param offset the byte offset of the row
         * @return the decoded row
         */
        private static CpuRow read(Pointer data, long offset) {
            return new CpuRow(data.getLong(offset + USER), data.getLong(offset + SYS), data.getLong(offset + IDLE),
                    data.getLong(offset + WAIT), data.getLong(offset + IDLE_STOLEN_PURR),
                    data.getLong(offset + BUSY_STOLEN_PURR));
        }

    }

    /**
     * The fields used by Bus from a native disk record.
     *
     * @param name        the native name
     * @param description the disk description
     * @param size        the disk capacity in MiB
     * @param bsize       the block size in bytes
     * @param xfers       the transfer count
     * @param wblks       the blocks written
     * @param rblks       the blocks read
     * @param qdepth      the queue depth
     * @param time        the transfer time
     */
    public record DiskRow(String name, String description, long size, long bsize, long xfers, long wblks, long rblks,
            long qdepth, long time) {
    }

    /**
     * Reads the disk counters used by Bus.
     *
     * @return the counters for each native disk record
     */
    public static List<DiskRow> queryDiskRows() {
        return queryAll(AixPerfstat.INSTANCE::perfstat_disk, DiskLayout.SIZE, DiskLayout::read);
    }

    /**
     * Exposes the offsets JNA computes for the disk counters.
     */
    public static final class DiskLayout extends perfstat_disk_t {

        /**
         * Native layout used only to determine field offsets.
         */
        private static final DiskLayout LAYOUT = new DiskLayout();
        /**
         * The native size of one record.
         */
        private static final int SIZE = LAYOUT.size();
        /**
         * Offset of {@code name}.
         */
        private static final int NAME = LAYOUT.fieldOffset("name");
        /**
         * Offset of {@code description}.
         */
        private static final int DESCRIPTION = LAYOUT.fieldOffset("description");
        /**
         * Offset of {@code size}.
         */
        private static final int CAPACITY = LAYOUT.fieldOffset("size");
        /**
         * Offset of {@code bsize}.
         */
        private static final int BSIZE = LAYOUT.fieldOffset("bsize");
        /**
         * Offset of {@code xfers}.
         */
        private static final int XFERS = LAYOUT.fieldOffset("xfers");
        /**
         * Offset of {@code wblks}.
         */
        private static final int WBLKS = LAYOUT.fieldOffset("wblks");
        /**
         * Offset of {@code rblks}.
         */
        private static final int RBLKS = LAYOUT.fieldOffset("rblks");
        /**
         * Offset of {@code qdepth}.
         */
        private static final int QDEPTH = LAYOUT.fieldOffset("qdepth");
        /**
         * Offset of {@code time}.
         */
        private static final int TIME = LAYOUT.fieldOffset("time");

        /**
         * Creates a layout instance accessible to JNA.
         */
        public DiskLayout() {
            // No initialization required.
        }

        /**
         * Reads only the counters exposed by this row.
         *
         * @param data   the native rows
         * @param offset the byte offset of the row
         * @return the decoded row
         */
        private static DiskRow read(Pointer data, long offset) {
            return new DiskRow(Native.toString(data.getByteArray(offset + NAME, LAYOUT.name.length)),
                    Native.toString(data.getByteArray(offset + DESCRIPTION, LAYOUT.description.length)),
                    data.getLong(offset + CAPACITY), data.getLong(offset + BSIZE), data.getLong(offset + XFERS),
                    data.getLong(offset + WBLKS), data.getLong(offset + RBLKS), data.getLong(offset + QDEPTH),
                    data.getLong(offset + TIME));
        }

    }

    /**
     * The fields used by Bus from a native network record.
     *
     * @param name       the native name
     * @param type       the native interface type
     * @param ipackets   the packets received
     * @param ibytes     the bytes received
     * @param ierrors    the receive errors
     * @param opackets   the packets sent
     * @param obytes     the bytes sent
     * @param oerrors    the send errors
     * @param collisions the collisions
     * @param bitrate    the link speed in bits per second
     * @param if_iqdrops the dropped packets
     */
    public record NetworkRow(String name, byte type, long ipackets, long ibytes, long ierrors, long opackets,
            long obytes, long oerrors, long collisions, long bitrate, long if_iqdrops) {
    }

    /**
     * Reads the network counters used by Bus.
     *
     * @return the counters for each native network record
     */
    public static List<NetworkRow> queryNetworkRows() {
        return queryAll(AixPerfstat.INSTANCE::perfstat_netinterface, NetworkLayout.SIZE, NetworkLayout::read);
    }

    /**
     * Exposes the offsets JNA computes for the network counters.
     */
    public static final class NetworkLayout extends perfstat_netinterface_t {

        /**
         * Native layout used only to determine field offsets.
         */
        private static final NetworkLayout LAYOUT = new NetworkLayout();
        /**
         * The native size of one record.
         */
        private static final int SIZE = LAYOUT.size();
        /**
         * Offset of {@code name}.
         */
        private static final int NAME = LAYOUT.fieldOffset("name");
        /**
         * Offset of {@code type}.
         */
        private static final int TYPE = LAYOUT.fieldOffset("type");
        /**
         * Offset of {@code ipackets}.
         */
        private static final int IPACKETS = LAYOUT.fieldOffset("ipackets");
        /**
         * Offset of {@code ibytes}.
         */
        private static final int IBYTES = LAYOUT.fieldOffset("ibytes");
        /**
         * Offset of {@code ierrors}.
         */
        private static final int IERRORS = LAYOUT.fieldOffset("ierrors");
        /**
         * Offset of {@code opackets}.
         */
        private static final int OPACKETS = LAYOUT.fieldOffset("opackets");
        /**
         * Offset of {@code obytes}.
         */
        private static final int OBYTES = LAYOUT.fieldOffset("obytes");
        /**
         * Offset of {@code oerrors}.
         */
        private static final int OERRORS = LAYOUT.fieldOffset("oerrors");
        /**
         * Offset of {@code collisions}.
         */
        private static final int COLLISIONS = LAYOUT.fieldOffset("collisions");
        /**
         * Offset of {@code bitrate}.
         */
        private static final int BITRATE = LAYOUT.fieldOffset("bitrate");
        /**
         * Offset of {@code if_iqdrops}.
         */
        private static final int IF_IQDROPS = LAYOUT.fieldOffset("if_iqdrops");

        /**
         * Creates a layout instance accessible to JNA.
         */
        public NetworkLayout() {
            // No initialization required.
        }

        /**
         * Reads only the counters exposed by this row.
         *
         * @param data   the native rows
         * @param offset the byte offset of the row
         * @return the decoded row
         */
        private static NetworkRow read(Pointer data, long offset) {
            return new NetworkRow(Native.toString(data.getByteArray(offset + NAME, LAYOUT.name.length)),
                    data.getByte(offset + TYPE), data.getLong(offset + IPACKETS), data.getLong(offset + IBYTES),
                    data.getLong(offset + IERRORS), data.getLong(offset + OPACKETS), data.getLong(offset + OBYTES),
                    data.getLong(offset + OERRORS), data.getLong(offset + COLLISIONS), data.getLong(offset + BITRATE),
                    data.getLong(offset + IF_IQDROPS));
        }

    }

    /**
     * The fields used by Bus from a native process record.
     *
     * @param pid                the process ID
     * @param num_threads        the thread count
     * @param proc_real_mem_data the private resident data in KiB
     * @param proc_real_mem_text the private resident text in KiB
     * @param real_inuse         the resident size in KiB
     * @param ucpu_time          the user CPU time in milliseconds
     * @param scpu_time          the system CPU time in milliseconds
     */
    public record ProcessRow(long pid, long num_threads, long proc_real_mem_data, long proc_real_mem_text,
            long real_inuse, double ucpu_time, double scpu_time) {
    }

    /**
     * Exposes the offsets JNA computes for the process counters.
     */
    public static final class ProcessLayout extends perfstat_process_t {

        /**
         * Native layout used only to determine field offsets.
         */
        private static final ProcessLayout LAYOUT = new ProcessLayout();
        /**
         * The native size of one record.
         */
        private static final int SIZE = LAYOUT.size();
        /**
         * Offset of {@code pid}.
         */
        private static final int PID = LAYOUT.fieldOffset("pid");
        /**
         * Offset of {@code num_threads}.
         */
        private static final int NUM_THREADS = LAYOUT.fieldOffset("num_threads");
        /**
         * Offset of {@code proc_real_mem_data}.
         */
        private static final int PROC_REAL_MEM_DATA = LAYOUT.fieldOffset("proc_real_mem_data");
        /**
         * Offset of {@code proc_real_mem_text}.
         */
        private static final int PROC_REAL_MEM_TEXT = LAYOUT.fieldOffset("proc_real_mem_text");
        /**
         * Offset of {@code real_inuse}.
         */
        private static final int REAL_INUSE = LAYOUT.fieldOffset("real_inuse");
        /**
         * Offset of {@code ucpu_time}.
         */
        private static final int UCPU_TIME = LAYOUT.fieldOffset("ucpu_time");
        /**
         * Offset of {@code scpu_time}.
         */
        private static final int SCPU_TIME = LAYOUT.fieldOffset("scpu_time");

        /**
         * Creates a layout instance accessible to JNA.
         */
        public ProcessLayout() {
            // No initialization required.
        }

        /**
         * Reads only the counters exposed by this row.
         *
         * @param data   the native rows
         * @param offset the byte offset of the row
         * @return the decoded row
         */
        private static ProcessRow read(Pointer data, long offset) {
            return new ProcessRow(data.getLong(offset + PID), data.getLong(offset + NUM_THREADS),
                    data.getLong(offset + PROC_REAL_MEM_DATA), data.getLong(offset + PROC_REAL_MEM_TEXT),
                    data.getLong(offset + REAL_INUSE), data.getDouble(offset + UCPU_TIME),
                    data.getDouble(offset + SCPU_TIME));
        }

    }

    /**
     * Decodes native TCP and UDP counters using their JNA union layouts.
     *
     * @return the native protocol rows
     */
    public static List<IpRow> queryIpRows() {
        return queryAll(AixPerfstat.INSTANCE::perfstat_protocol, IpLayout.SIZE, IpLayout::read);
    }

    /**
     * A decoded protocol record, with only the matching counter group populated.
     *
     * @param tcp the TCP statistics, or {@code null} if this was not a TCP record
     * @param udp the UDP statistics, or {@code null} if this was not a UDP record
     */
    public record IpRow(TcpStats tcp, UdpStats udp) {
    }

    /**
     * The top-level native layout of a protocol record.
     */
    public static final class IpLayout extends perfstat_protocol_t {

        /**
         * Native layout used only to determine field offsets.
         */
        private static final IpLayout LAYOUT = new IpLayout();
        /**
         * Size of the native protocol row.
         */
        private static final int SIZE = LAYOUT.size();
        /**
         * Offset of the protocol name.
         */
        private static final int NAME = LAYOUT.fieldOffset("name");
        /**
         * Offset of the protocol-specific union.
         */
        private static final int UNION = LAYOUT.fieldOffset("u");

        /**
         * Creates a layout instance accessible to JNA.
         */
        public IpLayout() {
            // No initialization required.
        }

        /**
         * Decodes the active TCP or UDP union member without reading the rest of the protocol record.
         *
         * @param data   the native rows
         * @param offset the byte offset of the row
         * @return the protocol row
         */
        private static IpRow read(Pointer data, long offset) {
            String protocol = Native.toString(data.getByteArray(offset + NAME, LAYOUT.name.length));
            if (Protocol.TCP.name.equals(protocol)) {
                return new IpRow(TcpLayout.read(data, offset + UNION), null);
            } else if (Protocol.UDP.name.equals(protocol)) {
                return new IpRow(null, UdpLayout.read(data, offset + UNION));
            }
            return new IpRow(null, null);
        }

    }

    /**
     * The native layout of the TCP union member.
     */
    public static final class TcpLayout extends AnonymousStructTCP {

        /**
         * Native layout used only to determine member offsets.
         */
        private static final TcpLayout LAYOUT = new TcpLayout();
        /**
         * Offset of {@code ipackets}.
         */
        private static final int IPACKETS = LAYOUT.fieldOffset("ipackets");
        /**
         * Offset of {@code ierrors}.
         */
        private static final int IERRORS = LAYOUT.fieldOffset("ierrors");
        /**
         * Offset of {@code opackets}.
         */
        private static final int OPACKETS = LAYOUT.fieldOffset("opackets");
        /**
         * Offset of {@code initiated}.
         */
        private static final int INITIATED = LAYOUT.fieldOffset("initiated");
        /**
         * Offset of {@code accepted}.
         */
        private static final int ACCEPTED = LAYOUT.fieldOffset("accepted");
        /**
         * Offset of {@code established}.
         */
        private static final int ESTABLISHED = LAYOUT.fieldOffset("established");
        /**
         * Offset of {@code dropped}.
         */
        private static final int DROPPED = LAYOUT.fieldOffset("dropped");

        /**
         * Creates a layout instance accessible to JNA.
         */
        public TcpLayout() {
            // No initialization required.
        }

        /**
         * Decodes the TCP counters used by Bus.
         *
         * @param data   the native protocol rows
         * @param offset the byte offset of the union member
         * @return the TCP statistics
         */
        private static TcpStats read(Pointer data, long offset) {
            return new TcpStats(data.getLong(offset + ESTABLISHED), data.getLong(offset + INITIATED),
                    data.getLong(offset + ACCEPTED), 0L, data.getLong(offset + DROPPED),
                    data.getLong(offset + OPACKETS), data.getLong(offset + IPACKETS), 0L,
                    data.getLong(offset + IERRORS), 0L);
        }

    }

    /**
     * The native layout of the UDP union member.
     */
    public static final class UdpLayout extends AnonymousStructUDP {

        /**
         * Native layout used only to determine member offsets.
         */
        private static final UdpLayout LAYOUT = new UdpLayout();
        /**
         * Offset of {@code ipackets}.
         */
        private static final int IPACKETS = LAYOUT.fieldOffset("ipackets");
        /**
         * Offset of {@code opackets}.
         */
        private static final int OPACKETS = LAYOUT.fieldOffset("opackets");
        /**
         * Offset of {@code no_socket}.
         */
        private static final int NO_SOCKET = LAYOUT.fieldOffset("no_socket");

        /**
         * Creates a layout instance accessible to JNA.
         */
        public UdpLayout() {
            // No initialization required.
        }

        /**
         * Decodes the UDP counters used by Bus.
         *
         * @param data   the native protocol rows
         * @param offset the byte offset of the union member
         * @return the UDP statistics
         */
        private static UdpStats read(Pointer data, long offset) {
            return new UdpStats(data.getLong(offset + OPACKETS), data.getLong(offset + IPACKETS),
                    data.getLong(offset + NO_SOCKET), 0L);
        }

    }

}
