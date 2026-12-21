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
package org.miaixz.bus.health.linux.software;

import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.software.InternetProtocolStats;
import org.miaixz.bus.health.builtin.software.common.AbstractInternetProtocolStats;
import org.miaixz.bus.health.linux.ProcPath;
import org.miaixz.bus.health.linux.driver.proc.ProcessStat;

/**
 * Internet Protocol Stats implementation
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class LinuxInternetProtocolStats extends AbstractInternetProtocolStats {

    /**
     * The TCP statistics prefix.
     */
    private static final String TCP_COLON = "Tcp:";

    /**
     * The UDP statistics prefix.
     */
    private static final String UDP_COLON = "Udp:";

    /**
     * The UDP6 statistics prefix.
     */
    private static final String UDP6 = "Udp6";

    /**
     * Constructs a new {@code LinuxInternetProtocolStats} instance.
     */
    public LinuxInternetProtocolStats() {
        // No initialization required.
    }

    /**
     * Queries the connections.
     *
     * @param protocol the protocol
     * @param ipver    the ipver
     * @param pidMap   the pid map
     * @return the query connections result
     */
    private static List<IPConnection> queryConnections(String protocol, int ipver, Map<Long, Integer> pidMap) {
        return parseConnections(
                protocol + ipver,
                Builder.readFile(ProcPath.NET + Symbol.SLASH + protocol + (ipver == 6 ? Symbol.SIX : Normal.EMPTY)),
                pidMap,
                ByteOrder.nativeOrder());
    }

    /**
     * Parses Linux socket table lines.
     *
     * @param type   The connection type, such as {@code tcp4}.
     * @param lines  The socket table lines.
     * @param pidMap A map from socket inode to process ID.
     * @param order  The byte order of the host that wrote the lines.
     * @return The parsed connections.
     */
    static List<IPConnection> parseConnections(
            String type,
            List<String> lines,
            Map<Long, Integer> pidMap,
            ByteOrder order) {
        List<IPConnection> conns = new ArrayList<>();
        for (String s : lines) {
            if (s.indexOf(Symbol.C_COLON) >= 0) {
                String[] split = Pattern.SPACES_PATTERN.split(s.trim());
                if (split.length > 9) {
                    Pair<byte[], Integer> lAddr = parseIpAddr(split[1], order);
                    Pair<byte[], Integer> fAddr = parseIpAddr(split[2], order);
                    TcpState state = TcpState.fromLinuxState(Parsing.hexStringToInt(split[3], 0));
                    Pair<Integer, Integer> txQrxQ = parseHexColonHex(split[4]);
                    long inode = Parsing.parseLongOrDefault(split[9], 0);
                    conns.add(
                            new IPConnection(type, lAddr.getLeft(), lAddr.getRight(), fAddr.getLeft(), fAddr.getRight(),
                                    state, txQrxQ.getLeft(), txQrxQ.getRight(), pidMap.getOrDefault(inode, -1)));
                }
            }
        }
        return conns;
    }

    /**
     * Parses the ip addr.
     *
     * @param s     the encoded address and port
     * @param order the byte order of the host that wrote the address
     * @return the parse ip addr result
     */
    private static Pair<byte[], Integer> parseIpAddr(String s, ByteOrder order) {
        int colon = s.indexOf(Symbol.C_COLON);
        if (colon > 0 && colon < s.length()) {
            byte[] first = Parsing.hexWordsToByteArray(s.substring(0, colon), order);
            int second = Parsing.hexStringToInt(s.substring(colon + 1), 0);
            return new Pair<>(first, second);
        }
        return new Pair<>(Normal.EMPTY_BYTE_ARRAY, 0);
    }

    /**
     * Parses the hex colon hex.
     *
     * @param s the s
     * @return the parse hex colon hex result
     */
    private static Pair<Integer, Integer> parseHexColonHex(String s) {
        int colon = s.indexOf(Symbol.C_COLON);
        if (colon > 0 && colon < s.length()) {
            int first = Parsing.hexStringToInt(s.substring(0, colon), 0);
            int second = Parsing.hexStringToInt(s.substring(colon + 1), 0);
            return new Pair<>(first, second);
        }
        return new Pair<>(0, 0);
    }

    /**
     * Returns the tc pv4 stats.
     *
     * @return the get tc pv4 stats result
     */
    @Override
    public TcpStats getTCPv4Stats() {
        byte[] fileBytes = Builder.readAllBytes(ProcPath.SNMP, true);
        List<String> lines = Parsing.parseByteArrayToStrings(fileBytes);
        Map<TcpStat, Long> tcpData = new EnumMap<>(TcpStat.class);

        for (int line = 0; line < lines.size() - 1; line += 2) {
            if (lines.get(line).startsWith(TCP_COLON) && lines.get(line + 1).startsWith(TCP_COLON)) {
                Map<TcpStat, String> parsedData = Parsing.stringToEnumMap(
                        TcpStat.class,
                        lines.get(line + 1).substring(TCP_COLON.length()).trim(),
                        Symbol.C_SPACE);
                for (Map.Entry<TcpStat, String> entry : parsedData.entrySet()) {
                    tcpData.put(entry.getKey(), Parsing.parseLongOrDefault(entry.getValue(), 0L));
                }
                break;
            }
        }

        return new TcpStats(tcpData.getOrDefault(TcpStat.CurrEstab, 0L), tcpData.getOrDefault(TcpStat.ActiveOpens, 0L),
                tcpData.getOrDefault(TcpStat.PassiveOpens, 0L), tcpData.getOrDefault(TcpStat.AttemptFails, 0L),
                tcpData.getOrDefault(TcpStat.EstabResets, 0L), tcpData.getOrDefault(TcpStat.OutSegs, 0L),
                tcpData.getOrDefault(TcpStat.InSegs, 0L), tcpData.getOrDefault(TcpStat.RetransSegs, 0L),
                tcpData.getOrDefault(TcpStat.InErrs, 0L), tcpData.getOrDefault(TcpStat.OutRsts, 0L));
    }

    /**
     * Returns the ud pv4 stats.
     *
     * @return the get ud pv4 stats result
     */
    @Override
    public UdpStats getUDPv4Stats() {
        byte[] fileBytes = Builder.readAllBytes(ProcPath.SNMP, true);
        List<String> lines = Parsing.parseByteArrayToStrings(fileBytes);
        Map<String, Long> udpData = parseSnmpSection(lines, UDP_COLON);
        return new UdpStats(udpData.getOrDefault("OutDatagrams", 0L), udpData.getOrDefault("InDatagrams", 0L),
                udpData.getOrDefault("NoPorts", 0L), udpData.getOrDefault("InErrors", 0L));
    }

    /**
     * Returns the ud pv6 stats.
     *
     * @return the get ud pv6 stats result
     */
    @Override
    public UdpStats getUDPv6Stats() {
        byte[] fileBytes = Builder.readAllBytes(ProcPath.SNMP6, true);
        List<String> lines = Parsing.parseByteArrayToStrings(fileBytes);
        long inDatagrams = 0;
        long noPorts = 0;
        long inErrors = 0;
        long outDatagrams = 0;
        int foundUDPv6StatsCount = 0;

        // Traverse bottom-to-top for efficiency as the /etc/proc/snmp6 file follows sequential format -> ip6, icmp6,
        // UDP6, udplite6 stats
        for (int line = lines.size() - 1; line >= 0 && foundUDPv6StatsCount < 4; line--) {
            if (lines.get(line).startsWith(UDP6)) {
                String[] parts = lines.get(line).split("\\s+");
                switch (parts[0]) {
                    case "Udp6InDatagrams":
                        inDatagrams = Parsing.parseLongOrDefault(parts[1], 0L);
                        foundUDPv6StatsCount++;
                        break;

                    case "Udp6NoPorts":
                        noPorts = Parsing.parseLongOrDefault(parts[1], 0L);
                        foundUDPv6StatsCount++;
                        break;

                    case "Udp6InErrors":
                        inErrors = Parsing.parseLongOrDefault(parts[1], 0L);
                        foundUDPv6StatsCount++;
                        break;

                    case "Udp6OutDatagrams":
                        outDatagrams = Parsing.parseLongOrDefault(parts[1], 0L);
                        foundUDPv6StatsCount++;
                        break;

                    default:
                        break;
                }
            }
        }

        return new UdpStats(outDatagrams, inDatagrams, noPorts, inErrors);
    }

    /**
     * Parses one paired heading and value section from {@code /proc/net/snmp} by counter name.
     *
     * @param lines  the file contents
     * @param prefix the section prefix including its colon
     * @return the counter values keyed by heading
     */
    private static Map<String, Long> parseSnmpSection(List<String> lines, String prefix) {
        Map<String, Long> values = new HashMap<>();
        for (int line = 0; line < lines.size() - 1; line++) {
            if (lines.get(line).startsWith(prefix) && lines.get(line + 1).startsWith(prefix)) {
                String[] headings = Pattern.SPACES_PATTERN.split(lines.get(line).substring(prefix.length()).trim());
                String[] counters = Pattern.SPACES_PATTERN.split(lines.get(line + 1).substring(prefix.length()).trim());
                for (int index = 0; index < Math.min(headings.length, counters.length); index++) {
                    values.put(headings[index], Parsing.parseLongOrDefault(counters[index], 0L));
                }
                break;
            }
        }
        return values;
    }

    /**
     * Returns the connections.
     *
     * @return the get connections result
     */
    @Override
    public List<InternetProtocolStats.IPConnection> getConnections() {
        return getConnections(true);
    }

    /**
     * Lists IPv4 and IPv6 TCP and UDP connections from the Linux procfs socket tables.
     *
     * @param includeOwningProcess whether to map socket inodes to owning process IDs
     * @return the connections, with an owning process ID of {@code -1} when omitted or unknown
     */
    @Override
    public List<InternetProtocolStats.IPConnection> getConnections(boolean includeOwningProcess) {
        List<InternetProtocolStats.IPConnection> conns = new ArrayList<>();
        Map<Long, Integer> pidMap = includeOwningProcess ? ProcessStat.querySocketToPidMap() : Map.of();
        conns.addAll(queryConnections(Protocol.TCP.name, 4, pidMap));
        conns.addAll(queryConnections(Protocol.TCP.name, 6, pidMap));
        conns.addAll(queryConnections(Protocol.UDP.name, 4, pidMap));
        conns.addAll(queryConnections(Protocol.UDP.name, 6, pidMap));
        return conns;
    }

    /**
     * Identifies the TCP fields read from the Linux protocol statistics table.
     */
    private enum TcpStat {
        /**
         * Retransmission timeout algorithm.
         */
        RtoAlgorithm,
        /**
         * Minimum retransmission timeout.
         */
        RtoMin,
        /**
         * Maximum retransmission timeout.
         */
        RtoMax,
        /**
         * Maximum supported connection count.
         */
        MaxConn,
        /**
         * Active connection openings.
         */
        ActiveOpens,
        /**
         * Passive connection openings.
         */
        PassiveOpens,
        /**
         * Failed connection attempts.
         */
        AttemptFails,
        /**
         * Established connection resets.
         */
        EstabResets,
        /**
         * Currently established connections.
         */
        CurrEstab,
        /**
         * Received TCP segments.
         */
        InSegs,
        /**
         * Sent TCP segments.
         */
        OutSegs,
        /**
         * Retransmitted TCP segments.
         */
        RetransSegs,
        /**
         * TCP input errors.
         */
        InErrs,
        /**
         * Sent TCP reset segments.
         */
        OutRsts,
        /**
         * TCP input checksum errors.
         */
        InCsumErrors;

    }

}
