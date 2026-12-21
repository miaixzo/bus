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
package org.miaixz.bus.health.unix.solaris.hardware;

import java.util.*;
import java.util.Map.Entry;
import java.util.stream.Collectors;

import com.sun.jna.platform.unix.solaris.LibKstat.Kstat;
import com.sun.jna.platform.unix.solaris.LibKstat.KstatIO;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Tuple;
import org.miaixz.bus.health.builtin.hardware.HWDiskStore;
import org.miaixz.bus.health.builtin.hardware.HWPartition;
import org.miaixz.bus.health.builtin.hardware.common.AbstractHWDiskStore;
import org.miaixz.bus.health.builtin.hardware.common.DiskInfoCache;
import org.miaixz.bus.health.unix.solaris.KstatKit;
import org.miaixz.bus.health.unix.solaris.KstatKit.KstatChain;
import org.miaixz.bus.health.unix.solaris.driver.disk.Iostat;
import org.miaixz.bus.health.unix.solaris.driver.disk.Lshal;
import org.miaixz.bus.health.unix.solaris.driver.disk.Prtvtoc;
import org.miaixz.bus.health.unix.solaris.software.SolarisOperatingSystem;

/**
 * Solaris hard disk implementation.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class SolarisHWDiskStore extends AbstractHWDiskStore {

    /**
     * Cached disk metadata, invalidated when the attached disk set changes.
     */
    private static final DiskInfoCache<DiskInfo> DISK_INFO = new DiskInfoCache<>(info -> true);

    /**
     * Static details of a disk.
     *
     * @param model      the device model
     * @param serial     the device serial number
     * @param size       the device capacity in bytes
     * @param partitions the device partitions
     */
    private record DiskInfo(String model, String serial, long size, List<HWPartition> partitions) {
    }

    /**
     * The reads value.
     */
    private long reads = 0L;

    /**
     * The readBytes value.
     */
    private long readBytes = 0L;

    /**
     * The writes value.
     */
    private long writes = 0L;

    /**
     * The writeBytes value.
     */
    private long writeBytes = 0L;

    /**
     * The currentQueueLength value.
     */
    private long currentQueueLength = 0L;

    /**
     * The transferTime value.
     */
    private long transferTime = 0L;

    /**
     * The timeStamp value.
     */
    private long timeStamp = 0L;

    /**
     * The partitionList value.
     */
    private List<HWPartition> partitionList;

    /**
     * Creates a new SolarisHWDiskStore instance.
     *
     * @param name   the name
     * @param model  the model
     * @param serial the serial
     * @param size   the size
     */
    public SolarisHWDiskStore(String name, String model, String serial, long size) {
        super(name, model, serial, size);
    }

    /**
     * Gets the disks on this machine
     *
     * @return a list of {@link HWDiskStore} objects representing the disks
     */
    public static List<HWDiskStore> getDisks() {
        // Create map to correlate disk name with block device mount point for
        // later use in partition info
        List<String> disks = Iostat.queryDiskList();
        Map<String, DiskInfo> details = DISK_INFO.get(Iostat.parseDiskNames(disks), names -> queryDiskInfo(disks));
        List<HWDiskStore> stores = new ArrayList<>();
        details.forEach((name, info) -> {
            SolarisHWDiskStore store = new SolarisHWDiskStore(name, info.model(), info.serial(), info.size());
            store.partitionList = info.partitions();
            store.updateAttributes();
            stores.add(store);
        });
        return stores;
    }

    /**
     * Reads the model, serial, capacity and partition details of the listed disks.
     *
     * @param disks the current iostat disk listing
     * @return the disk details keyed by name
     */
    private static Map<String, DiskInfo> queryDiskInfo(List<String> disks) {
        Map<String, String> deviceMap = Iostat.queryPartitionToMountMap(disks);

        // Create map to correlate disk name with block device mount point for
        // later use in partition info. Run lshal, if available, to get block device
        // major (we'll use partition # for minor)
        Map<String, Integer> majorMap = Lshal.queryDiskToMajorMap();

        // Create map of model, vendor, product, serial, size
        // We'll use Model if available, otherwise Vendor+Product
        Map<String, Tuple> deviceStringMap = Iostat.queryDeviceStrings(deviceMap.keySet());

        Map<String, DiskInfo> details = new LinkedHashMap<>();
        for (Entry<String, Tuple> entry : deviceStringMap.entrySet()) {
            String storeName = entry.getKey();
            Tuple val = entry.getValue();
            String model = val.get(Normal._0);
            if (model.isEmpty()) {
                model = (val.get(Normal._1) + Symbol.SPACE + val.get(Normal._2)).trim();
            }
            List<HWPartition> partitions = Prtvtoc
                    .queryPartitions(
                            deviceMap.getOrDefault(storeName, Normal.EMPTY),
                            majorMap.getOrDefault(storeName, Normal._0))
                    .stream().sorted(Comparator.comparing(HWPartition::getName)).toList();
            details.put(storeName, new DiskInfo(model, val.get(Normal._3), val.get(Normal._4), partitions));
        }

        return details;
    }

    /**
     * Creates the store.
     *
     * @param diskName the disk name
     * @param model    the model
     * @param vendor   the vendor
     * @param product  the product
     * @param serial   the serial
     * @param size     the size
     * @param mount    the mount
     * @param major    the major
     * @return the create store result
     */
    private static SolarisHWDiskStore createStore(
            String diskName,
            String model,
            String vendor,
            String product,
            String serial,
            long size,
            String mount,
            int major) {
        SolarisHWDiskStore store = new SolarisHWDiskStore(diskName,
                model.isEmpty() ? (vendor + Symbol.SPACE + product).trim() : model, serial, size);
        store.partitionList = Collections.unmodifiableList(
                Prtvtoc.queryPartitions(mount, major).stream().sorted(Comparator.comparing(HWPartition::getName))
                        .collect(Collectors.toList()));
        store.updateAttributes();
        return store;
    }

    /**
     * Returns the reads.
     *
     * @return the get reads result
     */
    @Override
    public long getReads() {
        return reads;
    }

    /**
     * Returns the read bytes.
     *
     * @return the get read bytes result
     */
    @Override
    public long getReadBytes() {
        return readBytes;
    }

    /**
     * Returns the writes.
     *
     * @return the get writes result
     */
    @Override
    public long getWrites() {
        return writes;
    }

    /**
     * Returns the write bytes.
     *
     * @return the get write bytes result
     */
    @Override
    public long getWriteBytes() {
        return writeBytes;
    }

    /**
     * Returns the current queue length.
     *
     * @return the get current queue length result
     */
    @Override
    public long getCurrentQueueLength() {
        return currentQueueLength;
    }

    /**
     * Returns the transfer time.
     *
     * @return the get transfer time result
     */
    @Override
    public long getTransferTime() {
        return transferTime;
    }

    /**
     * Returns the time stamp.
     *
     * @return the get time stamp result
     */
    @Override
    public long getTimeStamp() {
        return timeStamp;
    }

    /**
     * Returns the partitions.
     *
     * @return the get partitions result
     */
    @Override
    public List<HWPartition> getPartitions() {
        return this.partitionList;
    }

    /**
     * Updates the attributes.
     *
     * @return the update attributes result
     */
    @Override
    public synchronized boolean updateAttributes() {
        this.timeStamp = System.currentTimeMillis();
        if (SolarisOperatingSystem.HAS_KSTAT2) {
            // Use Kstat2 implementation
            return updateAttributes2();
        }
        try (KstatChain kc = KstatKit.openChain()) {
            Kstat ksp = kc.lookup(null, 0, getName());
            if (ksp != null && kc.read(ksp)) {
                KstatIO data = new KstatIO(ksp.ks_data);
                this.reads = data.reads;
                this.writes = data.writes;
                this.readBytes = data.nread;
                this.writeBytes = data.nwritten;
                this.currentQueueLength = (long) data.wcnt + data.rcnt;
                // rtime and snaptime are nanoseconds, convert to millis
                this.transferTime = data.rtime / 1_000_000L;
                this.timeStamp = ksp.ks_snaptime / 1_000_000L;
                return true;
            }
        }
        return false;
    }

    /**
     * Updates the attributes2.
     *
     * @return the update attributes2 result
     */
    private boolean updateAttributes2() {
        String fullName = getName();
        String alpha = fullName;
        String numeric = Normal.EMPTY;
        for (int c = 0; c < fullName.length(); c++) {
            if (fullName.charAt(c) >= Symbol.C_ZERO && fullName.charAt(c) <= Symbol.C_NINE) {
                alpha = fullName.substring(0, c);
                numeric = fullName.substring(c);
                break;
            }
        }
        // Try device style notation
        Object[] results = KstatKit.queryKstat2(
                "kstat:/disk/" + alpha + Symbol.SLASH + getName() + "/0",
                "reads",
                "writes",
                "nread",
                "nwritten",
                "wcnt",
                "rcnt",
                "rtime",
                "snaptime");
        // If failure try io notation
        if (results[results.length - 1] == null) {
            results = KstatKit.queryKstat2(
                    "kstat:/disk/" + alpha + Symbol.SLASH + numeric + "/io",
                    "reads",
                    "writes",
                    "nread",
                    "nwritten",
                    "wcnt",
                    "rcnt",
                    "rtime",
                    "snaptime");
        }
        if (results[results.length - 1] == null) {
            return false;
        }
        this.reads = results[0] == null ? 0L : (long) results[0];
        this.writes = results[1] == null ? 0L : (long) results[1];
        this.readBytes = results[2] == null ? 0L : (long) results[2];
        this.writeBytes = results[3] == null ? 0L : (long) results[3];
        this.currentQueueLength = results[4] == null ? 0L : (long) results[4];
        this.currentQueueLength += results[5] == null ? 0L : (long) results[5];
        // rtime and snaptime are nanoseconds, convert to millis
        this.transferTime = results[6] == null ? 0L : (long) results[6] / 1_000_000L;
        this.timeStamp = (long) results[7] / 1_000_000L;
        return true;
    }

}
