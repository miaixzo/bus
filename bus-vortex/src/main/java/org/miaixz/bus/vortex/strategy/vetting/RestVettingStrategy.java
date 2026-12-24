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
package org.miaixz.bus.vortex.strategy.vetting;

import java.util.Objects;

import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.auth.guard.GuardConfig.Signing;
import org.miaixz.bus.auth.guard.verify.SignValidator;
import org.miaixz.bus.core.Order;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.xyz.DateKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Formats;
import org.miaixz.bus.vortex.magic.ErrorCode;
import org.miaixz.bus.vortex.strategy.VettingStrategy;

import reactor.core.publisher.Mono;

/**
 * REST/API vetting strategy.
 * <p>
 * REST keeps protocol-level parameter completeness and timestamp-window rules here. The qualifier resolves the route
 * asset and delegates cryptographic signature verification to {@code SignatureVerifier}.
 *
 * @author Kimi Liu
 */
@org.springframework.core.annotation.Order(Order.SECOND)
public class RestVettingStrategy extends VettingStrategy {

    /**
     * Auth Guard settings for the REST request timestamp window.
     */
    private final Signing signing;

    /**
     * Creates a REST vetting strategy using the Auth Guard configuration.
     *
     * @param signing request-signature and timestamp settings
     */
    public RestVettingStrategy(Signing signing) {
        this.signing = Objects.requireNonNull(signing);
    }

    /**
     * Reports whether the gateway chain uses this stage.
     *
     * @param family requested gateway family
     * @return whether this stage serves the requested family
     */
    @Override
    public boolean supports(Family family) {
        return family == Family.REST;
    }

    /**
     * Runs REST-specific parameter and timestamp validation.
     *
     * @param exchange current exchange
     * @param context  request context
     * @return validation completion signal
     */
    @Override
    protected Mono<Void> validateAndEnrich(ServerWebExchange exchange, Context context) {
        return validateParameters(context).then(Mono.defer(() -> validateTimestamp(context)));
    }

    /**
     * Validates REST required gateway parameters.
     *
     * @param context request context
     * @return validation completion signal
     */
    @Override
    protected Mono<Void> validateParameters(Context context) {
        return super.validateParameters(context).then(Mono.fromRunnable(() -> {
            requireParameter(context, Args.METHOD, ErrorCode._100102);
            requireParameter(context, Args.VERSION, ErrorCode._100106);
            requireParameter(context, Args.FORMAT, ErrorCode._100104);
            try {
                Formats.valueOf(StringKit.toUpperCase(value(context, Args.FORMAT)));
            } catch (IllegalArgumentException e) {
                throw new ValidateException(ErrorCode._100105);
            }
            requireParameter(context, Args.TIMESTAMP, ErrorCode._100110);
        }));
    }

    /**
     * Requires a non-blank request parameter.
     *
     * @param context request context
     * @param key     required parameter name
     * @param errors  error code raised when the parameter is missing
     */
    private void requireParameter(Context context, String key, Errors errors) {
        if (StringKit.isBlank(value(context, key))) {
            throw new ValidateException(errors);
        }
    }

    /**
     * Validates the request timestamp against the configured tolerance window.
     *
     * @param context request context
     * @return validation completion signal
     */
    protected Mono<Void> validateTimestamp(Context context) {
        return Mono.fromCallable(() -> {
            String timestampStr = value(context, Args.TIMESTAMP);
            long clientTimestampMs = Long.parseLong(timestampStr);
            long currentTimestampMs = DateKit.current();
            int skewMinutes = signing.skewMinutes();

            if (!SignValidator.isTimestampWithinMinutes(clientTimestampMs, currentTimestampMs, skewMinutes)) {
                Logger.warn(
                        false,
                        "Vortex",
                        "Timestamp validation failed: strategy=rest-vetting, clientTimestampMs={}, serverTimestampMs={}, skewMinutes={}",
                        clientTimestampMs,
                        currentTimestampMs,
                        skewMinutes);
                throw new ValidateException(ErrorCode._100111);
            }
            return (Void) null;
        }).onErrorMap(NumberFormatException.class, ex -> new ValidateException(ErrorCode._100111));
    }

}
