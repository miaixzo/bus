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
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import lombok.AccessLevel;
import lombok.Getter;

import org.springframework.http.codec.multipart.Part;

import org.miaixz.bus.auth.guard.CallerValidator;
import org.miaixz.bus.auth.guard.ForwardDecision;
import org.miaixz.bus.auth.guard.GuardConfig;
import org.miaixz.bus.core.basic.entity.Tracer;
import org.miaixz.bus.core.center.function.BiFunctionX;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.cortex.Assets;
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
     * Controlled query-parameter storage. External callers only see read-only sanitized views.
     */
    private Parameter query = new Parameter(true);

    /**
     * A map of uploaded files for multipart/form-data requests. The key is the form field name, and the value is the
     * {@link Part} object representing the uploaded file.
     */
    private Map<String, Part> fileParts = new HashMap<>();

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
     * The access token / api key extracted from the request headers, used for authentication and authorization.
     */
    private String bearer;

    /**
     * The resolved route asset that matches the incoming request dimensions. This object contains the runtime
     * configuration for the selected route.
     */
    private Assets assets;

    /**
     * Signs the selected downstream URI and the exact forwarded body.
     */
    private transient BiFunctionX<URI, byte[], String> forwardProof;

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
     * Requests a signed business decision for one immutable downstream request.
     */
    @Getter(AccessLevel.NONE)
    private transient FunctionX<PreparedRequest, Mono<String>> forwardDecision;

    /**
     * Tracks consumption of the business decision signer for this route.
     */
    @Getter(AccessLevel.NONE)
    private transient boolean forwardDecisionUsed;

    /**
     * Installs the signer after successful authentication for the current protected REST call.
     *
     * @param signer signer bound to this request's verified authorization
     */
    public void setForwardProof(BiFunctionX<URI, byte[], String> signer) {
        this.forwardProof = signer;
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
                return headers.asStringMap().get(Http.Auth.SERVICE_TOKEN_HEADER);
            outboundIdentity = null;
            outboundIdentityUsed = true;
        }
        return resolver.apply(target);
    }

    /**
     * Installs a business decision signer after the caller has been validated.
     *
     * @param signer request-local function that submits the prepared request coordinates to the configured issuer
     */
    public synchronized void bindForwardDecision(FunctionX<PreparedRequest, Mono<String>> signer) {
        if (forwardDecisionUsed || forwardDecision != null || forwardProof != null)
            throw new IllegalStateException("Forward authorization is already bound");
        forwardDecision = Objects.requireNonNull(signer);
    }

    /**
     * Takes the business decision signer for the current resolved route.
     *
     * @return request-local signer, or null if no decision was bound
     */
    public synchronized FunctionX<PreparedRequest, Mono<String>> takeForwardDecision() {
        if (forwardDecisionUsed)
            throw new IllegalStateException("Forward authorization was already consumed");
        var signer = forwardDecision;
        forwardDecision = null;
        forwardDecisionUsed = signer != null;
        return signer;
    }

    /**
     * Captures the selected deployment, actual wire URI and proof coordinates for an outbound HTTP operation.
     *
     * @param deployment selected instance base URI including its deployment context
     * @param uri        final HTTP request URI
     * @param request    digest and coordinate description derived from the actual request
     */
    public record PreparedRequest(URI deployment, URI uri, ForwardDecision.Request request) {

        /**
         * Ensures the prepared decision has a selected deployment and final coordinates.
         */
        public PreparedRequest {
            Objects.requireNonNull(deployment);
            Objects.requireNonNull(uri);
            Objects.requireNonNull(request);
        }

    }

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
     * Whether direct client Bearer authentication is enabled for this listener.
     */
    private final boolean bearerEnabled;

    /**
     * Whether client API key authentication is enabled for this listener.
     */
    private final boolean apiKeyEnabled;

    /**
     * Maximum Bearer credential length for V1 request signing.
     */
    private final int bearerMaxLength;

    /**
     * Maximum API key length for V1 request signing.
     */
    private final int apiKeyMaxLength;

    /**
     * Whether the client's request signature is verified when required by the asset.
     */
    private final boolean signingEnabled;

    /**
     * Creates an empty request context.
     */
    public Context() {
        this(true, true, true);
    }

    /**
     * Creates an empty request context using the client's effective Guard switches.
     *
     * @param bearerEnabled  whether direct client Bearer authentication is enabled
     * @param apiKeyEnabled  whether client API key authentication is enabled
     * @param signingEnabled whether client request-signature verification is enabled
     */
    public Context(boolean bearerEnabled, boolean apiKeyEnabled, boolean signingEnabled) {
        this(new GuardConfig.Bearer(bearerEnabled), new GuardConfig.ApiKey(apiKeyEnabled), signingEnabled);
    }

    /**
     * Creates a request context with the listener's client credential and signing settings.
     *
     * @param bearerGuard    direct Bearer authentication settings
     * @param apiKeyGuard    API key authentication settings
     * @param signingEnabled whether client request-signature verification is enabled
     */
    public Context(GuardConfig.Bearer bearerGuard, GuardConfig.ApiKey apiKeyGuard, boolean signingEnabled) {
        this.bearerEnabled = bearerGuard.enabled();
        this.apiKeyEnabled = apiKeyGuard.enabled();
        this.bearerMaxLength = bearerGuard.maxLength();
        this.apiKeyMaxLength = apiKeyGuard.maxLength();
        this.signingEnabled = signingEnabled;
    }

    /**
     * Selects the first presented, enabled client authentication method.
     *
     * @return the enabled Bearer or API key credential, or {@code null} if neither is available
     */
    public Http.Auth.Credential clientCredential() {
        return CallerValidator.credential(getHeaders(), bearerEnabled, apiKeyEnabled);
    }

    /**
     * Returns a read-only live view of the business parameters.
     *
     * @return An unmodifiable parameter map view.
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
        this.headers.replaceAll(values);
    }

    /**
     * Adds a single request header after applying the shared sanitization rules.
     *
     * @param key   The header key.
     * @param value The header value.
     */
    public void setHeader(String key, String value) {
        this.headers.put(key, value);
    }

    /**
     * Removes a single request header from the controlled header view.
     *
     * @param key header name
     */
    public void removeHeader(String key) {
        this.headers.remove(key);
    }

    /**
     * Returns a read-only live view of the business parameters.
     *
     * @return The controlled parameter map.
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
        if (jsonRequestBody == null) {
            return null;
        }
        Map<String, JsonValue> forwarded = mergeJsonObject(
                jsonRequestBody,
                initialJsonParameters,
                parameters,
                JsonKit.toObject(parameters));
        forwarded.keySet().removeIf(Args::isForwardingControlParameter);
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
     * Returns a read-only sanitized view of the query parameters.
     *
     * @return A sanitized query-parameter map.
     */
    public Map<String, String> getQuery() {
        return this.query.asStringMap();
    }

    /**
     * Replaces the current query parameters using the shared sanitization rules.
     *
     * @param values The source query-parameter map.
     */
    public void setQuery(Map<?, ?> values) {
        this.query.replaceAll(values);
    }

    /**
     * Replaces uploaded multipart parts for the current request.
     *
     * @param fileParts multipart parts keyed by field name
     */
    public void setFileParts(Map<String, Part> fileParts) {
        this.fileParts = fileParts;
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
     * Stores the bearer token or API key extracted from the request.
     *
     * @param bearer bearer credential value
     */
    public void setBearer(String bearer) {
        this.bearer = bearer;
    }

    /**
     * Stores the matched route asset for downstream processing.
     *
     * @param assets resolved route asset
     */
    public synchronized void setAssets(Assets assets) {
        if (this.assets != assets) {
            this.forwardProof = null;
            this.forwardDecision = null;
            this.forwardDecisionUsed = false;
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
    public void setRemainingPath(String remainingPath) {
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
