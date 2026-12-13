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
package org.miaixz.bus.vortex.registry;

import java.util.Collection;
import java.util.List;

import org.springframework.beans.factory.InitializingBean;

import org.miaixz.bus.cache.magic.CacheExpire;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Monitor;
import org.miaixz.bus.vortex.Registry;
import org.miaixz.bus.vortex.cache.CacheManager;

import reactor.core.publisher.Mono;

/**
 * An abstract, generic, thread-safe base class for creating in-memory registries.
 * <p>
 * Registered entries share a single {@link org.miaixz.bus.cache.CacheX} store. Registration, removal and snapshot
 * publication control membership independently of the lifetime of derived caches.
 *
 * @param <T> The type of objects to be stored in the registry.
 * @author Kimi Liu
 */
public abstract class AbstractRegistry<T> implements Registry<T>, InitializingBean {

    /**
     * Authoritative entries and lookup statistics for this registry.
     */
    protected final CacheManager<String, T> cacheManager;

    /**
     * The function used to generate a unique key for each item stored in the registry.
     */
    protected FunctionX<T, String> keyGenerator;

    /**
     * Creates a registry whose entries remain live until explicitly removed or replaced.
     */
    public AbstractRegistry() {
        this.cacheManager = new CacheManager<>(Long.MAX_VALUE, CacheExpire.FOREVER);
    }

    /**
     * Sets the key generation strategy for this registry. This method must be called by subclasses in their constructor
     * to define how items are indexed.
     *
     * @param keyGenerator A {@link FunctionX} that takes an item of type {@code T} and returns its unique string key.
     */
    protected void setKeyGenerator(FunctionX<T, String> keyGenerator) {
        this.keyGenerator = keyGenerator;
    }

    /**
     * Sets the performance monitor (optional).
     * <p>
     * Delegates to CacheManager.
     * </p>
     *
     * @param monitor The performance monitor.
     */
    public void setMonitor(Monitor monitor) {
        this.cacheManager.setPerformanceMonitor(monitor);
        Logger.debug(false, "Vortex", "Performance monitor set: {}", monitor.getClass().getSimpleName());
    }

    /**
     * Registers an item in the registry using the configured key generator.
     *
     * @param item The item to register.
     * @throws IllegalStateException If the key generator has not been set.
     */
    @Override
    public void register(T item) {
        if (keyGenerator == null) {
            throw new IllegalStateException("Key generator has not been set. Call setKeyGenerator in the constructor.");
        }
        register(keyGenerator.apply(item), item);
    }

    /**
     * Registers an item in the registry with a specific key.
     *
     * @param key  The unique key for the item.
     * @param item The item to register.
     */
    @Override
    public void register(String key, T item) {
        this.cacheManager.put(key, item);
    }

    /**
     * Removes an item from the registry by its key.
     *
     * @param key The key of the item to remove.
     */
    @Override
    public void destroy(String key) {
        this.cacheManager.remove(key);
    }

    /**
     * Removes an item from the registry using the configured key generator.
     *
     * @param item The item to remove.
     * @throws IllegalStateException If the key generator has not been set.
     */
    @Override
    public void destroy(T item) {
        if (keyGenerator == null) {
            throw new IllegalStateException("Key generator has not been set.");
        }
        destroy(keyGenerator.apply(item));
    }

    /**
     * Updates an item in the registry using the configured key generator.
     *
     * @param item The item to update.
     * @throws IllegalStateException If the key generator has not been set.
     */
    @Override
    public void update(T item) {
        if (keyGenerator == null) {
            throw new IllegalStateException("Key generator has not been set.");
        }
        update(keyGenerator.apply(item), item);
    }

    /**
     * Updates an item in the registry with a specific key.
     * <p>
     * Update is implemented as re-registration.
     * </p>
     *
     * @param key  The unique key for the item.
     * @param item The item to update.
     */
    @Override
    public void update(String key, T item) {
        register(key, item);
    }

    /**
     * Asynchronously clears the registry and then calls the asynchronous {@link #init()} method.
     *
     * @return A {@code Mono<Void>} that completes when the registry is cleared and re-initialized.
     */
    @Override
    public Mono<Void> refresh() {
        return Mono.fromRunnable(this::clear).then(Mono.defer(this::init));
    }

    /**
     * Clears the authoritative registry so subclasses can clear their indexes in the same publication boundary.
     */
    protected final void clear() {
        this.cacheManager.clear();
    }

    /**
     * Replaces registered entries from a completed candidate while the caller holds its publication lock.
     *
     * @param candidate fully initialized registry
     */
    protected final void replaceEntries(AbstractRegistry<T> candidate) {
        var entries = candidate.cacheManager.scan(Normal.EMPTY);
        clear();
        entries.forEach(cacheManager::put);
    }

    /**
     * Retrieves an item from the registry by its key.
     *
     * @param key The key of the item to retrieve.
     * @return The item associated with the key, or {@code null} if not found.
     */
    @Override
    public T get(String key) {
        return cacheManager.get(key);
    }

    /**
     * Retrieves all items currently stored in the registry.
     *
     * @return A collection of all registered items.
     */
    @Override
    public Collection<T> getAll() {
        return List.copyOf(cacheManager.scan(Normal.EMPTY).values());
    }

    /**
     * Integrates with the Spring lifecycle. After all bean properties are set, this method is called, which in turn
     * triggers the initial {@link #refresh()} of the registry.
     * <p>
     * This method will **block** the startup thread until the asynchronous {@code refresh()} completes. This is
     * acceptable behavior during application startup to ensure the registry is populated before use.
     */
    @Override
    public void afterPropertiesSet() {
        refresh().block();
    }

    /**
     * Retrieves cache statistics.
     * <p>
     * Delegates to CacheManager.
     * </p>
     *
     * @return Statistics information.
     */
    public Object getStats() {
        return this.cacheManager.getStats();
    }

}
