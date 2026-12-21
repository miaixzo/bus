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
import java.net.NetworkInterface;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.sun.jna.platform.linux.Udev;
import com.sun.jna.platform.linux.Udev.UdevContext;
import com.sun.jna.platform.linux.Udev.UdevDevice;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.NetworkIF;
import org.miaixz.bus.health.builtin.hardware.common.AbstractNetworkIF;
import org.miaixz.bus.health.linux.ProcPath;
import org.miaixz.bus.health.linux.SysPath;
import org.miaixz.bus.health.linux.UdevData;
import org.miaixz.bus.health.linux.software.LinuxOperatingSystem;

/**
 * LinuxNetworks class.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class LinuxNetworkIF extends AbstractNetworkIF {

    /**
     * The ifType value.
     */
    private volatile int ifType;

    /**
     * The connectorPresent value.
     */
    private volatile boolean connectorPresent;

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
     * The speed value.
     */
    private volatile long speed;

    /**
     * The timeStamp value.
     */
    private volatile long timeStamp;

    /**
     * The ifAlias value.
     */
    private volatile String ifAlias = Normal.EMPTY;

    /**
     * The ifOperStatus value.
     */
    private volatile NetworkIF.IfOperStatus ifOperStatus = NetworkIF.IfOperStatus.UNKNOWN;

    /**
     * Creates a new LinuxNetworkIF instance.
     *
     * @param netint the netint
     * @throws InstantiationException if the instantiation exception condition occurs
     */
    public LinuxNetworkIF(NetworkInterface netint) throws InstantiationException {
        this(netint, queryProcNetDev());
    }

    /**
     * Creates an interface from counters collected for the entire network list.
     *
     * @param netint   the network interface
     * @param snapshot the shared counter snapshot
     * @throws InstantiationException if the interface cannot be instantiated
     */
    private LinuxNetworkIF(NetworkInterface netint, ProcNetDev snapshot) throws InstantiationException {
        super(netint, queryIfModel(netint));
        updateAttributes(snapshot);
    }

    /**
     * Queries the if model.
     *
     * @param netint the netint
     * @return the query if model result
     */
    private static String queryIfModel(NetworkInterface netint) {
        String name = netint.getName();
        if (!LinuxOperatingSystem.HAS_UDEV) {
            return queryIfModelFromUdevData(name);
        }
        UdevContext udev = Udev.INSTANCE.udev_new();
        if (udev != null) {
            try {
                UdevDevice device = udev.deviceNewFromSyspath(SysPath.NET + name);
                if (device != null) {
                    try {
                        String devVendor = device.getPropertyValue("ID_VENDOR_FROM_DATABASE");
                        String devModel = device.getPropertyValue("ID_MODEL_FROM_DATABASE");
                        return formatModel(devVendor, devModel, name);
                    } finally {
                        device.unref();
                    }
                }
            } finally {
                udev.unref();
            }
        }
        return name;
    }

    /**
     * Queries the interface model from the udev database.
     *
     * @param name the name
     * @return the interface model or the interface name when unavailable
     */
    private static String queryIfModelFromUdevData(String name) {
        int ifindex = Parsing.parseIntOrDefault(Builder.getStringFromFile(SysPath.NET + name + "/ifindex").trim(), 0);
        Map<String, String> properties = UdevData.queryNetworkInterface(ifindex);
        return formatModel(properties.get("ID_VENDOR_FROM_DATABASE"), properties.get("ID_MODEL_FROM_DATABASE"), name);
    }

    /**
     * Formats a vendor and model pair into a display string.
     *
     * @param vendor   the vendor name
     * @param model    the model name
     * @param fallback the fallback value
     * @return the formatted model string
     */
    private static String formatModel(String vendor, String model, String fallback) {
        if (!StringKit.isBlank(model)) {
            if (!StringKit.isBlank(vendor)) {
                return vendor + Symbol.SPACE + model;
            }
            return model;
        }
        return fallback;
    }

    /**
     * Gets network interfaces on this machine
     *
     * @param includeLocalInterfaces include local interfaces in the result
     * @return A list of {@link NetworkIF} objects representing the interfaces
     */
    public static List<NetworkIF> getNetworks(boolean includeLocalInterfaces) {
        ProcNetDev snapshot = queryProcNetDev();
        return getNetworks(includeLocalInterfaces, netint -> new LinuxNetworkIF(netint, snapshot));
    }

    /**
     * Parses the if oper status.
     *
     * @param operState the oper state
     * @return the parse if oper status result
     */
    private static NetworkIF.IfOperStatus parseIfOperStatus(String operState) {
        switch (operState) {
            case "up":
                return NetworkIF.IfOperStatus.UP;

            case "down":
                return NetworkIF.IfOperStatus.DOWN;

            case "testing":
                return NetworkIF.IfOperStatus.TESTING;

            case "dormant":
                return NetworkIF.IfOperStatus.DORMANT;

            case "notpresent":
                return NetworkIF.IfOperStatus.NOT_PRESENT;

            case "lowerlayerdown":
                return NetworkIF.IfOperStatus.LOWER_LAYER_DOWN;

            case "unknown":
            default:
                return NetworkIF.IfOperStatus.UNKNOWN;
        }
    }

    /**
     * Returns the if type.
     *
     * @return the get if type result
     */
    @Override
    public int getIfType() {
        return this.ifType;
    }

    /**
     * Returns whether the connector present condition is true.
     *
     * @return the is connector present result
     */
    @Override
    public boolean isConnectorPresent() {
        return this.connectorPresent;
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
     * Returns the if alias.
     *
     * @return the get if alias result
     */
    @Override
    public String getIfAlias() {
        return ifAlias;
    }

    /**
     * Returns the if oper status.
     *
     * @return the get if oper status result
     */
    @Override
    public NetworkIF.IfOperStatus getIfOperStatus() {
        return ifOperStatus;
    }

    /**
     * Updates the attributes.
     *
     * @return the update attributes result
     */
    @Override
    public synchronized boolean updateAttributes() {
        return updateAttributes(queryProcNetDev());
    }

    /**
     * Updates the interface from the supplied procfs snapshot when available.
     *
     * @param snapshot the shared counter snapshot
     * @return whether the interface is available
     */
    private boolean updateAttributes(ProcNetDev snapshot) {
        String name = SysPath.NET + getName();
        try {
            File ifDir = new File(name + "/statistics");
            if (!ifDir.isDirectory()) {
                return false;
            }
        } catch (SecurityException e) {
            return false;
        }

        this.ifType = Builder.getIntFromFile(name + "/type");
        this.connectorPresent = Builder.getIntFromFile(name + "/carrier") > 0;
        long[] counters = snapshot.counters().get(getName());
        if (counters != null) {
            this.timeStamp = snapshot.timeStamp();
            this.bytesRecv = counters[Normal._0];
            this.packetsRecv = counters[Normal._1];
            this.inErrors = counters[Normal._2];
            this.bytesSent = counters[Normal._8];
            this.packetsSent = counters[Normal._9];
            this.outErrors = counters[Normal._10];
            this.collisions = counters[Normal._13];
        } else {
            this.timeStamp = System.currentTimeMillis();
            this.bytesSent = Builder.getUnsignedLongFromFile(name + "/statistics/tx_bytes");
            this.bytesRecv = Builder.getUnsignedLongFromFile(name + "/statistics/rx_bytes");
            this.packetsSent = Builder.getUnsignedLongFromFile(name + "/statistics/tx_packets");
            this.packetsRecv = Builder.getUnsignedLongFromFile(name + "/statistics/rx_packets");
            this.outErrors = Builder.getUnsignedLongFromFile(name + "/statistics/tx_errors");
            this.inErrors = Builder.getUnsignedLongFromFile(name + "/statistics/rx_errors");
            this.collisions = Builder.getUnsignedLongFromFile(name + "/statistics/collisions");
        }
        // Procfs includes missed packets in its drop count; sysfs exposes drops alone.
        this.inDrops = Builder.getUnsignedLongFromFile(name + "/statistics/rx_dropped");
        long speedMbps = Builder.getUnsignedLongFromFile(name + "/speed");
        // speed may be -1 from file.
        this.speed = speedMbps < 0 ? 0 : speedMbps * 1000000L;
        this.ifAlias = Builder.getStringFromFile(name + "/ifalias");
        this.ifOperStatus = parseIfOperStatus(Builder.getStringFromFile(name + "/operstate"));

        return true;
    }

    /**
     * Reads counters for every interface from the current network namespace.
     *
     * @return a timestamped snapshot
     */
    private static ProcNetDev queryProcNetDev() {
        return new ProcNetDev(System.currentTimeMillis(), parseProcNetDev(Builder.readFile(ProcPath.NET_DEV, false)));
    }

    /**
     * Parses the receive and transmit counters in procfs field order.
     *
     * @param lines the contents of proc net dev
     * @return counters keyed by interface name
     */
    static Map<String, long[]> parseProcNetDev(List<String> lines) {
        Map<String, long[]> result = new HashMap<>();
        for (String line : lines) {
            int colon = line.indexOf(Symbol.C_COLON);
            if (colon <= Normal._0) {
                continue;
            }
            String[] fields = line.substring(colon + Normal._1).trim().split("\\s+");
            if (fields.length >= Normal._16) {
                long[] counters = new long[Normal._16];
                for (int i = Normal._0; i < counters.length; i++) {
                    counters[i] = Parsing.parseUnsignedLongOrDefault(fields[i], Normal._0);
                }
                result.put(line.substring(Normal._0, colon).trim(), counters);
            }
        }
        return result;
    }

    /**
     * A snapshot of all interfaces' network counters.
     *
     * @param timeStamp the time of the read in milliseconds
     * @param counters  the data keyed by interface name
     */
    private record ProcNetDev(long timeStamp, Map<String, long[]> counters) {
    }

}
