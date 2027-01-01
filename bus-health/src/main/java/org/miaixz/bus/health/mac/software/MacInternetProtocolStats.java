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
package org.miaixz.bus.health.mac.software;

import java.nio.ByteBuffer;
import java.util.*;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.software.InternetProtocolStats;
import org.miaixz.bus.health.builtin.software.common.AbstractInternetProtocolStats;
import org.miaixz.bus.health.mac.SysctlKit;
import org.miaixz.bus.health.mac.driver.PcbList;
import org.miaixz.bus.health.mac.jna.SystemB;
import org.miaixz.bus.health.unix.shared.jna.CLibrary;

/**
 * Reports network statistics on macOS. The TCP, UDP and IP queries read only the counters they need at offsets shared
 * by multiple versions of the native structures.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class MacInternetProtocolStats extends AbstractInternetProtocolStats {

    /**
     * The isElevated value.
     */
    private final boolean isElevated;

    /**
     * Kernel TCP counts shared by the two address families for this sample.
     */
    private final SupplierX<Pair<Long, Long>> establishedv4v6 = Memoizer
            .memoize(this::queryEstablished, Memoizer.defaultExpiration());

    /**
     * The tcpstat value.
     */
    private final SupplierX<CLibrary.BsdTcpstat> tcpstat = Memoizer
            .memoize(MacInternetProtocolStats::queryTcpstat, Memoizer.defaultExpiration());

    /**
     * The udpstat value.
     */
    private final SupplierX<CLibrary.BsdUdpstat> udpstat = Memoizer
            .memoize(MacInternetProtocolStats::queryUdpstat, Memoizer.defaultExpiration());

    /**
     * With elevated permissions use tcpstat only Backup estimate get ipstat and subtract off udp.
     */
    private final SupplierX<CLibrary.BsdIpstat> ipstat = Memoizer
            .memoize(MacInternetProtocolStats::queryIpstat, Memoizer.defaultExpiration());

    /**
     * The ip6stat value.
     */
    private final SupplierX<CLibrary.BsdIp6stat> ip6stat = Memoizer
            .memoize(MacInternetProtocolStats::queryIp6stat, Memoizer.defaultExpiration());

    /**
     * Creates a new MacInternetProtocolStats instance.
     *
     * @param elevated the elevated
     */
    public MacInternetProtocolStats(boolean elevated) {
        this.isElevated = elevated;
    }

    /**
     * Returns the connections.
     *
     * @return the get connections result
     */
    @Override
    public List<InternetProtocolStats.IPConnection> getConnections(boolean includeOwningProcess) {
        if (includeOwningProcess) {
            return getConnections();
        }
        List<InternetProtocolStats.IPConnection> connections = new ArrayList<>(
                PcbList.parse(queryPcbList(PcbList.TCP_PCBLIST), true));
        connections.addAll(PcbList.parse(queryPcbList(PcbList.UDP_PCBLIST), false));
        return connections;
    }

    /**
     * Lists TCP and UDP connections by inspecting the socket descriptors of accessible macOS processes.
     *
     * @return the connections and their owning process IDs
     */
    @Override
    public List<InternetProtocolStats.IPConnection> getConnections() {
        List<InternetProtocolStats.IPConnection> conns = new ArrayList<>();
        int[] pids = new int[1024];
        int numberOfProcesses = SystemB.INSTANCE
                .proc_listpids(SystemB.PROC_ALL_PIDS, 0, pids, pids.length * SystemB.INT_SIZE) / SystemB.INT_SIZE;
        for (int i = 0; i < numberOfProcesses; i++) {
            // Handle off-by-one bug in proc_listpids where the size returned
            // is: SystemB.INT_SIZE * (pids + 1)
            if (pids[i] > 0) {
                for (Integer fd : queryFdList(pids[i])) {
                    InternetProtocolStats.IPConnection ipc = queryIPConnection(pids[i], fd);
                    if (ipc != null) {
                        conns.add(ipc);
                    }
                }
            }
        }
        return conns;
    }

    /**
     * Returns the tc pv4 stats.
     *
     * @return the get tc pv4 stats result
     */
    @Override
    public InternetProtocolStats.TcpStats getTCPv4Stats() {
        CLibrary.BsdTcpstat tcp = tcpstat.get();
        if (this.isElevated) {
            return new InternetProtocolStats.TcpStats(establishedv4v6.get().getLeft(),
                    Parsing.unsignedIntToLong(tcp.tcps_connattempt), Parsing.unsignedIntToLong(tcp.tcps_accepts),
                    Parsing.unsignedIntToLong(tcp.tcps_conndrops), Parsing.unsignedIntToLong(tcp.tcps_drops),
                    Parsing.unsignedIntToLong(tcp.tcps_sndpack), Parsing.unsignedIntToLong(tcp.tcps_rcvpack),
                    Parsing.unsignedIntToLong(tcp.tcps_sndrexmitpack),
                    sumUnsigned(tcp.tcps_rcvbadsum, tcp.tcps_rcvbadoff, tcp.tcps_rcvmemdrop, tcp.tcps_rcvshort), 0L);
        }
        CLibrary.BsdIpstat ip = ipstat.get();
        CLibrary.BsdUdpstat udp = udpstat.get();
        return new InternetProtocolStats.TcpStats(establishedv4v6.get().getLeft(),
                Parsing.unsignedIntToLong(tcp.tcps_connattempt), Parsing.unsignedIntToLong(tcp.tcps_accepts),
                Parsing.unsignedIntToLong(tcp.tcps_conndrops), Parsing.unsignedIntToLong(tcp.tcps_drops),
                Math.max(0L, Parsing.unsignedIntToLong(ip.ips_localout - udp.udps_opackets)),
                Math.max(0L, Parsing.unsignedIntToLong(ip.ips_total - udp.udps_ipackets)),
                Parsing.unsignedIntToLong(tcp.tcps_sndrexmitpack),
                Math.max(
                        0L,
                        sumUnsigned(ip.ips_badsum, ip.ips_tooshort, ip.ips_toosmall, ip.ips_badhlen, ip.ips_badlen)
                                - sumUnsigned(udp.udps_hdrops, udp.udps_badsum, udp.udps_badlen)),
                0L);
    }

    /**
     * Estimates TCP traffic over IPv6 by subtracting UDP traffic from the IPv6 packet totals.
     *
     * @return TCP statistics for IPv6 connections
     */
    @Override
    public InternetProtocolStats.TcpStats getTCPv6Stats() {
        CLibrary.BsdIp6stat ip6 = ip6stat.get();
        CLibrary.BsdUdpstat udp = udpstat.get();
        return new InternetProtocolStats.TcpStats(establishedv4v6.get().getRight(), 0L, 0L, 0L, 0L,
                Math.max(0L, ip6.ip6s_localout - Parsing.unsignedIntToLong(udp.udps_snd6_swcsum)),
                Math.max(0L, ip6.ip6s_total - Parsing.unsignedIntToLong(udp.udps_rcv6_swcsum)), 0L, 0L, 0L);
    }

    /**
     * Returns the ud pv4 stats.
     *
     * @return the get ud pv4 stats result
     */
    @Override
    public InternetProtocolStats.UdpStats getUDPv4Stats() {
        CLibrary.BsdUdpstat stat = udpstat.get();
        return new InternetProtocolStats.UdpStats(Parsing.unsignedIntToLong(stat.udps_opackets),
                Parsing.unsignedIntToLong(stat.udps_ipackets),
                Parsing.unsignedIntToLong(stat.udps_noport) + Parsing.unsignedIntToLong(stat.udps_noportbcast),
                sumUnsigned(stat.udps_hdrops, stat.udps_badsum, stat.udps_badlen));
    }

    /**
     * Queries the udpstat.
     *
     * @return the query udpstat result
     */
    public static CLibrary.BsdUdpstat queryUdpstat() {
        CLibrary.BsdUdpstat ut = new CLibrary.BsdUdpstat();
        try (Memory m = SysctlKit.sysctl("net.inet.udp.stats")) {
            if (m != null && m.size() >= 84) {
                ut.udps_ipackets = m.getInt(0);
                ut.udps_hdrops = m.getInt(4);
                ut.udps_badsum = m.getInt(8);
                ut.udps_badlen = m.getInt(12);
                ut.udps_noport = m.getInt(16);
                ut.udps_noportbcast = m.getInt(20);
                ut.udps_opackets = m.getInt(36);
                ut.udps_rcv6_swcsum = m.getInt(64);
                ut.udps_snd6_swcsum = m.getInt(80);
            }
        }
        return ut;
    }

    /**
     * Queries the fd list.
     *
     * @param pid the pid
     * @return the query fd list result
     */
    private static List<Integer> queryFdList(int pid) {
        List<Integer> fdList = new ArrayList<>();
        int bufferSize = SystemB.INSTANCE.proc_pidinfo(pid, SystemB.PROC_PIDLISTFDS, 0, (Pointer) null, 0);
        if (bufferSize > 0) {
            SystemB.ProcFdInfo fdInfo = new SystemB.ProcFdInfo();
            int numStructs = bufferSize / fdInfo.size();
            SystemB.ProcFdInfo[] fdArray = (SystemB.ProcFdInfo[]) fdInfo.toArray(numStructs);
            bufferSize = SystemB.INSTANCE.proc_pidinfo(pid, SystemB.PROC_PIDLISTFDS, 0, fdArray[0], bufferSize);
            numStructs = bufferSize / fdInfo.size();
            for (int i = 0; i < numStructs; i++) {
                if (fdArray[i].proc_fdtype == SystemB.PROX_FDTYPE_SOCKET) {
                    fdList.add(fdArray[i].proc_fd);
                }
            }
        }
        return fdList;
    }

    /**
     * Queries the ip6stat.
     *
     * @return the query ip6stat result
     */
    private static CLibrary.BsdIp6stat queryIp6stat() {
        CLibrary.BsdIp6stat mi6 = new CLibrary.BsdIp6stat();
        try (Memory m = SysctlKit.sysctl("net.inet6.ip6.stats")) {
            if (m != null && m.size() >= 96) {
                mi6.ip6s_total = m.getLong(0);
                mi6.ip6s_localout = m.getLong(88);
            }
        }
        return mi6;
    }

    /**
     * Queries the ip connection.
     *
     * @param pid the pid
     * @param fd  the fd
     * @return the query ip connection result
     */
    private static InternetProtocolStats.IPConnection queryIPConnection(int pid, int fd) {
        try (SystemB.SocketFdInfo si = new SystemB.SocketFdInfo()) {
            int ret = SystemB.INSTANCE.proc_pidfdinfo(pid, fd, SystemB.PROC_PIDFDSOCKETINFO, si, si.size());
            if (si.size() == ret && si.psi.soi_family == SystemB.AF_INET || si.psi.soi_family == SystemB.AF_INET6) {
                SystemB.InSockInfo ini;
                String type;
                InternetProtocolStats.TcpState state;
                if (si.psi.soi_kind == SystemB.SOCKINFO_TCP) {
                    si.psi.soi_proto.setType("pri_tcp");
                    si.psi.soi_proto.read();
                    ini = si.psi.soi_proto.pri_tcp.tcpsi_ini;
                    state = stateLookup(si.psi.soi_proto.pri_tcp.tcpsi_state);
                    type = Protocol.TCP.name;
                } else if (si.psi.soi_kind == SystemB.SOCKINFO_IN) {
                    si.psi.soi_proto.setType("pri_in");
                    si.psi.soi_proto.read();
                    ini = si.psi.soi_proto.pri_in;
                    state = InternetProtocolStats.TcpState.NONE;
                    type = Protocol.UDP.name;
                } else {
                    return null;
                }

                byte[] laddr;
                byte[] faddr;
                if (ini.insi_vflag == 1) {
                    laddr = Parsing.parseIntToIP(ini.insi_laddr[3]);
                    faddr = Parsing.parseIntToIP(ini.insi_faddr[3]);
                    type += Symbol.FOUR;
                } else if (ini.insi_vflag == 2) {
                    laddr = Parsing.parseIntArrayToIP(ini.insi_laddr);
                    faddr = Parsing.parseIntArrayToIP(ini.insi_faddr);
                    type += Symbol.SIX;
                } else if (ini.insi_vflag == 3) {
                    laddr = Parsing.parseIntToIP(ini.insi_laddr[3]);
                    faddr = Parsing.parseIntToIP(ini.insi_faddr[3]);
                    type += "46";
                } else {
                    return null;
                }
                int lport = Parsing.bigEndian16ToLittleEndian(ini.insi_lport);
                int fport = Parsing.bigEndian16ToLittleEndian(ini.insi_fport);
                return new InternetProtocolStats.IPConnection(type, laddr, lport, faddr, fport, state,
                        si.psi.soi_snd[Normal._0], si.psi.soi_rcv[Normal._0], pid);
            }
        }
        return null;
    }

    /**
     * Queries the ipstat.
     *
     * @return the query ipstat result
     */
    private static CLibrary.BsdIpstat queryIpstat() {
        CLibrary.BsdIpstat mi = new CLibrary.BsdIpstat();
        try (Memory m = SysctlKit.sysctl("net.inet.ip.stats")) {
            if (m != null && m.size() >= 64) {
                mi.ips_total = m.getInt(0);
                mi.ips_badsum = m.getInt(4);
                mi.ips_tooshort = m.getInt(8);
                mi.ips_toosmall = m.getInt(12);
                mi.ips_badhlen = m.getInt(16);
                mi.ips_badlen = m.getInt(20);
                mi.ips_localout = m.getInt(60);
            }
        }
        return mi;
    }

    /**
     * Reads a connection table from the kernel.
     *
     * @param name the sysctl name
     * @return the table data, or an empty array if unavailable
     */
    private static byte[] queryPcbList(String name) {
        try (Memory table = SysctlKit.sysctl(name)) {
            return table == null ? new byte[0] : table.getByteArray(0, (int) table.size());
        }
    }

    /**
     * Queries the tcpstat.
     *
     * @return the query tcpstat result
     */
    private static CLibrary.BsdTcpstat queryTcpstat() {
        CLibrary.BsdTcpstat mt = new CLibrary.BsdTcpstat();
        try (Memory m = SysctlKit.sysctl("net.inet.tcp.stats")) {
            if (m != null && m.size() >= 128) {
                mt.tcps_connattempt = m.getInt(0);
                mt.tcps_accepts = m.getInt(4);
                mt.tcps_drops = m.getInt(12);
                mt.tcps_conndrops = m.getInt(16);
                mt.tcps_sndpack = m.getInt(64);
                mt.tcps_sndrexmitpack = m.getInt(72);
                mt.tcps_rcvpack = m.getInt(104);
                mt.tcps_rcvbadsum = m.getInt(112);
                mt.tcps_rcvbadoff = m.getInt(116);
                mt.tcps_rcvmemdrop = m.getInt(120);
                mt.tcps_rcvshort = m.getInt(124);
            }
        }
        return mt;
    }

    /**
     * Returns the state lookup result.
     *
     * @param state the state
     * @return the state lookup result
     */
    private static InternetProtocolStats.TcpState stateLookup(int state) {
        switch (state) {
            case 0:
                return InternetProtocolStats.TcpState.CLOSED;

            case 1:
                return InternetProtocolStats.TcpState.LISTEN;

            case 2:
                return InternetProtocolStats.TcpState.SYN_SENT;

            case 3:
                return InternetProtocolStats.TcpState.SYN_RECV;

            case 4:
                return InternetProtocolStats.TcpState.ESTABLISHED;

            case 5:
                return InternetProtocolStats.TcpState.CLOSE_WAIT;

            case 6:
                return InternetProtocolStats.TcpState.FIN_WAIT_1;

            case 7:
                return InternetProtocolStats.TcpState.CLOSING;

            case 8:
                return InternetProtocolStats.TcpState.LAST_ACK;

            case 9:
                return InternetProtocolStats.TcpState.FIN_WAIT_2;

            case 10:
                return InternetProtocolStats.TcpState.TIME_WAIT;

            default:
                return InternetProtocolStats.TcpState.UNKNOWN;
        }
    }

    /**
     * Counts established TCP sockets, falling back to accessible process descriptors when the kernel hides the table.
     *
     * @return The IPv4 and IPv6 counts.
     */
    private Pair<Long, Long> queryEstablished() {
        long tcp4 = 0L;
        long tcp6 = 0L;
        byte[] table = queryPcbList(PcbList.TCP_PCBLIST);
        List<InternetProtocolStats.IPConnection> conns = PcbList.parse(table, true);
        if (PcbList.isWithheld(table, conns.size())) {
            conns = distinctConnections(getConnections());
        }
        for (InternetProtocolStats.IPConnection conn : conns) {
            if (conn.getState() == InternetProtocolStats.TcpState.ESTABLISHED) {
                if (conn.getType().startsWith(Protocol.TCP.name + Symbol.FOUR)) {
                    tcp4++;
                } else {
                    tcp6++;
                }
            }
        }
        return Pair.of(tcp4, tcp6);
    }

    /**
     * A connection is listed once for each descriptor that refers to its socket, and a process can duplicate a
     * descriptor or share it with a child.
     *
     * @param conns All visible descriptors.
     * @return One entry per address and port tuple.
     */
    private static List<InternetProtocolStats.IPConnection> distinctConnections(
            List<InternetProtocolStats.IPConnection> conns) {
        Set<List<Object>> seen = new HashSet<>();
        List<InternetProtocolStats.IPConnection> distinct = new ArrayList<>();
        for (InternetProtocolStats.IPConnection conn : conns) {
            if (seen.add(
                    Arrays.asList(
                            conn.getType(),
                            ByteBuffer.wrap(conn.getLocalAddress()),
                            conn.getLocalPort(),
                            ByteBuffer.wrap(conn.getForeignAddress()),
                            conn.getForeignPort()))) {
                distinct.add(conn);
            }
        }
        return distinct;
    }

    /**
     * Widens each kernel counter before adding to prevent signed overflow.
     *
     * @param counters Unsigned 32-bit packet counters.
     * @return Their sum as a long.
     */
    private static long sumUnsigned(int... counters) {
        long sum = 0L;
        for (int counter : counters) {
            sum += Parsing.unsignedIntToLong(counter);
        }
        return sum;
    }

}
