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
package org.miaixz.bus.health.builtin.hardware.common;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Caches slow disk metadata while the set of attached disks remains unchanged.
 *
 * @param <T> the metadata for one disk
 * @author Kimi Liu
 */
public final class DiskInfoCache<T> {

    /**
     * Whether a disk's metadata was read successfully.
     */
    private final Predicate<T> complete;

    /**
     * Last complete snapshot, guarded by this cache.
     */
    private Snapshot<T> cached;

    /**
     * Constructs an initially empty cache.
     *
     * @param complete the completeness check for one disk
     */
    public DiskInfoCache(Predicate<T> complete) {
        this.complete = complete;
    }

    /**
     * Returns metadata for the attached disk set, retrying failed or incomplete reads.
     *
     * @param names  the attached disks
     * @param loader reads the metadata on a miss
     * @return metadata keyed by disk name
     */
    public synchronized Map<String, T> get(Set<String> names, Function<Set<String>, Map<String, T>> loader) {
        if (cached != null && cached.names().equals(names)) {
            return cached.details();
        }
        Set<String> key = Set.copyOf(names);
        Map<String, T> details = java.util.Collections
                .unmodifiableMap(new java.util.LinkedHashMap<>(loader.apply(key)));
        cached = details.keySet().containsAll(key) && details.values().stream().allMatch(complete)
                ? new Snapshot<>(key, details)
                : null;
        return details;
    }

    /**
     * A complete disk metadata snapshot.
     *
     * @param <T>     the metadata type
     * @param names   the attached disk names
     * @param details the per-disk metadata
     */
    private record Snapshot<T>(Set<String> names, Map<String, T> details) {
    }

}
