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
package org.miaixz.bus.vortex;

import java.io.Serial;
import java.net.URI;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import lombok.AccessLevel;
import lombok.Getter;

import org.springframework.http.codec.multipart.Part;

import org.miaixz.bus.auth.Outcome;
import org.miaixz.bus.auth.Timeout;
import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.access.AccessClaims;
import org.miaixz.bus.auth.guard.access.AccessGrant;
import org.miaixz.bus.auth.guard.access.AccessRequest;
import org.miaixz.bus.auth.guard.access.AccessRequest.Policy;
import org.miaixz.bus.auth.guard.access.AccessRequest.Target;
import org.miaixz.bus.auth.guard.service.inbound.InboundDecision;
import org.miaixz.bus.auth.guard.verify.SignValidator.RequestMode;
import org.miaixz.bus.core.basic.entity.Tracer;
import org.miaixz.bus.core.center.function.BiConsumerX;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.center.map.multiple.ListValueMap;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.url.UrlQuery;
import org.miaixz.bus.core.xyz.MapKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.core.xyz.UrlKit;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.Signing;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.vortex.filter.PrimaryFilter;
import org.miaixz.bus.vortex.handler.ErrorsHandler;
import org.miaixz.bus.vortex.magic.Parameter;

import reactor.core.publisher.Mono;

/**
 * Represents the request context, a stateful object that is created at the beginning of a request and enriched as it
 * passes through the strategy chain.
 * <p>
 * This class acts as a central data carrier for a single request, holding everything from request parameters and
 * headers to authorization details and matched API asset information. It is created once per request in the
 * {@link PrimaryFilter} and shared across all components via the Reactor context.
 *
 * @author Kimi Liu
 */
@Getter
public class Context extends Tracer {

    @Serial
    private static final long serialVersionUID = 2560609205001L;

    /**
     * The key used to store and retrieve this Context object from the attributes of a {@code ServerWebExchange}.
     * <p>
     * This provides a fallback mechanism for accessing the context, especially in components like {@link ErrorsHandler}
     * where the Reactor context may no longer be available.
     */
    public static final String $ = "X.CONTEXT";

    /**
     * The exchange attribute key that marks a request whose JSON body uses an array as its root.
     * <p>
     * This marker is internal request state only. It is not added to request parameters, signatures, or downstream
     * payloads.
     */
    public static final String JSON_ARRAY_BODY_ATTRIBUTE = "X.JSON_ARRAY_BODY";

    /**
     * Marks a request body that must be forwarded without parsing or replay caching.
     */
    public static final String RAW_BODY_PASSTHROUGH_ATTRIBUTE = "X.RAW_BODY_PASSTHROUGH";

    /**
     * A map of the HTTP request headers. This map is a direct, single-value representation of the incoming request's
     * headers.
     */
    private Parameter headers = new Parameter(true);

    /**
     * Controlled business-parameter storage. External callers only see read-only views and sanitized snapshots.
     */
    private Parameter parameters = new Parameter();

    /**
     * Original business JSON, including members omitted by the normalized routing parameter view.
     */
    @Getter(AccessLevel.NONE)
    private transient JsonValue.ObjectValue jsonRequestBody;

    /**
     * Normalized parameter values at JSON request parsing time, used to detect later gateway edits.
     */
    @Getter(AccessLevel.NONE)
    private transient JsonValue.ObjectValue initialJsonParameters;

    /**
     * Pairs the original normalized map instances with their immutable snapshots so that an in-place edit can be
     * distinguished from replacing an entire object.
     */
    @Getter(AccessLevel.NONE)
    private transient Map<Map<?, ?>, JsonValue.ObjectValue> initialJsonObjects;

    /**
     * Sanitized query fields in request order. Repeated names retain all their values.
     */
    private final Parameter query = new Parameter();

    /**
     * Uploaded files grouped by field name, preserving repeated parts without reading their contents.
     */
    private final ListValueMap<String, Part> fileParts = new ListValueMap<>(LinkedHashMap::new);

    /**
     * The requested data format for the response, such as JSON or XML. This is determined from the request parameters.
     */
    private Formats format = Formats.JSON;

    /**
     * The channel through which the request was made, e.g., WEB, APP, etc. This is determined from the request
     * parameters or headers.
     */
    private Channel channel = Channel.WEB;

    /**
     * The selected access token, including a token issued after a successful API key exchange.
     */
    private transient String bearer;

    /**
     * The resolved route asset that matches the incoming request dimensions. This object contains the runtime
     * configuration for the selected route.
     */
    private Assets assets;

    /**
     * Resolves the service token after the executor has prepared the actual egress target.
     */
    @Getter(AccessLevel.NONE)
    private transient FunctionX<URI, String> outboundIdentity;

    /**
     * Tracks consumption of the deferred service identity decision for this route.
     */
    @Getter(AccessLevel.NONE)
    private transient boolean outboundIdentityUsed;

    /**
     * The remaining request path produced by route resolution. Prefix-routed protocols can use this value for
     * downstream path rewriting without repeating route matching in executors.
     */
    private String remainingPath;

    /**
     * The timestamp in milliseconds when the request processing started. This is used for calculating total execution
     * time.
     */
    private long timestamp;

    /**
     * The HTTP method of the incoming request (e.g., GET, POST).
     */
    private Http.Method httpMethod;

    /**
     * Application evaluator bound at ingress.
     */
    @Getter(AccessLevel.NONE)
    private final transient GuardEvaluator guard;

    /**
     * Client material captured before request header normalization.
     */
    @Getter(AccessLevel.NONE)
    private transient Http.Auth.Credential candidate;

    /**
     * Service decision captured with the route before protocol checks.
     */
    @Getter(AccessLevel.NONE)
    private transient InboundDecision admission;

    /**
     * Signature requirement of the admitted operation.
     */
    @Getter(AccessLevel.NONE)
    private transient Integer signing;

    /**
     * Selected operation captured before authorization.
     */
    @Getter(AccessLevel.NONE)
    private transient Assets selectedAsset;

    /**
     * Immutable facts belonging to the admitted request.
     */
    @Getter(AccessLevel.NONE)
    private transient AccessRequest prepared;

    /**
     * Whether the committed grant contains a subject.
     */
    private transient boolean authenticated;

    /**
     * Frozen resource for this exchange.
     */
    @Getter(AccessLevel.NONE)
    private transient Target accessTarget;

    /**
     * Shared completion without the original issuer response.
     */
    @Getter(AccessLevel.NONE)
    private transient Mono<Outcome<AccessGrant>> access;

    /**
     * Read-only check against the current registry before dispatch.
     */
    @Getter(AccessLevel.NONE)
    private transient Runnable confirmation;

    /**
     * Detached attributes supplied by the authority.
     */
    @Getter(AccessLevel.NONE)
    private transient Map<String, String> projection;

    /**
     * Prevents a second subscription to the actual forwarding operation.
     */
    @Getter(AccessLevel.NONE)
    private transient boolean dispatched;

    /**
     * Installs the route-owner check for this selection.
     *
     * @param confirmation check to execute without selecting a new instance
     */
    public synchronized void confirmWith(Runnable confirmation) {
        if (this.confirmation != null || access != null) {
            throw RouteFailure.unavailable();
        }
        this.confirmation = Objects.requireNonNull(confirmation);
    }

    /**
     * Captures the operation used for authorization and subsequent target checks.
     *
     * @param asset selected route
     * @return immutable operation coordinates
     */
    private static Target target(Assets asset) {
        return new Target(asset.getApp_id(), asset.getId(), asset.getProtocol(),
                Family.GRPC.matches(asset.getProtocol()) ? asset.getUrl() : asset.getMethod(), asset.getVersion(),
                asset.getVerb(), asset.getScope(), Policy.of(asset.getPolicy()), asset.getTenant_id());
    }

    /**
     * Binds the successful service decision to the operation before any asynchronous validation.
     *
     * @param asset    selected route
     * @param decision application admission decision
     */
    public synchronized void admit(Assets asset, InboundDecision decision) {
        if (dispatched || admission != null || asset == null || decision == null
                || decision.status() != InboundDecision.Status.ACCEPTED || assets != null && assets != asset) {
            throw RouteFailure.unavailable();
        }
        admission = decision;
        selectedAsset = asset;
        accessTarget = target(asset);
        signing = asset.getSigning();
    }

    /**
     * Freezes the request data for the admitted operation.
     *
     * @param decision original service decision
     * @param timeout  remaining budget
     * @param input    immutable request data
     * @return the only request eligible for qualification
     */
    public synchronized AccessRequest prepare(InboundDecision decision, Timeout timeout, AccessRequest.Input input) {
        if (!valid() || decision != admission) {
            throw RouteFailure.unavailable();
        }
        if (prepared == null) {
            prepared = new AccessRequest(getX_request_id(), accessTarget, channel.getType(), candidate,
                    decision.verified(), timeout, input);
        }
        return prepared;
    }

    /**
     * Checks that the request still owns the selected operation.
     *
     * @return whether the current route matches the immutable authorization target
     */
    private boolean valid() {
        return !dispatched && admission != null && assets == selectedAsset
                && Objects.equals(signing, assets.getSigning()) && accessTarget.equals(target(assets));
    }

    /**
     * Shares a single deferred authorization and commits only its successful result.
     *
     * @param request exact snapshot produced by this context
     * @return shared outcome for transport mapping
     */
    public synchronized Mono<Outcome<AccessGrant>> qualify(AccessRequest request) {
        if (request == null || request != prepared || !valid()) {
            return Mono.error(RouteFailure.unavailable());
        }
        if (access == null) {
            var started = new AtomicBoolean();
            access = Mono.defer(() -> {
                synchronized (this) {
                    if (!started.compareAndSet(false, true) || !valid()) {
                        return Mono.<Outcome<AccessGrant>>error(RouteFailure.unavailable());
                    }
                }
                return Mono.fromCompletionStage(() -> guard.authorize(request));
            }).doOnNext(result -> {
                if (result instanceof Outcome.Succeeded<AccessGrant> success) {
                    commit(success.value(), request.credential());
                }
            }).doOnCancel(this::releaseAccess).share();
        }
        return access;
    }

    /**
     * Publishes the verified result after the last registry check.
     *
     * @param grant    bounded issuer grant
     * @param selected original bearer for protocols that permit relay
     */
    private synchronized void commit(AccessGrant grant, Http.Auth.Credential selected) {
        if (!valid() || access == null || projection != null) {
            throw RouteFailure.unavailable();
        }
        if (confirmation != null) {
            confirmation.run();
        }
        var user = grant.subject();
        authenticated = user != null;
        boolean internal = assets != null && assets.getInstances() != null;
        boolean business = internal && Family.REST.matches(assets.getProtocol());
        projection = business ? AccessClaims.project(user) : MapKit.empty();
        headers.remove(Http.Header.AUTHORIZATION);
        if (user != null) {
            setX_tenant_id(user.getX_tenant_id());
            var forward = grant.forward();
            if (internal && forward != null) {
                if (StringKit.isNotBlank(forward.partition())) {
                    query.remove(Args.DATA_DOMAIN);
                    parameters.put(Args.DATA_DOMAIN, forward.partition());
                }
                if (StringKit.isNotBlank(forward.bearer())) {
                    bearer = forward.bearer();
                    setHeader(Http.Header.AUTHORIZATION, Http.Auth.BEARER_PREFIX + bearer);
                }
                if (getX_request_domain() != null) {
                    if (accessTarget.appId() != null && accessTarget.appId().equals(forward.issuerAppId())) {
                        setHeader(Http.Header.HOST, getX_request_domain());
                    }
                    setHeader(Http.Header.X_FORWARDED_HOST, getX_request_domain());
                }
            }
            if (internal && bearer == null && selected != null
                    && Http.Auth.BEARER.equalsIgnoreCase(selected.scheme())) {
                bearer = selected.value();
                setHeader(Http.Header.AUTHORIZATION, Http.Auth.BEARER_PREFIX + bearer);
            }
        }
        projectIdentity();
    }

    /**
     * Checks the final target and admits the business transport only once.
     */
    public synchronized void dispatch() {
        if (!valid() || projection == null) {
            throw RouteFailure.unavailable();
        }
        if (confirmation != null) {
            confirmation.run();
        }
        dispatched = true;
        projectIdentity();
    }

    /**
     * Reapplies only server-owned identity fields after request enrichment.
     */
    public void projectIdentity() {
        parameters.keySet().removeIf(Args::isAuthorizationParameter);
        query.keySet().removeIf(Args::isAuthorizationParameter);
        if (projection != null) {
            parameters.putAll(projection);
        }
    }

    /**
     * Releases credentials when the exchange terminates.
     */
    public synchronized void releaseAccess() {
        candidate = null;
        prepared = null;
        selectedAsset = null;
        admission = null;
        signing = null;
        accessTarget = null;
        authenticated = false;
        bearer = null;
        headers.keySet().removeIf(
                name -> Args.isPrivateCredentialHeader(name) || Http.Header.AUTHORIZATION.equalsIgnoreCase(name)
                        || Http.Auth.SERVICE_TOKEN_HEADER.equalsIgnoreCase(name));
        parameters.keySet().removeIf(Args::isAuthorizationParameter);
        setX_tenant_id(null);
        projection = null;
        confirmation = null;
        access = null;
        outboundIdentity = null;
        dispatched = true;
    }

    /**
     * Binds the ingress evaluator and client material to the request.
     *
     * @param guard     application evaluator
     * @param candidate client credential, if supplied
     * @param grpc      whether only bearer credentials are supported
     */
    public Context(GuardEvaluator guard, Http.Auth.Credential candidate, boolean grpc) {
        this.guard = Objects.requireNonNull(guard);
        this.candidate = grpc && candidate != null && !Http.Auth.BEARER.equalsIgnoreCase(candidate.scheme()) ? null
                : candidate;
    }

    /**
     * Installs the service identity decision for the currently selected route.
     *
     * @param resolver request-local function that checks and signs the final URI
     */
    public synchronized void bindOutboundIdentity(FunctionX<URI, String> resolver) {
        if (outboundIdentityUsed || outboundIdentity != null)
            throw new IllegalStateException("Outbound service identity is already bound");
        outboundIdentity = Objects.requireNonNull(resolver);
    }

    /**
     * Completes the deferred decision and returns an authenticated outbound token, if configured.
     *
     * @param target final HTTP request URI
     * @return newly signed token or the token already prepared by the local callback path
     */
    public String outboundIdentity(URI target) {
        FunctionX<URI, String> resolver;
        synchronized (this) {
            if (outboundIdentityUsed)
                throw new IllegalStateException("Outbound service identity was already evaluated");
            resolver = outboundIdentity;
            if (resolver == null)
                return null;
            outboundIdentity = null;
            outboundIdentityUsed = true;
        }
        return resolver.apply(target);
    }

    /**
     * Resolves the signing profile for the currently selected operation.
     *
     * @param supportsV1 whether the protocol implements credential-bound signatures
     * @return effective profile
     */
    public RequestMode requestMode(boolean supportsV1) {
        if (assets == null) {
            throw RouteFailure.unavailable();
        }
        try {
            var mode = guard.requestMode(Signing.of(assets.getSigning()).key(), supportsV1);
            if (mode != RequestMode.DISABLED) {
                return mode;
            }
        } catch (IllegalArgumentException invalid) {
            throw RouteFailure.unavailable();
        }
        throw RouteFailure.unavailable();
    }

    /**
     * Reads signing material without consulting mutable forwarding headers.
     *
     * @return matching frozen credential or null
     */
    public Http.Auth.Credential signingCredential() {
        return guard.signingCredential(Policy.of(assets.getPolicy()), candidate);
    }

    /**
     * Returns the limit used by the application evaluator.
     *
     * @param bearer whether the channel is bearer authentication
     * @return configured maximum credential length
     */
    public int limit(boolean bearer) {
        return guard.limit(bearer);
    }

    /**
     * Returns the current request headers after gateway normalization.
     *
     * @return read-only view of the single-value request headers
     */
    public Map<String, String> getHeaders() {
        return this.headers.asStringMap();
    }

    /**
     * Replaces the current request headers using the shared sanitization rules.
     *
     * @param values The source header map.
     */
    public void setHeaders(Map<?, ?> values) {
        if (values == headers.asStringMap()) {
            return;
        }
        this.headers.clear();
        if (values != null) {
            values.forEach((name, value) -> {
                if (name != null && value instanceof String text) {
                    setHeader(name.toString(), text);
                }
            });
        }
    }

    /**
     * Adds a single request header after applying the shared sanitization rules.
     *
     * @param key   The header key.
     * @param value The header value.
     */
    public void setHeader(String key, String value) {
        this.headers.put(Http.Header.AUTHORIZATION.equalsIgnoreCase(key) ? Http.Header.AUTHORIZATION : key, value);
    }

    /**
     * Removes a single request header from the controlled header view.
     *
     * @param key header name
     */
    public void removeHeader(String key) {
        this.headers.remove(Http.Header.AUTHORIZATION.equalsIgnoreCase(key) ? Http.Header.AUTHORIZATION : key);
    }

    /**
     * Exposes the request parameters that strategies enrich before dispatch.
     *
     * @return live parameter map with controlled writes
     */
    public Map<String, Object> getParameters() {
        return this.parameters;
    }

    /**
     * Captures exact business JSON and derives the separately normalized request parameters.
     *
     * @param body parsed JSON object
     */
    public void captureJsonRequestBody(JsonValue.ObjectValue body) {
        this.jsonRequestBody = Objects.requireNonNull(body, "body");
        body.values().forEach((name, value) -> parameters.put(name, JsonKit.toJavaValue(value)));
        this.initialJsonParameters = JsonKit.toObject(parameters);
        this.initialJsonObjects = new IdentityHashMap<>();
        indexJsonObjects(parameters, initialJsonParameters);
    }

    /**
     * Applies the gateway's parameter removals and updates to the original JSON object. Unchanged business values
     * retain their structure, including explicit nulls and values that normalization intentionally omitted from the
     * routing parameter view.
     *
     * @return downstream JSON object, or null when the body used a different request format
     */
    public JsonValue.ObjectValue forwardJsonRequestBody() {
        projectIdentity();
        if (jsonRequestBody == null) {
            return null;
        }
        Map<String, JsonValue> forwarded = mergeJsonObject(
                jsonRequestBody,
                initialJsonParameters,
                parameters,
                JsonKit.toObject(parameters));
        forwarded.keySet().removeIf(
                name -> Args.isForwardingControlParameter(name)
                        || Args.isAuthorizationParameter(name) && !parameters.containsKey(name));
        return new JsonValue.ObjectValue(forwarded);
    }

    /**
     * Records normalized maps at their initial object locations without retaining mutable values as snapshots.
     *
     * @param map      normalized Java map
     * @param snapshot immutable projection of the map
     */
    private void indexJsonObjects(Map<?, ?> map, JsonValue.ObjectValue snapshot) {
        initialJsonObjects.put(map, snapshot);
        snapshot.values().forEach((name, value) -> {
            if (value instanceof JsonValue.ObjectValue object && map.get(name) instanceof Map<?, ?> child) {
                indexJsonObjects(child, object);
            }
        });
    }

    /**
     * Merges edits to one normalized object into its exact request value. A different map instance replaces the whole
     * member, while edits to the existing map preserve untouched JSON siblings.
     *
     * @param source  original business object
     * @param initial initial normalized object
     * @param live    current Java map
     * @param updated current normalized object
     * @return ordered merged members
     */
    private Map<String, JsonValue> mergeJsonObject(
            JsonValue.ObjectValue source,
            JsonValue.ObjectValue initial,
            Map<?, ?> live,
            JsonValue.ObjectValue updated) {
        Map<String, JsonValue> forwarded = new LinkedHashMap<>(source.values());
        Map<String, JsonValue> original = initial.values();
        Map<String, JsonValue> current = updated.values();
        original.keySet().forEach(name -> {
            if (!current.containsKey(name)) {
                forwarded.remove(name);
            }
        });
        current.forEach((name, value) -> {
            JsonValue submitted = forwarded.get(name);
            JsonValue prior = original.get(name);
            if (value instanceof JsonValue.ObjectValue object && submitted instanceof JsonValue.ObjectValue sourceObject
                    && prior instanceof JsonValue.ObjectValue initialObject
                    && live.get(name) instanceof Map<?, ?> map) {
                if (initialJsonObjects.get(map) != initialObject) {
                    forwarded.put(name, object);
                } else if (!object.equals(initialObject)) {
                    forwarded.put(
                            name,
                            new JsonValue.ObjectValue(mergeJsonObject(sourceObject, initialObject, map, object)));
                }
            } else if (submitted == null || !Objects.equals(value, prior)) {
                forwarded.put(name, value);
            }
        });
        return forwarded;
    }

    /**
     * Reads a routing or signature field from the request parameters. Only decoded HTTP fields use first-value
     * semantics. JSON arrays retain their structured representation.
     *
     * @param name gateway control name
     * @return scalar representation of the submitted field, or {@code null} if absent
     */
    public String parameter(String name) {
        return Parameter.value(parameters, name, jsonRequestBody == null);
    }

    /**
     * Returns the first value of each query field for callers that expect scalar routing parameters.
     *
     * @return read-only first values
     */
    public Map<String, String> getQuery() {
        Map<String, String> first = new LinkedHashMap<>();
        query.keySet().forEach(name -> first.put(name, Parameter.value(query, name, true)));
        return Collections.unmodifiableMap(first);
    }

    /**
     * Supplies the complete query for authorization and forwarding. A single value remains a string.
     *
     * @return read-only query with ordered lists for repeated fields
     */
    public Map<String, Object> getQueryValues() {
        return query.asMap();
    }

    /**
     * Replaces the query from scalar fields or a decoded HTTP query.
     *
     * @param values query fields grouped by name
     */
    public void setQuery(Map<?, ?> values) {
        if (values != query.asMap()) {
            query.clear();
            query.ingestFields(values);
        }
    }

    /**
     * Adds decoded form fields to the business parameters without merging them with the query.
     *
     * @param fields form values grouped by field name
     */
    public void addFormFields(Map<?, ?> fields) {
        parameters.ingestFields(fields);
    }

    /**
     * Checks only the DTO binding positions of an immutable JSON payload. Nested business objects and the signed bytes
     * remain unchanged.
     *
     * @param root parsed object or array of business records
     * @throws RouteFailure if a bindable record contains a reserved field or the root is invalid
     */
    public static void checkOriginal(JsonValue root) {
        if (root instanceof JsonValue.ArrayValue array) {
            for (JsonValue item : array.values()) {
                if (item instanceof JsonValue.ObjectValue object
                        && object.values().keySet().stream().anyMatch(Args::isAuthorizationParameter)) {
                    throw RouteFailure.badRequest(null);
                }
            }
        } else if (!(root instanceof JsonValue.ObjectValue object)
                || object.values().keySet().stream().anyMatch(Args::isAuthorizationParameter)) {
            throw RouteFailure.badRequest(null);
        }
    }

    /**
     * Rejects a configured target that attempts to inject server-owned fields.
     *
     * @param endpoint effective target before the client query is appended
     */
    public static void rejectFixedClaims(String endpoint) {
        if (StringKit.contains(endpoint, Symbol.C_QUESTION_MARK) && UrlQuery.of(endpoint, Charset.UTF_8).getQueryMap()
                .keySet().stream().anyMatch(name -> Args.isAuthorizationParameter(name.toString()))) {
            throw RouteFailure.unavailable();
        }
    }

    /**
     * Appends the encoded business query to a resolved upstream address. Configured query pairs remain encoded. For GET
     * and array requests the qualified parameters supersede the original client fields.
     *
     * @param endpoint  resolved address including any configured query
     * @param projected whether the qualified parameters supply the outgoing query
     * @return upstream URI with each business value encoded separately
     */
    public URI forwardUri(String endpoint, boolean projected) {
        rejectFixedClaims(endpoint);
        projectIdentity();
        UrlQuery fields = UrlQuery.of(UrlQuery.EncodeMode.STRICT);
        query.forEachValue((name, value) -> {
            if (!Args.isForwardingControlParameter(name) && !Args.isAuthorizationParameter(name)
                    && !(projected && parameters.containsKey(name))) {
                fields.add(name, value);
            }
        });
        if (projected) {
            parameters.forEachValue((name, value) -> {
                if (!Args.isForwardingControlParameter(name)) {
                    fields.add(name, value);
                }
            });
        }
        String encoded = fields.build(Charset.UTF_8);
        if (StringKit.isBlank(encoded)) {
            return UrlKit.toURI(endpoint);
        }
        return UrlKit.toURI(
                endpoint + (endpoint.contains(Symbol.QUESTION_MARK) ? Symbol.AND : Symbol.QUESTION_MARK) + encoded);
    }

    /**
     * Supplies one value at a time for form and multipart writers.
     *
     * @param consumer destination for each business field
     */
    public void forEachParameter(BiConsumerX<String, String> consumer) {
        projectIdentity();
        parameters.forEachValue(consumer);
    }

    /**
     * Exposes all uploaded files to the multipart reader and writer.
     *
     * @return file parts in arrival order within each field
     */
    public ListValueMap<String, Part> getFilePartValues() {
        return fileParts;
    }

    /**
     * Returns the first uploaded part for each field.
     *
     * @return uploaded files keyed by field name
     */
    public Map<String, Part> getFileParts() {
        Map<String, Part> first = new LinkedHashMap<>();
        fileParts.forEach((name, parts) -> first.put(name, parts.iterator().next()));
        return first;
    }

    /**
     * Replaces uploaded files supplied by callers with one part per name.
     *
     * @param fileParts multipart parts keyed by field name
     */
    public void setFileParts(Map<String, Part> fileParts) {
        this.fileParts.clear();
        fileParts.forEach(this.fileParts::putValue);
    }

    /**
     * Sets the preferred response format resolved for the request.
     *
     * @param format negotiated response format
     */
    public void setFormat(Formats format) {
        this.format = format;
    }

    /**
     * Sets the access channel resolved from the request metadata.
     *
     * @param channel request channel
     */
    public void setChannel(Channel channel) {
        this.channel = channel;
    }

    /**
     * Stores the matched route asset for downstream processing.
     *
     * @param assets resolved route asset
     */
    public synchronized void setAssets(Assets assets) {
        if (selectedAsset != null && assets != selectedAsset) {
            throw RouteFailure.unavailable();
        }
        if (this.assets != assets) {
            this.outboundIdentity = null;
            this.outboundIdentityUsed = false;
        }
        this.assets = assets;
    }

    /**
     * Stores the remaining request path produced by route resolution.
     *
     * @param remainingPath remaining path, or an empty string for an exact route match
     */
    public synchronized void setRemainingPath(String remainingPath) {
        if (prepared != null && !Objects.equals(this.remainingPath, remainingPath)) {
            throw RouteFailure.unavailable();
        }
        this.remainingPath = remainingPath;
    }

    /**
     * Stores the request start timestamp in milliseconds.
     *
     * @param timestamp request start time
     */
    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    /**
     * Stores the incoming HTTP method.
     *
     * @param httpMethod request HTTP method
     */
    public void setHttpMethod(Http.Method httpMethod) {
        this.httpMethod = httpMethod;
    }

}
