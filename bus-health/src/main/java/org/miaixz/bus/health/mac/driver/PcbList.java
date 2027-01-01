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
package org.miaixz.bus.health.mac.driver;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.health.builtin.software.InternetProtocolStats.IPConnection;
import org.miaixz.bus.health.builtin.software.InternetProtocolStats.TcpState;

/**
 * Parses the macOS connection tables, the {@code net.inet.tcp.pcblist64} and {@code net.inet.udp.pcblist64} sysctls,
 * which list every TCP and UDP socket in the kernel without naming the process that holds it.
 * <p>
 * Each table is a {@code struct xinpgen} header, one record per socket, and a trailing {@code xinpgen}. A TCP record is
 * a {@code struct xtcpcb64} wrapping a {@code struct xinpcb64}; a UDP record is the {@code xinpcb64} alone. The layouts
 * come from the public SDK headers {@code netinet/in_pcb.h}, {@code netinet/tcp_var.h} and {@code sys/socketvar.h},
 * which pack them to 4 bytes, so the offsets are the same on x86_64 and arm64. Each record begins with its own length,
 * which is used to step to the next one.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public final class PcbList {

    /**
     * The TCP connection table.
     */
    public static final String TCP_PCBLIST = "net.inet.tcp.pcblist64";
    /**
     * The UDP connection table.
     */
    public static final String UDP_PCBLIST = "net.inet.udp.pcblist64";

    /**
     * {@code sizeof(struct xinpgen)}: a record no longer than this is the trailer.
     */
    static final int XINPGEN_SIZE = Normal._24;

    /**
     * Offset of the socket count in a connection table header.
     */
    private static final int XIG_COUNT = Integer.BYTES;

    /**
     * Detects an unreadable table or a kernel that only exposes a subset of sockets.
     *
     * @param table  The raw sysctl response.
     * @param parsed Number of decoded sockets.
     * @return Whether fewer than half of the reported sockets were visible or the header is missing.
     */
    public static boolean isWithheld(byte[] table, int parsed) {
        return table.length < XINPGEN_SIZE
                || (long) Normal._2 * parsed < ByteBuffer.wrap(table).order(ByteOrder.nativeOrder()).getInt(XIG_COUNT);
    }

    /**
     * Remote port within the protocol control block.
     */
    static final int INP_FPORT = Normal._16;

    /**
     * Local port within the protocol control block.
     */
    static final int INP_LPORT = Normal._18;

    /**
     * Address family flags in the protocol control block.
     */
    static final int INP_VFLAG = Normal._92;

    /**
     * Remote address in the protocol control block.
     */
    static final int INP_FADDR = Normal._96;

    /**
     * Local address in the protocol control block.
     */
    static final int INP_LADDR = 112;

    /**
     * Offset of the embedded socket.
     */
    static final int XI_SOCKET = 144;

    /**
     * Byte count at the start of the receive buffer.
     */
    static final int SO_RCV = Normal._56;

    /**
     * Byte count at the start of the send buffer.
     */
    static final int SO_SND = Normal._80;

    /**
     * Offset of an IPv4 address in the padded address field.
     */
    static final int IA46_ADDR4 = Normal._12;

    /**
     * Offset of the control block within the TCP record.
     */
    static final int XT_INPCB = Normal._4;

    /**
     * TCP state offset in the extended TCP record.
     */
    static final int T_STATE = 292;

    /**
     * The bytes of an {@code xinpcb64} that are read.
     */
    static final int XINPCB64_READ = XI_SOCKET + SO_SND + Integer.BYTES;

    /**
     * The bytes of an {@code xtcpcb64} that are read.
     */
    static final int XTCPCB64_READ = T_STATE + Integer.BYTES;

    /**
     * Address flag indicating an IPv4 socket.
     */
    private static final int INP_IPV4 = 0x1;

    /**
     * Address flag indicating an IPv6 socket.
     */
    private static final int INP_IPV6 = 0x2;

    /**
     * Prevents instantiation of the kernel table decoder.
     */
    private PcbList() {
        // No initialization required.
    }

    /**
     * Parses one connection table.
     *
     * @param table the contents of {@link #TCP_PCBLIST} or {@link #UDP_PCBLIST}, empty if it could not be read
     * @param tcp   whether the table is the TCP one
     * @return the connections in the table, each with an owning process ID of -1
     */
    public static List<IPConnection> parse(byte[] table, boolean tcp) {
        List<IPConnection> conns = new ArrayList<>();
        ByteBuffer buf = ByteBuffer.wrap(table).order(ByteOrder.nativeOrder());
        if (table.length < XINPGEN_SIZE) {
            return conns;
        }
        int minLength = tcp ? XTCPCB64_READ : XINPCB64_READ;
        int offset = buf.getInt(0);
        while (offset >= XINPGEN_SIZE && offset + XINPGEN_SIZE <= table.length) {
            // A TCP record begins with xtcpcb64's 32-bit xt_len, a UDP one with xinpcb64's 64-bit xi_len. Read as 64
            // bits, the UDP table's trailer joins its xig_len and xig_count into a length past the end, which ends the
            // walk as the trailer should.
            int length = tcp || offset + Long.BYTES > table.length ? buf.getInt(offset)
                    : (int) Math.min(buf.getLong(offset), Integer.MAX_VALUE);
            if (length <= XINPGEN_SIZE || length > table.length - offset) {
                // The trailer, or a record cut short
                break;
            }
            if (length >= minLength) {
                int inp = tcp ? offset + XT_INPCB : offset;
                IPConnection conn = parseRecord(
                        table,
                        buf,
                        inp,
                        tcp ? TcpState.fromBsdState(buf.getInt(offset + T_STATE)) : TcpState.NONE,
                        tcp);
                if (conn != null) {
                    conns.add(conn);
                }
            }
            offset += length;
        }
        return conns;
    }

    /**
     * Reads addresses, ports and byte counts from a complete socket record.
     *
     * @param table Native bytes containing the socket addresses.
     * @param buf   Native-order view of the same table.
     * @param inp   Starting offset of the protocol control block.
     * @param state Decoded TCP state, or {@code NONE} for UDP.
     * @param tcp   Whether the socket uses TCP.
     * @return The decoded connection, or {@code null} when the address family is unknown.
     */
    private static IPConnection parseRecord(byte[] table, ByteBuffer buf, int inp, TcpState state, boolean tcp) {
        int vflag = buf.get(inp + INP_VFLAG) & (INP_IPV4 | INP_IPV6);
        String type = tcp ? Protocol.TCP.name : Protocol.UDP.name;
        byte[] laddr;
        byte[] faddr;
        if ((vflag & INP_IPV4) != 0) {
            // A dual-stack socket reports its IPv4 address, as the descriptor walk does
            laddr = Arrays.copyOfRange(table, inp + INP_LADDR + IA46_ADDR4, inp + INP_LADDR + IA46_ADDR4 + Normal._4);
            faddr = Arrays.copyOfRange(table, inp + INP_FADDR + IA46_ADDR4, inp + INP_FADDR + IA46_ADDR4 + Normal._4);
            type += vflag == INP_IPV4 ? "4" : "46";
        } else if (vflag == INP_IPV6) {
            laddr = Arrays.copyOfRange(table, inp + INP_LADDR, inp + INP_LADDR + Normal._16);
            faddr = Arrays.copyOfRange(table, inp + INP_FADDR, inp + INP_FADDR + Normal._16);
            type += "6";
        } else {
            return null;
        }
        // Ports are in network order
        int lport = ((table[inp + INP_LPORT] & Normal._255) << Normal._8) | (table[inp + INP_LPORT + 1] & Normal._255);
        int fport = ((table[inp + INP_FPORT] & Normal._255) << Normal._8) | (table[inp + INP_FPORT + 1] & Normal._255);
        // The bytes in the send and receive buffers, netstat's Send-Q and Recv-Q
        int sendQueue = buf.getInt(inp + XI_SOCKET + SO_SND);
        int receiveQueue = buf.getInt(inp + XI_SOCKET + SO_RCV);
        return new IPConnection(type, laddr, lport, faddr, fport, state, sendQueue, receiveQueue, -1);
    }

}
