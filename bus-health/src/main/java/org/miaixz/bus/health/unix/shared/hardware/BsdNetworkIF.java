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
package org.miaixz.bus.health.unix.shared.hardware;

import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;

import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.NetworkIF;
import org.miaixz.bus.health.builtin.hardware.common.AbstractNetworkIF;

/**
 * BsdNetworkIF applicable to FreeBSD and OpenBSD.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class BsdNetworkIF extends AbstractNetworkIF {

    /**
     * The interface description, when published by the administrator.
     */
    private volatile String ifAlias = Normal.EMPTY;

    /**
     * The interface operational state.
     */
    private volatile IfOperStatus ifOperStatus = IfOperStatus.UNKNOWN;

    /**
     * Returns the interface description.
     *
     * @return the configured alias, or an empty string
     */
    @Override
    public String getIfAlias() {
        return ifAlias;
    }

    /**
     * Returns the interface operational status.
     *
     * @return the status observed by ifconfig
     */
    @Override
    public IfOperStatus getIfOperStatus() {
        return ifOperStatus;
    }

    /**
     * Pattern fragment matching an Ethernet or wireless media rate.
     */
    private static final String MEDIA_RATE = "(?i)(?<!\\d)(\\d++(?:\\.\\d++)?+)";

    /**
     * Pattern fragment matching the unit used by a BSD media description.
     */
    private static final String MEDIA_UNIT = "([GM]?+)(?:base|bps)";

    /**
     * Pattern matching the active media speed in an {@code ifconfig} media line.
     */
    private static final java.util.regex.Pattern MEDIA_SPEED = java.util.regex.Pattern.compile(MEDIA_RATE + MEDIA_UNIT);

    /**
     * The bytesRecv value.
     */
    private volatile long bytesRecv;

    /**
     * The bytesSent value.
     */
    private volatile long bytesSent;

    /**
     * The packetsRecv value.
     */
    private volatile long packetsRecv;

    /**
     * The packetsSent value.
     */
    private volatile long packetsSent;

    /**
     * The inErrors value.
     */
    private volatile long inErrors;

    /**
     * The outErrors value.
     */
    private volatile long outErrors;

    /**
     * The inDrops value.
     */
    private volatile long inDrops;

    /**
     * The collisions value.
     */
    private volatile long collisions;

    /**
     * The interface speed in bits per second.
     */
    private volatile long speed;

    /**
     * The timeStamp value.
     */
    private volatile long timeStamp;

    /**
     * Constructs a new {@code BsdNetworkIF} object.
     *
     * @param netint The {@link NetworkInterface} object.
     * @throws InstantiationException If the network interface cannot be properly initialized.
     */
    public BsdNetworkIF(NetworkInterface netint) throws InstantiationException {
        this(netint, null);
    }

    /**
     * Initializes an interface from a listing snapshot, falling back to a per-interface read.
     *
     * @param netint   the network interface
     * @param snapshot the shared listing output, or {@code null}
     * @throws InstantiationException if the interface cannot be initialized
     */
    private BsdNetworkIF(NetworkInterface netint, Snapshot snapshot) throws InstantiationException {
        super(netint);
        String name = getName();
        if (snapshot == null || !snapshot.ifconfig().containsKey(name)
                || !applyStats(snapshot.stats(name), snapshot.ifconfig().get(name), snapshot.timeStamp())) {
            updateAttributes();
        }
    }

    /**
     * Gets all network interfaces on this machine.
     *
     * @param includeLocalInterfaces include local interfaces in the result
     * @return A list of {@link NetworkIF} objects representing the interfaces
     */
    public static List<NetworkIF> getNetworks(boolean includeLocalInterfaces) {
        List<String> bytes = Executor.runNative("netstat -bni");
        List<String> packets = !bytes.isEmpty() && bytes.getFirst().contains("Ipkts") ? List.of()
                : Executor.runNative("netstat -ni");
        Map<String, List<String>> ifconfig = parseIfconfigAll(Executor.runNative("/sbin/ifconfig -a"));
        Snapshot snapshot = new Snapshot(parseNetstatAll(bytes), nameWidth(bytes), parseNetstatAll(packets),
                nameWidth(packets), ifconfig, System.currentTimeMillis());
        return getNetworks(includeLocalInterfaces, netint -> new BsdNetworkIF(netint, snapshot));
    }

    /**
     * Returns the bytes recv.
     *
     * @return the get bytes recv result
     */
    @Override
    public long getBytesRecv() {
        return this.bytesRecv;
    }

    /**
     * Returns the bytes sent.
     *
     * @return the get bytes sent result
     */
    @Override
    public long getBytesSent() {
        return this.bytesSent;
    }

    /**
     * Returns the packets recv.
     *
     * @return the get packets recv result
     */
    @Override
    public long getPacketsRecv() {
        return this.packetsRecv;
    }

    /**
     * Returns the packets sent.
     *
     * @return the get packets sent result
     */
    @Override
    public long getPacketsSent() {
        return this.packetsSent;
    }

    /**
     * Returns the in errors.
     *
     * @return the get in errors result
     */
    @Override
    public long getInErrors() {
        return this.inErrors;
    }

    /**
     * Returns the out errors.
     *
     * @return the get out errors result
     */
    @Override
    public long getOutErrors() {
        return this.outErrors;
    }

    /**
     * Returns the in drops.
     *
     * @return the get in drops result
     */
    @Override
    public long getInDrops() {
        return this.inDrops;
    }

    /**
     * Returns the collisions.
     *
     * @return the get collisions result
     */
    @Override
    public long getCollisions() {
        return this.collisions;
    }

    /**
     * Returns the speed.
     *
     * @return the get speed result
     */
    @Override
    public long getSpeed() {
        return this.speed;
    }

    /**
     * Returns the time stamp.
     *
     * @return the get time stamp result
     */
    @Override
    public long getTimeStamp() {
        return this.timeStamp;
    }

    /**
     * Updates the attributes.
     *
     * @return the update attributes result
     */
    @Override
    public synchronized boolean updateAttributes() {
        Map<String, Long> stats = parseNetstat(Executor.runNative("netstat -bnI " + getName()));
        this.timeStamp = System.currentTimeMillis();
        if (!stats.containsKey("Ibytes")) {
            return false;
        }
        if (!stats.containsKey("Ipkts")) {
            stats.putAll(parseNetstat(Executor.runNative("netstat -nI " + getName())));
        }
        return applyStats(stats, Executor.runNative("/sbin/ifconfig " + getName()), this.timeStamp);
    }

    /**
     * Applies counters and link information from the same listing.
     *
     * @param stats     the counters keyed by heading
     * @param ifconfig  the interface's configuration lines
     * @param sampledAt the time of the netstat read
     * @return whether byte counters were available
     */
    private boolean applyStats(Map<String, Long> stats, List<String> ifconfig, long sampledAt) {
        if (!stats.containsKey("Ibytes")) {
            return false;
        }
        this.timeStamp = sampledAt;
        this.bytesRecv = stats.getOrDefault("Ibytes", 0L);
        this.bytesSent = stats.getOrDefault("Obytes", 0L);
        this.packetsRecv = stats.getOrDefault("Ipkts", 0L);
        this.packetsSent = stats.getOrDefault("Opkts", 0L);
        this.inErrors = stats.getOrDefault("Ierrs", stats.getOrDefault("Ifail", 0L));
        this.outErrors = stats.getOrDefault("Oerrs", stats.getOrDefault("Ofail", 0L));
        this.collisions = stats.getOrDefault("Coll", stats.getOrDefault("Colls", 0L));
        this.inDrops = stats.getOrDefault("Idrop", 0L);
        this.speed = parseMediaSpeed(ifconfig);
        this.ifOperStatus = parseOperStatus(ifconfig);
        this.ifAlias = ifconfig.stream().map(String::trim).filter(line -> line.startsWith("description:"))
                .map(line -> line.substring("description:".length()).trim()).findFirst().orElse(Normal.EMPTY);
        return true;
    }

    /**
     * Interprets the administrative flags and media state printed by BSD ifconfig.
     *
     * @param lines the interface output
     * @return the operational status, or unknown if it cannot be determined
     */
    static IfOperStatus parseOperStatus(List<String> lines) {
        if (lines.isEmpty()) {
            return IfOperStatus.UNKNOWN;
        }
        String first = lines.get(Normal._0);
        int open = first.indexOf(Symbol.C_LT);
        int close = first.indexOf(Symbol.C_GT, open + Normal._1);
        if (open < Normal._0 || close < Normal._0) {
            return IfOperStatus.UNKNOWN;
        }
        List<String> flags = Arrays.asList(first.substring(open + Normal._1, close).split(Symbol.COMMA));
        if (!flags.contains("UP")) {
            return IfOperStatus.DOWN;
        }
        for (String line : lines) {
            String value = line.trim();
            if (value.startsWith("status:")) {
                String status = value.substring("status:".length()).trim();
                if (status.startsWith("no ")) {
                    return IfOperStatus.DOWN;
                }
                return switch (status) {
                    case "active", "associated", "running", "inserted", "master", "half-duplex", "full-duplex" -> IfOperStatus.UP;
                    case "down" -> IfOperStatus.DOWN;
                    case "backup" -> IfOperStatus.DORMANT;
                    default -> IfOperStatus.UNKNOWN;
                };
            }
        }
        return flags.contains("RUNNING") ? IfOperStatus.UP : IfOperStatus.DOWN;
    }

    /**
     * Parses the active link speed from BSD {@code ifconfig} output.
     *
     * @param lines the lines emitted by {@code ifconfig <interface>}
     * @return the link speed in bits per second, or {@code 0} if unavailable
     */
    static long parseMediaSpeed(List<String> lines) {
        long parsedSpeed = 0L;
        for (String line : lines) {
            String value = line.trim();
            if (value.startsWith("status: no ")) {
                return 0L;
            }
            if (parsedSpeed == 0L && value.startsWith("media:")) {
                parsedSpeed = parseMediaRate(value);
            }
        }
        return parsedSpeed;
    }

    /**
     * Parses one BSD media description.
     *
     * @param mediaLine the media description
     * @return the media speed in bits per second, or {@code 0}
     */
    private static long parseMediaRate(String mediaLine) {
        String media = mediaLine;
        int open = media.indexOf(Symbol.C_PARENTHESE_LEFT);
        int close = media.lastIndexOf(Symbol.C_PARENTHESE_RIGHT);
        if (open >= 0 && close > open) {
            media = media.substring(open + 1, close);
        }
        Matcher matcher = MEDIA_SPEED.matcher(media);
        if (matcher.find()) {
            double rate = Parsing.parseDoubleOrDefault(matcher.group(1), 0D);
            return (long) (rate * ("G".equalsIgnoreCase(matcher.group(2)) ? 1_000_000_000L : 1_000_000L));
        }
        return 0L;
    }

    /**
     * Parses a link-level row from BSD {@code netstat -I} output by matching values to column headings.
     *
     * @param lines the command output
     * @return the counter values keyed by heading
     */
    static Map<String, Long> parseNetstat(List<String> lines) {
        Map<String, Long> stats = new HashMap<>();
        if (lines.size() < 2) {
            return stats;
        }
        String[] header = Pattern.SPACES_PATTERN.split(lines.get(0).trim());
        String[] row = Pattern.SPACES_PATTERN.split(lines.get(1).trim());
        parseRow(header, row, stats);
        return stats;
    }

    /**
     * Reads counters from the end of a netstat row, where an empty Address column cannot shift them.
     *
     * @param header the headings
     * @param row    the row values
     * @param stats  the destination counters
     */
    private static void parseRow(String[] header, String[] row, Map<String, Long> stats) {
        int firstCounter = Arrays.asList(header).indexOf("Address") + 1;
        int counters = header.length - firstCounter;
        if (firstCounter == 0 || row.length <= counters) {
            return;
        }
        for (int index = 0; index < counters; index++) {
            stats.put(
                    header[firstCounter + index],
                    Parsing.parseUnsignedLongOrDefault(row[row.length - counters + index], 0L));
        }
    }

    /**
     * Parses link-level counters, omitting ambiguous repeated names.
     *
     * @param lines the netstat listing
     * @return counters indexed by the printed interface name
     */
    static Map<String, Map<String, Long>> parseNetstatAll(List<String> lines) {
        Map<String, Map<String, Long>> rows = new HashMap<>();
        Set<String> repeated = new HashSet<>();
        if (lines.isEmpty()) {
            return rows;
        }
        String[] header = Pattern.SPACES_PATTERN.split(lines.getFirst().trim());
        int network = Arrays.asList(header).indexOf("Network");
        for (String line : lines.subList(Normal._1, lines.size())) {
            String[] row = Pattern.SPACES_PATTERN.split(line.trim());
            if (network < Normal._0 || row.length <= network || !row[network].startsWith("<Link")) {
                continue;
            }
            String name = row[Normal._0];
            if (name.endsWith(Symbol.STAR)) {
                name = name.substring(Normal._0, name.length() - Normal._1);
            }
            Map<String, Long> stats = new HashMap<>();
            parseRow(header, row, stats);
            if (rows.put(name, stats) != null) {
                repeated.add(name);
            }
        }
        rows.keySet().removeAll(repeated);
        return rows;
    }

    /**
     * Finds the width of netstat's Name column.
     *
     * @param lines the netstat listing
     * @return the column width or {@code -1} if unknown
     */
    private static int nameWidth(List<String> lines) {
        return lines.isEmpty() || !lines.getFirst().startsWith("Name") ? Normal.__1 : lines.getFirst().indexOf(" Mtu");
    }

    /**
     * Splits the ifconfig listing into individual interface blocks.
     *
     * @param lines the ifconfig listing
     * @return configuration lines indexed by the full interface name
     */
    static Map<String, List<String>> parseIfconfigAll(List<String> lines) {
        Map<String, List<String>> blocks = new HashMap<>();
        List<String> current = null;
        for (String line : lines) {
            if (!line.isEmpty() && !Character.isWhitespace(line.charAt(Normal._0))) {
                int colon = line.indexOf(Symbol.C_COLON);
                current = colon > Normal._0 ? new ArrayList<>() : null;
                if (current != null) {
                    blocks.put(line.substring(Normal._0, colon), current);
                }
            }
            if (current != null) {
                current.add(line);
            }
        }
        return blocks;
    }

    /**
     * The shared network samples for one interface listing.
     *
     * @param bytes        the byte counters
     * @param bytesWidth   the Name column width of the byte listing
     * @param packets      the packet counters
     * @param packetsWidth the Name column width of the packet listing
     * @param ifconfig     the configuration blocks
     * @param timeStamp    the capture time
     */
    private record Snapshot(Map<String, Map<String, Long>> bytes, int bytesWidth,
            Map<String, Map<String, Long>> packets, int packetsWidth, Map<String, List<String>> ifconfig,
            long timeStamp) {

        /**
         * Merges both counter groups when they safely identify the same interface.
         *
         * @param name the full interface name
         * @return the available counters, or an empty map to request the per-interface fallback
         */
        Map<String, Long> stats(String name) {
            Map<String, Long> stats = new HashMap<>(row(bytes, bytesWidth, name));
            if (!stats.isEmpty() && !stats.containsKey("Ipkts")) {
                Map<String, Long> packetStats = row(packets, packetsWidth, name);
                if (packetStats.isEmpty()) {
                    return Map.of();
                }
                stats.putAll(packetStats);
            }
            return stats;
        }

        /**
         * Looks up a row, accepting a truncated name only when it is unambiguous.
         *
         * @param rows  the counters by printed name
         * @param width the width of the Name column
         * @param name  the full interface name
         * @return the matching counters
         */
        private Map<String, Long> row(Map<String, Map<String, Long>> rows, int width, String name) {
            if (width <= Normal._0 || name.length() < width) {
                return rows.getOrDefault(name, Map.of());
            }
            String prefix = name.substring(Normal._0, width);
            return ifconfig.keySet().stream().filter(candidate -> candidate.startsWith(prefix)).limit(Normal._2)
                    .count() == Normal._1 ? rows.getOrDefault(prefix, Map.of()) : Map.of();
        }

    }

}
