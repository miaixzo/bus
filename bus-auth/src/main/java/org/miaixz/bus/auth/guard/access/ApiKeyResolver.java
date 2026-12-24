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
package org.miaixz.bus.auth.guard.access;

import java.util.List;
import java.util.Map;

import org.miaixz.bus.auth.guard.CredentialResolver;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.CollKit;

/**
 * Extracts one API key across all supported aliases.
 */
public final class ApiKeyResolver implements CredentialResolver<Http.Auth.Credential> {

    /**
     * Shared stateless resolver.
     */
    public static final ApiKeyResolver INSTANCE = new ApiKeyResolver();

    /**
     * Restricts construction to the shared instance.
     */
    private ApiKeyResolver() {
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
        return name != null && CollKit.contains(Http.Auth.API_KEY_HEADER_KEYS, name::equalsIgnoreCase);
    }

    /**
     * Extracts this channel from the original multi-value request.
     *
     * @param headers original headers
     * @return a normalized credential or null when absent or malformed
     */
    @Override
    public Http.Auth.Credential resolve(Map<String, ? extends List<String>> headers) {
        var selected = AccessRequest.single(headers, this::supports);
        return Http.Auth.apiKeyCredential(selected);
    }

}
