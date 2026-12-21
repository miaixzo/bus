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
package org.miaixz.bus.health.unix.freebsd.hardware;

import java.util.*;
import java.util.stream.Collectors;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.hardware.HWDiskStore;
import org.miaixz.bus.health.builtin.hardware.HWPartition;
import org.miaixz.bus.health.builtin.hardware.common.AbstractHWDiskStore;
import org.miaixz.bus.health.unix.freebsd.BsdSysctlKit;
import org.miaixz.bus.health.unix.freebsd.driver.disk.GeomDiskList;
import org.miaixz.bus.health.unix.freebsd.driver.disk.GeomPartList;

/**
 * FreeBSD hard disk implementation.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class FreeBsdHWDiskStore extends AbstractHWDiskStore {

    /**
     * Supplies the iostat output and its capture time.
     */
    private final SupplierX<Pair<Long, List<String>>> iostat;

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
     * Creates a new FreeBsdHWDiskStore instance.
     *
     * @param name   the name
     * @param model  the model
     * @param serial the serial
     * @param size   the size
     */
    public FreeBsdHWDiskStore(String name, String model, String serial, long size) {
        this(name, model, serial, size, Normal.UNKNOWN, () -> queryIostat("iostat -Ix " + name));
    }

    /**
     * Creates a disk store with a known media type.
     *
     * @param name   the device name
     * @param model  the device model
     * @param serial the serial number
     * @param size   the capacity in bytes
     * @param type   the media type
     * @param iostat the source of disk counters
     */
    private FreeBsdHWDiskStore(String name, String model, String serial, long size, String type,
            SupplierX<Pair<Long, List<String>>> iostat) {
        super(name, model, serial, size, type);
        this.iostat = iostat;
    }

    /**
     * Gets the disks on this machine
     *
     * @return a list of {@link HWDiskStore} objects representing the disks
     */
    public static List<HWDiskStore> getDisks() {
        // Result
        List<HWDiskStore> diskList = new ArrayList<>();

        // Get map of disk names to partitions
        Map<String, List<HWPartition>> partitionMap = GeomPartList.queryPartitions();

        // Get map of disk names to disk info
        Map<String, GeomDiskList.DiskDetails> diskInfoMap = GeomDiskList.queryDiskDetails();

        // Get list of disks from sysctl
        List<String> devices = Arrays
                .asList(Pattern.SPACES_PATTERN.split(BsdSysctlKit.sysctl("kern.disks", Normal.EMPTY)));

        // Run iostat -Ix to enumerate disks by name and get kb r/w
        SupplierX<Pair<Long, List<String>>> iostat = Memoizer
                .memoize(() -> queryIostat("iostat -Ix"), Memoizer.defaultExpiration());
        Pair<Long, List<String>> snapshot = iostat.get();
        for (String line : snapshot.getRight()) {
            String[] split = Pattern.SPACES_PATTERN.split(line);
            if (split.length > 6 && devices.contains(split[0])) {
                GeomDiskList.DiskDetails storeInfo = diskInfoMap.get(split[0]);
                FreeBsdHWDiskStore store = (storeInfo == null)
                        ? new FreeBsdHWDiskStore(split[0], Normal.UNKNOWN, Normal.UNKNOWN, 0L, Normal.UNKNOWN, iostat)
                        : new FreeBsdHWDiskStore(split[0], storeInfo.model(), storeInfo.serial(), storeInfo.size(),
                                storeInfo.type(), iostat);
                store.applyIostat(split, snapshot.getLeft());
                store.partitionList = Collections.unmodifiableList(
                        partitionMap.getOrDefault(split[0], Collections.emptyList()).stream()
                                .sorted(Comparator.comparing(HWPartition::getName)).collect(Collectors.toList()));
                diskList.add(store);
            }
        }
        return diskList;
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
        Pair<Long, List<String>> snapshot = iostat.get();
        for (String line : snapshot.getRight()) {
            String[] split = Pattern.SPACES_PATTERN.split(line);
            if (split.length < 7 || !split[0].equals(getName())) {
                continue;
            }
            applyIostat(split, snapshot.getLeft());
            return true;
        }
        return false;
    }

    /**
     * Runs iostat and records when the returned counters were captured.
     *
     * @param command the iostat command
     * @return the capture time and command output
     */
    private static Pair<Long, List<String>> queryIostat(String command) {
        List<String> lines = Executor.runNative(command);
        return Pair.of(System.currentTimeMillis(), lines);
    }

    /**
     * Updates the counters using a single iostat row.
     *
     * @param split     the columns of the iostat row
     * @param sampledAt the time of the iostat read
     */
    private void applyIostat(String[] split, long sampledAt) {
        this.reads = (long) Parsing.parseDoubleOrDefault(split[Normal._1], 0d);
        this.writes = (long) Parsing.parseDoubleOrDefault(split[Normal._2], 0d);
        // In KB
        this.readBytes = (long) (Parsing.parseDoubleOrDefault(split[Normal._3], 0d) * Normal.BYTES_PER_KB);
        this.writeBytes = (long) (Parsing.parseDoubleOrDefault(split[Normal._4], 0d) * Normal.BYTES_PER_KB);
        // # transactions
        this.currentQueueLength = Parsing.parseLongOrDefault(split[Normal._5], 0L);
        // In seconds, multiply for ms
        this.transferTime = (long) (Parsing.parseDoubleOrDefault(split[Normal._6], 0d) * Normal._1000);
        this.timeStamp = sampledAt;
    }

}
