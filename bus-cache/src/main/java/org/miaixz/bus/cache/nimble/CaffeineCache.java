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
package org.miaixz.bus.cache.nimble;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.CacheLoader;
import com.github.benmanes.caffeine.cache.Caffeine;

import org.miaixz.bus.cache.CacheX;
import org.miaixz.bus.cache.magic.CacheExpire;
import org.miaixz.bus.core.cache.CacheListener;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.xyz.StringKit;

/**
 * An implementation of {@link CacheX} backed by a Caffeine {@link Cache}.
 * <p>
 * This class provides a high-performance, in-memory caching solution known for its near-optimal hit rates. It supports
 * configuration of maximum size, time-based expiration, and other advanced features.
 * </p>
 *
 * @param <K> The type of keys.
 * @param <V> The type of values.
 * @author Kimi Liu
 */
public class CaffeineCache<K, V> implements CacheX<K, V> {

    /**
     * The underlying Caffeine cache instance.
     */
    private final Cache<K, V> cache;

    /**
     * Constructs a {@code CaffeineCache} with a specified maximum size and expiration time.
     * <p>
     * The cache is configured to expire entries after a fixed duration since they were last written.
     * </p>
     *
     * @param size   The maximum number of entries the cache can hold.
     * @param expire The expiration time in milliseconds, applied as `expireAfterWrite`.
     */
    public CaffeineCache(long size, long expire) {
        this.cache = Caffeine.newBuilder().maximumSize(size).expireAfterWrite(expire, TimeUnit.MILLISECONDS)
                .build(key -> null); // Default loader returns null for misses.
    }

    /**
     * Creates a cache with an explicit maintenance executor and an optional removal callback. A direct executor
     * delivers notifications on the thread performing maintenance. The listener must avoid blocking or mutating this
     * cache.
     *
     * @param size     maximum entry count, or {@link Long#MAX_VALUE} to disable capacity eviction
     * @param expire   lifetime in milliseconds, or {@link CacheExpire#FOREVER} to disable expiration
     * @param executor executor for maintenance and notifications
     * @param listener optional callback for evicted, replaced and explicitly invalidated entries
     */
    public CaffeineCache(long size, long expire, Executor executor, CacheListener<K, V> listener) {
        var builder = Caffeine.newBuilder().executor(executor);
        if (size != Long.MAX_VALUE) {
            builder.maximumSize(size);
        }
        if (expire != CacheExpire.FOREVER) {
            builder.expireAfterWrite(expire, TimeUnit.MILLISECONDS);
        }
        if (listener != null) {
            builder.<K, V>removalListener((key, value, cause) -> listener.onRemove(key, value));
        }
        this.cache = builder.build();
    }

    /**
     * Constructs a {@code CaffeineCache} from a {@link Properties} object.
     * <p>
     * Supported properties:
     * <ul>
     * <li>`maximumSize`: Max entries (default: 1000).</li>
     * <li>`expireAfterAccess`: TTI in ms.</li>
     * <li>`expireAfterWrite`: TTL in ms.</li>
     * <li>`initialCapacity`: Initial map size.</li>
     * </ul>
     *
     * @param properties The configuration properties.
     */
    public CaffeineCache(Properties properties) {
        String prefix = properties.getProperty("prefix", Normal.EMPTY);
        String maximumSize = properties.getProperty(prefix + "maximumSize");
        String expireAfterAccess = properties.getProperty(prefix + "expireAfterAccess");
        String expireAfterWrite = properties.getProperty(prefix + "expireAfterWrite");
        String initialCapacity = properties.getProperty(prefix + "initialCapacity");

        this.cache = Caffeine.newBuilder()
                .maximumSize(StringKit.isNotEmpty(maximumSize) ? Long.parseLong(maximumSize) : 1000)
                .expireAfterAccess(Long.parseLong(expireAfterAccess), TimeUnit.MILLISECONDS)
                .expireAfterWrite(Long.parseLong(expireAfterWrite), TimeUnit.MILLISECONDS)
                .initialCapacity(Integer.parseInt(initialCapacity)).build(key -> null);
    }

    /**
     * Constructs a {@code CaffeineCache} with a custom {@link CacheLoader} for automatic loading.
     *
     * @param size        The maximum number of entries the cache can hold.
     * @param expire      The expiration time in milliseconds, applied as `expireAfterWrite`.
     * @param cacheLoader The loader to use for fetching values on cache misses.
     */
    public CaffeineCache(long size, long expire, CacheLoader<K, V> cacheLoader) {
        this.cache = Caffeine.newBuilder().maximumSize(size).expireAfterWrite(expire, TimeUnit.MILLISECONDS)
                .build(cacheLoader);
    }

    /**
     * Reads a single value from the cache.
     *
     * @param key The key whose associated value is to be returned.
     * @return The value associated with the key, or {@code null} if the key is not present.
     */
    @Override
    public V read(K key) {
        return this.cache.getIfPresent(key);
    }

    /**
     * Reads multiple values from the cache in a batch.
     *
     * @param keys A collection of keys to retrieve.
     * @return A map of keys to their corresponding values for all keys present in the cache.
     */
    @Override
    public Map<K, V> read(Collection<K> keys) {
        return this.cache.getAllPresent(keys);
    }

    /**
     * Enumerates live primary entries directly, without relying on an independently expired mirror index.
     *
     * @param prefix non-null key prefix
     * @return current matching values
     */
    @Override
    public Map<K, V> scan(K prefix) {
        String text = Objects.requireNonNull(prefix, "prefix").toString();
        Map<K, V> result = new LinkedHashMap<>();
        cache.asMap().forEach((key, value) -> {
            if (key.toString().startsWith(text))
                result.put(key, value);
        });
        return result;
    }

    /**
     * Enumerates current primary keys using the same live-entry view as prefix scans.
     *
     * @param prefix non-null key prefix
     * @return matching keys
     */
    @Override
    public List<K> keys(K prefix) {
        return List.copyOf(scan(prefix).keySet());
    }

    /**
     * Writes a key-value pair to the cache.
     * <p>
     * <strong>Note:</strong> This implementation ignores the {@code expire} parameter. The expiration policy is
     * determined by the cache-wide settings configured at construction time.
     * </p>
     *
     * @param key    The key to write.
     * @param value  The value to associate with the key.
     * @param expire This parameter is ignored.
     */
    @Override
    public void write(K key, V value, long expire) {
        synchronized (cache) {
            this.cache.put(key, value);
        }
    }

    /**
     * Atomically replaces an existing unexpired mapping when its value equals the expected value. As with ordinary
     * writes, expiration follows the cache-wide policy configured at construction; the positive per-call TTL is
     * validated but does not override that policy. This does not enable the complete atomic entry contract.
     *
     * @param key       non-null cache key
     * @param expected  non-null expected current value
     * @param update    non-null replacement value
     * @param ttlMillis positive requested lifetime in milliseconds
     * @return completed stage containing whether the mapping was replaced
     * @throws NullPointerException     when key, expected, or update is null
     * @throws IllegalArgumentException when ttlMillis is not positive
     */
    @Override
    public CompletionStage<Boolean> replace(K key, V expected, V update, long ttlMillis) {
        Objects.requireNonNull(expected, "expected");
        return replace(key, expected, update, ttlMillis, null, null);
    }

    /**
     * Checks an optional guard and compares or creates a mapping under the same native-cache monitor used by wrapper
     * writes, removals and clearing. Expiration retains the configured cache-wide policy.
     *
     * @param key        non-null replacement key
     * @param expected   expected current value, or null to require absence
     * @param update     non-null replacement value
     * @param ttlMillis  positive requested lifetime in milliseconds
     * @param guardKey   additional key, or null for a single-entry comparison
     * @param guardValue expected non-null guard value when guardKey is supplied
     * @return completed stage containing whether replacement occurred
     * @throws NullPointerException     when a required key or value is null
     * @throws IllegalArgumentException when ttlMillis is not positive
     */
    @Override
    public CompletionStage<Boolean> replace(K key, V expected, V update, long ttlMillis, K guardKey, V guardValue) {
        if (ttlMillis <= 0L)
            throw new IllegalArgumentException("ttlMillis must be greater than zero");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(update, "update");
        if (guardKey != null)
            Objects.requireNonNull(guardValue, "guardValue");
        synchronized (cache) {
            if (guardKey != null && !Objects.equals(cache.getIfPresent(guardKey), guardValue))
                return CompletableFuture.completedFuture(false);
            return CompletableFuture.completedFuture(
                    expected == null ? cache.asMap().putIfAbsent(key, update) == null
                            : cache.asMap().replace(key, expected, update));
        }
    }

    /**
     * Writes multiple key-value pairs to the cache.
     * <p>
     * <strong>Note:</strong> This implementation ignores the {@code expire} parameter. The expiration policy is
     * determined by the cache-wide settings configured at construction time.
     * </p>
     *
     * @param keyValueMap A map of key-value pairs to write.
     * @param expire      This parameter is ignored.
     */
    @Override
    public void write(Map<K, V> keyValueMap, long expire) {
        synchronized (cache) {
            this.cache.putAll(keyValueMap);
        }
    }

    /**
     * Removes one or more entries from the cache.
     *
     * @param keys The keys of the entries to remove.
     */
    @Override
    public void remove(K... keys) {
        synchronized (cache) {
            this.cache.invalidateAll(Arrays.asList(keys));
        }
    }

    /**
     * Clears all entries from the cache.
     * <p>
     * This method invalidates all entries and then performs a cleanup to remove them.
     * </p>
     */
    @Override
    public void clear() {
        synchronized (cache) {
            this.cache.invalidateAll();
            this.cache.cleanUp();
        }
    }

    /**
     * Gets a string representation of the current cache statistics.
     *
     * @return A string containing detailed cache statistics.
     */
    public String getStats() {
        return this.cache.stats().toString();
    }

    /**
     * Returns the approximate number of entries in this cache.
     *
     * @return The number of entries.
     */
    public long estimatedSize() {
        return this.cache.estimatedSize();
    }

    /**
     * Returns the underlying Caffeine {@link Cache} instance for advanced operations.
     *
     * @return The native Caffeine cache instance.
     */
    public Cache<K, V> getNativeCache() {
        return this.cache;
    }

}
