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
package org.miaixz.bus.extra.mq.provider.jms;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.jms.BytesMessage;
import jakarta.jms.JMSException;
import jakarta.jms.MessageConsumer;
import jakarta.jms.TextMessage;

import org.miaixz.bus.core.lang.exception.MQueueException;
import org.miaixz.bus.core.xyz.ByteKit;
import org.miaixz.bus.core.xyz.IoKit;
import org.miaixz.bus.extra.mq.Consumer;
import org.miaixz.bus.extra.mq.Message;
import org.miaixz.bus.extra.mq.MessageHandler;
import org.miaixz.bus.logger.Logger;

/**
 * JMS (Java Message Service) message consumer implementation.
 * <p>
 * This class acts as an adapter for consuming messages from a JMS provider, converting standard JMS messages into the
 * internal {@link Message} format and dispatching them to a registered {@link MessageHandler}.
 * </p>
 *
 * @author Kimi Liu
 */
public class JmsConsumer implements Consumer {

    /**
     * The underlying Jakarta Messaging {@link MessageConsumer} instance responsible for receiving messages.
     */
    private final MessageConsumer consumer;

    /**
     * The name of the consumer group to which this consumer belongs. This is used as the topic identifier for the
     * internal {@link Message} representation.
     */
    private String consumerGroup;

    /**
     * Constructs a {@code JmsConsumer} with the specified consumer group name and the underlying Jakarta Messaging
     * {@link MessageConsumer}.
     *
     * @param consumerGroup The name of the consumer group. This will be used as the topic for received messages.
     * @param consumer      The actual {@link MessageConsumer} from the JMS provider.
     */
    public JmsConsumer(final String consumerGroup, final MessageConsumer consumer) {
        this.consumerGroup = consumerGroup;
        this.consumer = consumer;
    }

    /**
     * Sets the name of the consumer group for this {@code JmsConsumer}.
     *
     * @param consumerGroup The new name of the consumer group.
     * @return This {@code JmsConsumer} instance, allowing for method chaining.
     */
    public JmsConsumer setConsumerGroup(final String consumerGroup) {
        this.consumerGroup = consumerGroup;
        return this;
    }

    /**
     * Subscribes to messages from the JMS topic/queue and registers a {@link MessageHandler} to process incoming
     * messages.
     * <p>
     * This method sets up an asynchronous message listener on the underlying {@link MessageConsumer}. When a JMS
     * message acts as a trigger, it is wrapped in a {@link JmsMessage} and passed to the handler.
     * </p>
     *
     * @param messageHandler The {@link MessageHandler} to be used for processing received messages.
     * @throws MQueueException if a JMS error occurs during the subscription process.
     */
    @Override
    public void subscribe(final MessageHandler messageHandler) {
        final long startedAt = System.nanoTime();
        Logger.info(true, "Extra", "JMS subscription started: group={}", consumerGroup);
        try {
            this.consumer.setMessageListener(message -> {
                final long handleStartedAt = System.nanoTime();
                try {
                    messageHandler.handle(new JmsMessage(consumerGroup, message));
                    Logger.debug(
                            false,
                            "Extra",
                            "JMS message handled: group={}, batchSize={}, elapsedMs={}",
                            consumerGroup,
                            1,
                            (System.nanoTime() - handleStartedAt) / 1_000_000L);
                } catch (RuntimeException e) {
                    Logger.warn(
                            false,
                            "Extra",
                            e,
                            "JMS message handling failed: group={}, batchSize={}, exception={}, elapsedMs={}",
                            consumerGroup,
                            1,
                            e.getClass().getSimpleName(),
                            (System.nanoTime() - handleStartedAt) / 1_000_000L);
                    throw e;
                }
            });
            Logger.info(
                    false,
                    "Extra",
                    "JMS subscription registered: group={}, elapsedMs={}",
                    consumerGroup,
                    (System.nanoTime() - startedAt) / 1_000_000L);
        } catch (final JMSException e) {
            Logger.warn(
                    false,
                    "Extra",
                    e,
                    "JMS subscription failed: group={}, exception={}, elapsedMs={}",
                    consumerGroup,
                    e.getClass().getSimpleName(),
                    (System.nanoTime() - startedAt) / 1_000_000L);
            throw new MQueueException(e);
        }
    }

    /**
     * Closes the underlying JMS {@link MessageConsumer} and releases any associated resources.
     *
     * @throws IOException if an I/O error occurs during the closing process.
     */
    @Override
    public void close() throws IOException {
        final long startedAt = System.nanoTime();
        Logger.debug(true, "Extra", "JMS consumer close requested: group={}", consumerGroup);
        IoKit.closeQuietly(this.consumer);
        Logger.debug(
                false,
                "Extra",
                "JMS consumer closed: group={}, elapsedMs={}",
                consumerGroup,
                (System.nanoTime() - startedAt) / 1_000_000L);
    }

    /**
     * Encapsulation of a JMS Message. Adapts the Jakarta JMS Message interface to the internal {@link Message}
     * interface.
     *
     * @param topic      The message topic, typically representing the consumer group in this context.
     * @param jmsMessage The raw Jakarta JMS message instance.
     * @author Kimi Liu
     */
    private record JmsMessage(String topic, jakarta.jms.Message jmsMessage) implements Message {

        /**
         * Reads the string properties exposed as message headers by JMS.
         *
         * @return immutable native message properties
         */
        @Override
        public Map<String, String> headers() {
            Map<String, String> headers = new LinkedHashMap<>();
            try {
                var names = jmsMessage.getPropertyNames();
                while (names.hasMoreElements()) {
                    String name = (String) names.nextElement();
                    if (jmsMessage.getObjectProperty(name) instanceof String value) {
                        headers.put(name, value);
                    }
                }
                return Map.copyOf(headers);
            } catch (JMSException error) {
                throw new MQueueException(error);
            }
        }

        /**
         * Retrieves the content of the message as a byte array. Supports {@link TextMessage} and {@link BytesMessage}.
         *
         * @return The message content as a byte array.
         * @throws MQueueException          If a JMS error occurs while reading the message.
         * @throws IllegalArgumentException If the message type is not supported.
         */
        @Override
        public byte[] content() {
            try {
                if (jmsMessage instanceof TextMessage textMessage) {
                    return ByteKit.toBytes(textMessage.getText());
                } else if (jmsMessage instanceof BytesMessage bytesMessage) {
                    // Reset the stream to ensure we read from the beginning
                    bytesMessage.reset();
                    long length = bytesMessage.getBodyLength();
                    byte[] data = new byte[(int) length];
                    bytesMessage.readBytes(data);
                    return data;
                } else {
                    throw new IllegalArgumentException("Unsupported message type: " + jmsMessage.getClass().getName());
                }
            } catch (final JMSException e) {
                Logger.warn(
                        false,
                        "Extra",
                        e,
                        "JMS message content read failed: topic={}, messageType={}, exception={}",
                        topic,
                        jmsMessage == null ? null : jmsMessage.getClass().getSimpleName(),
                        e.getClass().getSimpleName());
                throw new MQueueException(e);
            }
        }

    }

}
