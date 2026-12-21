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
package org.miaixz.bus.health.unix.solaris;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.unix.solaris.Kstat2;
import com.sun.jna.platform.unix.solaris.Kstat2.Kstat2Handle;
import com.sun.jna.platform.unix.solaris.Kstat2.Kstat2Map;
import com.sun.jna.platform.unix.solaris.Kstat2.Kstat2MatcherList;
import com.sun.jna.platform.unix.solaris.Kstat2StatusException;
import com.sun.jna.platform.unix.solaris.LibKstat;
import com.sun.jna.platform.unix.solaris.LibKstat.Kstat;
import com.sun.jna.platform.unix.solaris.LibKstat.KstatNamed;

import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.GuardedBy;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.xyz.ThreadKit;
import org.miaixz.bus.health.Formats;
import org.miaixz.bus.health.unix.shared.jna.SolarisLibKstat;
import org.miaixz.bus.health.unix.solaris.software.SolarisOperatingSystem;
import org.miaixz.bus.logger.Logger;

/**
 * Provides access to kstat information on Solaris
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class KstatKit {

    /**
     * The CHAIN constant.
     */
    private static final Lock CHAIN = new ReentrantLock();

    /**
     * Only one thread may access the chain at any time, so we wrap this object in the KstatChain class locked until the
     * lock is released on auto-close.
     */
    @GuardedBy("CHAIN")
    private static Pointer kstatCtl = null;

    /**
     * Maps a kstat2 glob to the chain ID and the numbered instances found in that chain.
     */
    @GuardedBy("CHAIN")
    private static final Map<String, Pair<Integer, int[]>> INSTANCES = new HashMap<>();

    /**
     * Creates a new KstatKit instance.
     */
    public KstatKit() {
        // No initialization required.
    }

    /**
     * Lock the Kstat chain for use by this object until it's closed.
     *
     * @return A locked copy of the chain. It should be unlocked/released when you are done with it with
     *         {@link KstatChain#close()}.
     * @throws IllegalStateException if {@link SolarisLibKstat#kstat_open} fails, in which case the lock is released
     *                               first
     */
    public static synchronized KstatChain openChain() {
        CHAIN.lock();
        if (kstatCtl == null) {
            Pointer ctl = SolarisLibKstat.INSTANCE.kstat_open();
            if (ctl == null) {
                CHAIN.unlock();
                throw new IllegalStateException("kstat_open returned NULL");
            }
            kstatCtl = ctl;
        }
        return new KstatChain(kstatCtl);
    }

    /**
     * Convenience method for {@link LibKstat#kstat_data_lookup} with String return values. Searches the kstat's data
     * section for the record with the specified name. This operation is valid only for kstat types which have named
     * data records. Currently, only the KSTAT_TYPE_NAMED and KSTAT_TYPE_TIMER kstats have named data records.
     *
     * @param ksp  The kstat to search
     * @param name The key for the name-value pair, or name of the timer as applicable
     * @return The value as a String.
     */
    public static String dataLookupString(Kstat ksp, String name) {
        if (ksp.ks_type != LibKstat.KSTAT_TYPE_NAMED && ksp.ks_type != LibKstat.KSTAT_TYPE_TIMER) {
            throw new IllegalArgumentException("Not a kstat_named or kstat_timer kstat.");
        }
        Pointer p = SolarisLibKstat.INSTANCE.kstat_data_lookup(ksp, name);
        if (p == null) {
            Logger.debug(false, "Health", "Failed to lookup kstat value for key {}", name);
            return Normal.EMPTY;
        }
        KstatNamed data = new KstatNamed(p);
        switch (data.data_type) {
            case LibKstat.KSTAT_DATA_CHAR:
                return Native.toString(data.value.charc, Charset.UTF_8);

            case LibKstat.KSTAT_DATA_INT32:
                return Integer.toString(data.value.i32);

            case LibKstat.KSTAT_DATA_UINT32:
                return Formats.toUnsignedString(data.value.ui32);

            case LibKstat.KSTAT_DATA_INT64:
                return Long.toString(data.value.i64);

            case LibKstat.KSTAT_DATA_UINT64:
                return Formats.toUnsignedString(data.value.ui64);

            case LibKstat.KSTAT_DATA_STRING:
                return data.value.str.addr.getString(0);

            default:
                Logger.error(false, "Health", "Unimplemented kstat data type {}", data.data_type);
                return Normal.EMPTY;
        }
    }

    /**
     * Convenience method for {@link LibKstat#kstat_data_lookup} with numeric return values. Searches the kstat's data
     * section for the record with the specified name. This operation is valid only for kstat types which have named
     * data records. Currently, only the KSTAT_TYPE_NAMED and KSTAT_TYPE_TIMER kstats have named data records.
     *
     * @param ksp  The kstat to search
     * @param name The key for the name-value pair, or name of the timer as applicable
     * @return The value as a long. If the data type is a character or string type, returns 0 and logs an error.
     */
    public static long dataLookupLong(Kstat ksp, String name) {
        if (ksp.ks_type != LibKstat.KSTAT_TYPE_NAMED && ksp.ks_type != LibKstat.KSTAT_TYPE_TIMER) {
            throw new IllegalArgumentException("Not a kstat_named or kstat_timer kstat.");
        }
        Pointer p = SolarisLibKstat.INSTANCE.kstat_data_lookup(ksp, name);
        if (p == null) {
            if (Logger.isDebugEnabled()) {
                Logger.debug(
                        false,
                        "Health",
                        "Failed lo lookup kstat value on {}:{}:{} for key {}",
                        Native.toString(ksp.ks_module, Charset.US_ASCII),
                        ksp.ks_instance,
                        Native.toString(ksp.ks_name, Charset.US_ASCII),
                        name);
            }
            return 0L;
        }
        KstatNamed data = new KstatNamed(p);
        switch (data.data_type) {
            case LibKstat.KSTAT_DATA_INT32:
                return data.value.i32;

            case LibKstat.KSTAT_DATA_UINT32:
                return Formats.getUnsignedInt(data.value.ui32);

            case LibKstat.KSTAT_DATA_INT64:
                return data.value.i64;

            case LibKstat.KSTAT_DATA_UINT64:
                return data.value.ui64;

            default:
                Logger.error(false, "Health", "Unimplemented or non-numeric kstat data type {}", data.data_type);
                return 0L;
        }
    }

    /**
     * Queries numbered kstat2 maps, reusing known instance IDs until the native chain changes.
     *
     * @param beforeStr The part of the string before the wildcard
     * @param afterStr  The part of the string after the wildcard
     * @param names     Names of data to query
     * @return A list of object arrays with the data corresponding to the names
     */
    public static List<Object[]> queryKstat2List(String beforeStr, String afterStr, String... names) {
        if (!SolarisOperatingSystem.HAS_KSTAT2) {
            throw new UnsupportedOperationException(
                    "Kstat2 requires Solaris 11.4+. Use SolarisOperatingSystem#HAS_KSTAT2 to test this.");
        }
        List<Object[]> results = new ArrayList<>();
        String glob = beforeStr + Symbol.STAR + afterStr;
        // Open the legacy chain before taking CHAIN to keep the lock order used by openChain().
        int chainId = currentChainId();
        Kstat2MatcherList matchers = new Kstat2MatcherList();
        KstatKit.CHAIN.lock();
        try {
            matchers.addMatcher(Kstat2.KSTAT2_M_GLOB, glob);
            Kstat2Handle handle = new Kstat2Handle(matchers);
            try {
                Pair<Integer, int[]> cached = INSTANCES.get(glob);
                if (chainId >= Normal._0 && cached != null && cached.getLeft() == chainId) {
                    for (int instance : cached.getRight()) {
                        Object[] result = lookupKstat2(handle, beforeStr + instance + afterStr, names);
                        if (result != null) {
                            results.add(result);
                        }
                    }
                } else {
                    List<Integer> found = new ArrayList<>();
                    int consecutiveMisses = Normal._0;
                    for (int instance = Normal._0; consecutiveMisses < Normal._256; instance++) {
                        Object[] result = lookupKstat2(handle, beforeStr + instance + afterStr, names);
                        if (result == null) {
                            consecutiveMisses++;
                        } else {
                            results.add(result);
                            found.add(instance);
                            consecutiveMisses = Normal._0;
                        }
                    }
                    if (chainId >= Normal._0 && !found.isEmpty()) {
                        INSTANCES.put(glob, Pair.of(chainId, found.stream().mapToInt(Integer::intValue).toArray()));
                    }
                }
            } finally {
                handle.close();
            }
        } catch (Kstat2StatusException e) {
            Logger.debug(
                    false,
                    "Health",
                    "Failed to initialize kstat2 handle for {}: {}",
                    glob,
                    e.getClass().getSimpleName());
        } finally {
            KstatKit.CHAIN.unlock();
            matchers.free();
        }
        return results;
    }

    /**
     * Returns the current native chain generation or {@code -1} when unavailable.
     *
     * @return the chain generation
     */
    private static int currentChainId() {
        try (KstatChain chain = openChain()) {
            return chain.chainId();
        } catch (IllegalStateException e) {
            Logger.debug(false, "Health", "Failed to open the kstat chain: {}", e.getMessage());
            return Normal.__1;
        }
    }

    /**
     * Reads a single kstat2 map without aborting a numbered scan on a missing instance.
     *
     * @param handle  the open kstat2 snapshot
     * @param mapName the map to look up
     * @param names   the values to read
     * @return the values, or {@code null} if the map could not be read
     */
    private static Object[] lookupKstat2(Kstat2Handle handle, String mapName, String... names) {
        try {
            Kstat2Map map = handle.lookupMap(mapName);
            Object[] result = new Object[names.length];
            for (int i = Normal._0; i < names.length; i++) {
                result[i] = map.getValue(names[i]);
            }
            return result;
        } catch (Kstat2StatusException e) {
            return null;
        }
    }

    /**
     * Query Kstat2 with a single map
     *
     * @param mapStr The map to query
     * @param names  Names of data to query
     * @return An object array with the data corresponding to the names
     */
    public static Object[] queryKstat2(String mapStr, String... names) {
        if (!SolarisOperatingSystem.HAS_KSTAT2) {
            throw new UnsupportedOperationException(
                    "Kstat2 requires Solaris 11.4+. Use SolarisOperatingSystem#HAS_KSTAT2 to test this.");
        }
        Object[] result = new Object[names.length];
        Kstat2MatcherList matchers = new Kstat2MatcherList();
        KstatKit.CHAIN.lock();
        try {
            matchers.addMatcher(Kstat2.KSTAT2_M_STRING, mapStr);
            Kstat2Handle handle = new Kstat2Handle(matchers);
            try {
                Kstat2Map map = handle.lookupMap(mapStr);
                for (int i = 0; i < names.length; i++) {
                    result[i] = map.getValue(names[i]);
                }
            } finally {
                handle.close();
            }
        } catch (Kstat2StatusException e) {
            Logger.debug(
                    false,
                    "Health",
                    "Failed to get stats on {} for names {}: {}",
                    mapStr,
                    Arrays.toString(names),
                    e.getClass().getSimpleName());
        } finally {
            KstatKit.CHAIN.unlock();
            matchers.free();
        }
        return result;
    }

    /**
     * A copy of the Kstat chain, encapsulating a {@code kstat_ctl_t} object. Only one thread may actively use this
     * object at any time. The chain is created once calling {@link LibKstat#kstat_open} and then this object is
     * instantiated using the {@link KstatKit#openChain} method. Instantiating this object updates the chain using
     * {@link LibKstat#kstat_chain_update}. The control object should be closed with {@link #close}, which releases the
     * lock and allows another instance to be instantiated.
     */
    public static class KstatChain implements AutoCloseable {

        /**
         * The localCtlRef value.
         */
        private final Pointer localCtlRef;

        /**
         * The result of synchronizing the chain when it was opened.
         */
        private final int initialUpdate;

        /**
         * Creates a new KstatChain instance.
         *
         * @param ctl the ctl
         */
        public KstatChain(Pointer ctl) {
            this.localCtlRef = ctl;
            this.initialUpdate = update();
        }

        /**
         * Reads the kernel chain generation without refreshing the chain a second time.
         *
         * @return the chain generation or {@code -1} if the initial refresh failed
         */
        @GuardedBy("CHAIN")
        private int chainId() {
            return initialUpdate < Normal._0 ? Normal.__1 : localCtlRef.getInt(Normal._0);
        }

        /**
         * Convenience method for {@link LibKstat#kstat_read} which gets data from the kernel for the kstat pointed to
         * by {@code ksp}. {@code ksp.ks_data} is automatically allocated (or reallocated) to be large enough to hold
         * all of the data. {@code ksp.ks_ndata} is set to the number of data fields, {@code ksp.ks_data_size} is set to
         * the total size of the data, and ksp.ks_snaptime is set to the high-resolution time at which the data snapshot
         * was taken.
         *
         * @param ksp The kstat from which to retrieve data
         * @return {@code true} if successful; {@code false} otherwise
         */
        @GuardedBy("CHAIN")
        public boolean read(Kstat ksp) {
            int retry = 0;
            while (0 > SolarisLibKstat.INSTANCE.kstat_read(localCtlRef, ksp, null)) {
                if (LibKstat.EAGAIN != Native.getLastError() || 5 <= ++retry) {
                    if (Logger.isDebugEnabled()) {
                        Logger.debug(
                                false,
                                "Health",
                                "Failed to read kstat {}:{}:{}",
                                Native.toString(ksp.ks_module, Charset.US_ASCII),
                                ksp.ks_instance,
                                Native.toString(ksp.ks_name, Charset.US_ASCII));
                    }
                    return false;
                }
                ThreadKit.sleep(8 << retry);
            }
            return true;
        }

        /**
         * Convenience method for {@link LibKstat#kstat_lookup}. Traverses the kstat chain, searching for a kstat with
         * the same {@code module}, {@code instance}, and {@code name} fields; this triplet uniquely identifies a kstat.
         * If {@code module} is {@code null}, {@code instance} is -1, or {@code name} is {@code null}, then those fields
         * will be ignored in the search.
         *
         * @param module   The module, or null to ignore
         * @param instance The instance, or -1 to ignore
         * @param name     The name, or null to ignore
         * @return The first match of the requested Kstat structure if found, or {@code null}
         */
        @GuardedBy("CHAIN")
        public Kstat lookup(String module, int instance, String name) {
            return SolarisLibKstat.INSTANCE.kstat_lookup(localCtlRef, module, instance, name);
        }

        /**
         * Convenience method for {@link LibKstat#kstat_lookup}. Traverses the kstat chain, searching for all kstats
         * with the same {@code module}, {@code instance}, and {@code name} fields; this triplet uniquely identifies a
         * kstat. If {@code module} is {@code null}, {@code instance} is -1, or {@code name} is {@code null}, then those
         * fields will be ignored in the search.
         *
         * @param module   The module, or null to ignore
         * @param instance The instance, or -1 to ignore
         * @param name     The name, or null to ignore
         * @return All matches of the requested Kstat structure if found, or an empty list otherwise
         */
        @GuardedBy("CHAIN")
        public List<Kstat> lookupAll(String module, int instance, String name) {
            List<Kstat> kstats = new ArrayList<>();
            Kstat first = SolarisLibKstat.INSTANCE.kstat_lookup(localCtlRef, module, instance, name);
            if (first == null) {
                return kstats;
            }
            kstats.add(first);
            for (Pointer next = first.ks_next; next != null; next = next.getPointer(KstatFields.NEXT)) {
                if ((module == null || module.equals(next.getString(KstatFields.MODULE, Charset.US_ASCII.name())))
                        && (instance < 0 || instance == next.getInt(KstatFields.INSTANCE))
                        && (name == null || name.equals(next.getString(KstatFields.NAME, Charset.US_ASCII.name())))) {
                    Kstat match = Structure.newInstance(Kstat.class, next);
                    match.read();
                    kstats.add(match);
                }
            }
            return kstats;
        }

        /**
         * Convenience method for {@link LibKstat#kstat_chain_update}. Brings this kstat header chain in sync with that
         * of the kernel. This function compares the kernel's current kstat chain ID(KCID), which is incremented every
         * time the kstat chain changes, to this object's KCID.
         *
         * @return the new KCID if the kstat chain has changed, 0 if it hasn't, or -1 on failure.
         */
        @GuardedBy("CHAIN")
        public int update() {
            return SolarisLibKstat.INSTANCE.kstat_chain_update(localCtlRef);
        }

        /**
         * Release the lock on the chain.
         */
        @Override
        public void close() {
            CHAIN.unlock();
        }

    }

    /**
     * Exposes JNA-computed native offsets for a lightweight walk of the kstat chain.
     */
    public static final class KstatFields extends Kstat {

        /**
         * Native layout used only to determine offsets.
         */
        private static final KstatFields LAYOUT = new KstatFields();
        /**
         * Pointer to the next native entry.
         */
        private static final long NEXT = LAYOUT.fieldOffset("ks_next");
        /**
         * Native module-name field.
         */
        private static final long MODULE = LAYOUT.fieldOffset("ks_module");
        /**
         * Native instance-number field.
         */
        private static final long INSTANCE = LAYOUT.fieldOffset("ks_instance");
        /**
         * Native statistic-name field.
         */
        private static final long NAME = LAYOUT.fieldOffset("ks_name");

        /**
         * Creates a layout instance accessible to JNA.
         */
        public KstatFields() {
            super();
        }

    }

}
