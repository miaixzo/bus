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
package org.miaixz.bus.extra.mq.provider.rocketmq;

import java.io.IOException;

import org.apache.rocketmq.client.producer.MQProducer;

import org.miaixz.bus.core.lang.exception.MQueueException;
import org.miaixz.bus.extra.mq.Message;
import org.miaixz.bus.extra.mq.Producer;
import org.miaixz.bus.logger.Logger;

/**
 * RocketMQ producer implementation class. This class provides an adapter for sending messages to Apache RocketMQ,
 * integrating with the internal {@link Producer} interface. It handles the conversion of internal {@link Message}
 * objects into RocketMQ {@link org.apache.rocketmq.common.message.Message} objects for transmission.
 *
 * @author Kimi Liu
 */
public class RocketMQProducer implements Producer {

    /**
     * The native Apache RocketMQ producer object, responsible for sending messages to RocketMQ topics.
     */
    private final MQProducer producer;

    /**
     * Constructs a {@code RocketMQProducer} with the specified native RocketMQ producer object.
     *
     * @param producer The native RocketMQ {@link MQProducer} object.
     */
    public RocketMQProducer(final MQProducer producer) {
        this.producer = producer;
    }

    /**
     * Sends a {@link Message} to the specified RocketMQ topic. The message's topic and content are used to create a
     * RocketMQ {@link org.apache.rocketmq.common.message.Message} which is then sent by the underlying RocketMQ
     * producer.
     *
     * @param message The {@link Message} object to send, containing the topic and content.
     * @throws MQueueException if message sending fails due to an underlying RocketMQ client exception.
     */
    @Override
    public void send(final Message message) {
        final long startedAt = System.nanoTime();
        final byte[] content = message.content();
        Logger.debug(
                true,
                "Extra",
                "RocketMQ send started: topic={}, messageBytes={}",
                message.topic(),
                content == null ? 0 : content.length);
        final org.apache.rocketmq.common.message.Message rocketMessage = new org.apache.rocketmq.common.message.Message(
                message.topic(), content);
        try {
            message.headers().forEach(rocketMessage::putUserProperty);
            this.producer.send(rocketMessage);
            Logger.debug(
                    false,
                    "Extra",
                    "RocketMQ send completed: topic={}, messageBytes={}, elapsedMs={}",
                    message.topic(),
                    content == null ? 0 : content.length,
                    (System.nanoTime() - startedAt) / 1_000_000L);
        } catch (final Exception e) {
            Logger.warn(
                    false,
                    "Extra",
                    e,
                    "RocketMQ send failed: topic={}, messageBytes={}, exception={}, elapsedMs={}",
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
     * Closes the underlying RocketMQ producer and releases all associated resources. This method ensures that the
     * producer is properly shut down.
     *
     * @throws IOException if an I/O error occurs during closing (though RocketMQ shutdown typically handles this
     *                     internally).
     */
    @Override
    public void close() throws IOException {
        final long startedAt = System.nanoTime();
        Logger.debug(true, "Extra", "RocketMQ producer close requested");
        if (null != this.producer) {
            this.producer.shutdown();
        }
        Logger.debug(
                false,
                "Extra",
                "RocketMQ producer closed: elapsedMs={}",
                (System.nanoTime() - startedAt) / 1_000_000L);
    }

}
