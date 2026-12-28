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
package org.miaixz.bus.cache.nimble.internal;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;

import org.miaixz.bus.cache.CacheX;
import org.miaixz.bus.cache.Factory;
import org.miaixz.bus.cache.Options;
import org.miaixz.bus.cache.nimble.RedisCache;
import org.miaixz.bus.cache.nimble.RedisClusterCache;
import org.miaixz.bus.cache.serialize.Hessian2Serializer;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.logger.Logger;

import redis.clients.jedis.*;

/**
 * Redis backend builder isolated from {@link Factory} so Jedis is loaded only when a Redis backend is selected.
 *
 * @author Kimi Liu
 */
public class RedisBackends {

    /**
     * Reports malformed Redis endpoint configuration before the original parse exception is propagated.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("bus-cache", "redis-address");

    /**
     * Keeps Redis backend construction on the static factory API.
     */
    public RedisBackends() {
        // No initialization required.
    }

    /**
     * Creates a single-node Redis backend with a pooled Jedis client.
     *
     * @param options cache options
     * @return Redis cache
     */
    public static CacheX<String, Object> redisCache(Options options) {
        Options.Redis redis = redis(options);
        Logger.info(
                true,
                "Cache",
                "Redis cache initialization started: hostPresent={}, port={}, timeoutMs={}, passwordPresent={}",
                StringKit.isNotBlank(redis.getHost()),
                redis.getPort(),
                redis.getTimeout(),
                StringKit.isNotBlank(redis.getPassword()));
        CacheX<String, Object> cache = redisCache(options, null);
        Logger.info(
                false,
                "Cache",
                "Redis cache initialization completed: hostPresent={}, port={}, timeoutMs={}, maxActive={}, maxIdle={}, minIdle={}",
                StringKit.isNotBlank(redis.getHost()),
                redis.getPort(),
                redis.getTimeout(),
                redis.getMaxActive(),
                redis.getMaxIdle(),
                redis.getMinIdle());
        return cache;
    }

    /**
     * Creates a Redis cluster backend from the configured cluster node list.
     *
     * @param options cache options
     * @return Redis cluster cache
     */
    public static CacheX<String, Object> redisClusterCache(Options options) {
        Options.Redis redis = redis(options);
        String nodes = StringKit.isNotBlank(redis.getNodes()) ? redis.getNodes() : options.getNodes();
        if (StringKit.isBlank(nodes)) {
            Logger.warn(false, "Cache", "Redis cluster cache initialization rejected: nodeCount=0");
            throw new IllegalArgumentException("cache.redis.nodes is required for redis-cluster cache");
        }
        long nodeCount = Arrays.stream(nodes.split(Symbol.COMMA)).map(String::trim).filter(StringKit::isNotBlank)
                .count();
        Logger.info(true, "Cache", "Redis cluster cache initialization started: nodeCount={}", nodeCount);
        Set<HostAndPort> hostAndPorts = Arrays.stream(nodes.split(Symbol.COMMA)).map(String::trim)
                .filter(StringKit::isNotBlank).map(RedisBackends::hostAndPort).collect(Collectors.toSet());
        CacheX<String, Object> cache = RedisClusterCache
                .of(RedisClusterClient.create(hostAndPorts), new Hessian2Serializer(), null);
        Logger.info(false, "Cache", "Redis cluster cache initialization completed: nodeCount={}", hostAndPorts.size());
        return cache;
    }

    /**
     * Creates a single-node Redis atomic object cache on the caller-owned blocking executor. This entry point keeps the
     * concrete implementation and Jedis construction outside the regular factory path until Redis atomic mode is
     * explicitly selected.
     *
     * @param options  cache and Redis connection options
     * @param executor caller-owned executor for atomic commands and asynchronous client release
     * @return Redis atomic object cache
     */
    public static CacheX<String, Object> redisCache(Options options, Executor executor) {
        Options.Redis redis = redis(options);
        ConnectionPoolConfig config = new ConnectionPoolConfig();
        config.setMaxTotal(redis.getMaxActive());
        config.setMaxIdle(redis.getMaxIdle());
        config.setMinIdle(redis.getMinIdle());
        RedisClient client = RedisClient.builder().hostAndPort(redis.getHost(), redis.getPort()).poolConfig(config)
                .clientConfig(
                        DefaultJedisClientConfig.builder().timeoutMillis(redis.getTimeout())
                                .password(redis.getPassword()).build())
                .build();
        return RedisCache.of(client, new Hessian2Serializer(), executor);
    }

    /**
     * Creates a Redis Cluster atomic object cache on the caller-owned blocking executor. The cluster client and
     * concrete implementation are loaded only when this explicit cluster entry point is invoked.
     *
     * @param options  cache and Redis Cluster connection options
     * @param executor caller-owned executor for atomic commands and asynchronous client release
     * @return Redis Cluster atomic object cache
     */
    public static CacheX<String, Object> redisClusterCache(Options options, Executor executor) {
        Options.Redis redis = redis(options);
        String nodes = StringKit.isNotBlank(redis.getNodes()) ? redis.getNodes() : options.getNodes();
        if (StringKit.isBlank(nodes)) {
            throw new IllegalArgumentException("cache.redis.nodes is required for redis-cluster cache");
        }
        Set<HostAndPort> hostAndPorts = Arrays.stream(nodes.split(Symbol.COMMA)).map(String::trim)
                .filter(StringKit::isNotBlank).map(RedisBackends::hostAndPort).collect(Collectors.toUnmodifiableSet());
        DefaultJedisClientConfig.Builder client = DefaultJedisClientConfig.builder().timeoutMillis(redis.getTimeout());
        if (StringKit.isNotBlank(redis.getPassword())) {
            client.password(redis.getPassword());
        }
        RedisClusterClient cluster = RedisClusterClient.builder().nodes(hostAndPorts).clientConfig(client.build())
                .build();
        return RedisClusterCache.of(cluster, new Hessian2Serializer(), executor);
    }

    /**
     * Parses one {@code host:port} entry into a Jedis node descriptor.
     *
     * @param value node text in {@code host:port} format
     * @return parsed node
     */
    private static HostAndPort hostAndPort(String value) {
        String[] parts = value.split(Symbol.COLON);
        if (parts.length != 2) {
            Logger.warn(
                    false,
                    "Cache",
                    "Cache node parsing rejected: partCount={}, nodePresent={}",
                    parts.length,
                    StringKit.isNotBlank(value));
            throw new IllegalArgumentException("Invalid cache node format, expected host:port: " + value);
        }
        try {
            return new HostAndPort(parts[0], Integer.parseInt(parts[1]));
        } catch (NumberFormatException e) {
            FAILURES.failed(Errors.Type.CONFIGURATION_FAILURE, e);
            Logger.warn(
                    false,
                    "Cache",
                    e,
                    "Cache node parsing failed: hostPresent={}, portPresent={}, exception={}",
                    StringKit.isNotBlank(parts[0]),
                    StringKit.isNotBlank(parts[1]),
                    e.getClass().getSimpleName());
            throw new IllegalArgumentException("Invalid port in cache node: " + value, e);
        }
    }

    /**
     * Returns the Redis-specific options block, creating a default one when absent.
     *
     * @param options cache options
     * @return Redis options
     */
    private static Options.Redis redis(Options options) {
        return options.getRedis() == null ? new Options.Redis() : options.getRedis();
    }

    /**
     * Coordinates admission and deferred shutdown for a single Redis cache instance. The cache owns its client, while
     * the caller retains ownership of the executor.
     *
     * @author Kimi Liu
     */
    public static final class Lifecycle implements AutoCloseable {

        /**
         * Operations and inline callbacks running on this thread, including enclosing operations whose executor cannot
         * drain its queue until a nested call returns.
         */
        private static final ThreadLocal<Deque<Lifecycle>> ACTIVE = new ThreadLocal<>();

        /**
         * Optional caller-owned executor for blocking operations.
         */
        private final Executor executor;

        /**
         * Releases the pool or cluster client owned by this instance.
         */
        private final Runnable shutdown;

        /**
         * Number of admitted operations that have not yet released their client.
         */
        private int inFlight;

        /**
         * Shared completion created by the first close request, ending admission.
         */
        private CompletableFuture<Void> closing;

        /**
         * Creates a lifecycle isolated from all other cache instances.
         *
         * @param executor executor for atomic mode, or null for synchronous access
         * @param shutdown backend-specific release operation
         */
        public Lifecycle(Executor executor, Runnable shutdown) {
            this.executor = executor;
            this.shutdown = shutdown;
        }

        /**
         * Tests whether the caller supplied an executor for the full asynchronous contract.
         *
         * @return whether atomic operations are enabled
         */
        public boolean asynchronous() {
            return executor != null;
        }

        /**
         * Admits a command before dispatch. Both executor rejection and command failure release the admission before
         * any dependent completion can run.
         *
         * @param command operation using this cache's client
         * @param <T>     result type
         * @return completion carrying the value or the original failure
         */
        public <T> CompletionStage<T> submit(SupplierX<T> command) {
            synchronized (this) {
                if (closing != null) {
                    return CompletableFuture.failedFuture(new IllegalStateException("Atomic cache is closed"));
                }
                inFlight++;
            }
            CompletableFuture<T> result = new CompletableFuture<>();
            Runnable operation = () -> managed(() -> {
                T value;
                try {
                    value = command.getting();
                } catch (Throwable failure) {
                    finish();
                    result.completeExceptionally(failure);
                    return;
                }
                finish();
                result.complete(value);
            });
            if (executor == null) {
                operation.run();
            } else {
                try {
                    executor.execute(operation);
                } catch (Throwable failure) {
                    finish();
                    result.completeExceptionally(failure);
                }
            }
            return result;
        }

        /**
         * Keeps synchronous dependents of command and shutdown notifications inside the worker scope. A nested close
         * must leave the worker available for commands already queued on the same executor.
         *
         * @param task operation including its completion notification
         */
        private void managed(Runnable task) {
            Deque<Lifecycle> stack = ACTIVE.get();
            if (stack == null) {
                stack = new ArrayDeque<>(2);
                ACTIVE.set(stack);
            }
            stack.push(this);
            try {
                task.run();
            } finally {
                stack.pop();
                if (stack.isEmpty()) {
                    ACTIVE.remove();
                }
            }
        }

        /**
         * Transfers responsibility for shutdown to the last admitted operation when closing.
         */
        private void finish() {
            synchronized (this) {
                if (--inFlight != 0 || closing == null) {
                    return;
                }
            }
            release();
        }

        /**
         * Releases the client outside the monitor and records the outcome for every closer.
         */
        private void release() {
            managed(() -> {
                try {
                    shutdown.run();
                    closing.complete(null);
                } catch (Throwable failure) {
                    closing.completeExceptionally(failure);
                }
            });
        }

        /**
         * Stops admission. The first closer or the last operation owns client release.
         *
         * @param async whether to dispatch idle client release to the configured executor
         * @return the shared completion of client release
         */
        private CompletableFuture<Void> beginClose(boolean async) {
            synchronized (this) {
                if (closing != null) {
                    return closing;
                }
                closing = new CompletableFuture<>();
                if (inFlight != 0) {
                    return closing;
                }
            }
            if (async && asynchronous()) {
                try {
                    executor.execute(this::release);
                } catch (RejectedExecutionException rejected) {
                    release();
                }
            } else {
                release();
            }
            return closing;
        }

        /**
         * Initiates shutdown without waiting for admitted commands. An idle client is released on the configured
         * executor, falling back to the caller if there is no executor or it rejects the task.
         *
         * @return a read-only view reporting completion or failure of the client release
         */
        public CompletionStage<Void> closeAsync() {
            return beginClose(true).minimalCompletionStage();
        }

        /**
         * Waits for release outside managed callbacks. Distinct executors can delegate to the same worker, so a
         * callback must leave pending asynchronous work free to drain. Use {@link #closeAsync()} for its outcome.
         */
        @Override
        public void close() {
            CompletableFuture<Void> completion = beginClose(false);
            if (!completion.isDone()) {
                Deque<Lifecycle> stack = ACTIVE.get();
                if (stack != null && (asynchronous() || stack.contains(this))) {
                    return;
                }
            }
            try {
                completion.join();
            } catch (CompletionException failure) {
                if (executor == null && failure.getCause() instanceof RuntimeException cause) {
                    throw cause;
                }
                if (executor == null && failure.getCause() instanceof Error cause) {
                    throw cause;
                }
                throw failure;
            }
        }

    }

}
