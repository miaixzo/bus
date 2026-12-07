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
package org.miaixz.bus.cortex.registry;

import java.util.*;

import org.miaixz.bus.cache.CacheX;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.DateKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.cortex.*;
import org.miaixz.bus.cortex.Vector;
import org.miaixz.bus.cortex.builtin.RegistryGenerator;
import org.miaixz.bus.cortex.magic.event.CortexChangeLogStore;
import org.miaixz.bus.cortex.magic.event.CortexChangeRecord;
import org.miaixz.bus.cortex.magic.identity.Sequence;
import org.miaixz.bus.cortex.magic.watch.WatchManager;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.logger.Logger;

/**
 * Store-backed registry base that coordinates durable writes, cache warming and change events.
 *
 * @param <T> asset type
 * @author Kimi Liu
 */
public class StoreBackedRegistry<T extends Assets> extends AbstractRegistry<T> {

    /**
     * Reports registry listener failures without changing event delivery or the listener error callback.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("bus-cortex", "registry-listener");

    /**
     * Durable storage adapter.
     */
    protected final RegistryStore<T> store;

    /**
     * Post-commit listeners.
     */
    private final List<Listener<RegistryChange<T>>> listeners;

    /**
     * Sequence source used for ordered registry change events.
     */
    private final Sequence sequence;

    /**
     * Optional reliable change log used as a first-stage outbox.
     */
    private final CortexChangeLogStore changeLogStore;

    /**
     * Creates a store-backed registry.
     *
     * @param cacheX       shared cache backend
     * @param watchManager watch manager
     * @param store        durable store adapter
     * @param type         managed entry type
     * @param registryType registry type
     * @param listeners    post-commit listeners
     */
    public StoreBackedRegistry(CacheX<String, Object> cacheX, WatchManager watchManager, RegistryStore<T> store,
            Class<T> type, Type registryType, List<Listener<RegistryChange<T>>> listeners) {
        this(cacheX, watchManager, store, type, registryType, listeners, null, RegistryGenerator.INSTANCE);
    }

    /**
     * Creates a store-backed registry with the supplied keying strategy.
     *
     * @param cacheX       shared cache backend
     * @param watchManager watch manager
     * @param store        durable store adapter
     * @param type         managed entry type
     * @param registryType registry type
     * @param listeners    post-commit listeners
     * @param keying       key strategy
     */
    protected StoreBackedRegistry(CacheX<String, Object> cacheX, WatchManager watchManager, RegistryStore<T> store,
            Class<T> type, Type registryType, List<Listener<RegistryChange<T>>> listeners,
            Keying<Keying.RegistrySpec> keying) {
        this(cacheX, watchManager, store, type, registryType, listeners, null, keying);
    }

    /**
     * Creates a store-backed registry with optional outbox recording.
     *
     * @param cacheX         shared cache backend
     * @param watchManager   watch manager
     * @param store          durable store adapter
     * @param type           managed entry type
     * @param registryType   registry type
     * @param listeners      post-commit listeners
     * @param changeLogStore optional outbox store
     */
    protected StoreBackedRegistry(CacheX<String, Object> cacheX, WatchManager watchManager, RegistryStore<T> store,
            Class<T> type, Type registryType, List<Listener<RegistryChange<T>>> listeners,
            CortexChangeLogStore changeLogStore) {
        this(cacheX, watchManager, store, type, registryType, listeners, changeLogStore, RegistryGenerator.INSTANCE);
    }

    /**
     * Creates a store-backed registry with optional outbox recording and keying strategy.
     *
     * @param cacheX         shared cache backend
     * @param watchManager   watch manager
     * @param store          durable store adapter
     * @param type           managed entry type
     * @param registryType   registry type
     * @param listeners      post-commit listeners
     * @param changeLogStore optional outbox store
     * @param keying         key strategy
     */
    protected StoreBackedRegistry(CacheX<String, Object> cacheX, WatchManager watchManager, RegistryStore<T> store,
            Class<T> type, Type registryType, List<Listener<RegistryChange<T>>> listeners,
            CortexChangeLogStore changeLogStore, Keying<Keying.RegistrySpec> keying) {
        super(cacheX, watchManager, type, registryType, keying);
        this.store = store;
        this.listeners = listeners == null ? List.of() : List.copyOf(listeners);
        this.sequence = new Sequence(cacheX);
        this.changeLogStore = changeLogStore;
    }

    /**
     * Finds a single entry by tenantId and ID.
     *
     * @param tenantId tenantId
     * @param id       identifier
     * @return matching entry or {@code null}
     */
    public T find(String tenantId, String id) {
        String resolvedTenant = normalizeTenant(tenantId);
        T cached = deserialize(cacheX.read(keying.key(Keying.RegistrySpec.entry(resolvedTenant, registryType, id))));
        if (cached != null) {
            RegistryIdentity.requireTenant(registryType, resolvedTenant, cached.getTenant_id());
            RegistryIdentity.normalize(cached, registryType);
            if (cached.getType() == null) {
                cached.setType(registryType.key());
            }
            return cached;
        }
        if (store == null) {
            return null;
        }
        T loaded = store.find(registryType, resolvedTenant, id);
        if (loaded == null) {
            return null;
        }
        RegistryIdentity.requireTenant(registryType, resolvedTenant, loaded.getTenant_id());
        RegistryIdentity.normalize(loaded, registryType);
        T prepared = normalizeEntry(loaded);
        cacheEntry(prepared);
        return prepared;
    }

    /**
     * Reloads a single entry from the durable store into cache without emitting a mutation event.
     *
     * @param tenantId entry tenantId
     * @param id       entry identifier
     * @return refreshed entry, or {@code null} when the entry no longer exists in the durable store
     */
    public T refresh(String tenantId, String id) {
        String resolvedTenant = normalizeTenant(tenantId);
        if (id == null) {
            return null;
        }
        if (store == null) {
            return find(resolvedTenant, id);
        }
        T loaded = store.find(registryType, resolvedTenant, id);
        if (loaded == null) {
            afterCommit(() -> cacheX.remove(keying.key(Keying.RegistrySpec.entry(resolvedTenant, registryType, id))));
            return null;
        }
        RegistryIdentity.requireTenant(registryType, resolvedTenant, loaded.getTenant_id());
        RegistryIdentity.normalize(loaded, registryType);
        T prepared = normalizeEntry(loaded);
        cacheEntry(prepared);
        return prepared;
    }

    /**
     * Reloads a single entry by method and version, using the existing route cache when durable lookup is unavailable.
     *
     * @param tenantId tenantId containing the entry
     * @param app_id   application identifier
     * @param method   route method
     * @param version  route version
     * @return refreshed entry, or {@code null} when not found
     */
    public T refreshByMethodVersion(String tenantId, String app_id, String method, String version) {
        String resolvedTenant = normalizeTenant(tenantId);
        if (method == null || version == null) {
            return null;
        }
        if (store == null || !storeSupports(Trait.ROUTE_QUERY)) {
            if (store != null) {
                capabilityFallback("refreshByMethodVersion", Trait.ROUTE_QUERY, "cache route scan");
            }
            T cached = findCachedByRoute(resolvedTenant, app_id, method, version);
            return cached == null ? null : normalizeEntry(cached);
        }
        T loaded = store.findByMethodVersion(registryType, resolvedTenant, app_id, method, version);
        if (loaded == null) {
            return null;
        }
        RegistryIdentity.requireTenant(registryType, resolvedTenant, loaded.getTenant_id());
        RegistryIdentity.normalize(loaded, registryType);
        T prepared = normalizeEntry(loaded);
        cacheEntry(prepared);
        return prepared;
    }

    /**
     * Removes a cached entry without mutating the durable store.
     *
     * @param tenantId entry tenantId
     * @param id       entry identifier
     */
    public void evict(String tenantId, String id) {
        if (id == null) {
            return;
        }
        afterCommit(
                () -> cacheX
                        .remove(keying.key(Keying.RegistrySpec.entry(normalizeTenant(tenantId), registryType, id))));
    }

    /**
     * Refreshes a set of entries from the durable store and returns the reloaded result set.
     *
     * @param vector query criteria
     * @return refreshed entries
     */
    public List<T> refresh(Vector vector) {
        RegistryQuery query = RegistryScopeMapping.query(vector, registryType);
        Vector criteria = RegistryScopeMapping.toVector(query);
        if (criteria.getId() != null) {
            T single = refresh(criteria.getTenant_id(), criteria.getId());
            return single == null || query.getOffset() > 0 || !matches(single, query) ? List.of() : List.of(single);
        }
        if (store == null || !storeSupports(Trait.QUERY)) {
            if (store != null) {
                capabilityFallback("refresh", Trait.QUERY, "cache query");
            }
            return super.query(criteria);
        }
        List<T> entries = store.query(registryType, query);
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        List<T> result = new ArrayList<>(entries.size());
        for (T entry : entries) {
            RegistryIdentity.requireTenant(registryType, criteria.getTenant_id(), entry.getTenant_id());
            RegistryIdentity.normalize(entry, registryType);
            T prepared = normalizeEntry(entry);
            cacheEntry(prepared);
            result.add(prepared);
        }
        return result;
    }

    /**
     * Rebuilds every cached entry matching the supplied asset filters. Pagination limits the returned page rather than
     * truncating the rebuilt scope. Durable reads and identity validation finish before committed cache replacement.
     *
     * @param vector query criteria, including the requested result page
     * @return the requested page of reloaded entries
     */
    public List<T> rebuild(Vector vector) {
        RegistryQuery query = RegistryScopeMapping.query(vector, registryType);
        Vector criteria = RegistryScopeMapping.toVector(query);
        if (store == null || !storeSupports(Trait.DURABLE) || !storeSupports(Trait.QUERY)) {
            if (store != null) {
                capabilityFallback("rebuild", Trait.DURABLE, "cache query");
            }
            return super.query(criteria);
        }
        RegistryQuery pageQuery = RegistryScopeMapping.query(criteria, registryType);
        pageQuery.setOffset(0);
        pageQuery.setLimit(Normal._100);
        List<T> entries = new ArrayList<>();
        while (true) {
            List<T> page = store.query(registryType, pageQuery);
            if (page == null || page.isEmpty()) {
                break;
            }
            for (T entry : page) {
                RegistryIdentity.requireTenant(registryType, query.getTenant_id(), entry.getTenant_id());
                T prepared = normalizeEntry(entry);
                if (matches(prepared, query)) {
                    entries.add(prepared);
                }
            }
            if (page.size() < pageQuery.getLimit()) {
                break;
            }
            pageQuery.setOffset(Math.addExact(pageQuery.getOffset(), page.size()));
        }
        String prefix = keying.prefix(Keying.RegistrySpec.entry(query.getTenant_id(), registryType, null));
        Map<String, Object> current = cacheX.scan(prefix);
        List<String> staleKeys = new ArrayList<>();
        if (current != null) {
            for (Map.Entry<String, Object> cached : current.entrySet()) {
                T entry = deserialize(cached.getValue());
                if (entry != null) {
                    RegistryIdentity.requireTenant(registryType, query.getTenant_id(), entry.getTenant_id());
                    RegistryIdentity.normalize(entry, registryType);
                    if (matches(entry, query)) {
                        staleKeys.add(cached.getKey());
                    }
                }
            }
        }
        afterCommit(() -> {
            if (!staleKeys.isEmpty()) {
                cacheX.remove(staleKeys.toArray(String[]::new));
            }
            for (T entry : entries) {
                super.register(entry);
            }
        });
        int from = Math.min(query.getOffset(), entries.size());
        int to = (int) Math.min((long) from + query.getLimit(), entries.size());
        return new ArrayList<>(entries.subList(from, to));
    }

    /**
     * Returns the durable store backing this registry.
     *
     * @return durable store or {@code null}
     */
    public RegistryStore<T> store() {
        return store;
    }

    /**
     * Persists and caches the entry, then emits a registry change event.
     *
     * @param entry entry to create or update
     */
    @Override
    public void register(T entry) {
        if (entry == null) {
            return;
        }
        T prepared = normalizeEntry(entry);
        T existing = loadExisting(prepared);
        persistEntry(prepared, null, existing);
        publishChange(
                existing == null ? RegistryChange.Action.REGISTER : RegistryChange.Action.UPDATE,
                prepared,
                existing,
                null,
                null);
    }

    /**
     * Persists an entry using the existing snapshot already resolved by a batch operation.
     *
     * @param entry    entry to create or update
     * @param existing existing snapshot or {@code null} when the route is absent
     */
    public void registerResolved(T entry, T existing) {
        if (entry == null) {
            return;
        }
        T prepared = normalizeEntry(entry);
        if (existing != null) {
            RegistryIdentity.requireTenant(registryType, prepared.getTenant_id(), existing.getTenant_id());
            RegistryIdentity.normalize(existing, registryType);
        }
        T previous = existing == null ? null : normalizeEntry(existing);
        persistEntry(prepared, null, previous);
        publishChange(
                previous == null ? RegistryChange.Action.REGISTER : RegistryChange.Action.UPDATE,
                prepared,
                previous,
                null,
                null);
    }

    /**
     * Removes an entry from the durable store and cache, then emits a deregistration event.
     *
     * @param tenantId entry tenantId
     * @param id       entry identifier
     */
    @Override
    public void deregister(String tenantId, String id) {
        String resolvedTenant = normalizeTenant(tenantId);
        T existing = find(resolvedTenant, id);
        if (existing == null) {
            afterCommit(() -> cacheX.remove(keying.key(Keying.RegistrySpec.entry(resolvedTenant, registryType, id))));
            return;
        }
        long tombstoneTime = DateKit.current();
        deleteEntry(resolvedTenant, id, existing);
        existing.setStatus(-1);
        existing.setModified(tombstoneTime);
        publishChange(RegistryChange.Action.DEREGISTER, existing, existing, null, null);
    }

    /**
     * Removes an entry using the existing snapshot already resolved by a batch operation.
     *
     * @param tenantId entry tenantId
     * @param id       entry identifier
     * @param existing existing snapshot
     */
    public void deregisterResolved(String tenantId, String id, T existing) {
        String resolvedTenant = normalizeTenant(tenantId);
        if (existing == null) {
            afterCommit(() -> cacheX.remove(keying.key(Keying.RegistrySpec.entry(resolvedTenant, registryType, id))));
            return;
        }
        RegistryIdentity.requireTenant(registryType, resolvedTenant, existing.getTenant_id());
        RegistryIdentity.normalize(existing, registryType);
        T previous = normalizeEntry(existing);
        long tombstoneTime = DateKit.current();
        deleteEntry(resolvedTenant, id, previous);
        previous.setStatus(-1);
        previous.setModified(tombstoneTime);
        publishChange(RegistryChange.Action.DEREGISTER, previous, previous, null, null);
    }

    /**
     * Queries the durable store first and warms cache with normalized results.
     *
     * @param vector lookup criteria
     * @return matching entries from the durable store or cache fallback
     */
    @Override
    public List<T> query(Vector vector) {
        RegistryQuery query = RegistryScopeMapping.query(vector, registryType);
        Vector criteria = RegistryScopeMapping.toVector(query);
        if (store == null || !storeSupports(Trait.QUERY)) {
            if (store != null) {
                capabilityFallback("query", Trait.QUERY, "cache query");
            }
            return super.query(criteria);
        }
        List<T> entries = store.query(registryType, query);
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        List<T> result = new ArrayList<>(entries.size());
        for (T entry : entries) {
            RegistryIdentity.requireTenant(registryType, criteria.getTenant_id(), entry.getTenant_id());
            RegistryIdentity.normalize(entry, registryType);
            T prepared = normalizeEntry(entry);
            cacheEntry(prepared);
            result.add(prepared);
        }
        return result;
    }

    /**
     * Saves an entry together with a runtime instance and emits one post-commit event.
     *
     * @param entry    entry to save
     * @param instance runtime instance
     */
    @Override
    public void register(T entry, Instance instance) {
        if (entry == null) {
            return;
        }
        T prepared = normalizeEntry(entry);
        if (instance != null && instance.getApp_id() == null) {
            instance.setApp_id(prepared.getApp_id());
        }
        if (instance != null && !Objects.equals(instance.getApp_id(), prepared.getApp_id())) {
            throw new IllegalArgumentException("Instance application does not match service ownership");
        }
        T existing = loadExisting(prepared);
        persistEntry(prepared, instance, existing);
        publishChange(
                existing == null ? RegistryChange.Action.REGISTER : RegistryChange.Action.UPDATE,
                prepared,
                existing,
                instance,
                null);
    }

    /**
     * Writes a normalized entry into cache only.
     *
     * @param entry entry to cache
     */
    protected void cacheEntry(T entry) {
        T prepared = normalizeEntry(entry);
        afterCommit(() -> super.register(prepared));
    }

    /**
     * Defers cache and event effects to the existing host transaction when supported by its store.
     *
     * @param action the cache or event effect
     */
    protected void afterCommit(Runnable action) {
        if (store == null) {
            action.run();
        } else {
            store.afterCommit(action);
        }
    }

    /**
     * Normalizes tenantId and type before durable-store or cache writes.
     *
     * @param entry incoming entry
     * @return normalized entry
     */
    protected T normalizeEntry(T entry) {
        return RegistryIdentity.normalize(entry, registryType);
    }

    /**
     * Resolves global API storage or the required MCP/Prompt tenant identifier.
     *
     * @param tenantId raw tenantId
     * @return canonical tenantId
     */
    protected String normalizeTenant(String tenantId) {
        return RegistryIdentity.tenantId(registryType, tenantId);
    }

    /**
     * Runs event publication at the domain-specific freshness boundary. Definition-only registries publish directly.
     *
     * @param entry    captured definition
     * @param instance optional captured runtime association
     * @param previous retired runtime when publishing a removal, or null
     * @param action   event construction and dispatch
     */
    protected void publishCurrent(T entry, Instance instance, Instance previous, Runnable action) {
        action.run();
    }

    /**
     * Emits a post-commit change event.
     *
     * @param action           mutation action
     * @param entry            changed entry
     * @param previousEntry    previous entry snapshot before the mutation
     * @param instance         service relationship when applicable
     * @param previousInstance previous service relationship before the mutation
     */
    protected void publishChange(
            RegistryChange.Action action,
            T entry,
            T previousEntry,
            Instance instance,
            Instance previousInstance) {
        if (entry == null) {
            return;
        }
        afterCommit(() -> publishCurrent(entry, instance, previousInstance, () -> {
            RegistryChange<T> event = new RegistryChange<>();
            event.setAction(action);
            event.setType(registryType);
            event.setTenant_id(entry.getTenant_id());
            event.setApp_id(entry.getApp_id());
            event.setId(entry.getId());
            event.setMethod(entry.getMethod());
            event.setVersion(entry.getVersion());
            event.setAsset(entry);
            event.setPreviousAsset(previousEntry);
            event.setInstance(instance);
            event.setPreviousInstance(previousInstance);
            event.setChecksum(
                    instance != null ? instance.getChecksum()
                            : previousInstance != null ? previousInstance.getChecksum() : null);
            event.setEventType(registryEventType(action, instance, previousInstance));
            event.setChangeSet(changeSet(entry, previousEntry, instance, previousInstance));
            long now = DateKit.current();
            event.setSequence(sequence.next("registry:" + StringKit.toLowerCase(registryType.name())));
            event.setTimestamp(now);
            appendChangeLog(event);
            for (Listener<RegistryChange<T>> listener : listeners) {
                try {
                    listener.onEvent(event);
                } catch (Exception e) {
                    FAILURES.failed(Errors.Type.CALLBACK_FAILURE, e);
                    try {
                        listener.onError(event, e);
                    } catch (Exception errorHandlerFailure) {
                        FAILURES.failed(Errors.Type.CALLBACK_FAILURE, errorHandlerFailure);
                        Logger.warn(
                                false,
                                "Cortex",
                                "Registry listener error handler failed: type={}, listenerId={}, error={}",
                                registryType,
                                entry.getId(),
                                errorHandlerFailure.getMessage());
                    }
                    Logger.warn(
                            false,
                            "Cortex",
                            "Registry listener execution failed: type={}, listenerId={}, error={}",
                            registryType,
                            entry.getId(),
                            e.getMessage());
                }
            }
            publishWatchChange(event);
        }));
    }

    /**
     * Appends the committed registry change to the optional outbox.
     *
     * @param event registry event
     */
    protected void appendChangeLog(RegistryChange<T> event) {
        if (changeLogStore == null || event == null) {
            return;
        }
        CortexChangeRecord record = new CortexChangeRecord();
        record.setDomain("registry");
        record.setAction(registryOutboxAction(event));
        record.setResourceType(event.getType() == null ? null : event.getType().name());
        record.setResourceId(event.getId());
        record.setTenant_id(event.getTenant_id());
        record.setPayload(JsonKit.toJsonString(event));
        record.setSequence(event.getSequence());
        record.setIdempotencyKey(
                "registry:" + event.getType() + Symbol.COLON + event.getTenant_id() + Symbol.COLON + event.getId()
                        + Symbol.COLON + record.getAction() + Symbol.COLON + registryOutboxResource(event)
                        + Symbol.COLON + event.getSequence());
        changeLogStore.append(record);
    }

    /**
     * Resolves the outbox action name for a registry change event.
     *
     * @param event registry change event
     * @return outbox action name
     */
    private String registryOutboxAction(RegistryChange<T> event) {
        if (event.getEventType() != null && event.getEventType().startsWith("registry-instance-")) {
            return StringKit.removePrefix(event.getEventType(), "registry-");
        }
        return event.getAction() == null ? null : StringKit.toLowerCase(event.getAction().name());
    }

    /**
     * Builds the resource identifier used by registry outbox idempotency.
     *
     * @param event registry change event
     * @return resource identifier
     */
    private String registryOutboxResource(RegistryChange<T> event) {
        if (event.getChecksum() != null) {
            return "instance:" + event.getChecksum();
        }
        if (event.getId() != null) {
            return event.getId();
        }
        if (event.getApp_id() != null || event.getMethod() != null || event.getVersion() != null) {
            return (event.getApp_id() == null ? Normal.EMPTY : event.getApp_id()) + Symbol.COLON
                    + (event.getMethod() == null ? Normal.EMPTY : event.getMethod()) + Symbol.COLON
                    + (event.getVersion() == null ? Normal.EMPTY : event.getVersion());
        }
        return Normal.UNKNOWN;
    }

    /**
     * Mirrors committed registry changes into the shared watch channel.
     *
     * @param event registry change event
     */
    protected void publishWatchChange(RegistryChange<T> event) {
        if (watchManager == null || event == null) {
            return;
        }
        watchManager.notifyRegistry(
                event.getEventType(),
                event.getAction(),
                event.getAsset(),
                event.getPreviousAsset(),
                event.getInstance(),
                event.getPreviousInstance());
    }

    /**
     * Loads the current durable snapshot before a mutation.
     *
     * @param prepared normalized entry
     * @return current durable snapshot or {@code null}
     */
    protected T loadExisting(T prepared) {
        return store != null ? store.find(registryType, prepared.getTenant_id(), prepared.getId()) : null;
    }

    /**
     * Persists a service definition and optional process relationship.
     *
     * @param prepared normalized entry
     * @param instance optional service relationship containing a shared process
     */
    protected void persistEntry(T prepared, Instance instance) {
        persistEntry(prepared, instance, loadExisting(prepared));
    }

    /**
     * Persists the entry to durable state and refreshes the local cache projection.
     *
     * @param prepared normalized entry
     * @param instance optional service relationship containing a shared process
     * @param existing existing snapshot or {@code null}
     */
    protected void persistEntry(T prepared, Instance instance, T existing) {
        if (store != null && storeSupports(Trait.DURABLE)) {
            if (instance == null) {
                store.save(prepared, existing);
            } else {
                store.save(prepared, instance);
            }
        } else if (store != null) {
            capabilityFallback("persist", Trait.DURABLE, "cache write");
        }
        cacheEntry(prepared);
    }

    /**
     * Deletes one entry through the compatibility path used by registry subclasses.
     *
     * @param tenantId tenantId
     * @param id       entry identifier
     */
    protected void deleteEntry(String tenantId, String id) {
        T existing = store == null ? null : store.find(registryType, tenantId, id);
        deleteEntry(tenantId, id, existing);
    }

    /**
     * Deletes the entry from durable state and local cache.
     *
     * @param tenantId tenantId
     * @param id       entry identifier
     * @param existing existing snapshot
     */
    protected void deleteEntry(String tenantId, String id, T existing) {
        if (store != null && storeSupports(Trait.DURABLE)) {
            store.delete(registryType, tenantId, id, existing);
        } else if (store != null) {
            capabilityFallback("delete", Trait.DURABLE, "cache remove");
        }
        afterCommit(() -> cacheX.remove(keying.key(Keying.RegistrySpec.entry(tenantId, registryType, id))));
    }

    /**
     * Builds a lightweight change set used by bridge and audit listeners.
     *
     * @param entry            current entry
     * @param previousEntry    previous entry
     * @param instance         current service relationship
     * @param previousInstance previous service relationship
     * @return change set
     */
    protected Map<String, Object> changeSet(T entry, T previousEntry, Instance instance, Instance previousInstance) {
        Map<String, Object> changeSet = new LinkedHashMap<>();
        if (previousEntry == null) {
            changeSet.put("mutation", "create");
        } else if (entry.getStatus() != null && entry.getStatus() < 0) {
            changeSet.put("mutation", "delete");
        } else {
            changeSet.put("mutation", "update");
        }
        changeSet.put("id", entry.getId());
        changeSet.put("method", entry.getMethod());
        changeSet.put("version", entry.getVersion());
        if (previousEntry != null) {
            changeSet.put("previousModified", previousEntry.getModified());
        }
        if (instance != null) {
            changeSet.put("checksum", instance.getChecksum());
        }
        if (previousInstance != null) {
            changeSet.put("previousChecksum", previousInstance.getChecksum());
        }
        return changeSet;
    }

    /**
     * Resolves the watch event type for a registry mutation.
     *
     * @param action           registry action
     * @param instance         current service relationship
     * @param previousInstance previous service relationship
     * @return watch event type
     */
    private String registryEventType(RegistryChange.Action action, Instance instance, Instance previousInstance) {
        if (instance != null && previousInstance != null && healthChanged(instance, previousInstance)) {
            return WatchManager.REGISTRY_INSTANCE_HEALTH_CHANGE_EVENT;
        }
        if (instance != null) {
            return WatchManager.REGISTRY_INSTANCE_UP_EVENT;
        }
        if (action == RegistryChange.Action.DEREGISTER && previousInstance != null) {
            return WatchManager.REGISTRY_INSTANCE_DOWN_EVENT;
        }
        return switch (action) {
            case REGISTER -> WatchManager.REGISTRY_REGISTER_EVENT;
            case UPDATE -> WatchManager.REGISTRY_UPDATE_EVENT;
            case DEREGISTER -> WatchManager.REGISTRY_DEREGISTER_EVENT;
        };
    }

    /**
     * Returns whether health-related instance fields changed.
     *
     * @param current  current instance
     * @param previous previous instance
     * @return {@code true} when health state changed
     */
    private boolean healthChanged(Instance current, Instance previous) {
        return !Objects.equals(current.getStatus(), previous.getStatus())
                || !Objects.equals(current.healthView().getOrigin(), previous.healthView().getOrigin());
    }

    /**
     * Returns whether the backing registry store supports a trait.
     *
     * @param capability required store trait
     * @return {@code true} when the trait is supported
     */
    protected boolean storeSupports(Trait capability) {
        return store != null && store.storeCapabilities().supports(capability);
    }

    /**
     * Logs that an operation is using a fallback because a store trait is missing.
     *
     * @param operation  operation name
     * @param capability missing store trait
     * @param fallback   fallback behavior description
     */
    protected void capabilityFallback(String operation, Trait capability, String fallback) {
        Logger.warn(
                false,
                "Cortex",
                "Registry store capability missing: type={}, operation={}, capability={}, fallback={}",
                registryType,
                operation,
                capability == null ? null : capability.key(),
                fallback);
    }

    /**
     * Finds one cached entry by route identity.
     *
     * @param tenantId tenantId
     * @param app_id   application identifier
     * @param method   method or route name
     * @param version  route version
     * @return cached entry or {@code null}
     */
    private T findCachedByRoute(String tenantId, String app_id, String method, String version) {
        Map<String, Object> raw = cacheX.scan(keying.prefix(Keying.RegistrySpec.entry(tenantId, registryType, null)));
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        for (Object value : raw.values()) {
            T entry = deserialize(value);
            if (entry != null) {
                RegistryIdentity.requireTenant(registryType, tenantId, entry.getTenant_id());
                RegistryIdentity.normalize(entry, registryType);
            }
            if (entry != null && Objects.equals(app_id, entry.getApp_id()) && Objects.equals(method, entry.getMethod())
                    && Objects.equals(version, entry.getVersion())) {
                return entry;
            }
        }
        return null;
    }

}
