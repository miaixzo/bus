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
package org.miaixz.bus.vortex.routing.llm;

import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.cache.CacheManager;

/**
 * Factory for creating and caching {@link LlmProvider} instances.
 * <p>
 * The factory caches clients for configured OpenAI-compatible endpoints.
 *
 * @author Kimi Liu
 */
public class LlmFactory {

    /**
     * Bounded clients indexed by route settings without storing credentials in the key.
     */
    private final CacheManager<Key, OpenAIProvider> providerCache = new CacheManager<>();

    /**
     * Creates an LLM provider factory.
     */
    public LlmFactory() {
        // No initialization required.
    }

    /**
     * Gets or creates an LLM provider for the specified configuration.
     *
     * @param type     The deployment name of an OpenAI-compatible service.
     * @param endpoint The endpoint URL of the LLM service.
     * @param apiKey   The API key for authentication.
     * @param model    The default model to use.
     * @return The LLM provider instance.
     */
    public LlmProvider getProvider(final String type, final String endpoint, final String apiKey, final String model) {
        return getProvider(type, endpoint, apiKey, model, false);
    }

    /**
     * Reuses a provider for the configured endpoint, model, and authorization mode. In relay mode the caller's
     * authorization is supplied per request and the provider holds no credential.
     *
     * @param type     provider type
     * @param endpoint configured provider endpoint
     * @param apiKey   configured key required for provider authentication
     * @param model    default model
     * @param relay    whether each call supplies an independent Authorization value
     * @return provider for the configured authentication mode
     */
    LlmProvider getProvider(String type, String endpoint, String apiKey, String model, boolean relay) {
        Assert.notBlank(type, "Provider type must not be blank");
        Assert.notBlank(endpoint, "Endpoint URL must not be blank");
        if (!relay) {
            Assert.notBlank(apiKey, "API key must not be blank");
        }

        var key = new Key(type, endpoint, model, relay);
        synchronized (providerCache) {
            OpenAIProvider current = providerCache.get(key);
            if (current == null || !current.accepts(relay ? null : apiKey)) {
                current = new OpenAIProvider(type, endpoint, apiKey, model, relay);
                providerCache.put(key, current);
            }
            return current;
        }
    }

    /**
     * Clears the provider cache. Useful for testing or when configuration changes.
     */
    public void clearCache() {
        synchronized (providerCache) {
            providerCache.clear();
        }
        Logger.info(true, "Vortex", "Provider cache cleared");
    }

    /**
     * Gets the number of cached providers.
     *
     * @return The cache size.
     */
    public int getCacheSize() {
        return Math.toIntExact(providerCache.getL1Size());
    }

    /**
     * Identifies an OpenAI-compatible endpoint independently of credential rotation.
     *
     * @param type     configured provider name
     * @param endpoint configured provider base URL
     * @param model    fallback model
     * @param relay    whether the caller supplies Authorization
     */
    private record Key(String type, String endpoint, String model, boolean relay) {

        /**
         * Describes the key without exposing the cached credential.
         *
         * @return provider name
         */
        @Override
        public String toString() {
            return type;
        }

    }

}
