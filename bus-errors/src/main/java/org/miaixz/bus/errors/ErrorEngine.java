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
package org.miaixz.bus.errors;

import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.center.function.ConsumerX;
import org.miaixz.bus.core.lang.exception.*;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.errors.ErrorDecision.Action;
import org.miaixz.bus.errors.ErrorDecision.Basis;
import org.miaixz.bus.errors.internal.ClassifierRegistry;
import org.miaixz.bus.errors.internal.ErrorCatalog;
import org.miaixz.bus.errors.internal.ErrorExposurePolicy;
import org.miaixz.bus.errors.internal.ThrowableNormalizer;
import org.miaixz.bus.errors.spi.ErrorClassifier;
import org.miaixz.bus.errors.spi.ErrorDefinition;

/**
 * Classifies structured failures and determines the legal boundary action without performing I/O.
 *
 * @author Kimi Liu
 */
public final class ErrorEngine {

    /**
     * Default engine for standard classifications and safe projections.
     */
    private static final ErrorEngine STANDARD = new ErrorEngine(List.of());

    /**
     * Default HTTP statuses keyed by the framework's semantic error classifications.
     */
    private static final Map<Errors.Type, Integer> STANDARD_STATUSES = Map.ofEntries(
            Map.entry(Errors.Type.INVALID_REQUEST, Http.Status.BAD_REQUEST),
            Map.entry(Errors.Type.UNAUTHENTICATED, Http.Status.UNAUTHORIZED),
            Map.entry(Errors.Type.FORBIDDEN, Http.Status.FORBIDDEN),
            Map.entry(Errors.Type.ROUTE_NOT_FOUND, Http.Status.NOT_FOUND),
            Map.entry(Errors.Type.METHOD_NOT_ALLOWED, Http.Status.METHOD_NOT_ALLOWED),
            Map.entry(Errors.Type.NOT_ACCEPTABLE, Http.Status.NOT_ACCEPTABLE),
            Map.entry(Errors.Type.PAYLOAD_TOO_LARGE, Http.Status.CONTENT_TOO_LARGE),
            Map.entry(Errors.Type.UNSUPPORTED_MEDIA_TYPE, Http.Status.UNSUPPORTED_MEDIA_TYPE),
            Map.entry(Errors.Type.RATE_LIMITED, Http.Status.TOO_MANY_REQUESTS),
            Map.entry(Errors.Type.DEPENDENCY_UNAVAILABLE, Http.Status.SERVICE_UNAVAILABLE),
            Map.entry(Errors.Type.GATEWAY_OVERLOADED, Http.Status.SERVICE_UNAVAILABLE),
            Map.entry(Errors.Type.TIMEOUT, Http.Status.GATEWAY_TIMEOUT));

    /**
     * Ordered extension classifiers, isolated from the original operation.
     */
    private final ClassifierRegistry classifiers;

    /**
     * Public error definitions used to project approved diagnostic fields.
     */
    private final ErrorCatalog catalog;
    /**
     * Immutable HTTP status overrides indexed by application code.
     */
    private final Map<String, Integer> statusByCode;

    /**
     * Creates an engine using registered classifiers in deterministic precedence order.
     *
     * @param classifiers additional classifiers, highest priority first
     */
    public ErrorEngine(List<ErrorClassifier> classifiers) {
        this(classifiers, List.of());
    }

    /**
     * Creates an engine with application classification and public exposure definitions.
     *
     * @param classifiers ordered classifiers
     * @param definitions public rendering definitions, unique by type
     */
    public ErrorEngine(List<ErrorClassifier> classifiers, List<ErrorDefinition> definitions) {
        this(classifiers, definitions, Map.of());
    }

    /**
     * Creates an engine with ordered classifiers and immutable public status mappings.
     *
     * @param classifiers  ordered application classifiers
     * @param definitions  application-provided public error definitions
     * @param statusByCode explicit HTTP status mappings indexed by application code
     */
    public ErrorEngine(List<ErrorClassifier> classifiers, List<ErrorDefinition> definitions,
            Map<String, Integer> statusByCode) {
        this.statusByCode = Map.copyOf(statusByCode);
        this.statusByCode.forEach((code, status) -> {
            if (code.isBlank() || !Http.Status.isError(status)) {
                throw new IllegalArgumentException("Invalid application error status mapping");
            }
        });
        this.classifiers = new ClassifierRegistry(classifiers);
        this.catalog = new ErrorCatalog(definitions);
    }

    /**
     * Returns the engine with standard classifications and safe projections.
     *
     * @return the engine for standard Bus classifications
     */
    public static ErrorEngine standard() {
        return STANDARD;
    }

    /**
     * Classifies a verified HTTP status. Status 503 alone identifies unavailability, while admission supplies a
     * specific overload descriptor.
     *
     * @param status HTTP error status
     * @return standard semantic type
     */
    public static Errors.Type typeForStatus(int status) {
        return switch (status) {
            case Http.Status.BAD_REQUEST, Http.Status.UNPROCESSABLE_CONTENT -> Errors.Type.INVALID_REQUEST;
            case Http.Status.UNAUTHORIZED -> Errors.Type.UNAUTHENTICATED;
            case Http.Status.FORBIDDEN -> Errors.Type.FORBIDDEN;
            case Http.Status.NOT_FOUND -> Errors.Type.ROUTE_NOT_FOUND;
            case Http.Status.METHOD_NOT_ALLOWED -> Errors.Type.METHOD_NOT_ALLOWED;
            case Http.Status.NOT_ACCEPTABLE -> Errors.Type.NOT_ACCEPTABLE;
            case Http.Status.CONTENT_TOO_LARGE -> Errors.Type.PAYLOAD_TOO_LARGE;
            case Http.Status.UNSUPPORTED_MEDIA_TYPE -> Errors.Type.UNSUPPORTED_MEDIA_TYPE;
            case Http.Status.TOO_MANY_REQUESTS -> Errors.Type.RATE_LIMITED;
            case Http.Status.BAD_GATEWAY, Http.Status.SERVICE_UNAVAILABLE -> Errors.Type.DEPENDENCY_UNAVAILABLE;
            case Http.Status.REQUEST_TIMEOUT, Http.Status.GATEWAY_TIMEOUT -> Errors.Type.TIMEOUT;
            default -> Errors.Type.UNKNOWN;
        };
    }

    /**
     * Determines a failure action. Only transparent wrappers influence semantic classification.
     *
     * @param context execution boundary and phase
     * @param facts   facts established by the boundary
     * @param failure original failure, possibly {@code null}
     * @return error decision
     */
    public ErrorDecision decide(ErrorContext context, FailureFacts facts, Throwable failure) {
        return decide(context, facts, failure, ignored -> {
        });
    }

    /**
     * Classifies the original failure while allowing an operation boundary to report faulty extensions.
     *
     * @param context     execution boundary and phase
     * @param facts       verified failure facts
     * @param failure     original failure, or null
     * @param diagnostics recipient of isolated classifier failures
     * @return error decision
     */
    ErrorDecision decide(
            ErrorContext context,
            FailureFacts facts,
            Throwable failure,
            ConsumerX<Throwable> diagnostics) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(facts, "facts");
        Throwable primary = ThrowableNormalizer.primary(failure);
        if (primary instanceof InterruptedException || primary instanceof CancellationException) {
            return decision(
                    context,
                    Action.PROPAGATE,
                    Errors.Entry.of(Errors.Type.CANCELLED),
                    facts.status(),
                    Basis.CANCELLATION,
                    false,
                    null);
        }
        if (primary instanceof VirtualMachineError || (primary instanceof LinkageError
                && (context.phase() != ErrorContext.Phase.LOCAL || facts.entry() == null))) {
            return decision(
                    context,
                    Action.PROPAGATE,
                    Errors.Entry.of(Errors.Type.UNKNOWN),
                    facts.status(),
                    Basis.FATAL_SIGNAL,
                    false,
                    null);
        }
        if (facts.source() == FailureFacts.Source.UPSTREAM_RESPONSE) {
            return decision(context, Action.PASS_THROUGH, facts.entry(), facts.status(), Basis.UPSTREAM, false, null);
        }
        Action action = switch (context.phase()) {
            case LOCAL -> Action.PROPAGATE;
            case OPEN -> Action.RENDER;
            case COMMITTED -> Action.TERMINATE;
        };

        var causes = ThrowableNormalizer.causes(failure);
        Errors.Entry reported = facts.entry();
        var basis = reported == null ? Basis.STANDARD : Basis.VERIFIED_FACT;
        if (reported == null && primary instanceof UncheckedException unchecked) {
            reported = unchecked.getError();
            if (reported.getType() != null) {
                basis = Basis.STRUCTURED_EXCEPTION;
            }
        } else if (reported == null && primary instanceof RelevantException relevant) {
            reported = relevant.getError();
        }
        if (reported == null && Protocol.HTTP.name.equals(context.protocol())) {
            var unavailable = causes.stream().filter(ClassifiedException.class::isInstance)
                    .map(ClassifiedException.class::cast).map(ClassifiedException::getError)
                    .filter(entry -> Errors.Type.DEPENDENCY_UNAVAILABLE.equals(entry.getType())).findFirst();
            if (unavailable.isPresent()) {
                reported = unavailable.get();
                basis = Basis.STRUCTURED_EXCEPTION;
            }
        }
        if (reported == null || (reported.getType() == null && !facts.publicEntry())) {
            var classified = classifiers.classifyUnwrapped(context, facts, primary, diagnostics);
            if (classified != null) {
                reported = classified;
                basis = Basis.CLASSIFIER;
            }
        }

        int status = facts.status();
        boolean http = Protocol.HTTP.name.equals(context.protocol());
        if (status == 0) {
            if (http) {
                status = statusOf(reported, primary, causes);
            } else if (reported != null && reported.getStatus() != null) {
                status = reported.getStatus();
            }
        }
        var selected = reported == null ? Errors.Entry.of(typeForStatus(status)) : reported;
        if (selected.getType() == null) {
            selected = selected.withType(typeForStatus(status));
        }
        var fallback = status == Http.Status.OK ? ErrorCode._FAILURE
                : facts.status() != 0 || (reported != null && reported.getStatus() != null) ? null
                        : defaultCode(primary);
        return decision(context, action, selected, status, basis, facts.publicEntry(), fallback);
    }

    /**
     * Builds the result used by observers and protocol writers.
     *
     * @param context     error context for the current boundary and phase
     * @param action      selected response or propagation action
     * @param entry       error entry supplied by the boundary, if available
     * @param status      protocol status associated with the error
     * @param basis       source of the semantic classification
     * @param publicEntry whether the protocol supplied approved public values
     * @param fallback    registered default error definition, if available
     * @return the decision with its public projection
     */
    private ErrorDecision decision(
            ErrorContext context,
            Action action,
            Errors.Entry entry,
            int status,
            Basis basis,
            boolean publicEntry,
            Errors fallback) {
        var projected = entry == null ? null
                : ErrorExposurePolicy.project(
                        catalog,
                        entry,
                        status,
                        Protocol.HTTP.name.equals(context.protocol()),
                        publicEntry,
                        fallback);
        return new ErrorDecision(action, entry, status, basis, context.policyVersion(), projected);
    }

    /**
     * Resolves the HTTP status from explicit status, configured mappings and known causes.
     *
     * @param entry   error entry supplied by the boundary, if available
     * @param primary first non-transparent failure
     * @param causes  bounded diagnostic cause chain
     * @return the selected HTTP status
     */
    private int statusOf(Errors.Entry entry, Throwable primary, List<Throwable> causes) {
        if (entry != null) {
            Integer statusHint = entry.getStatus();
            if (statusHint != null && Http.Status.isError(statusHint)) {
                return statusHint;
            }
            if (entry.getType() != null) {
                var definition = catalog.get(entry.getType());
                int status = definition == null ? 0 : definition.defaultHttpStatus();
                if (status == 0) {
                    status = statusForType(entry.getType());
                }
                if (status != 0) {
                    return status;
                }
            }
            if (entry.getKey() != null) {
                var status = statusByCode.get(entry.getKey());
                if (status != null) {
                    return status;
                }
            }
        }
        var validation = ThrowableNormalizer.find(causes, ValidateException.class);
        if (validation != null && ErrorCode._100530.getKey().equals(validation.getError().getKey())) {
            return Http.Status.CONTENT_TOO_LARGE;
        }
        if (ThrowableNormalizer.find(causes, TimeoutException.class) != null
                || ThrowableNormalizer.find(causes, SocketTimeoutException.class) != null) {
            return Http.Status.GATEWAY_TIMEOUT;
        }
        if (ThrowableNormalizer.find(causes, UnknownHostException.class) != null) {
            return Http.Status.BAD_GATEWAY;
        }
        return switch (primary) {
            case AuthorizedException ignored -> Http.Status.UNAUTHORIZED;
            case ForbiddenException ignored -> Http.Status.FORBIDDEN;
            case InternalException ignored -> Http.Status.INTERNAL_SERVER_ERROR;
            case UncheckedException ignored when entry == null || entry.getType() == null -> Http.Status.BAD_REQUEST;
            case null, default -> Http.Status.INTERNAL_SERVER_ERROR;
        };
    }

    /**
     * Gets the standard HTTP status for a semantic classification.
     *
     * @param type semantic error classification
     * @return the default HTTP status, or zero when no default is defined
     */
    private static int statusForType(Errors.Type type) {
        return STANDARD_STATUSES.getOrDefault(type, 0);
    }

    /**
     * Selects the registered fallback code for a recognized exception family.
     *
     * @param failure exception being processed, if available
     * @return the fallback definition, or null when no definition applies
     */
    private static Errors defaultCode(Throwable failure) {
        return switch (failure) {
            case ClassifiedException ignored -> null;
            case BusinessException ignored -> ErrorCode._100807;
            case AuthorizedException ignored -> ErrorCode._100806;
            case ForbiddenException ignored -> ErrorCode._403;
            case SignatureException ignored -> ErrorCode._100109;
            case CrontabException ignored -> ErrorCode._100808;
            case UncheckedException ignored -> ErrorCode._100805;
            case RelevantException ignored -> ErrorCode._100805;
            case null, default -> null;
        };
    }

}
