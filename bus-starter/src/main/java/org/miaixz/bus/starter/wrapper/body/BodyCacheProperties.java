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
package org.miaixz.bus.starter.wrapper.body;

import lombok.Getter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import org.miaixz.bus.core.io.unit.DataSize;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.starter.GeniusBuilder;

/**
 * Immutable bounded request and response body-cache options.
 *
 * @author Kimi Liu
 */
@Getter
@Validated
@ConfigurationProperties(prefix = GeniusBuilder.WRAPPER_BODY_CACHE)
public class BodyCacheProperties {

    /**
     * Body cache limit used when the configured size is absent or empty.
     */
    private static final String DEFAULT_SIZE = "1MB";

    /**
     * Whether the body cache integration is enabled.
     */
    private final boolean enabled;

    /**
     * Maximum request body size retained in memory.
     */
    private final DataSize maxRequestSize;

    /**
     * Maximum response body size retained in memory.
     */
    private final DataSize maxResponseSize;

    /**
     * Whether bounded multipart requests are eligible for body caching.
     */
    private final boolean includeMultipart;

    /**
     * Whether response bodies are cached before being committed.
     */
    private final boolean cacheResponse;

    /**
     * Creates validated body-cache options.
     *
     * @param enabled          whether the feature is enabled
     * @param maxRequestSize   max request size
     * @param maxResponseSize  max response size
     * @param includeMultipart include multipart
     * @param cacheResponse    cache response
     */
    public BodyCacheProperties(@DefaultValue(Normal.FALSE) boolean enabled,
            @DefaultValue(DEFAULT_SIZE) String maxRequestSize, @DefaultValue(DEFAULT_SIZE) String maxResponseSize,
            @DefaultValue(Normal.FALSE) boolean includeMultipart, @DefaultValue(Normal.FALSE) boolean cacheResponse) {
        this.maxRequestSize = DataSize.parseExact(Normal.EMPTY.equals(maxRequestSize) ? DEFAULT_SIZE : maxRequestSize);
        this.maxResponseSize = DataSize
                .parseExact(Normal.EMPTY.equals(maxResponseSize) ? DEFAULT_SIZE : maxResponseSize);
        if (this.maxRequestSize.toBytes() <= 0 || this.maxResponseSize.toBytes() <= 0) {
            throw new IllegalArgumentException("Wrapper body-cache sizes must be finite and greater than zero");
        }
        this.enabled = enabled;
        this.includeMultipart = includeMultipart;
        this.cacheResponse = cacheResponse;
    }

}
