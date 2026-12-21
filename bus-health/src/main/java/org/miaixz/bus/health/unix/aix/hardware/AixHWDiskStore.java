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
package org.miaixz.bus.health.unix.aix.hardware;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.sun.jna.Native;
import com.sun.jna.platform.unix.aix.Perfstat.perfstat_disk_t;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.health.builtin.hardware.HWDiskStore;
import org.miaixz.bus.health.builtin.hardware.HWPartition;
import org.miaixz.bus.health.builtin.hardware.common.AbstractHWDiskStore;
import org.miaixz.bus.health.builtin.hardware.common.DiskInfoCache;
import org.miaixz.bus.health.unix.aix.driver.Ls;
import org.miaixz.bus.health.unix.aix.driver.Lscfg;
import org.miaixz.bus.health.unix.aix.driver.Lspv;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatBuffer.DiskRow;

/**
 * AIX hard disk implementation.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class AixHWDiskStore extends AbstractHWDiskStore {

    /**
     * Cached disk identity and partition information.
     */
    private static final DiskInfoCache<DiskInfo> DISK_INFO = new DiskInfoCache<>(DiskInfo::complete);

    /**
     * Static details for a disk.
     *
     * @param model      the device model
     * @param serial     the device serial
     * @param partitions the device partitions
     * @param complete   whether the device details could be read
     */
    private record DiskInfo(String model, String serial, List<HWPartition> partitions, boolean complete) {
    }

    /**
     * The diskStats value.
     */
    private final SupplierX<List<DiskRow>> diskStats;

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
     * Creates a new AixHWDiskStore instance.
     *
     * @param name      the name
     * @param model     the model
     * @param serial    the serial
     * @param size      the size
     * @param diskStats the disk stats
     */
    public AixHWDiskStore(String name, String model, String serial, long size, SupplierX<perfstat_disk_t[]> diskStats) {
        this(name, model, serial, () -> convert(diskStats.get()), size);
    }

    /**
     * Creates a disk store using selectively decoded counters.
     *
     * @param name      the device name
     * @param model     the device model
     * @param serial    the device serial
     * @param diskStats the disk counters
     * @param size      the capacity in bytes
     */
    private AixHWDiskStore(String name, String model, String serial, SupplierX<List<DiskRow>> diskStats, long size) {
        super(name, model, serial, size);
        this.diskStats = diskStats;
    }

    /**
     * Gets the disks on this machine
     *
     * @param diskStats Memoized supplier of disk statistics
     * @return a list of {@link HWDiskStore} objects representing the disks
     */
    public static List<HWDiskStore> getDisks(SupplierX<perfstat_disk_t[]> diskStats) {
        return getDisksFromRows(() -> convert(diskStats.get()));
    }

    /**
     * Builds the disk stores from the native counters read for the current device set.
     *
     * @param diskStats the decoded disk counters
     * @return the disk stores
     */
    static List<HWDiskStore> getDisksFromRows(SupplierX<List<DiskRow>> diskStats) {
        List<DiskRow> disks = diskStats.get();
        Set<String> names = disks.stream().map(DiskRow::name).collect(Collectors.toSet());
        Map<String, DiskInfo> details = DISK_INFO.get(names, ignored -> queryDiskInfo(disks));
        List<AixHWDiskStore> storeList = new ArrayList<>();
        for (DiskRow disk : disks) {
            String storeName = disk.name();
            DiskInfo info = details.get(storeName);
            AixHWDiskStore store = new AixHWDiskStore(storeName, info.model(), info.serial(), diskStats,
                    disk.size() << Normal._20);
            store.partitionList = info.partitions();
            store.updateAttributes();
            storeList.add(store);
        }
        return storeList.stream().sorted(
                Comparator.comparingInt(
                        s -> s.getPartitions().isEmpty() ? Integer.MAX_VALUE : s.getPartitions().get(0).getMajor()))
                .collect(Collectors.toList());
    }

    /**
     * Reads slow disk details once for this set of devices.
     *
     * @param disks the current native disk list
     * @return static disk details, keyed by name
     */
    private static Map<String, DiskInfo> queryDiskInfo(List<DiskRow> disks) {
        Map<String, DiskInfo> result = new LinkedHashMap<>();
        if (disks.isEmpty()) {
            return result;
        }
        Map<String, Pair<Integer, Integer>> numbers = Ls.queryDeviceMajorMinor();
        for (DiskRow disk : disks) {
            String name = disk.name();
            List<String> lines = Lscfg.queryDevice(name);
            Pair<String, String> identity = Lscfg.parseModelSerial(lines, name);
            String model = identity.getLeft() == null ? disk.description() : identity.getLeft();
            String serial = identity.getRight() == null ? Normal.UNKNOWN : identity.getRight();
            result.put(
                    name,
                    new DiskInfo(model.isEmpty() ? Normal.UNKNOWN : model, serial,
                            Lspv.queryLogicalVolumes(name, numbers), !lines.isEmpty()));
        }
        return result;
    }

    /**
     * Adapts the records supplied through the existing JNA-based public API.
     *
     * @param disks the original native structure array
     * @return the disk counters consumed by the store
     */
    private static List<DiskRow> convert(perfstat_disk_t[] disks) {
        return Arrays.stream(disks)
                .map(
                        disk -> new DiskRow(Native.toString(disk.name), Native.toString(disk.description), disk.size,
                                disk.bsize, disk.xfers, disk.wblks, disk.rblks, disk.qdepth, disk.time))
                .toList();
    }

    /**
     * Creates the store.
     *
     * @param diskName  the disk name
     * @param model     the model
     * @param serial    the serial
     * @param size      the size
     * @param diskStats the disk stats
     * @param majMinMap the maj min map
     * @return the create store result
     */
    private static AixHWDiskStore createStore(
            String diskName,
            String model,
            String serial,
            long size,
            SupplierX<perfstat_disk_t[]> diskStats,
            Map<String, Pair<Integer, Integer>> majMinMap) {
        AixHWDiskStore store = new AixHWDiskStore(diskName, model.isEmpty() ? Normal.UNKNOWN : model, serial, size,
                diskStats);
        store.partitionList = Lspv.queryLogicalVolumes(diskName, majMinMap);
        store.updateAttributes();
        return store;
    }

    /**
     * Returns the reads.
     *
     * @return the get reads result
     */
    @Override
    public synchronized long getReads() {
        return reads;
    }

    /**
     * Returns the read bytes.
     *
     * @return the get read bytes result
     */
    @Override
    public synchronized long getReadBytes() {
        return readBytes;
    }

    /**
     * Returns the writes.
     *
     * @return the get writes result
     */
    @Override
    public synchronized long getWrites() {
        return writes;
    }

    /**
     * Returns the write bytes.
     *
     * @return the get write bytes result
     */
    @Override
    public synchronized long getWriteBytes() {
        return writeBytes;
    }

    /**
     * Returns the current queue length.
     *
     * @return the get current queue length result
     */
    @Override
    public synchronized long getCurrentQueueLength() {
        return currentQueueLength;
    }

    /**
     * Returns the transfer time.
     *
     * @return the get transfer time result
     */
    @Override
    public synchronized long getTransferTime() {
        return transferTime;
    }

    /**
     * Returns the time stamp.
     *
     * @return the get time stamp result
     */
    @Override
    public synchronized long getTimeStamp() {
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
        long now = System.currentTimeMillis();
        for (DiskRow stat : diskStats.get()) {
            String name = stat.name();
            if (name.equals(this.getName())) {
                // we only have total transfers so estimate read/write ratio from blocks
                long blks = stat.rblks() + stat.wblks();
                if (blks == 0L) {
                    this.reads = stat.xfers();
                    this.writes = 0L;
                } else {
                    long approximateReads = Math.round(stat.xfers() * stat.rblks() / (double) blks);
                    long approximateWrites = stat.xfers() - approximateReads;
                    // Enforce monotonic increase
                    if (approximateReads > this.reads) {
                        this.reads = approximateReads;
                    }
                    if (approximateWrites > this.writes) {
                        this.writes = approximateWrites;
                    }
                }
                this.readBytes = stat.rblks() * stat.bsize();
                this.writeBytes = stat.wblks() * stat.bsize();
                this.currentQueueLength = stat.qdepth();
                this.transferTime = stat.time();
                this.timeStamp = now;
                return true;
            }
        }
        return false;
    }

}
