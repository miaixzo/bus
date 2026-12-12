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
package org.miaixz.bus.extra.mq;

import java.util.Map;

/**
 * Raw message encapsulation.
 *
 * @param topic   the message topic
 * @param content the message content
 * @param headers native broker message headers
 * @author Kimi Liu
 */
public record RawMessage(String topic, byte[] content, Map<String, String> headers) implements Message {

    /**
     * Takes an immutable snapshot of the supplied message headers.
     *
     * @param topic   destination topic
     * @param content raw payload
     * @param headers native message headers
     */
    public RawMessage {
        headers = Map.copyOf(headers);
    }

    /**
     * Creates a message without headers.
     *
     * @param topic   destination topic
     * @param content raw payload
     */
    public RawMessage(String topic, byte[] content) {
        this(topic, content, Map.of());
    }

    /**
     * Reports the message shape without exposing payloads or header values.
     *
     * @return log-safe message description
     */
    @Override
    public String toString() {
        return "RawMessage[topic=" + topic + ", contentLength=" + (content == null ? 0 : content.length)
                + ", headerCount=" + headers.size() + "]";
    }

}
