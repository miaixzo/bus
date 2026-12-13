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

import org.miaixz.bus.core.Lifecycle;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.vortex.magic.Metrics;
import org.miaixz.bus.vortex.magic.Transmit;
import org.miaixz.bus.vortex.provider.MetricsProvider;
import org.miaixz.bus.vortex.provider.ProcessProvider;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * A central, in-memory registry that provides a consolidated, real-time view of the status and metrics of all managed
 * services.
 * <p>
 * This service is intended to be used by management APIs. It orchestrates calls to the {@link AssetsRegistry},
 * {@link ProcessProvider}, and {@link MetricsProvider} to build a comprehensive {@link Transmit} for each configured
 * service.
 *
 * @author Kimi Liu
 */
public class ServerRegistry {

    /**
     * The registry for static API asset configurations.
     */
    private final AssetsRegistry assetsRegistry;

    /**
     * The provider for managing service process lifecycles (e.g., start, stop, status).
     */
    private final ProcessProvider processProvider;

    /**
     * The provider for fetching dynamic process performance metrics (e.g., CPU, memory).
     */
    private final MetricsProvider metricsProvider;

    /**
     * Constructs a new {@code ServerRegistry}.
     *
     * @param assetsRegistry  The registry for static API asset configurations.
     * @param processProvider The provider for managing service process lifecycles.
     * @param metricsProvider The provider for fetching process performance metrics.
     */
    public ServerRegistry(AssetsRegistry assetsRegistry, ProcessProvider processProvider,
            MetricsProvider metricsProvider) {
        this.assetsRegistry = assetsRegistry;
        this.processProvider = processProvider;
        this.metricsProvider = metricsProvider;
    }

    /**
     * Retrieves a list of all configured servers, enriched with their current runtime status and performance metrics.
     *
     * @return A {@code Flux} emitting a {@link Transmit} for each configured server.
     */
    public Flux<Transmit> getAllServerStatus() {
        FunctionX<Assets, Mono<Transmit>> status = this::buildServerStatusView;
        return Mono.fromCallable(() -> assetsRegistry.getAll()).subscribeOn(Schedulers.boundedElastic())
                .flatMapIterable(assets -> assets).flatMap(status);
    }

    /**
     * Builds a comprehensive status view for a single service by combining its static configuration with its dynamic
     * runtime data.
     *
     * @param assets The static configuration for the service.
     * @return A {@code Mono} emitting the consolidated {@link Transmit}.
     */
    private Mono<Transmit> buildServerStatusView(Assets assets) {
        Mono<Lifecycle.State> statusMono = processProvider.getStatus(assets).defaultIfEmpty(Lifecycle.State.UNKNOWN);
        Mono<Metrics> metricsMono = metricsProvider.getMetrics(assets.getId())
                .defaultIfEmpty(Metrics.builder().cpu(0).memory(0).build());

        return Mono.zip(statusMono, metricsMono, (status, metrics) -> new Transmit(assets.getName(), metrics, status));
    }

}
