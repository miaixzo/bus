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
package org.miaixz.bus.auth.guard.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.miaixz.bus.auth.guard.CredentialResolver;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.net.Http;

/**
 * Extracts service tokens in arrival order.
 */
public final class ServiceTokenResolver implements CredentialResolver<List<String>> {

    /**
     * Shared stateless resolver.
     */
    public static final ServiceTokenResolver INSTANCE = new ServiceTokenResolver();

    /**
     * Restricts construction to the shared instance.
     */
    private ServiceTokenResolver() {
        // No initialization required.
    }

    /**
     * Checks whether this resolver recognizes the supplied header name.
     *
     * @param name header name, possibly null
     * @return whether the name belongs to this channel
     */
    @Override
    public boolean supports(String name) {
        return Http.Auth.SERVICE_TOKEN_HEADER.equalsIgnoreCase(name);
    }

    /**
     * Extracts this channel from the original multi-value request.
     *
     * @param headers original headers
     * @return the service header values or an empty list
     */
    @Override
    public List<String> resolve(Map<String, ? extends List<String>> headers) {
        Assert.notNull(headers, "Headers must not be null");
        List<String> result = new ArrayList<>();
        headers.forEach((name, values) -> {
            if (supports(name) && values != null) {
                result.addAll(values);
            }
        });
        return List.copyOf(result);
    }

}
