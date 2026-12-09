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
package org.miaixz.bus.starter.vortex;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import lombok.Getter;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.starter.GeniusBuilder;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.magic.Performance;
import org.miaixz.bus.vortex.registry.GrpcRegistry;

/**
 * Binds the Vortex listener, native gRPC, routing registry and runtime capacity settings.
 *
 * @author Kimi Liu
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(GeniusBuilder.VORTEX)
public class VortexProperties {

    /**
     * Whether Vortex integration is enabled.
     */
    private boolean enabled;

    /**
     * The service port, specifying the port number the server listens on.
     */
    private int port = 8765;

    /**
     * The service path, specifying the access path for the server.
     */
    private String path;

    /**
     * A condition to enable or disable custom Spring MVC configuration handling.
     */
    private boolean condition;

    /**
     * Rate limiting configuration, initialized by default.
     */
    private Args.Limit limit = Args.Limit.builder().build();

    /**
     * Capacity, memory, streaming, download and outbound connection settings.
     * <p>
     * The defaults admit 5000 complete request lifecycles while bounding every body category independently.
     */
    private Performance performance = Performance.builder().build();

    /**
     * Asset registry runtime configuration.
     */
    private Assets assets = new Assets();

    /**
     * Native gRPC forwarding on the existing listener.
     */
    private Grpc grpc = new Grpc();

    /**
     * Initializes Vortex properties with the documented transport and asset refresh defaults.
     */
    public VortexProperties() {
        // No initialization required.
    }

    /**
     * Validates bound values and cross-field capacity invariants before shared runtime resources are created.
     * <p>
     * In addition to positive ranges, this ensures child streaming limits fit under their parent limit, each byte
     * budget can hold one maximum body, and all logical byte budgets together remain within one-sixteenth of the JVM
     * maximum heap. When native gRPC is enabled, it also validates listener limits, timeout values and permitted fixed
     * upstream origins.
     */
    public void validate() {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("bus.vortex.port must be in 1..65535");
        }
        if (performance == null || performance.getMaxRequestSize() <= 0 || performance.getMaxMultipartRequestSize() <= 0
                || performance.getMultipartMemoryThresholdBytes() <= 0
                || performance.getMultipartMemoryThresholdBytes() > performance.getMaxBufferedRequestSize()
                || performance.getMaxBufferedRequestSize() <= 0 || performance.getMaxBufferedResponseSize() <= 0
                || performance.getMaxTransformResponseSize() <= 0
                || performance.getRequestBufferBudgetBytes() < performance.getMaxBufferedRequestSize()
                || performance.getResponseBufferBudgetBytes() < performance.getMaxBufferedResponseSize()
                || performance.getTransformBufferBudgetBytes() < performance.getMaxTransformResponseSize()
                || performance.getMaxBufferedRequestSize() > performance.getMaxRequestSize()
                || performance.getMaxInFlightRequests() <= 0 || performance.getMaxTotalStreamingRequests() <= 0
                || performance.getMaxTotalStreamingRequests() > performance.getMaxInFlightRequests()
                || performance.getMaxDownloadRequests() <= 0
                || performance.getMaxDownloadRequests() > performance.getMaxTotalStreamingRequests()
                || performance.getMaxRealtimeStreamingRequests() <= 0
                || performance.getMaxRealtimeStreamingRequests() > performance.getMaxTotalStreamingRequests()
                || performance.getBufferAcquireTimeoutSeconds() <= 0 || performance.getMemorySampleIntervalMillis() <= 0
                || performance.getWriteBufferLowWatermarkBytes() <= 0
                || performance.getWriteBufferHighWatermarkBytes() <= performance.getWriteBufferLowWatermarkBytes()
                || performance.getDownloadNoProgressTimeoutSeconds() <= 0
                || performance.getDownloadMinimumBytesPerSecond() <= 0
                || performance.getDirectMemoryHighWatermark() <= 0
                || performance.getDirectMemoryHighWatermark() >= 0.90d || performance.getDirectMemoryLowWatermark() < 0
                || performance.getDirectMemoryLowWatermark() >= performance.getDirectMemoryHighWatermark()
                || performance.getMaxConnections() <= 0 || performance.getPendingAcquireTimeoutSeconds() <= 0
                || performance.getPendingAcquireMaxCount() < 0 || performance.getOutboundRetryBackoffMillis() <= 0
                || performance.getMaxRetries() < 0 || performance.getMaxRetries() > 2
                || performance.getOutboundRetryMaxBackoffMillis() < performance.getOutboundRetryBackoffMillis()
                || performance.getOutboundMaxIdleSeconds() <= 0 || performance.getOutboundMaxLifeMinutes() <= 0
                || performance.getOutboundEvictSeconds() <= 0 || performance.getMaxProducerCacheSize() <= 0
                || performance.getCacheSize() <= 0 || performance.getCacheExpireMs() <= 0
                || performance.getSyncIntervalSeconds() <= 0 || performance.getStartupDelaySeconds() < 0) {
            throw new IllegalArgumentException("bus.vortex performance limits and timeouts are invalid");
        }
        if (grpc == null || grpc.enabled && (grpc.maxHeaderListBytes <= Normal._0
                || grpc.maxStreamsPerConnection <= Normal._0 || grpc.maxConcurrentCalls <= Normal._0
                || grpc.maxConcurrentCalls > performance.getMaxInFlightRequests()
                || grpc.maxConcurrentAuthorization <= Normal._0
                || grpc.maxConcurrentAuthorization > grpc.maxConcurrentCalls
                || invalid(grpc.authorizationTimeout) || invalid(grpc.responseIdleTimeout)
                || invalid(grpc.maxCallDuration) || invalid(grpc.snapshotMaxAge)
                || grpc.allowedFixedUpstreams == null)) {
            throw new IllegalArgumentException("bus.vortex.grpc limits and durations are invalid");
        }
        if (grpc.enabled) {
            grpc.allowedFixedUpstreams.values().forEach(origins -> origins.forEach(GrpcRegistry::parseOrigin));
        }
        long logicalBufferedBytes = Math.addExact(
                Math.addExact(performance.getRequestBufferBudgetBytes(), performance.getResponseBufferBudgetBytes()),
                performance.getTransformBufferBudgetBytes());
        long heapSafeBufferedBytes = Runtime.getRuntime().maxMemory() / 16L;
        if (logicalBufferedBytes > heapSafeBufferedBytes) {
            throw new IllegalArgumentException(
                    "bus.vortex logical buffered-byte budgets must not exceed 1/16 of the JVM maximum heap ("
                            + heapSafeBufferedBytes + " bytes)");
        }
        if (assets == null || assets.getIncrementalRefreshIntervalSeconds() <= 0
                || assets.getFullCalibrationIntervalSeconds() <= 0 || assets.getModifiedOverlapMs() <= 0
                || assets.getRefreshStartupDelaySeconds() < 0) {
            throw new IllegalArgumentException("bus.vortex.assets refresh limits are invalid");
        }
    }

    /**
     * Checks whether a gRPC timeout is missing or outside the supported duration range.
     *
     * @param value configured duration
     * @return whether the duration is invalid
     */
    private static boolean invalid(Duration value) {
        return value == null || value.isNegative() || value.isZero()
                || value.compareTo(Duration.ofDays(365)) > Normal._0;
    }

    /**
     * Asset registry refresh settings.
     *
     * @author Kimi Liu
     */
    @Getter
    @Setter
    public static class Assets {

        /**
         * Whether periodic asset registry refresh is enabled.
         */
        private boolean refreshEnabled = true;

        /**
         * Incremental refresh interval in seconds.
         */
        private int incrementalRefreshIntervalSeconds = 60;

        /**
         * Full calibration refresh interval in seconds.
         */
        private int fullCalibrationIntervalSeconds = 600;

        /**
         * Modified-time overlap window in milliseconds for incremental refresh queries.
         */
        private long modifiedOverlapMs = 3000L;

        /**
         * Whether to run full calibration after startup.
         */
        private boolean fullCalibrationOnStartup = true;

        /**
         * Startup delay before asset registry refresh begins, in seconds.
         */
        private int refreshStartupDelaySeconds = 10;

        /**
         * Registry method used to resolve public slug forwarding assets. Blank disables registry-backed slug
         * forwarding.
         */
        private String slugMethod;

        /**
         * Initializes asset refresh settings with refresh enabled and the default interval.
         */
        public Assets() {
            // No initialization required.
        }

    }

    /**
     * Settings for native gRPC forwarding on the shared listener. Transport limits and time budgets apply to each
     * running listener, and the fixed-origin allowlist is keyed by canonical application ID.
     */
    @Getter
    @Setter
    public static class Grpc {

        /**
         * Maximum decoded HTTP/2 header list size in bytes.
         */
        private int maxHeaderListBytes = Normal._16384;
        /**
         * Maximum number of concurrent HTTP/2 streams on one client connection.
         */
        private int maxStreamsPerConnection = Normal._64;
        /**
         * Maximum number of simultaneous client credential checks on this listener.
         */
        private int maxConcurrentAuthorization = Normal._32;
        /**
         * Maximum time allowed for one client credential check.
         */
        private Duration authorizationTimeout = Duration.ofSeconds(Normal._2);
        /**
         * Maximum native call duration from request setup through response writing. A shorter client timeout takes
         * precedence.
         */
        private Duration maxCallDuration = Duration.ofMinutes(Normal._10);
        /**
         * Maximum permitted age of the last asset publication at native route resolution and target confirmation.
         */
        private Duration snapshotMaxAge = Duration.ofMinutes(Normal._3);
        /**
         * Fixed upstream origins allowed for each canonical application ID.
         */
        private Map<String, List<String>> allowedFixedUpstreams = Map.of();

        /**
         * Whether the shared listener accepts native gRPC over cleartext HTTP/2. Defaults to disabled.
         */
        private boolean enabled;

        /**
         * Maximum number of concurrent native gRPC calls on this listener, including calls awaiting upstream DATA.
         */
        private int maxConcurrentCalls = Normal._128;

        /**
         * Maximum interval between network reads from an upstream gRPC response.
         */
        private Duration responseIdleTimeout = Duration.ofMinutes(Normal._2);

    }

}
