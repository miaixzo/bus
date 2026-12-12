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

import jakarta.jms.BytesMessage;
import jakarta.jms.JMSException;
import jakarta.jms.MessageProducer;
import jakarta.jms.Session;

import org.miaixz.bus.core.lang.exception.MQueueException;
import org.miaixz.bus.core.xyz.IoKit;
import org.miaixz.bus.extra.mq.Message;
import org.miaixz.bus.extra.mq.Producer;
import org.miaixz.bus.logger.Logger;

/**
 * JMS (Java Message Service) message producer implementation. This class acts as an adapter for sending messages to a
 * JMS provider, converting the internal {@link Message} format into a JMS {@link BytesMessage} for transmission.
 *
 * @author Kimi Liu
 */
public class JmsProducer implements Producer {

    /**
     * The underlying Jakarta Messaging {@link Session} object used to create messages and producers.
     */
    private final Session session;

    /**
     * The underlying Jakarta Messaging {@link MessageProducer} object responsible for sending messages.
     */
    private final MessageProducer producer;

    /**
     * Constructs a {@code JmsProducer} with the specified JMS session and message producer.
     *
     * @param session  The JMS {@link Session} object to be used for message creation.
     * @param producer The JMS {@link MessageProducer} object responsible for sending messages.
     */
    public JmsProducer(final Session session, final MessageProducer producer) {
        this.session = session;
        this.producer = producer;
    }

    /**
     * Sends a {@link Message} to the configured JMS destination (queue or topic). The content of the {@link Message} is
     * converted into a JMS {@link BytesMessage}.
     *
     * @param message The {@link Message} object to send, containing the topic and content.
     * @throws MQueueException if a JMS error occurs during message creation or sending.
     */
    @Override
    public void send(final Message message) {
        final BytesMessage bytesMessage;
        final long startedAt = System.nanoTime();
        final byte[] content = message.content();
        Logger.debug(
                true,
                "Extra",
                "JMS send started: topic={}, messageBytes={}",
                message.topic(),
                content == null ? 0 : content.length);
        try {
            // Create a new BytesMessage from the JMS session
            bytesMessage = this.session.createBytesMessage();
            // Write the content of the bus.extra.mq.Message into the BytesMessage
            bytesMessage.writeBytes(content);
            for (var header : message.headers().entrySet()) {
                bytesMessage.setStringProperty(header.getKey(), header.getValue());
            }
            // Send the BytesMessage using the JMS MessageProducer
            this.producer.send(bytesMessage);
            Logger.debug(
                    false,
                    "Extra",
                    "JMS send completed: topic={}, messageBytes={}, elapsedMs={}",
                    message.topic(),
                    content == null ? 0 : content.length,
                    (System.nanoTime() - startedAt) / 1_000_000L);
        } catch (final JMSException e) {
            Logger.warn(
                    false,
                    "Extra",
                    e,
                    "JMS send failed: topic={}, messageBytes={}, exception={}, elapsedMs={}",
                    message.topic(),
                    content == null ? 0 : content.length,
                    e.getClass().getSimpleName(),
                    (System.nanoTime() - startedAt) / 1_000_000L);
            // Wrap any JMSException in an MQueueException for consistent error handling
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
     * Closes the underlying JMS {@link MessageProducer} and releases any associated resources.
     *
     * @throws IOException if an I/O error occurs during the closing process.
     */
    @Override
    public void close() throws IOException {
        final long startedAt = System.nanoTime();
        Logger.debug(true, "Extra", "JMS producer close requested");
        // Safely close the JMS producer, suppressing any exceptions
        IoKit.closeQuietly(this.producer);
        Logger.debug(false, "Extra", "JMS producer closed: elapsedMs={}", (System.nanoTime() - startedAt) / 1_000_000L);
    }

}
