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
package org.miaixz.bus.vortex.routing.mq;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;

import org.miaixz.bus.cache.CacheX;
import org.miaixz.bus.cache.magic.CacheExpire;
import org.miaixz.bus.cache.nimble.CaffeineCache;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.data.id.ID;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.registry.ServiceRoutes;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.mq.MQConfig;
import org.miaixz.bus.extra.mq.MQFactory;
import org.miaixz.bus.extra.mq.MQProvider;
import org.miaixz.bus.extra.mq.Message;
import org.miaixz.bus.extra.mq.Producer;
import org.miaixz.bus.extra.mq.RawMessage;
import org.miaixz.bus.extra.mq.provider.activemq.ActiveMQProvider;
import org.miaixz.bus.extra.mq.provider.kafka.KafkaProvider;
import org.miaixz.bus.extra.mq.provider.rabbitmq.RabbitMQProvider;
import org.miaixz.bus.extra.mq.provider.rocketmq.RocketMQProvider;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Delivery;
import org.miaixz.bus.vortex.Egress;
import org.miaixz.bus.vortex.Egress.Authorization;
import org.miaixz.bus.vortex.Executor;
import org.miaixz.bus.vortex.Holder;
import org.miaixz.bus.vortex.magic.Performance;
import org.miaixz.bus.vortex.routing.Coordinator;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Translates MQ routes into broker messages and returns their JSON acknowledgments.
 * <p>
 * Producer resources are owned by {@link Egress.Mq}. The configured buffered and realtime modes both return one
 * acknowledgment. Download mode is rejected.
 *
 * @author Kimi Liu
 */
public class MqExecutor extends Coordinator<String, ServerResponse> {

    /**
     * Outbound message delivery and producer lifecycle.
     */
    private final Egress.Mq mq;

    /**
     * Creates an executor with its own MQ resources for standalone use.
     */
    public MqExecutor() {
        this(new Egress.Mq());
    }

    /**
     * Creates an executor using the configured MQ resource owner.
     *
     * @param mq outbound MQ resource owner
     */
    public MqExecutor(Egress.Mq mq) {
        this.mq = Objects.requireNonNull(mq);
    }

    /**
     * Executes an MQ request using the provided context and String payload.
     * <p>
     * This method is required by the {@link Executor} interface. It sends the message to the MQ broker and selects the
     * configured acknowledgment branch. MQ acknowledgments are always small, single JSON documents; they do not hold a
     * long-lived response stream.
     *
     * @param context The request context containing the assets configuration
     * @param input   The String payload to send to the message queue
     * @return A Mono emitting the ServerResponse acknowledgment
     */
    @Override
    public Mono<ServerResponse> execute(Context context, String input) {
        return execute(context, input, HttpHeaders.EMPTY);
    }

    /**
     * Publishes the qualified request with its headers available to the framework's outbound credential policy.
     *
     * @param context qualified gateway context
     * @param input   message payload
     * @param headers qualified inbound headers
     * @return broker acknowledgment
     */
    public Mono<ServerResponse> execute(Context context, String input, HttpHeaders headers) {
        Assets assets = context.getAssets();
        Mono<String> ackMono = send(assets, input, headers);

        Delivery delivery = Delivery.of(assets.getStream());
        if (delivery == Delivery.DOWNLOAD) {
            return Mono.error(new IllegalStateException("MQ acknowledgements do not support download mode"));
        }
        boolean isStreaming = delivery == Delivery.STREAMING;

        if (isStreaming) {
            return executeStreaming(ackMono, assets);
        } else {
            return executeBuffering(ackMono);
        }
    }

    /**
     * Executes the realtime acknowledgment branch.
     * <p>
     * The broker API produces one acknowledgment value, so this branch returns one bounded JSON document rather than a
     * long-lived data-buffer stream.
     *
     * @param ackMono The mono containing the acknowledgment JSON
     * @param assets  The asset configuration
     * @return a single-value JSON response
     */
    private Mono<ServerResponse> executeStreaming(Mono<String> ackMono, Assets assets) {
        return ackMono.flatMap(ack -> {
            Logger.info(
                    false,
                    "Vortex",
                    "Message forwarded to MQ topic: protocol=mq, event=MQ_SUCCESS_STREAM, topic={}, mode=streaming",
                    assets.getMethod());

            return ServerResponse.ok().header(Http.Header.CONTENT_TYPE, MediaType.APPLICATION_JSON).bodyValue(ack);
        });
    }

    /**
     * Executes the MQ acknowledgment in buffering mode.
     * <p>
     * Returns the acknowledgment as a buffered JSON response.
     *
     * @param ackMono The mono containing the acknowledgment JSON
     * @return A buffered ServerResponse
     */
    private Mono<ServerResponse> executeBuffering(Mono<String> ackMono) {
        return ackMono.flatMap(ack -> {
            Logger.info(false, "Vortex", "Message accepted for buffered delivery: protocol=mq");

            return ServerResponse.ok().header(Http.Header.CONTENT_TYPE, MediaType.APPLICATION_JSON).bodyValue(ack);
        });
    }

    /**
     * Asynchronously executes a message queue operation, defined by the provided {@link Assets}.
     *
     * @param assets  The configuration containing the MQ broker details (host, port) and topic.
     * @param payload The string content of the message to be sent.
     * @return A {@code Mono<String>} that emits the acknowledgment JSON when the message is sent successfully.
     */
    public Mono<String> send(Assets assets, String payload) {
        return send(assets, payload, HttpHeaders.EMPTY);
    }

    /**
     * Sends a message and keeps acknowledgment rendering separate from credential selection.
     *
     * @param assets  qualified MQ route
     * @param payload message body
     * @param headers qualified request headers
     * @return serialized acknowledgment
     */
    private Mono<String> send(Assets assets, String payload, HttpHeaders headers) {
        return mq.send(assets, headers, payload.getBytes(Charset.UTF_8))
                .then(Mono.fromSupplier(() -> JsonKit.toJsonString(Map.of("status", "Request forwarded to MQ"))));
    }

    /**
     * Releases this executor's MQ resources when the executor is disposed directly.
     *
     * @return completion after the MQ resource owner begins shutdown
     */
    @Override
    public Mono<ServerResponse> destroy() {
        return Mono.fromRunnable(mq::close).subscribeOn(Schedulers.boundedElastic()).then(Mono.empty());
    }

    /**
     * Owns broker resolution, producer pooling and the worker lifecycle for message delivery.
     */
    public static class Transport implements AutoCloseable {

        /**
         * Reports producer cleanup failures without interrupting release of other producers.
         */
        private static final ComponentFailure FAILURES = new ComponentFailure("vortex", "mq-cleanup");

        /**
         * MQ modes supported by the gateway's native message delivery.
         */
        private static final Set<Authorization> AUTHORIZATION_MODES = Set
                .of(Authorization.NONE, Authorization.RELAY, Authorization.EXCHANGE);

        /**
         * Broker resources cached by destination and synchronized to protect active sends during eviction.
         */
        private final CacheX<Destination, CachedProducer> producerCache;

        /**
         * Worker pool that drains accepted sends before closing the producer cache.
         */
        private final ThreadPoolExecutor workers;

        /**
         * Maximum wait for accepted MQ sends on shutdown.
         */
        private final int shutdownSeconds;

        /**
         * Creates the bounded producer cache and the dedicated sending pool.
         */
        public Transport() {
            this.producerCache = new CaffeineCache<>(Holder.getMaxProducerCacheSize(), CacheExpire.FOREVER,
                    Runnable::run, (key, entry) -> {
                        entry.evicted = true;
                        if (entry.activeSends == 0) {
                            closeEntry(entry);
                        }
                    });

            Performance performance = Holder.get();
            int processors = Runtime.getRuntime().availableProcessors();
            int core = performance.getMqCoreThreads() == 0 ? processors * 2 : performance.getMqCoreThreads();
            int maximum = performance.getMqMaxThreads() == 0 ? Math.max(core, processors * 4)
                    : performance.getMqMaxThreads();
            this.shutdownSeconds = performance.getMqShutdownSeconds();
            this.workers = new ThreadPoolExecutor(core, maximum, performance.getMqWorkerIdleSeconds(), TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(performance.getMqQueueCapacity()), task -> {
                        Thread thread = new Thread(task, "vortex-mq-producer-pool");
                        thread.setDaemon(true);
                        thread.setPriority(Thread.NORM_PRIORITY);
                        return thread;
                    }, new ThreadPoolExecutor.AbortPolicy()) {

                /**
                 * Closes the cache after all admitted sends have finished.
                 */
                @Override
                protected void terminated() {
                    synchronized (producerCache) {
                        producerCache.clear();
                    }
                    Logger.info(false, "Vortex", "MQ resources stopped: protocol=mq");
                }

            };
        }

        /**
         * Sends a qualified gateway request to its selected broker and topic. Enabled credentials travel solely in
         * native message metadata.
         *
         * @param asset   qualified broker route
         * @param headers qualified request headers
         * @param payload unchanged message payload
         * @return completion after the producer accepts the message
         */
        public Mono<Void> send(Assets asset, org.springframework.http.HttpHeaders headers, byte[] payload) {
            return Mono.defer(() -> {
                URI endpoint = asset.getInstances() == null ? ServiceRoutes.endpoint(asset)
                        : ServiceRoutes.resolve(asset);
                Options options = Egress.configuration(asset.getMetadata(), Options.class);
                Broker provider = Broker.of(endpoint, options == null ? null : options.provider());
                String broker = provider.address(endpoint);
                Map<String, String> properties = options == null || options.properties() == null ? Map.of()
                        : Map.copyOf(options.properties());
                String producerGroup = options == null ? null : options.producerGroup();
                Authorization authorization = options == null ? Authorization.NONE
                        : Authorization.read(options.authorization(), Authorization.NONE, AUTHORIZATION_MODES);
                return switch (authorization) {
                    case NONE -> send(
                            broker,
                            provider,
                            properties,
                            producerGroup,
                            new RawMessage(asset.getMethod(), payload));
                    case RELAY -> send(
                            broker,
                            provider,
                            properties,
                            producerGroup,
                            message(asset, payload, Authorization.relay(headers)));
                    case EXCHANGE -> {
                        if (options.tokenExchange() == null) {
                            yield Mono.error(new IllegalArgumentException("Missing MQ token exchange configuration"));
                        }
                        yield Authorization.exchange(headers, options.tokenExchange(), Egress.timeoutSeconds(asset))
                                .flatMap(
                                        token -> send(
                                                broker,
                                                provider,
                                                properties,
                                                producerGroup,
                                                message(asset, payload, token)));
                    }
                    case PROVIDER -> Mono.error(new IllegalArgumentException("Unsupported MQ authorization mode"));
                };
            });
        }

        /**
         * Builds the native broker message after selecting the standard credential for this send.
         *
         * @param asset         qualified MQ route
         * @param payload       unchanged message payload
         * @param authorization selected standard Authorization value
         * @return message with a single credential header
         */
        private static RawMessage message(Assets asset, byte[] payload, String authorization) {
            return new RawMessage(asset.getMethod(), payload,
                    Map.of(org.springframework.http.HttpHeaders.AUTHORIZATION, authorization));
        }

        /**
         * Sends a message using a cached producer on the MQ worker pool.
         *
         * @param brokerUrl broker address and port
         * @param message   message to send
         * @return completion after the producer accepts the message
         */
        public Mono<Void> send(String brokerUrl, Message message) {
            URI endpoint = URI.create(brokerUrl);
            Broker provider = Broker.of(endpoint, null);
            return send(provider.address(endpoint), provider, Map.of(), null, message);
        }

        /**
         * Enqueues a message for the previously selected provider and destination.
         *
         * @param brokerUrl     validated native broker address
         * @param broker        selected provider
         * @param properties    adapter-specific settings
         * @param producerGroup configured RocketMQ producer group, or {@code null} to generate one
         * @param message       message and native headers
         * @return completion of the send
         */
        private Mono<Void> send(
                String brokerUrl,
                Broker broker,
                Map<String, String> properties,
                String producerGroup,
                Message message) {
            return Mono.create(sink -> {
                try {
                    workers.execute(() -> {
                        try {
                            sendMessage(brokerUrl, broker, properties, producerGroup, message);
                            sink.success();
                        } catch (Throwable error) {
                            sink.error(error);
                        }
                    });
                } catch (RejectedExecutionException error) {
                    sink.error(error);
                }
            });
        }

        /**
         * Pins the producer until the blocking send finishes so cache eviction can defer closing it.
         *
         * @param brokerUrl     broker address and port
         * @param broker        selected broker provider
         * @param properties    adapter-specific settings
         * @param producerGroup configured RocketMQ producer group, or {@code null} to generate one
         * @param message       message to send
         */
        private void sendMessage(
                String brokerUrl,
                Broker broker,
                Map<String, String> properties,
                String producerGroup,
                Message message) {
            boolean headed = !message.headers().isEmpty();
            String topic = headed && broker == Broker.ACTIVEMQ ? message.topic() : null;
            var destination = new Destination(brokerUrl, broker, properties, producerGroup, topic);
            CachedProducer entry;
            synchronized (producerCache) {
                entry = producerCache.read(destination);
                if (entry == null) {
                    Logger.info(true, "Vortex", "Creating MQ producer: brokerUrlChars={}", brokerUrl.length());
                    Properties settings = new Properties();
                    settings.putAll(properties);
                    MQProvider provider = MQFactory.createEngine(
                            MQConfig.of(brokerUrl).setCustomEngine(broker.engine).setProperties(settings));
                    try {
                        if (provider instanceof RocketMQProvider rocket) {
                            rocket.setProducerGroup(StringKit.isBlank(producerGroup) ? ID.objectId() : producerGroup);
                        }
                        Producer producer = topic == null ? provider.getProducer() : provider.getProducer(topic);
                        entry = new CachedProducer(provider, Objects.requireNonNull(producer));
                        // Admission may evict the new producer immediately. Pin it before publishing.
                        entry.activeSends++;
                        producerCache.write(destination, entry, CacheExpire.FOREVER);
                    } catch (RuntimeException | Error error) {
                        if (provider instanceof AutoCloseable resource) {
                            closeResource(resource);
                        }
                        throw error;
                    }
                } else {
                    entry.activeSends++;
                }
            }
            try {
                synchronized (entry) {
                    if (headed && !entry.producer.headers()) {
                        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
                    }
                    entry.producer.send(message);
                }
            } finally {
                boolean close;
                synchronized (producerCache) {
                    close = --entry.activeSends == 0 && entry.evicted;
                }
                if (close) {
                    closeEntry(entry);
                }
            }
        }

        /**
         * Closes the producer and any connections owned by its provider.
         *
         * @param entry retired broker resources
         */
        private void closeEntry(CachedProducer entry) {
            closeResource(entry.producer);
            if (entry.provider instanceof AutoCloseable resource && resource != entry.producer) {
                closeResource(resource);
            }
        }

        /**
         * Closes one MQ resource and reports cleanup failures.
         *
         * @param resource producer or provider
         */
        private void closeResource(AutoCloseable resource) {
            try {
                resource.close();
            } catch (Exception error) {
                FAILURES.failed(Errors.Type.IO_FAILURE, error);
            }
        }

        /**
         * Stops accepting new sends and waits for the workers to finish the sends they already accepted.
         */
        @Override
        public void close() {
            workers.shutdown();
            try {
                if (!workers.awaitTermination(shutdownSeconds, TimeUnit.SECONDS)) {
                    Logger.warn("MQ workers are still draining accepted sends");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }

        /**
         * Configuration for a broker route.
         *
         * @param provider      broker engine name, inferred from an unambiguous URL when absent
         * @param properties    native broker adapter properties
         * @param producerGroup optional RocketMQ producer group
         * @param authorization outbound credential policy
         * @param tokenExchange OAuth settings for the exchange policy
         */
        private record Options(String provider, Map<String, String> properties, String producerGroup,
                String authorization, Authorization.TokenExchange tokenExchange) {
        }

        /**
         * Broker engines and the address formats accepted by their respective adapters.
         */
        private enum Broker {

            /**
             * ActiveMQ adapter for TCP and SSL broker URLs.
             */
            ACTIVEMQ(ActiveMQProvider.class, Protocol.TCP.toString(),
                    Set.of(Protocol.TCP.toString(), Protocol.SSL.toString())),

            /**
             * RabbitMQ adapter for AMQP and AMQPS broker URLs.
             */
            RABBITMQ(RabbitMQProvider.class, "amqp", Set.of("amqp", "amqps")),

            /**
             * Kafka adapter that takes the broker authority from the configured URL.
             */
            KAFKA(KafkaProvider.class, null, Set.of(Protocol.KAFKA.toString().toLowerCase(Locale.ROOT))),

            /**
             * RocketMQ adapter that takes the name server authority from the configured URL.
             */
            ROCKETMQ(RocketMQProvider.class, null, Set.of("rocketmq"));

            /**
             * Provider class selected by the MQ factory.
             */
            private final Class<? extends MQProvider> engine;

            /**
             * Native scheme used for an HTTP-style address, or {@code null} if the adapter takes an authority.
             */
            private final String defaultScheme;

            /**
             * URL schemes that identify this broker adapter.
             */
            private final Set<String> schemes;

            /**
             * Associates a broker provider with the URL schemes and address format it accepts.
             *
             * @param engine        provider class selected by the MQ factory
             * @param defaultScheme native scheme for HTTP-style addresses, or {@code null} for an authority
             * @param schemes       schemes that identify this broker
             */
            Broker(Class<? extends MQProvider> engine, String defaultScheme, Set<String> schemes) {
                this.engine = engine;
                this.defaultScheme = defaultScheme;
                this.schemes = schemes;
            }

            /**
             * Resolves an explicit provider or identifies the provider from a broker URL.
             *
             * @param endpoint broker endpoint
             * @param selected configured provider
             * @return selected adapter
             * @throws IllegalArgumentException if neither the selection nor the URL identifies a supported broker
             */
            private static Broker of(URI endpoint, String selected) {
                String scheme = endpoint.getScheme();
                for (Broker candidate : values()) {
                    if (selected != null ? candidate.name().equalsIgnoreCase(selected)
                            : scheme != null && candidate.schemes.contains(scheme.toLowerCase(Locale.ROOT))) {
                        return candidate;
                    }
                }
                throw new IllegalArgumentException("MQ route requires a supported broker provider");
            }

            /**
             * Renders an endpoint for the selected adapter and rejects conflicting protocols.
             *
             * @param endpoint configured broker URL
             * @return address in the adapter's native format
             * @throws IllegalArgumentException if the URL scheme conflicts with the selected broker
             */
            private String address(URI endpoint) {
                String scheme = endpoint.getScheme().toLowerCase(Locale.ROOT);
                if (schemes.contains(scheme)) {
                    return defaultScheme == null ? endpoint.getRawAuthority() : endpoint.toASCIIString();
                }
                if (Protocol.HTTP.toString().equalsIgnoreCase(scheme)
                        || Protocol.HTTPS.toString().equalsIgnoreCase(scheme)) {
                    return defaultScheme == null ? endpoint.getRawAuthority()
                            : defaultScheme + Symbol.COLON + Symbol.FORWARDSLASH + endpoint.getRawAuthority();
                }
                throw new IllegalArgumentException("MQ broker URL does not match its provider");
            }

        }

        /**
         * Identifies a broker producer and the topic to which it is bound when forwarding headers.
         *
         * @param address       broker address
         * @param broker        selected provider
         * @param properties    native broker settings
         * @param producerGroup optional RocketMQ producer group
         * @param topic         topic bound to an ActiveMQ producer for messages with headers, or {@code null}
         */
        private record Destination(String address, Broker broker, Map<String, String> properties, String producerGroup,
                String topic) {
        }

        /**
         * Holds a producer until all sends using it have finished, including sends pending during eviction.
         */
        private static final class CachedProducer {

            /**
             * Provider that owns the connection used by the producer.
             */
            private final MQProvider provider;

            /**
             * Producer associated with one broker.
             */
            private final Producer producer;

            /**
             * Number of active sends using the producer.
             */
            private int activeSends;

            /**
             * Whether the producer has been removed from the cache.
             */
            private boolean evicted;

            /**
             * Wraps a producer for use in the cache.
             *
             * @param provider initialized broker provider
             * @param producer broker producer
             */
            private CachedProducer(MQProvider provider, Producer producer) {
                this.provider = provider;
                this.producer = producer;
            }

        }

    }

}
