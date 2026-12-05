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
package org.miaixz.bus.metrics;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToDoubleFunction;

import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.metrics.guard.ProviderLease;
import org.miaixz.bus.metrics.nimble.*;
import org.miaixz.bus.metrics.observe.slo.SloTracker;
import org.miaixz.bus.metrics.observe.tag.Tag;

/**
 * Static facade for bus-metrics. The sole public entry point for application code.
 * <p>
 * Provider is resolved via SPI ({@code NativeProvider} by default). Call {@link #setProvider} to override at startup
 * (e.g. from Spring auto-configuration).
 * <p>
 * Usage examples:
 *
 * <pre>{@code
 * Metrics.counter("order.created", "region", "cn").increment();
 *
 * Meter qps = Metrics.meter("http.requests", "method", "GET");
 * qps.increment();
 * double rps = qps.oneMinuteRate();
 *
 * Metrics.timer("payment.process").onViolation(0.99, 500, MILLIS, 100, e -> alert(e));
 *
 * LlmSample s = Metrics.llmTimer("ai.chat").start("claude-opus-4-6", "anthropic", "chat");
 * s.recordFirstToken();
 * s.stop(inputTokens, outputTokens, stopReason);
 * }</pre>
 *
 * @author Kimi Liu
 */
public class Metrics {

    /**
     * Initial facade state before a provider is resolved or installed.
     */
    private static final State EMPTY = new State(Mode.EMPTY, null, null, null);

    /**
     * Atomically managed provider and lease ownership state.
     */
    private static final AtomicReference<State> STATE = new AtomicReference<>(EMPTY);

    /**
     * Constructs a new Metrics instance.
     */
    public Metrics() {
        // No initialization required.
    }

    /**
     * Returns the active provider, loading it via SPI on first call.
     *
     * @return the current {@link Provider}
     */
    public static Provider getProvider() {
        while (true) {
            State current = STATE.get();
            if (current.provider != null) {
                return current.provider;
            }
            Logger.info(true, "Metrics", "Metrics provider initialization started");
            Provider provider = Objects.requireNonNull(Factory.get(), "Metrics SPI provider must not be null");
            State initialized = new State(Mode.SPI_DEFAULT, provider, null, null);
            if (STATE.compareAndSet(current, initialized)) {
                Logger.info(
                        false,
                        "Metrics",
                        "Metrics provider initialization finished: providerClass={}",
                        provider.getClass().getName());
                return provider;
            }
        }
    }

    /**
     * Override the provider. Typically called by Spring auto-configuration.
     *
     * @param provider metrics provider
     */
    public static void setProvider(Provider provider) {
        Logger.info(
                true,
                "Metrics",
                "Metrics provider override started: providerClass={}",
                null == provider ? null : provider.getClass().getName());
        STATE.set(provider == null ? EMPTY : new State(Mode.EXPLICIT, provider, null, null));
        Logger.info(
                false,
                "Metrics",
                "Metrics provider override finished: providerClass={}",
                null == provider ? null : provider.getClass().getName());
    }

    /**
     * Temporarily installs a provider for an owning runtime such as one Spring application context.
     * <p>
     * A lease may replace the lazy SPI default, or wrap an explicitly installed identical instance. It never silently
     * replaces a different explicit or leased provider.
     *
     * @param provider provider to install
     * @param owner    identity token for the owning runtime
     * @return compare-and-restore lease
     * @throws IllegalStateException if a different explicit provider or another active lease already owns the facade
     */
    public static ProviderLease installProvider(Provider provider, Object owner) {
        Provider checkedProvider = Objects.requireNonNull(provider, "Metrics provider must not be null");
        Object checkedOwner = Objects.requireNonNull(owner, "Metrics provider owner must not be null");
        while (true) {
            State previous = STATE.get();
            if (previous.mode == Mode.EXPLICIT && previous.provider != checkedProvider) {
                throw new IllegalStateException(
                        "Cannot install metrics Provider because a different explicit Provider is active: "
                                + previous.provider.getClass().getName());
            }
            if (previous.mode == Mode.LEASED) {
                throw new IllegalStateException(
                        "Cannot install metrics Provider because another owner already holds the lease");
            }
            Object leaseToken = new Object();
            State installed = new State(Mode.LEASED, checkedProvider, checkedOwner, leaseToken);
            if (STATE.compareAndSet(previous, installed)) {
                Logger.info(
                        false,
                        "Metrics",
                        "Metrics provider lease installed: providerClass={}, previousState={}",
                        checkedProvider.getClass().getName(),
                        previous.mode);
                return new ProviderLease(checkedOwner, checkedProvider, previous,
                        () -> restoreLease(checkedOwner, checkedProvider, leaseToken, previous));
            }
        }
    }

    /**
     * Restores the state captured by a provider lease when ownership still matches.
     *
     * @param owner      lease owner identity
     * @param provider   leased provider
     * @param leaseToken unique lease token
     * @param previous   state captured before installation
     */
    private static void restoreLease(Object owner, Provider provider, Object leaseToken, State previous) {
        while (true) {
            State current = STATE.get();
            if (current.mode != Mode.LEASED || current.owner != owner || current.provider != provider
                    || current.leaseToken != leaseToken) {
                return;
            }
            if (STATE.compareAndSet(current, previous)) {
                Logger.info(
                        false,
                        "Metrics",
                        "Metrics provider lease restored previous state: providerClass={}, restoredState={}",
                        provider.getClass().getName(),
                        previous.mode);
                return;
            }
        }
    }

    /**
     * Converts flat key-value string pairs into a {@link Tag} array.
     *
     * @param kvPairs alternating key, value strings (must be even length)
     * @return tag array
     * @throws IllegalArgumentException if {@code kvPairs} length is odd
     */
    public static Tag[] tags(String... kvPairs) {
        if (kvPairs == null || kvPairs.length == 0) {
            return new Tag[0];
        }
        if (kvPairs.length % 2 != 0) {
            Logger.warn(
                    false,
                    "Metrics",
                    "Metric tag conversion failed: pairCount={}, reason=odd-length",
                    kvPairs.length);
            throw new IllegalArgumentException("Tags must be key-value pairs (even number of strings)");
        }
        Tag[] result = new Tag[kvPairs.length / 2];
        for (int i = 0; i < kvPairs.length; i += 2) {
            result[i / 2] = Tag.of(kvPairs[i], kvPairs[i + 1]);
        }
        return result;
    }

    /**
     * Returns a {@link Counter} for the given name and tags.
     *
     * @param name   metric name
     * @param kvTags alternating key-value tag pairs
     * @return counter instance
     */
    public static Counter counter(String name, String... kvTags) {
        return getProvider().counter(name, tags(kvTags));
    }

    /**
     * Connects standard Bus errors to the active metrics provider. Terminal failures and failed attempts use separate
     * counter names and stable component, operation and error type tags.
     *
     * @return subscription to close before shutting down the metrics integration
     */
    public static ErrorBoundary.Subscription observeErrors() {
        return ErrorBoundary.subscribeStandard(
                event -> counter(
                        event.terminal() ? "bus.errors.failures" : "bus.errors.attempts",
                        "component",
                        event.context().listener(),
                        "operation",
                        event.context().protocol(),
                        "error.type",
                        event.type().id()).increment());
    }

    /**
     * Returns a {@link Meter} (EWMA rate) for the given name and tags.
     *
     * @param name   metric name
     * @param kvTags alternating key-value tag pairs
     * @return meter instance
     */
    public static Meter meter(String name, String... kvTags) {
        return getProvider().meter(name, tags(kvTags));
    }

    /**
     * Returns a {@link RatePair} tracking success and error rates.
     *
     * @param name   metric name
     * @param kvTags alternating key-value tag pairs
     * @return rate pair instance
     */
    public static RatePair ratePair(String name, String... kvTags) {
        return getProvider().ratePair(name, tags(kvTags));
    }

    /**
     * Registers a pull-based {@link Gauge} backed by a state object.
     *
     * @param name   metric name
     * @param obj    state object to sample
     * @param fn     function extracting a double from the state object
     * @param kvTags alternating key-value tag pairs
     * @param <T>    type of the state object
     * @return gauge instance
     */
    public static <T> Gauge gauge(String name, T obj, ToDoubleFunction<T> fn, String... kvTags) {
        return getProvider().gauge(name, obj, fn, tags(kvTags));
    }

    /**
     * Returns a {@link Timer} for the given name and tags.
     *
     * @param name   metric name
     * @param kvTags alternating key-value tag pairs
     * @return timer instance
     */
    public static Timer timer(String name, String... kvTags) {
        return getProvider().timer(name, tags(kvTags));
    }

    /**
     * Returns a {@link Histogram} for the given name and tags.
     *
     * @param name   metric name
     * @param kvTags alternating key-value tag pairs
     * @return histogram instance
     */
    public static Histogram histogram(String name, String... kvTags) {
        return getProvider().histogram(name, tags(kvTags));
    }

    /**
     * Returns an {@link LlmTimer} for recording LLM call metrics (TTFT, ITL, tokens, cost).
     *
     * @param name   metric name prefix
     * @param kvTags alternating key-value tag pairs
     * @return LLM timer instance
     */
    public static LlmTimer llmTimer(String name, String... kvTags) {
        return getProvider().llmTimer(name, tags(kvTags));
    }

    /**
     * Returns the {@link SloTracker} from the active provider.
     *
     * @return SLO tracker instance
     */
    public static SloTracker slo() {
        return getProvider().sloTracker();
    }

    /**
     * Provider facade ownership modes.
     *
     * @author Kimi Liu
     */
    private enum Mode {
        /**
         * No provider has been resolved.
         */
        EMPTY,
        /**
         * Provider was loaded lazily through the compatibility SPI.
         */
        SPI_DEFAULT,
        /**
         * Provider was installed explicitly through the compatibility facade.
         */
        EXPLICIT,
        /**
         * Provider is temporarily owned by a reversible runtime lease.
         */
        LEASED
    }

    /**
     * Immutable provider facade state.
     *
     * @param mode       ownership mode
     * @param provider   active provider, or {@code null}
     * @param owner      lease owner, or {@code null}
     * @param leaseToken unique lease token, or {@code null}
     * @author Kimi Liu
     */
    private record State(Mode mode, Provider provider, Object owner, Object leaseToken) {
    }

}
