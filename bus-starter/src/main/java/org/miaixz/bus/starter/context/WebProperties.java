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
package org.miaixz.bus.starter.context;

import java.util.Set;

import lombok.Getter;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;

import org.miaixz.bus.core.io.unit.DataSize;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.xyz.SetKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.spring.web.binding.RequestBindingOptions;
import org.miaixz.bus.starter.GeniusBuilder;

/**
 * Request context settings shared by Servlet and reactive applications.
 *
 * @author Kimi Liu
 */
@Getter
@ConfigurationProperties(prefix = GeniusBuilder.CONTEXT_WEB)
public class WebProperties {

    /**
     * Maximum cached request body size in bytes or with a size unit.
     */
    @Setter
    private String maxRequestBodySize;

    /**
     * Maximum JSON nesting when reading selected request fields.
     */
    private int maxJsonDepth = Normal._64;

    /**
     * Scalar fields to retain in the request snapshot. An empty selection disables capture.
     */
    private Set<String> parameters = SetKit.empty();

    /**
     * Initializes the default nesting limit and an empty selection of request parameters.
     */
    public WebProperties() {
    }

    /**
     * Sets the nesting limit for JSON request snapshots.
     *
     * @param maxJsonDepth positive maximum depth
     */
    public void setMaxJsonDepth(int maxJsonDepth) {
        Assert.isTrue(maxJsonDepth > 0, "JSON maximum depth must be positive");
        this.maxJsonDepth = maxJsonDepth;
    }

    /**
     * Detaches the selection from the configuration binder's collection.
     *
     * @param parameters names to retain, or {@code null} to disable capture
     */
    public void setParameters(Set<String> parameters) {
        this.parameters = parameters == null ? SetKit.empty() : SetKit.view(SetKit.of(parameters));
    }

    /**
     * Resolves the request body limit when creating the request binding filter.
     *
     * @return configured byte count or the default request binding limit
     */
    public long requestBodyLimit() {
        long configured = StringKit.isEmpty(maxRequestBodySize) ? new RequestBindingOptions().getMaxRequestBodySize()
                : DataSize.parseExact(maxRequestBodySize).toBytes();
        Assert.isTrue(configured > 0, "Maximum request body size must be positive");
        return configured;
    }

    /**
     * Applies an optional lower request limit to both transport readers.
     *
     * @param options limits of the active request binder
     * @return the effective maximum in bytes
     */
    public int requestBodyLimit(RequestBindingOptions options) {
        long configured = requestBodyLimit();
        int limit = options.getMaxRequestBodySize();
        Assert.isTrue(limit > 0, "Request binding limit must be positive");
        return (int) Math.min(configured, limit);
    }

}
