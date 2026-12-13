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
package org.miaixz.bus.vortex.cache;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import org.miaixz.bus.cache.CacheX;
import org.miaixz.bus.cache.nimble.CaffeineCache;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Holder;
import org.miaixz.bus.vortex.Monitor;
import org.miaixz.bus.vortex.nimble.CacheStats;

/**
 * Records lookup statistics over an authoritative registry or a bounded cache for derived values. Each instance owns
 * exactly one storage backend.
 *
 * @param <K> cache key type
 * @param <V> cache value type
 * @author Kimi Liu
 */
public class CacheManager<K, V> {

    /**
     * Single cache used for all lookup, update and invalidation operations.
     */
    private final CacheX<K, V> cache;

    /**
     * Provides the approximate entry count without scanning keys on the request path.
     */
    private final LongSupplier size;

    /**
     * Expiration of derived values in milliseconds.
     */
    private final long cacheExpireMs;

    /**
     * Access statistics.
     */
    private final AtomicLong hitCount = new AtomicLong(0);

    /**
     * Cache miss statistics.
     */
    private final AtomicLong missCount = new AtomicLong(0);

    /**
     * Optional performance monitor.
     */
    private volatile Monitor monitor;

    /**
     * Creates a cache manager with global default configuration.
     */
    public CacheManager() {
        this(Holder.getCacheSize(), Holder.getCacheExpireMs());
    }

    /**
     * Creates a local CacheX store with the specified capacity and lifetime.
     *
     * @param cacheSize     maximum number of entries
     * @param cacheExpireMs lifetime in milliseconds, or zero for explicit invalidation only
     */
    public CacheManager(long cacheSize, long cacheExpireMs) {
        CaffeineCache<K, V> store = new CaffeineCache<>(cacheSize, cacheExpireMs, Runnable::run, null);
        this.cache = store;
        this.size = store::estimatedSize;
        this.cacheExpireMs = cacheExpireMs;
    }

    /**
     * Sets the performance monitor.
     *
     * @param monitor performance monitor
     */
    public void setPerformanceMonitor(Monitor monitor) {
        this.monitor = monitor;
        Logger.debug(false, "Vortex", "Cache performance monitor configured");
    }

    /**
     * Reads a value from the cache.
     *
     * @param key cache key
     * @return cached value, or {@code null} if not found
     */
    public V get(K key) {
        Monitor observer = monitor;
        long start = observer == null ? 0 : System.nanoTime();
        V value = cache.read(key);
        (value == null ? missCount : hitCount).incrementAndGet();
        if (observer != null) {
            try {
                observer.access(String.valueOf(key), value != null, System.nanoTime() - start);
            } catch (RuntimeException failure) {
                Logger.warn(false, "Vortex", failure, "Cache monitor failed");
            }
        }
        return value;
    }

    /**
     * Stores a value with the configured lifetime.
     *
     * @param key   cache key
     * @param value cache value
     */
    public void put(K key, V value) {
        cache.write(key, value, cacheExpireMs);
    }

    /**
     * Invalidates the entry for the supplied key.
     *
     * @param key cache key
     */
    public void remove(K key) {
        cache.remove(key);
    }

    /**
     * Reads the live entries whose keys match the supplied prefix.
     *
     * @param prefix key prefix, or an empty string for a complete string-keyed registry
     * @return snapshot of the matching entries
     */
    public Map<K, V> scan(K prefix) {
        return cache.scan(prefix);
    }

    /**
     * Clears all cached data and resets statistics.
     */
    public void clear() {
        cache.clear();
        this.hitCount.set(0);
        this.missCount.set(0);
    }

    /**
     * Returns the estimated number of stored entries.
     *
     * @return estimated number of stored entries
     */
    public long getL1Size() {
        return size.getAsLong();
    }

    /**
     * Returns current cache statistics.
     *
     * @return cache statistics
     */
    public CacheStats getStats() {
        long hits = hitCount.get();
        long misses = missCount.get();
        long total = hits + misses;

        return CacheStats.builder().hitCount(hits).missCount(misses).hitRate(total > 0 ? (double) hits / total : 0.0)
                .cacheSize(getL1Size()).build();
    }

    /**
     * Calculates the current cache hit rate.
     *
     * @return hit rate between {@code 0.0} and {@code 1.0}
     */
    public double hitRate() {
        long hits = hitCount.get();
        long misses = missCount.get();
        long total = hits + misses;

        return total > 0 ? (double) hits / total : 0.0;
    }

}
