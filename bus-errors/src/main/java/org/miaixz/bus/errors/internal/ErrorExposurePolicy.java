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
package org.miaixz.bus.errors.internal;

import java.util.Map;
import java.util.stream.Collectors;

import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.I18n;
import org.miaixz.bus.core.lang.Keys;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.text.placeholder.StringFormatter;
import org.miaixz.bus.errors.policy.ErrorPolicyCompiler;

/**
 * Separates the safe structured error representation from diagnostic and legacy data.
 *
 * @author Kimi Liu
 */
public final class ErrorExposurePolicy {

    /**
     * Public fallback for an HTTP server error without a registered definition.
     */
    private static final String REQUEST_FAILED = "Request failed";

    /**
     * Public fallback for an HTTP client error without a registered definition.
     */
    private static final String REQUEST_REJECTED = "Request rejected";

    /**
     * Registered generic error used when no public definition applies.
     */
    private static final Errors DEFAULT_ERROR = ErrorCode._FAILURE;

    /**
     * Private constructor for static public error projection operations.
     */
    private ErrorExposurePolicy() {
        // No initialization required.
    }

    /**
     * Projects an error using only its registered message key and approved structured parameters.
     *
     * @param catalog public definitions
     * @param error   internal descriptor
     * @return public descriptor without a legacy code or diagnostic cause
     * @param status      protocol status associated with the error
     * @param http        whether the decision applies to an HTTP response
     * @param publicEntry whether the protocol supplied approved public values
     * @param fallback    registered default error definition, if available
     */
    public static Errors.Entry project(
            ErrorCatalog catalog,
            Errors.Entry error,
            int status,
            boolean http,
            boolean publicEntry,
            Errors fallback) {
        var type = error.getType();
        var definition = type == null ? null : catalog.get(type);
        if (type == null || (definition == null && !ErrorPolicyCompiler.isStandardType(type))) {
            type = Errors.Type.UNKNOWN;
        }
        var parameters = definition == null ? Map.<String, String>of()
                : error.getArgs().entrySet().stream().filter(entry -> definition.allowedArgs().contains(entry.getKey()))
                        .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        String reference = definition == null ? type.id() : definition.reference();
        Errors code = error.getKey() == null ? null : Errors.require(error.getKey());
        if (publicEntry && error.getKey() != null && error.getValue() != null) {
            code = error;
        }
        if (code == null) {
            code = fallback;
        }
        if (code == null) {
            if (http && Http.Status.isClientError(status)) {
                code = Errors.require(Integer.toString(status));
            }
            if (code == null) {
                code = http && Http.Status.isError(status) ? Errors.Entry.of(
                        Integer.toString(status),
                        Http.Status.isServerError(status) ? REQUEST_FAILED : REQUEST_REJECTED) : DEFAULT_ERROR;
            }
        }
        String description = code.getValue();
        if (!publicEntry && definition != null) {
            String template = I18n.message(I18n.AUTO_DETECT, Keys.BUNDLE_NAME, reference);
            if (!reference.equals(template) && !template.isBlank()) {
                description = StringFormatter.formatByBean(template, parameters, false);
            }
        }
        var projected = Errors.Entry.of(type, code.getKey(), reference, parameters).withDescription(description);
        return (http ? Http.Status.isError(status) : status != 0 || error.getStatus() != null)
                ? projected.withStatus(status)
                : projected;
    }

}
