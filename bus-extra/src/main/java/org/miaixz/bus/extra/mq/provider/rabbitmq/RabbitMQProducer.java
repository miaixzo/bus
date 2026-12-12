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
package org.miaixz.bus.extra.mq.provider.rabbitmq;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.exception.MQueueException;
import org.miaixz.bus.core.xyz.IoKit;
import org.miaixz.bus.extra.mq.Message;
import org.miaixz.bus.extra.mq.Producer;
import org.miaixz.bus.logger.Logger;

/**
 * RabbitMQ message producer implementation class. This class provides an adapter for sending messages to RabbitMQ,
 * integrating with the internal {@link Producer} interface. It handles the publication of messages to exchanges and
 * queues within RabbitMQ.
 *
 * @author Kimi Liu
 */
public class RabbitMQProducer implements Producer {

    /**
     * The RabbitMQ communication channel, used for declaring queues, publishing messages, etc.
     */
    private final Channel channel;

    /**
     * The name of the exchange to which messages will be published. Defaults to {@link Normal#EMPTY}, which corresponds
     * to the default exchange in RabbitMQ (direct exchange to queue named by routing key).
     */
    private String exchange = Normal.EMPTY;

    /**
     * Constructs a {@code RabbitMQProducer} with the specified RabbitMQ channel.
     *
     * @param channel The RabbitMQ {@link Channel} object to be used for publishing messages.
     */
    public RabbitMQProducer(final Channel channel) {
        this.channel = channel;
    }

    /**
     * Sets the name of the exchange to which messages will be published. If not set, the default exchange (direct
     * exchange) will be used.
     *
     * @param exchange The name of the exchange.
     * @return This {@code RabbitMQProducer} instance, allowing for method chaining.
     */
    public RabbitMQProducer setExchange(final String exchange) {
        this.exchange = exchange;
        return this;
    }

    /**
     * Declares a queue on the RabbitMQ broker with specified properties. This method is used to ensure the queue exists
     * before messages are sent to it.
     *
     * @param queue      The name of the queue to declare.
     * @param durable    {@code true} if the queue should be durable (survive broker restarts); {@code false} otherwise.
     * @param exclusive  {@code true} if the queue should be exclusive (used by only one connection and deleted when
     *                   that connection closes); {@code false} otherwise.
     * @param autoDelete {@code true} if the queue should be auto-deleted when no longer in use (e.g., when the last
     *                   consumer unsubscribes); {@code false} otherwise.
     * @param arguments  A {@link Map} of other properties for the queue, such as message TTL, queue length limit, etc.
     * @return This {@code RabbitMQProducer} instance, allowing for method chaining.
     * @throws MQueueException if an I/O error occurs during queue declaration.
     */
    public RabbitMQProducer queueDeclare(
            final String queue,
            final boolean durable,
            final boolean exclusive,
            final boolean autoDelete,
            final Map<String, Object> arguments) {
        final long startedAt = System.nanoTime();
        Logger.debug(
                true,
                "Extra",
                "RabbitMQ queue declaration started: queue={}, durable={}, exclusive={}, autoDelete={}",
                queue,
                durable,
                exclusive,
                autoDelete);
        try {
            this.channel.queueDeclare(queue, durable, exclusive, autoDelete, arguments);
            Logger.debug(
                    false,
                    "Extra",
                    "RabbitMQ queue declared: queue={}, elapsedMs={}",
                    queue,
                    (System.nanoTime() - startedAt) / 1_000_000L);
        } catch (final IOException e) {
            Logger.warn(
                    false,
                    "Extra",
                    e,
                    "RabbitMQ queue declaration failed: queue={}, exception={}, elapsedMs={}",
                    queue,
                    e.getClass().getSimpleName(),
                    (System.nanoTime() - startedAt) / 1_000_000L);
            throw new MQueueException(e);
        }
        return this;
    }

    /**
     * Sends a {@link Message} to the configured RabbitMQ exchange with the message's topic as the routing key. The
     * message content is published as a byte array.
     *
     * @param message The {@link Message} object to send, containing the topic (routing key) and content.
     * @throws MQueueException if an I/O error occurs during message publishing.
     */
    @Override
    public void send(final Message message) {
        final long startedAt = System.nanoTime();
        final byte[] content = message.content();
        Logger.debug(
                true,
                "Extra",
                "RabbitMQ send started: exchange={}, routingKey={}, messageBytes={}",
                exchange,
                message.topic(),
                content == null ? 0 : content.length);
        try {
            AMQP.BasicProperties properties = message.headers().isEmpty() ? null
                    : new AMQP.BasicProperties.Builder().headers(new LinkedHashMap<>(message.headers())).build();
            this.channel.basicPublish(exchange, message.topic(), properties, content);
            Logger.debug(
                    false,
                    "Extra",
                    "RabbitMQ send completed: exchange={}, routingKey={}, messageBytes={}, elapsedMs={}",
                    exchange,
                    message.topic(),
                    content == null ? 0 : content.length,
                    (System.nanoTime() - startedAt) / 1_000_000L);
        } catch (final IOException e) {
            Logger.warn(
                    false,
                    "Extra",
                    e,
                    "RabbitMQ send failed: exchange={}, routingKey={}, messageBytes={}, exception={}, elapsedMs={}",
                    exchange,
                    message.topic(),
                    content == null ? 0 : content.length,
                    e.getClass().getSimpleName(),
                    (System.nanoTime() - startedAt) / 1_000_000L);
            throw new MQueueException(e);
        }
    }

    /**
     * Reports support for native message headers.
     *
     * @return true because this adapter maps headers to broker metadata
     */
    @Override
    public boolean headers() {
        return true;
    }

    /**
     * Closes the underlying RabbitMQ {@link Channel} and releases any associated resources. This method ensures that
     * the channel is properly shut down.
     */
    @Override
    public void close() {
        final long startedAt = System.nanoTime();
        Logger.debug(true, "Extra", "RabbitMQ producer close requested");
        IoKit.closeQuietly(this.channel);
        Logger.debug(
                false,
                "Extra",
                "RabbitMQ producer closed: elapsedMs={}",
                (System.nanoTime() - startedAt) / 1_000_000L);
    }

}
