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
package org.miaixz.bus.errors.spi;

import java.util.Objects;
import java.util.Set;

import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.net.Http;

/**
 * Registers a stable safe message key and an allow-list of structured public parameter names. Parameter values must be
 * supplied by trusted structured producers.
 *
 * @param type        registered semantic type
 * @param reference   public message key
 * @param allowedArgs permitted parameter names
 *
 * @author Kimi Liu
 * @param defaultHttpStatus default HTTP error status, or zero to use the standard mapping
 */
public record ErrorDefinition(Errors.Type type, String reference, Set<String> allowedArgs, int defaultHttpStatus) {

    /**
     * Creates a public definition using the standard status mapping.
     *
     * @param type        semantic error classification
     * @param reference   reference to the public message template
     * @param allowedArgs names of arguments permitted in the public message
     */
    public ErrorDefinition(Errors.Type type, String reference, Set<String> allowedArgs) {
        this(type, reference, allowedArgs, 0);
    }

    /**
     * Validates required fields and detaches the allow-list.
     *
     * @param type              registered semantic type
     * @param reference         public message key
     * @param allowedArgs       permitted parameter names
     * @param defaultHttpStatus default HTTP error status, or zero to use the standard mapping
     */
    public ErrorDefinition {
        if (defaultHttpStatus != 0 && !Http.Status.isError(defaultHttpStatus)) {
            throw new IllegalArgumentException("Expected an HTTP error status");
        }
        Objects.requireNonNull(type, "type");
        if (Objects.requireNonNull(reference, "reference").isBlank()) {
            throw new IllegalArgumentException("Public message key must not be blank");
        }
        allowedArgs = Set.copyOf(allowedArgs);
    }

}
