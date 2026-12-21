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
package org.miaixz.bus.health.unix.solaris.software;

import java.util.List;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.software.InternetProtocolStats;
import org.miaixz.bus.health.builtin.software.common.AbstractInternetProtocolStats;
import org.miaixz.bus.health.unix.shared.driver.NetStat;

/**
 * Internet Protocol Stats implementation
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class SolarisInternetProtocolStats extends AbstractInternetProtocolStats {

    /**
     * Shared protocol snapshot; the IP section also contains some TCP and UDP counters.
     */
    private static final SupplierX<List<String>> NETSTAT = Memoizer
            .memoize(() -> Executor.runNative("netstat -s"), Memoizer.defaultExpiration());

    /**
     * Creates a new SolarisInternetProtocolStats instance.
     */
    public SolarisInternetProtocolStats() {
        // No initialization required.
    }

    /**
     * Returns all TCP and UDP connections reported by Solaris netstat.
     *
     * @return the current TCP and UDP connections
     */
    @Override
    public List<InternetProtocolStats.IPConnection> getConnections() {
        return NetStat.querySolarisNetstat();
    }

    /**
     * Returns the tcp stats.
     *
     * @return the get tcp stats result
     */
    private static InternetProtocolStats.TcpStats getTcpStats() {
        long connectionsEstablished = 0;
        long connectionsActive = 0;
        long connectionsPassive = 0;
        long connectionFailures = 0;
        long connectionsReset = 0;
        long segmentsSent = 0;
        long segmentsReceived = 0;
        long segmentsRetransmitted = 0;
        long inErrors = 0;
        long outResets = 0;
        for (String s : NETSTAT.get()) {
            // Two stats per line. Split the strings by index of "tcp"
            String[] stats = splitOnPrefix(s, Protocol.TCP.name);
            // Now of form tcpXX = 123
            for (String stat : stats) {
                if (stat != null) {
                    String[] split = stat.split(Symbol.EQUAL, 2);
                    if (split.length == 2) {
                        switch (split[0].trim()) {
                            case "tcpCurrEstab":
                                connectionsEstablished = firstLong(split[1]);
                                break;

                            case "tcpActiveOpens":
                                connectionsActive = firstLong(split[1]);
                                break;

                            case "tcpPassiveOpens":
                                connectionsPassive = firstLong(split[1]);
                                break;

                            case "tcpAttemptFails":
                                connectionFailures = firstLong(split[1]);
                                break;

                            case "tcpEstabResets":
                                connectionsReset = firstLong(split[1]);
                                break;

                            case "tcpOutSegs":
                                segmentsSent = firstLong(split[1]);
                                break;

                            case "tcpInSegs":
                                segmentsReceived = firstLong(split[1]);
                                break;

                            case "tcpRetransSegs":
                                segmentsRetransmitted = firstLong(split[1]);
                                break;

                            case "tcpInErr", "tcpInErrs":
                                inErrors = firstLong(split[1]);
                                break;

                            case "tcpOutRsts":
                                outResets = firstLong(split[1]);
                                break;

                            default:
                                break;
                        }
                    }
                }
            }
        }
        return new InternetProtocolStats.TcpStats(connectionsEstablished, connectionsActive, connectionsPassive,
                connectionFailures, connectionsReset, segmentsSent, segmentsReceived, segmentsRetransmitted, inErrors,
                outResets);
    }

    /**
     * Returns the udp stats.
     *
     * @return the get udp stats result
     */
    private static InternetProtocolStats.UdpStats getUdpStats() {
        long datagramsSent = 0;
        long datagramsReceived = 0;
        long datagramsNoPort = 0;
        long datagramsReceivedErrors = 0;
        for (String s : NETSTAT.get()) {
            // Two stats per line. Split the strings by index of "udp"
            String[] stats = splitOnPrefix(s, Protocol.UDP.name);
            // Now of form udpXX = 123
            for (String stat : stats) {
                if (stat != null) {
                    String[] split = stat.split(Symbol.EQUAL, 2);
                    if (split.length == 2) {
                        switch (split[0].trim()) {
                            case "udpOutDatagrams":
                                datagramsSent = firstLong(split[1]);
                                break;

                            case "udpInDatagrams":
                                datagramsReceived = firstLong(split[1]);
                                break;

                            case "udpNoPorts":
                                datagramsNoPort = firstLong(split[1]);
                                break;

                            case "udpInErrors":
                                datagramsReceivedErrors = firstLong(split[1]);
                                break;

                            default:
                                break;
                        }
                    }
                }
            }
        }
        return new InternetProtocolStats.UdpStats(datagramsSent, datagramsReceived, datagramsNoPort,
                datagramsReceivedErrors);
    }

    /**
     * Reads the numeric value before any adjacent statistic on the same line.
     *
     * @param value the text following the equals sign
     * @return the value, or zero if malformed
     */
    private static long firstLong(String value) {
        return Parsing.parseLongOrDefault(Pattern.SPACES_PATTERN.split(value.trim(), 2)[0], 0L);
    }

    /**
     * Returns the split on prefix result.
     *
     * @param s      the s
     * @param prefix the prefix
     * @return the split on prefix result
     */
    private static String[] splitOnPrefix(String s, String prefix) {
        String[] stats = new String[2];
        int first = s.indexOf(prefix);
        if (first >= 0) {
            int second = s.indexOf(prefix, first + 1);
            if (second >= 0) {
                stats[0] = s.substring(first, second).trim();
                stats[1] = s.substring(second).trim();
            } else {
                stats[0] = s.substring(first).trim();
            }
        }
        return stats;
    }

    /**
     * Returns the tc pv4 stats.
     *
     * @return the get tc pv4 stats result
     */
    @Override
    public InternetProtocolStats.TcpStats getTCPv4Stats() {
        return getTcpStats();
    }

    /**
     * Returns the ud pv4 stats.
     *
     * @return the get ud pv4 stats result
     */
    @Override
    public InternetProtocolStats.UdpStats getUDPv4Stats() {
        return getUdpStats();
    }

}
