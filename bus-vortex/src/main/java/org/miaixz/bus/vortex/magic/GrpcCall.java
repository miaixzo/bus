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
package org.miaixz.bus.vortex.magic;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.xyz.DateKit;
import org.miaixz.bus.vortex.registry.AssetsRegistry.GrpcResolution;
import org.miaixz.bus.vortex.registry.GrpcRegistry;

import reactor.core.Exceptions;

/**
 * Recognizes native gRPC exchanges and carries call state from validated request setup through response writing.
 * Candidate classification is available before admission. A call instance tracks the route, authorization result,
 * monotonic deadline and terminal status.
 *
 * @author Kimi Liu
 */
public final class GrpcCall {

    /**
     * Exchange attribute under which the native call state is stored.
     */
    private static final String ATTRIBUTE = GrpcCall.class.getName();

    /**
     * Exchange attribute for the provisional protocol classification before a call instance exists.
     */
    private static final String CANDIDATE_ATTRIBUTE = ATTRIBUTE + ".candidate";

    /**
     * Monotonic start reading for budget accounting and call metrics, measured from the clock origin.
     */
    private final long started = DateKit.spendNt(Normal._0);

    /**
     * Initial call budget in nanoseconds, capped by the listener's maximum.
     */
    private final long budget;

    /**
     * Normalized authority and case-sensitive RPC path from the request.
     */
    private final GrpcRegistry.Key key;

    /**
     * Terminal status recorded by the response writer for completion metrics.
     */
    private volatile String status;

    /**
     * Asset view and target retained after successful qualification.
     */
    private GrpcResolution resolution;

    /**
     * Verified inbound service caller, when available.
     */
    private GuardEvaluator.Verified caller;

    /**
     * Creates the state for a validated native call.
     *
     * @param key    inbound route key
     * @param budget initial call budget in nanoseconds
     */
    private GrpcCall(GrpcRegistry.Key key, long budget) {
        this.key = key;
        this.budget = budget;
    }

    /**
     * Marks a native gRPC candidate before admission. The vetting strategy validates the transport and metadata.
     *
     * @param exchange current server exchange
     * @return whether the first content type denotes native gRPC
     */
    public static boolean markCandidate(ServerWebExchange exchange) {
        boolean candidate = isGrpcContentType(exchange.getRequest().getHeaders().getFirst(HttpHeaders.CONTENT_TYPE));
        if (candidate) {
            exchange.getAttributes().put(CANDIDATE_ATTRIBUTE, true);
        }
        return candidate;
    }

    /**
     * Checks the final gRPC status, including requests rejected before a call could be started.
     *
     * @param exchange current server exchange
     * @return true only when the call completed with an OK status
     */
    public static boolean succeeded(ServerWebExchange exchange) {
        GrpcCall call = exchange.getAttribute(ATTRIBUTE);
        return call != null && call.succeeded();
    }

    /**
     * Reads the native classification set by the listener's first filter.
     *
     * @param exchange current server exchange
     * @return whether the exchange was marked as a native candidate
     */
    public static boolean isCandidate(ServerWebExchange exchange) {
        return Boolean.TRUE.equals(exchange.getAttribute(CANDIDATE_ATTRIBUTE));
    }

    /**
     * Recognizes the supported gRPC media types case-insensitively and ignores content type parameters.
     *
     * @param contentType content type header value, possibly {@code null}
     * @return whether the base type denotes gRPC or gRPC with protobuf
     */
    public static boolean isGrpcContentType(String contentType) {
        if (contentType == null) {
            return false;
        }
        int separator = contentType.indexOf(Symbol.C_SEMICOLON);
        String type = (separator < Normal._0 ? contentType : contentType.substring(Normal._0, separator)).trim()
                .toLowerCase(Locale.ROOT);
        return MediaType.APPLICATION_GRPC.equals(type) || MediaType.APPLICATION_GRPC_PROTO.equals(type);
    }

    /**
     * Reads a singleton metadata field.
     *
     * @param headers request headers
     * @param name    metadata field name
     * @return the value or {@code null} when absent
     * @throws ResponseStatusException if the field is repeated
     */
    public static String singleHeader(HttpHeaders headers, String name) {
        List<String> values = headers.get(name);
        if (values != null && values.size() > Normal._1) {
            throw new ResponseStatusException(HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name) ? HttpStatus.UNAUTHORIZED
                    : HttpStatus.BAD_REQUEST);
        }
        return headers.getFirst(name);
    }

    /**
     * Installs the call with the smaller of the client timeout and the listener maximum. Uses the listener maximum when
     * the client omits the timeout.
     *
     * @param exchange current server exchange
     * @param key      validated inbound route key
     * @param timeout  wire timeout or {@code null} when omitted
     * @param maximum  listener maximum call duration
     * @return installed call state
     * @throws IllegalArgumentException if the wire timeout is invalid
     */
    public static GrpcCall start(ServerWebExchange exchange, GrpcRegistry.Key key, String timeout, Duration maximum) {
        long budget = maximum.toNanos();
        if (timeout != null) {
            if (!timeout.matches("[0-9]{1,8}[HMSmun]")) {
                throw new IllegalArgumentException("Invalid gRPC timeout");
            }
            long amount = Long.parseLong(timeout.substring(Normal._0, timeout.length() - Normal._1));
            TimeUnit unit = switch (timeout.charAt(timeout.length() - Normal._1)) {
                case 'H' -> TimeUnit.HOURS;
                case 'M' -> TimeUnit.MINUTES;
                case 'S' -> TimeUnit.SECONDS;
                case 'm' -> TimeUnit.MILLISECONDS;
                case 'u' -> TimeUnit.MICROSECONDS;
                default -> TimeUnit.NANOSECONDS;
            };
            budget = Math.min(budget, unit.toNanos(amount));
        }
        GrpcCall call = new GrpcCall(key, budget);
        exchange.getAttributes().put(ATTRIBUTE, call);
        return call;
    }

    /**
     * Retrieves the call state established during request setup.
     *
     * @param exchange current server exchange
     * @return installed call state
     * @throws IllegalArgumentException if the exchange has no call state
     */
    public static GrpcCall get(ServerWebExchange exchange) {
        return exchange.getRequiredAttribute(ATTRIBUTE);
    }

    /**
     * Returns the inbound route key.
     *
     * @return normalized authority and exact RPC path
     */
    public GrpcRegistry.Key key() {
        return key;
    }

    /**
     * Stores the route resolution and caller after the security checks pass.
     *
     * @param resolution asset view and target selected during qualification
     * @param caller     verified service caller or {@code null} when absent
     */
    public void qualified(GrpcResolution resolution, GuardEvaluator.Verified caller) {
        this.resolution = resolution;
        this.caller = caller;
    }

    /**
     * Returns the authorized resolution for confirmation at response write time.
     *
     * @return resolution retained by the qualification strategy
     */
    public GrpcResolution resolution() {
        return resolution;
    }

    /**
     * Returns the verified caller for next-hop identity issuance.
     *
     * @return verified service caller or {@code null} when absent
     */
    public GuardEvaluator.Verified caller() {
        return caller;
    }

    /**
     * Records the terminal status emitted by the response relay.
     *
     * @param status gRPC wire status
     */
    public void complete(String status) {
        this.status = status;
    }

    /**
     * Indicates whether the response relay recorded a successful gRPC status.
     *
     * @return whether the recorded terminal status is OK
     */
    public boolean succeeded() {
        return Symbol.ZERO.equals(status);
    }

    /**
     * Measures call time from request setup.
     *
     * @return elapsed monotonic duration
     */
    public Duration elapsed() {
        return Duration.ofNanos(DateKit.spendNt(started));
    }

    /**
     * Computes the remaining time budget against the monotonic clock.
     *
     * @return positive duration still available
     * @throws RuntimeException wrapping a {@link TimeoutException} if the budget has expired
     */
    public Duration remaining() {
        long remaining = budget - DateKit.spendNt(started);
        if (remaining <= Normal._0) {
            throw Exceptions.propagate(new TimeoutException("gRPC deadline expired"));
        }
        return Duration.ofNanos(remaining);
    }

    /**
     * Rounds up the remaining time in the finest unit that fits the eight-digit gRPC timeout field.
     *
     * @return timeout value with its wire unit suffix
     * @throws RuntimeException      wrapping a {@link TimeoutException} if the budget has expired
     * @throws IllegalStateException if no wire unit can represent the remaining duration
     */
    public String timeout() {
        long remaining = remaining().toNanos();
        TimeUnit[] units = TimeUnit.values();
        String suffixes = "numSMH";
        for (int i = Normal._0; i < suffixes.length(); i++) {
            long nanos = units[i].toNanos(Normal._1);
            long rounded = Normal._1 + (remaining - Normal._1) / nanos;
            if (rounded < Symbol.C_ONE_HUNDRED_MILLION) {
                return rounded + String.valueOf(suffixes.charAt(i));
            }
        }
        throw new IllegalStateException("Unrepresentable gRPC deadline");
    }

}
