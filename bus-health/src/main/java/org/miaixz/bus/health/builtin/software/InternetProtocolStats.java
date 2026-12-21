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
package org.miaixz.bus.health.builtin.software;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.Immutable;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;

/**
 * Includes key statistics of TCP and UDP protocols
 *
 * @author Kimi Liu
 */
@ThreadSafe
public interface InternetProtocolStats {

    /**
     * Get the TCP stats for IPv4 connections. On macOS connection information requires elevated permissions. Without
     * elevatd permissions, segment data is estimated.
     *
     * @return a {@link TcpStats} object encapsulating the stats.
     */
    TcpStats getTCPv4Stats();

    /**
     * Get the TCP stats for IPv6 connections, if available. If not available separately, these may be 0 and included in
     * IPv4 connections.
     *
     * @return a {@link TcpStats} object encapsulating the stats.
     */
    TcpStats getTCPv6Stats();

    /**
     * Get the UDP stats for IPv4 datagrams.
     *
     * @return a {@link UdpStats} object encapsulating the stats.
     */
    UdpStats getUDPv4Stats();

    /**
     * Get the UDP stats for IPv6 datagrams, if available. If not available separately, these may be 0 and included in
     * IPv4 datagrams.
     *
     * @return a {@link UdpStats} object encapsulating the stats.
     */
    UdpStats getUDPv6Stats();

    /**
     * Gets a list of TCP and UDP connections.
     *
     * @return A list of {@link IPConnection} objects for TCP and UDP connections.
     */
    List<IPConnection> getConnections();

    /**
     * Lists TCP and UDP connections, optionally skipping process ownership lookups.
     *
     * @param includeOwningProcess whether to resolve the owning process when supported
     * @return the connections; on Linux and macOS, omitted owners have an ID of {@code -1}
     */
    default List<IPConnection> getConnections(boolean includeOwningProcess) {
        return getConnections();
    }

    /**
     * The TCP connection state as described in RFC 793.
     */
    enum TcpState {

        /**
         * Unknown TCP state.
         */
        UNKNOWN,

        /**
         * Closed TCP state.
         */
        CLOSED,

        /**
         * Listening TCP state.
         */
        LISTEN,

        /**
         * SYN sent TCP state.
         */
        SYN_SENT,

        /**
         * SYN received TCP state.
         */
        SYN_RECV,

        /**
         * Established TCP state.
         */
        ESTABLISHED,

        /**
         * First FIN wait TCP state.
         */
        FIN_WAIT_1,

        /**
         * Second FIN wait TCP state.
         */
        FIN_WAIT_2,

        /**
         * Close wait TCP state.
         */
        CLOSE_WAIT,

        /**
         * Closing TCP state.
         */
        CLOSING,

        /**
         * Last ACK TCP state.
         */
        LAST_ACK,

        /**
         * Time wait TCP state.
         */
        TIME_WAIT,

        /**
         * No TCP state.
         */
        NONE;

        /**
         * Maps a BSD TCP state code to a {@link TcpState}.
         *
         * @param state the BSD TCP state code
         * @return the corresponding TCP state, or {@link #UNKNOWN}
         */
        public static TcpState fromBsdState(int state) {
            switch (state) {
                case 0:
                    return CLOSED;

                case 1:
                    return LISTEN;

                case 2:
                    return SYN_SENT;

                case 3:
                    return SYN_RECV;

                case 4:
                    return ESTABLISHED;

                case 5:
                    return CLOSE_WAIT;

                case 6:
                    return FIN_WAIT_1;

                case 7:
                    return CLOSING;

                case 8:
                    return LAST_ACK;

                case 9:
                    return FIN_WAIT_2;

                case 10:
                    return TIME_WAIT;

                default:
                    return UNKNOWN;
            }
        }

        /**
         * Maps a Windows {@code MIB_TCP_STATE} code to a {@link TcpState}.
         *
         * @param state the Windows TCP state code
         * @return the corresponding TCP state, or {@link #UNKNOWN}
         */
        public static TcpState fromWindowsMibState(int state) {
            switch (state) {
                case 1:
                case 12:
                    return CLOSED;

                case 2:
                    return LISTEN;

                case 3:
                    return SYN_SENT;

                case 4:
                    return SYN_RECV;

                case 5:
                    return ESTABLISHED;

                case 6:
                    return FIN_WAIT_1;

                case 7:
                    return FIN_WAIT_2;

                case 8:
                    return CLOSE_WAIT;

                case 9:
                    return CLOSING;

                case 10:
                    return LAST_ACK;

                case 11:
                    return TIME_WAIT;

                default:
                    return UNKNOWN;
            }
        }

        /**
         * Maps a Linux TCP state code to a {@link TcpState}.
         *
         * @param state the Linux TCP state code
         * @return the corresponding TCP state, or {@link #UNKNOWN}
         */
        public static TcpState fromLinuxState(int state) {
            switch (state) {
                case 0x01:
                    return ESTABLISHED;

                case 0x02:
                    return SYN_SENT;

                case 0x03:
                    return SYN_RECV;

                case 0x04:
                    return FIN_WAIT_1;

                case 0x05:
                    return FIN_WAIT_2;

                case 0x06:
                    return TIME_WAIT;

                case 0x07:
                    return CLOSED;

                case 0x08:
                    return CLOSE_WAIT;

                case 0x09:
                    return LAST_ACK;

                case 0x0A:
                    return LISTEN;

                case 0x0B:
                    return CLOSING;

                default:
                    return UNKNOWN;
            }
        }

    }

    /**
     * Encapsulates statistics associated with a TCP connection.
     */
    @Immutable
    class TcpStats {

        /**
         * The connectionsEstablished value.
         */
        private final long connectionsEstablished;

        /**
         * The connectionsActive value.
         */
        private final long connectionsActive;

        /**
         * The connectionsPassive value.
         */
        private final long connectionsPassive;

        /**
         * The connectionFailures value.
         */
        private final long connectionFailures;

        /**
         * The connectionsReset value.
         */
        private final long connectionsReset;

        /**
         * The segmentsSent value.
         */
        private final long segmentsSent;

        /**
         * The segmentsReceived value.
         */
        private final long segmentsReceived;

        /**
         * The segmentsRetransmitted value.
         */
        private final long segmentsRetransmitted;

        /**
         * The inErrors value.
         */
        private final long inErrors;

        /**
         * The outResets value.
         */
        private final long outResets;

        /**
         * Creates a new TcpStats instance.
         *
         * @param connectionsEstablished the connections established
         * @param connectionsActive      the connections active
         * @param connectionsPassive     the connections passive
         * @param connectionFailures     the connection failures
         * @param connectionsReset       the connections reset
         * @param segmentsSent           the segments sent
         * @param segmentsReceived       the segments received
         * @param segmentsRetransmitted  the segments retransmitted
         * @param inErrors               the in errors
         * @param outResets              the out resets
         */
        public TcpStats(long connectionsEstablished, long connectionsActive, long connectionsPassive,
                long connectionFailures, long connectionsReset, long segmentsSent, long segmentsReceived,
                long segmentsRetransmitted, long inErrors, long outResets) {
            this.connectionsEstablished = connectionsEstablished;
            this.connectionsActive = connectionsActive;
            this.connectionsPassive = connectionsPassive;
            this.connectionFailures = connectionFailures;
            this.connectionsReset = connectionsReset;
            this.segmentsSent = segmentsSent;
            this.segmentsReceived = segmentsReceived;
            this.segmentsRetransmitted = segmentsRetransmitted;
            this.inErrors = inErrors;
            this.outResets = outResets;
        }

        /**
         * Connections Established is the number of TCP connections for which the current state is either ESTABLISHED or
         * CLOSE-WAIT
         *
         * @return the connectionsEstablished
         */
        public long getConnectionsEstablished() {
            return connectionsEstablished;
        }

        /**
         * Connections Active is the number of times TCP connections have made a direct transition to the SYN-SENT state
         * from the CLOSED state. In other words, it shows a number of connections which are initiated by the local
         * computer. The value is a cumulative total.
         *
         * @return the connectionsActive
         */
        public long getConnectionsActive() {
            return connectionsActive;
        }

        /**
         * Connections Passive is the number of times TCP connections have made a direct transition to the SYN-RCVD
         * state from the LISTEN state. In other words, it shows a number of connections to the local computer, which
         * are initiated by remote computers. The value is a cumulative total.
         *
         * @return the connectionsPassive
         */
        public long getConnectionsPassive() {
            return connectionsPassive;
        }

        /**
         * Connection Failures is the number of times TCP connections have made a direct transition to the CLOSED state
         * from the SYN-SENT state or the SYN-RCVD state, plus the number of times TCP connections have made a direct
         * transition to the LISTEN state from the SYN-RCVD state.
         *
         * @return the connectionFailures
         */
        public long getConnectionFailures() {
            return connectionFailures;
        }

        /**
         * Connections Reset is the number of times TCP connections have made a direct transition to the CLOSED state
         * from either the ESTABLISHED state or the CLOSE-WAIT state.
         *
         * @return the connectionsReset
         */
        public long getConnectionsReset() {
            return connectionsReset;
        }

        /**
         * Segments Sent is the number of segments sent, including those on current connections, but excluding those
         * containing only retransmitted bytes.
         *
         * @return the segmentsSent
         */
        public long getSegmentsSent() {
            return segmentsSent;
        }

        /**
         * Segments Received is the number of segments received, including those received in error. This count includes
         * segments received on currently established connections.
         *
         * @return the segmentsReceived
         */
        public long getSegmentsReceived() {
            return segmentsReceived;
        }

        /**
         * Segments Retransmitted is the number of segments retransmitted, that is, segments transmitted containing one
         * or more previously transmitted bytes.
         *
         * @return the segmentsRetransmitted
         */
        public long getSegmentsRetransmitted() {
            return segmentsRetransmitted;
        }

        /**
         * The number of errors received.
         *
         * @return the inErrors
         */
        public long getInErrors() {
            return inErrors;
        }

        /**
         * The number of segments transmitted with the reset flag set.
         *
         * @return the outResets
         */
        public long getOutResets() {
            return outResets;
        }

        /**
         * Returns the to string result.
         *
         * @return the to string result
         */
        @Override
        public String toString() {
            return "TcpStats [connectionsEstablished=" + connectionsEstablished + ", connectionsActive="
                    + connectionsActive + ", connectionsPassive=" + connectionsPassive + ", connectionFailures="
                    + connectionFailures + ", connectionsReset=" + connectionsReset + ", segmentsSent=" + segmentsSent
                    + ", segmentsReceived=" + segmentsReceived + ", segmentsRetransmitted=" + segmentsRetransmitted
                    + ", inErrors=" + inErrors + ", outResets=" + outResets + Symbol.BRACKET_RIGHT;
        }

    }

    /**
     * Encapsulates statistics associated with a UDP connection.
     */
    @Immutable
    class UdpStats {

        /**
         * The datagramsSent value.
         */
        private final long datagramsSent;

        /**
         * The datagramsReceived value.
         */
        private final long datagramsReceived;

        /**
         * The datagramsNoPort value.
         */
        private final long datagramsNoPort;

        /**
         * The datagramsReceivedErrors value.
         */
        private final long datagramsReceivedErrors;

        /**
         * Creates a new UdpStats instance.
         *
         * @param datagramsSent           the datagrams sent
         * @param datagramsReceived       the datagrams received
         * @param datagramsNoPort         the datagrams no port
         * @param datagramsReceivedErrors the datagrams received errors
         */
        public UdpStats(long datagramsSent, long datagramsReceived, long datagramsNoPort,
                long datagramsReceivedErrors) {
            this.datagramsSent = datagramsSent;
            this.datagramsReceived = datagramsReceived;
            this.datagramsNoPort = datagramsNoPort;
            this.datagramsReceivedErrors = datagramsReceivedErrors;
        }

        /**
         * Datagrams Sent is the number of UDP datagrams sent from the entity.
         *
         * @return the datagramsSent
         */
        public long getDatagramsSent() {
            return datagramsSent;
        }

        /**
         * Datagrams Received is the number of UDP datagrams delivered to UDP users.
         *
         * @return the datagramsReceived
         */
        public long getDatagramsReceived() {
            return datagramsReceived;
        }

        /**
         * Datagrams No Port is the number of received UDP datagrams for which there was no application at the
         * destination port.
         *
         * @return the datagramsNoPort
         */
        public long getDatagramsNoPort() {
            return datagramsNoPort;
        }

        /**
         * Datagrams Received Errors is the number of received UDP datagrams that could not be delivered for reasons
         * other than the lack of an application at the destination port.
         *
         * @return the datagramsReceivedErrors
         */
        public long getDatagramsReceivedErrors() {
            return datagramsReceivedErrors;
        }

        /**
         * Returns the to string result.
         *
         * @return the to string result
         */
        @Override
        public String toString() {
            return "UdpStats [datagramsSent=" + datagramsSent + ", datagramsReceived=" + datagramsReceived
                    + ", datagramsNoPort=" + datagramsNoPort + ", datagramsReceivedErrors=" + datagramsReceivedErrors
                    + Symbol.BRACKET_RIGHT;
        }

    }

    /**
     * Encapsulates information associated with an IP connection.
     */
    @Immutable
    class IPConnection {

        /**
         * The type value.
         */
        private final String type;

        /**
         * The localAddress value.
         */
        private final byte[] localAddress;

        /**
         * The localPort value.
         */
        private final int localPort;

        /**
         * The foreignAddress value.
         */
        private final byte[] foreignAddress;

        /**
         * The foreignPort value.
         */
        private final int foreignPort;

        /**
         * The state value.
         */
        private final TcpState state;

        /**
         * The transmitQueue value.
         */
        private final int transmitQueue;

        /**
         * The receiveQueue value.
         */
        private final int receiveQueue;

        /**
         * The owningProcessId value.
         */
        private final int owningProcessId;

        /**
         * Creates a new IPConnection instance.
         *
         * @param type            the type
         * @param localAddress    the local address
         * @param localPort       the local port
         * @param foreignAddress  the foreign address
         * @param foreignPort     the foreign port
         * @param state           the state
         * @param transmitQueue   the transmit queue
         * @param receiveQueue    the receive queue
         * @param owningProcessId the owning process id
         */
        public IPConnection(String type, byte[] localAddress, int localPort, byte[] foreignAddress, int foreignPort,
                TcpState state, int transmitQueue, int receiveQueue, int owningProcessId) {
            this.type = type;
            this.localAddress = Arrays.copyOf(localAddress, localAddress.length);
            this.localPort = localPort;
            this.foreignAddress = Arrays.copyOf(foreignAddress, foreignAddress.length);
            this.foreignPort = foreignPort;
            this.state = state == null ? TcpState.UNKNOWN : state;
            this.transmitQueue = transmitQueue;
            this.receiveQueue = receiveQueue;
            this.owningProcessId = owningProcessId;
        }

        /**
         * Returns the connection protocol type, e.g., tcp4, tcp6, tcp46, udp4, udp6, udp46
         *
         * @return The protocol type
         */
        public String getType() {
            return type;
        }

        /**
         * Gets the local address. For IPv4 addresses this is a 4-byte array. For IPv6 addresses this is a 16-byte
         * array.
         * <p>
         * On Unix operating systems, the 16-bit value may be truncated, giving only the high order bytes. IPv6
         * addresses ending in zeroes should be considered suspect.
         *
         * @return The local address, or an empty array if the listener can accept a connection on any interface.
         */
        public byte[] getLocalAddress() {
            return Arrays.copyOf(localAddress, localAddress.length);
        }

        /**
         * Gets the local port.
         *
         * @return The local port, or 0 if unknown, or any port.
         */
        public int getLocalPort() {
            return localPort;
        }

        /**
         * Gets the foreign/remote address. For IPv4 addresses this is a 4-byte array. For IPv6 addresses this is a
         * 16-byte array.
         * <p>
         * On Unix operating systems, this value may be truncated. IPv6 addresses ending in zeroes should be considered
         * suspect.
         *
         * @return The foreign/remote address, or an empty array if unknown. An empty array will also result if
         */
        public byte[] getForeignAddress() {
            return Arrays.copyOf(foreignAddress, foreignAddress.length);
        }

        /**
         * Gets the foreign/remote port.
         *
         * @return The foreign/remote port, or 0 if unknown.
         */
        public int getForeignPort() {
            return foreignPort;
        }

        /**
         * Gets the connection state (TCP connections only).
         *
         * @return The connection state: {@link TcpState#NONE} for a UDP connection, and {@link TcpState#UNKNOWN} when
         *         it is not known.
         */
        public TcpState getState() {
            return state;
        }

        /**
         * Gets the size of the transmit queue. Not available on Windows.
         *
         * @return The size of the transmit queue, or 0 if unknown.
         */
        public int getTransmitQueue() {
            return transmitQueue;
        }

        /**
         * Gets the size of the receive queue. Not available on Windows.
         *
         * @return The size of the receive queue, or 0 if unknown.
         */
        public int getReceiveQueue() {
            return receiveQueue;
        }

        /**
         * Gets the id of the process which holds this connection.
         *
         * @return The process id of the process which holds this connection if known, -1 otherwise.
         */
        public int getowningProcessId() {
            return owningProcessId;
        }

        /**
         * Returns the to string result.
         *
         * @return the to string result
         */
        @Override
        public String toString() {
            String localIp = Symbol.STAR;
            try {
                localIp = InetAddress.getByAddress(localAddress).toString();
            } catch (UnknownHostException e) { // NOSONAR squid:S108
            }
            String foreignIp = Symbol.STAR;
            try {
                foreignIp = InetAddress.getByAddress(foreignAddress).toString();
            } catch (UnknownHostException e) { // NOSONAR squid:S108
            }
            return "IPConnection [type=" + type + ", localAddress=" + localIp + ", localPort=" + localPort
                    + ", foreignAddress=" + foreignIp + ", foreignPort=" + foreignPort + ", state=" + state
                    + ", transmitQueue=" + transmitQueue + ", receiveQueue=" + receiveQueue + ", owningProcessId="
                    + owningProcessId + Symbol.BRACKET_RIGHT;
        }

    }

}
