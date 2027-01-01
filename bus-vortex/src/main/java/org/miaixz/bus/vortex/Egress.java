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

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.auth.source.protocol.oauth2.GrantType;
import org.miaixz.bus.auth.source.protocol.oauth2.OAuth2.Parameters;
import org.miaixz.bus.auth.source.protocol.oauth2.TokenExchangeGrant;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.bean.copier.ValueProvider;
import org.miaixz.bus.core.center.function.BiFunctionX;
import org.miaixz.bus.core.center.function.ConsumerX;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.convert.Convert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http.Auth;
import org.miaixz.bus.core.net.Http.Header;
import org.miaixz.bus.core.net.Http.Status;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.text.NamingCase;
import org.miaixz.bus.core.xyz.ExceptionKit;
import org.miaixz.bus.core.xyz.RecordKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.errors.ErrorContext;
import org.miaixz.bus.errors.FailureFacts;
import org.miaixz.bus.errors.recovery.RecoveryCoordinator;
import org.miaixz.bus.errors.recovery.RecoveryPlan;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.fabric.Context;
import org.miaixz.bus.fabric.Fabric;
import org.miaixz.bus.fabric.protocol.http.HttpResponse;
import org.miaixz.bus.fabric.protocol.http.HttpX;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.magic.Performance;
import org.miaixz.bus.vortex.routing.grpc.GrpcExecutor;
import org.miaixz.bus.vortex.routing.mq.MqExecutor;
import org.miaixz.bus.vortex.routing.ws.WsExecutor;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelOption;
import io.netty.handler.codec.http.HttpHeaders;
import reactor.core.CorePublisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.ByteBufFlux;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.client.HttpClientResponse;
import reactor.netty.http.client.PrematureCloseException;
import reactor.netty.resources.ConnectionProvider;
import reactor.netty.resources.LoopResources;
import reactor.util.retry.Retry;

/**
 * Owns the shared outbound transports and credential handling for Vortex.
 *
 * @author Kimi Liu
 */
public class Egress {

    /**
     * Keeps outbound resource access on the protocol-specific components.
     */
    public Egress() {
        throw new UnsupportedOperationException("Egress class cannot be instantiated");
    }

    /**
     * Binds route metadata to a typed protocol configuration. Property spelling follows the same camel-case conversion
     * for hyphenated, underscored and camel-case names.
     *
     * @param metadata configured route JSON
     * @param type     protocol configuration record
     * @param <T>      configuration type
     * @return bound configuration, or null if no configuration was specified
     * @throws IllegalArgumentException if the metadata is not an object or its properties normalize to duplicate names
     */
    public static <T extends Record> T configuration(String metadata, Class<T> type) {
        if (StringKit.isBlank(metadata)) {
            return null;
        }
        JsonValue document = JsonKit.readValue(metadata.getBytes(Charset.UTF_8), 64, true);
        if (!(document instanceof JsonValue.ObjectValue options)) {
            throw new IllegalArgumentException("Route metadata must be a JSON object");
        }
        return configuration(options, type);
    }

    /**
     * Binds a decoded object to an outbound configuration record with normalized property names.
     *
     * @param options decoded route metadata
     * @param type    protocol configuration record
     * @param <T>     configuration type
     * @return bound configuration
     * @throws IllegalArgumentException if multiple properties normalize to the same name
     */
    public static <T extends Record> T configuration(JsonValue.ObjectValue options, Class<T> type) {
        Map<String, JsonValue> members = members(options);
        return type.cast(RecordKit.newInstance(type, new ValueProvider<>() {

            /**
             * Checks whether the configuration supplied a member for the record component.
             *
             * @param key normalized name of the record component
             * @return whether the member is present
             */
            @Override
            public boolean containsKey(String key) {
                return members.containsKey(key);
            }

            /**
             * Reads a record property and converts it to the component type when needed.
             *
             * @param key    normalized name of the record component
             * @param target record component type
             * @return the converted value, the original JSON value for a JSON component, or {@code null} if absent
             */
            @Override
            public Object value(String key, Type target) {
                JsonValue value = members.get(key);
                if (value == null || target == JsonValue.class) {
                    return value;
                }
                return Convert.convert(target, properties(value));
            }

        }));
    }

    /**
     * Resolves the effective timeout from one route asset.
     *
     * @param assets route asset
     * @return timeout in seconds
     */
    public static long timeoutSeconds(Assets assets) {
        if (assets == null || assets.getTimeout() == null || assets.getTimeout() <= 0) {
            return Normal._60;
        }
        return assets.getTimeout();
    }

    /**
     * Normalizes the property names of one object while preserving its JSON values.
     *
     * @param object decoded configuration object
     * @return normalized configuration members
     */
    private static Map<String, JsonValue> members(JsonValue.ObjectValue object) {
        Map<String, JsonValue> result = new LinkedHashMap<>();
        object.values().forEach((key, member) -> {
            String name = NamingCase.toCamelCase(key.replace(Symbol.C_MINUS, Symbol.C_UNDERLINE));
            if (result.putIfAbsent(name, member) != null) {
                throw new IllegalArgumentException("Duplicate configuration property " + name);
            }
        });
        return result;
    }

    /**
     * Normalizes configuration property names before binding and rejects ambiguous declarations.
     *
     * @param value parsed configuration value
     * @return Java value with consistently named properties
     */
    private static Object properties(JsonValue value) {
        if (value instanceof JsonValue.ObjectValue object) {
            Map<String, Object> result = new LinkedHashMap<>();
            members(object).forEach((name, member) -> result.put(name, properties(member)));
            return result;
        }
        if (value instanceof JsonValue.ArrayValue array) {
            return array.values().stream().map(Egress::properties).toList();
        }
        return JsonKit.toJavaValue(value);
    }

    /**
     * Creates the shared Reactor Netty HTTP client from the gateway runtime resources.
     *
     * @return client using the configured connection pool and event loops
     */
    private static HttpClient reactorClient() {
        return HttpClient.create(Holder.connectionProvider()).runOn(Holder.loopResources(), false)
                .option(ChannelOption.ALLOCATOR, Holder.allocator());
    }

    /**
     * Ensures a configured credential recipient is an absolute HTTP endpoint without embedded credentials.
     *
     * @param target configured provider or token endpoint
     */
    private static void validateHttpTarget(URI target) {
        String scheme = target.getScheme();
        if (!(Protocol.HTTP.toString().equalsIgnoreCase(scheme) || Protocol.HTTPS.toString().equalsIgnoreCase(scheme))
                || target.getHost() == null || target.getUserInfo() != null || target.getFragment() != null) {
            throw new ResponseStatusException(HttpStatusCode.valueOf(Status.BAD_GATEWAY));
        }
    }

    /**
     * Selects standard credentials for protocols that opt in to relaying the caller's Bearer token.
     */
    public enum Authorization {

        /**
         * Retains delivery without a caller credential.
         */
        NONE,

        /**
         * Uses the configured provider credential.
         */
        PROVIDER,

        /**
         * Relays the caller's original Bearer value to the selected upstream.
         */
        RELAY,

        /**
         * Uses an OAuth 2.0 token exchange for the selected recipient.
         */
        EXCHANGE;

        /**
         * Allowed syntax for a single RFC 6750 Bearer credential.
         */
        private static final Pattern BEARER = Pattern.compile("(?i:Bearer) +[A-Za-z0-9._~+/-]+=*");

        /**
         * Maximum accepted lifetime in seconds of a token placed on a queue.
         */
        private static final int MAX_QUEUE_TOKEN_LIFETIME = 300;

        /**
         * Exchanges the qualified Bearer token for a short-lived token scoped to the configured consumer.
         *
         * @param headers        qualified inbound headers
         * @param exchange       configured OAuth token endpoint and registered client
         * @param timeoutSeconds route deadline
         * @return Bearer credential to place in the native message header
         */
        public static Mono<String> exchange(
                org.springframework.http.HttpHeaders headers,
                TokenExchange exchange,
                long timeoutSeconds) {
            String subject = Auth.bearerToken(Map.of(Header.AUTHORIZATION, relay(headers)));
            URI endpoint = URI.create(exchange.tokenEndpoint());

            validateHttpTarget(endpoint);
            var form = BodyInserters.fromFormData(Parameters.GRANT_TYPE, GrantType.TOKEN_EXCHANGE.value())
                    .with(Parameters.SUBJECT_TOKEN, subject)
                    .with(Parameters.SUBJECT_TOKEN_TYPE, TokenExchangeGrant.ACCESS_TOKEN_TYPE)
                    .with(Parameters.REQUESTED_TOKEN_TYPE, TokenExchangeGrant.ACCESS_TOKEN_TYPE)
                    .with(Parameters.AUDIENCE, exchange.audience()).with(Parameters.CLIENT_ID, exchange.clientId());
            if (exchange.clientSecret() != null) {
                form.with(Parameters.CLIENT_SECRET, exchange.clientSecret());
            }

            return Http
                    .guard(
                            Http.requestOnce(HttpMethod.POST, endpoint)
                                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                                    .accept(MediaType.APPLICATION_JSON).body(form)
                                    .exchangeToMono(
                                            response -> response.statusCode().is2xxSuccessful()
                                                    ? response.bodyToMono(byte[].class)
                                                            .map(body -> exchanged(body, subject))
                                                    : Mono.error(
                                                            new ResponseStatusException(
                                                                    HttpStatusCode.valueOf(Status.BAD_GATEWAY))))
                                    .switchIfEmpty(
                                            Mono.error(
                                                    new ResponseStatusException(
                                                            HttpStatusCode.valueOf(Status.BAD_GATEWAY)))),
                            timeoutSeconds)
                    .onErrorMap(
                            error -> new ResponseStatusException(
                                    error instanceof TimeoutException ? HttpStatusCode.valueOf(Status.GATEWAY_TIMEOUT)
                                            : HttpStatusCode.valueOf(Status.BAD_GATEWAY)));
        }

        /**
         * Parses the explicitly supported authorization mode for a configured protocol.
         *
         * @param mode      configured authorization mode
         * @param fallback  mode for existing routes with no explicit setting
         * @param supported modes supported by this protocol
         * @return outbound credential policy
         */
        public static Authorization read(String mode, Authorization fallback, Set<Authorization> supported) {
            if (mode == null) {
                return fallback;
            }
            for (Authorization candidate : supported) {
                if (candidate.name().equalsIgnoreCase(mode)) {
                    return candidate;
                }
            }
            throw new IllegalArgumentException("Unsupported outbound authorization mode");
        }

        /**
         * Reads the exact Bearer value from the qualified request. Multiple values are ambiguous and are rejected.
         *
         * @param headers qualified inbound headers
         * @return standard Authorization value for the configured upstream
         */
        public static String relay(org.springframework.http.HttpHeaders headers) {
            List<String> values = headers.getOrEmpty(Header.AUTHORIZATION);
            if (values.size() != 1 || !BEARER.matcher(values.getFirst()).matches()) {
                throw new ResponseStatusException(HttpStatusCode.valueOf(Status.UNAUTHORIZED));
            }
            return values.getFirst();
        }

        /**
         * Validates the exchange response before any message is submitted to the broker.
         *
         * @param body    token response bytes
         * @param subject original caller token
         * @return validated short-lived Bearer value
         */
        private static String exchanged(byte[] body, String subject) {
            if (JsonKit.readValue(body, 64, true) instanceof JsonValue.ObjectValue token) {
                String accessToken = required(token, Parameters.ACCESS_TOKEN);
                String value = Auth.BEARER_PREFIX + accessToken;
                if (!accessToken.equals(subject) && Auth.BEARER.equalsIgnoreCase(required(token, Parameters.TOKEN_TYPE))
                        && TokenExchangeGrant.ACCESS_TOKEN_TYPE.equals(required(token, Parameters.ISSUED_TOKEN_TYPE))
                        && token.values().get(Parameters.EXPIRES_IN) instanceof JsonValue.NumberValue expires
                        && expires.value().intValueExact() > 0
                        && expires.value().intValueExact() <= MAX_QUEUE_TOKEN_LIFETIME
                        && BEARER.matcher(value).matches()) {
                    return value;
                }
            }
            throw new ResponseStatusException(HttpStatusCode.valueOf(Status.BAD_GATEWAY));
        }

        /**
         * Reads a required OAuth option without coercing JSON values.
         *
         * @param options typed JSON metadata
         * @param name    standard field name
         * @return configured string value
         */
        private static String required(JsonValue.ObjectValue options, String name) {
            if (options.values().get(name) instanceof JsonValue.StringValue value
                    && StringKit.isNotBlank(value.value())) {
                return value.value();
            }
            throw new IllegalArgumentException("Missing or invalid OAuth field " + name);
        }

        /**
         * OAuth client registration used to exchange the caller credential for a consumer token.
         *
         * @param tokenEndpoint trusted token endpoint
         * @param audience      configured recipient
         * @param clientId      registered OAuth client
         * @param clientSecret  optional registered client credential
         */
        public record TokenExchange(String tokenEndpoint, String audience, String clientId, String clientSecret) {

            /**
             * Requires the token endpoint, recipient and client to be explicitly configured.
             *
             * @param tokenEndpoint trusted OAuth token endpoint
             * @param audience      configured token recipient
             * @param clientId      registered OAuth client identifier
             * @param clientSecret  optional registered client credential
             * @throws IllegalArgumentException if the endpoint, audience, or client identifier is blank
             */
            public TokenExchange {
                if (StringKit.isBlank(tokenEndpoint) || StringKit.isBlank(audience) || StringKit.isBlank(clientId)) {
                    throw new IllegalArgumentException("Incomplete token exchange configuration");
                }
            }

            /**
             * Describes the configured recipient without recording any credential.
             *
             * @return recipient identifier
             */
            @Override
            public String toString() {
                return audience;
            }

        }

    }

    /**
     * Upgrades both connections and relays WebSocket frames between them.
     */
    public static final class Ws {

        /**
         * Keeps transport setup on the shared gateway resources.
         */
        private Ws() {
            // No initialization required.
        }

        /**
         * Opens the configured upstream before upgrading the downstream connection. Each hop generates its own
         * handshake headers and the downstream receives the protocol accepted by the upstream.
         *
         * @param exchange qualified inbound exchange
         * @param context  qualified routing context
         * @param endpoint selected upstream endpoint
         * @param opened   downstream session registration
         * @param closed   downstream session removal
         * @return completion of the upgraded connection
         */
        public static Mono<Void> proxy(
                ServerWebExchange exchange,
                org.miaixz.bus.vortex.Context context,
                URI endpoint,
                ConsumerX<WebSocketSession> opened,
                ConsumerX<String> closed) {
            return WsExecutor.proxy(exchange, context, endpoint, opened, closed, reactorClient());
        }

    }

    /**
     * Creates outbound requests using the shared HTTP client and connection pool from {@link Holder}.
     */
    public static final class Http {

        /**
         * Prevents instantiation of the static outbound HTTP API.
         */
        private Http() {
            // No initialization required.
        }

        /**
         * Opens the provider request with its configured API key or an explicitly permitted caller credential. Caller
         * credentials use a single-send client that cannot follow redirects.
         *
         * @param target        actual configured provider endpoint
         * @param apiKey        configured provider key
         * @param authorization selected caller credential, or null for provider-key authentication
         * @return provider request with a single Authorization header
         */
        public static WebClient.RequestBodySpec authorizedRequest(URI target, String apiKey, String authorization) {
            if (authorization != null) {
                validateHttpTarget(target);
                return requestOnce(HttpMethod.POST, target).header(Header.AUTHORIZATION, authorization);
            }
            if (StringKit.isBlank(apiKey)) {
                throw new ResponseStatusException(HttpStatusCode.valueOf(Status.UNAUTHORIZED));
            }
            return request(HttpMethod.POST, target).header(Header.AUTHORIZATION, Auth.BEARER_PREFIX + apiKey);
        }

        /**
         * Creates the signed gateway client's HTTP transport. Redirects are disabled to keep signed requests on the
         * configured endpoint, and the response buffering limit is applied to the client's codecs.
         *
         * @param gateway          target base URI
         * @param maxResponseBytes maximum buffered response size
         * @param filter           request filter for signing and target validation
         * @return gateway HTTP client
         */
        public static WebClient client(URI gateway, int maxResponseBytes, ExchangeFilterFunction filter) {
            var transport = java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(Normal._5))
                    .followRedirects(java.net.http.HttpClient.Redirect.NEVER).build();
            return WebClient.builder().baseUrl(gateway.toASCIIString())
                    .clientConnector(new JdkClientHttpConnector(transport))
                    .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(maxResponseBytes)).filter(filter).build();
        }

        /**
         * Executes a direct HTTP request using an already owned Fabric context.
         *
         * @param transport HTTP transport that is available during early startup
         * @param configure function that completes the request builder before execution
         * @return response that the caller must close after consumption
         */
        public static HttpResponse direct(Context transport, FunctionX<HttpX.Builder, HttpX.Builder> configure) {
            return configure.apply(Fabric.http(transport)).execute();
        }

        /**
         * Applies a response deadline without replaying a single-send request.
         *
         * @param mono           outbound publisher
         * @param timeoutSeconds timeout in seconds, or nonpositive for no deadline
         * @param <T>            response type
         * @return timeout-guarded publisher
         */
        public static <T> Mono<T> guard(Mono<T> mono, long timeoutSeconds) {
            return timeoutSeconds > 0 ? mono.timeout(Duration.ofSeconds(timeoutSeconds)) : mono;
        }

        /**
         * Applies timeout and retry protection to one outbound request.
         *
         * @param mono           outbound publisher
         * @param timeoutSeconds timeout in seconds; values below or equal to zero disable timeout
         * @param retries        max retry attempts; values below or equal to zero disable retry
         * @param scene          logical outbound scene
         * @param method         outbound HTTP method
         * @param uri            outbound URI
         * @param <T>            response type
         * @return guarded publisher
         */
        public static <T> Mono<T> guard(
                Mono<T> mono,
                long timeoutSeconds,
                int retries,
                String scene,
                String method,
                URI uri) {
            int effectiveRetries = Math.max(retries, 0);
            Mono<T> guarded = guard(mono, timeoutSeconds);
            if (effectiveRetries <= 0) {
                return guarded;
            }
            return guarded.retryWhen(retrySpec(effectiveRetries, scene, method, uri));
        }

        /**
         * Copies sanitized request headers and applies values deliberately changed by the gateway. Equal values retain
         * the complete list from the original header.
         *
         * @param incoming  qualified inbound headers
         * @param qualified request headers normalized and enriched by the gateway
         * @param outgoing  outbound HTTP headers
         */
        public static void headers(
                org.springframework.http.HttpHeaders incoming,
                Map<String, String> qualified,
                org.springframework.http.HttpHeaders outgoing) {
            outgoing.addAll(incoming);
            outgoing.remove(Auth.SERVICE_TOKEN_HEADER);
            qualified.forEach((name, value) -> {
                if (StringKit.isNotBlank(name) && value != null && !value.equals(outgoing.getFirst(name))) {
                    outgoing.set(name, value);
                }
            });
            outgoing.headerNames().stream().filter(Args::isPrivateHeader).toList().forEach(outgoing::remove);
        }

        /**
         * Checks whether outbound HTTP resources have already been initialized.
         * <p>
         * This is primarily useful for diagnostics and lifecycle checks because resource creation is lazy and
         * request-driven.
         *
         * @return {@code true} if resources are initialized.
         */
        public static boolean initialized() {
            return ClientHolder.initialized();
        }

        /**
         * Checks whether one outbound failure is safe to retry.
         *
         * @param error source error
         * @return {@code true} when the cause chain represents a transient outbound failure
         */
        public static boolean isRetryable(Throwable error) {
            return ExceptionKit.getThrowableList(error).stream().anyMatch(
                    cause -> cause instanceof TimeoutException || cause instanceof PrematureCloseException
                            || cause instanceof IOException);
        }

        /**
         * Reports whether an outbound method is eligible for replay before response headers arrive.
         *
         * @param method HTTP method name
         * @return whether an attempt can safely be replayed before response headers arrive
         */
        public static boolean isRetrySafe(String method) {
            return HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method)
                    || HttpMethod.OPTIONS.matches(method);
        }

        /**
         * Recognizes only failures to establish a direct connection. The caller must separately check that request
         * preparation has not begun. Resets, early closes and timeouts are ambiguous.
         *
         * @param failure transport error for one attempt
         * @return whether the connector failed before opening the socket
         */
        public static boolean refused(Throwable failure) {
            if (!(failure instanceof WebClientRequestException))
                return false;
            Throwable cause = ExceptionKit.getRootCause(failure);
            return (cause instanceof ConnectException && !(cause instanceof io.netty.channel.ConnectTimeoutException))
                    || cause instanceof NoRouteToHostException;
        }

        /**
         * Creates a downstream request spec from the shared outbound {@link WebClient}.
         * <p>
         * The returned spec is still configured by the caller for headers, body insertion and response handling. This
         * keeps protocol-specific proxy behavior in the executor while centralizing the underlying HTTP client
         * resources here.
         *
         * @param method The downstream HTTP method.
         * @param uri    The downstream URI.
         * @return The request body spec for the outbound HTTP exchange.
         */
        public static WebClient.RequestBodySpec request(HttpMethod method, URI uri) {
            return client().method(method).uri(uri);
        }

        /**
         * Creates a request that the shared HTTP transport will never automatically replay or redirect.
         *
         * @param method downstream HTTP method
         * @param uri    final downstream URI
         * @return request that callers must also exclude from response retries
         */
        public static WebClient.RequestBodySpec requestOnce(HttpMethod method, URI uri) {
            return ClientHolder.get().once().method(method).uri(uri);
        }

        /**
         * Marks the first request preparation on the actual connection. Both candidates share the same gate. Once
         * claimed, even a failure in a header callback must not trigger a second send.
         *
         * @param method   downstream HTTP method
         * @param uri      candidate destination
         * @param prepared one gate per logical operation
         * @return single-send request with the preparation guard installed
         */
        public static WebClient.RequestBodySpec requestOnce(HttpMethod method, URI uri, AtomicBoolean prepared) {
            return requestOnce(method, uri).httpRequest(request -> {
                if (!prepared.compareAndSet(false, true))
                    throw new IllegalStateException("Request already prepared");
            });
        }

        /**
         * Resolves the effective retry attempts from one route asset.
         *
         * @param assets route asset
         * @return retry attempts
         */
        public static int retryAttempts(Assets assets) {
            if (assets == null || assets.getRetries() == null || assets.getRetries() <= 0) {
                return 0;
            }
            return assets.getRetries();
        }

        /**
         * Resolves retries for methods that can be repeated without changing downstream state.
         *
         * @param assets route asset
         * @param method outbound method
         * @return retries in range {@code 0..2}
         */
        public static int retryAttempts(Assets assets, HttpMethod method) {
            if (method == null || !isRetrySafe(method.name())) {
                return 0;
            }
            return Math.min(retryAttempts(assets), Holder.get().getMaxRetries());
        }

        /**
         * Builds a shared retry policy for outbound requests.
         *
         * @param retries max retry attempts; values below or equal to zero disable retry
         * @param scene   logical outbound scene
         * @param method  outbound HTTP method
         * @param uri     outbound URI retained in the public retry API
         * @return retry specification
         */
        public static Retry retrySpec(int retries, String scene, String method, URI uri) {
            boolean replayable = RecoveryCoordinator
                    .canReplay(isRetrySafe(method), true, RecoveryPlan.Delivery.REPLAY_SAFE);
            int maxRetries = replayable ? Math.min(Math.max(retries, 0), Holder.get().getMaxRetries()) : 0;
            if (maxRetries <= 0) {
                return Retry.max(0).filter(error -> false);
            }
            FunctionX<Flux<Retry.RetrySignal>, Flux<Long>> companion = signals -> {
                var plan = new RecoveryPlan("vortex-egress", maxRetries, Duration.ofNanos(Long.MAX_VALUE));
                var coordinator = new RecoveryCoordinator(plan);
                var operation = ErrorBoundary.standard().open();
                var context = new ErrorContext("vortex-egress", scene == null ? "retry" : scene,
                        ErrorContext.Phase.LOCAL);
                var facts = new FailureFacts(FailureFacts.Source.LOCAL,
                        Errors.Entry.of(Errors.Type.DEPENDENCY_UNAVAILABLE), 0);
                return Retry.backoff(maxRetries, Duration.ofMillis(Holder.outboundRetryBackoffMillis()))
                        .maxBackoff(Duration.ofMillis(Holder.outboundRetryMaxBackoffMillis()))
                        .filter(
                                error -> isRetryable(error) && coordinator
                                        .tryRetry(plan.owner(), true, true, RecoveryPlan.Delivery.REPLAY_SAFE, false))
                        .doBeforeRetry(retrySignal -> {
                            Throwable failure = retrySignal.failure();
                            var decision = operation.decide(context, facts, failure);
                            operation.observe(
                                    context,
                                    decision,
                                    false,
                                    failure,
                                    null,
                                    "retry-" + (retrySignal.totalRetries() + 1) + "-of-" + maxRetries);
                        }).onRetryExhaustedThrow((retryBackoffSpec, retrySignal) -> retrySignal.failure())
                        .generateCompanion(signals);
            };
            return Retry.from(companion);
        }

        /**
         * Releases initialized HTTP resources in the order coordinated by the gateway lifecycle.
         *
         * @param lifecycle error reporting context for gateway shutdown
         */
        static void close(ErrorContext lifecycle) {
            synchronized (ClientHolder.class) {
                ClientHolder.clients = null;
            }
            try {
                ConnectionProvider provider = Holder.getConnectionProviderIfPresent();
                if (provider != null) {
                    provider.dispose();
                    Logger.info(false, "Vortex", "Runtime HTTP connection pool closed");
                }
            } catch (Exception error) {
                ErrorBoundary.diagnose(lifecycle, "connection-pool-close", error, null);
            }

            try {
                LoopResources loops = Holder.getLoopResourcesIfPresent();
                if (loops != null) {
                    loops.disposeLater().block(Duration.ofSeconds(5));
                    Logger.info(false, "Vortex", "Runtime HTTP event loops closed");
                }
            } catch (Exception error) {
                ErrorBoundary.diagnose(lifecycle, "event-loops-close", error, null);
            }
        }

        /**
         * Returns the lazily initialized outbound HTTP client facade.
         *
         * @return The shared outbound WebClient.
         */
        private static WebClient client() {
            return ClientHolder.get().standard();
        }

        /**
         * Creates both outbound WebClient facades backed by Reactor Netty.
         * <p>
         * The {@link HttpClient} is created from the existing Vortex connection provider so current connection pool
         * performance settings apply to both facades. Single-send requests also disable connection-reset replay.
         *
         * @return clients sharing the connection pool, event loops, and codec limits
         */
        private static Clients create() {
            HttpClient httpClient = reactorClient();
            ExchangeStrategies strategies = ExchangeStrategies.builder()
                    .codecs(
                            configurer -> configurer.defaultCodecs()
                                    .maxInMemorySize(Math.toIntExact(Holder.get().getMaxBufferedResponseSize())))
                    .build();
            var builder = WebClient.builder().exchangeStrategies(strategies);
            WebClient standard = builder.clientConnector(new ReactorClientHttpConnector(httpClient)).build();
            HttpClient singleSend = httpClient.disableRetry(true).followRedirect(false);
            WebClient once = builder.clientConnector(new ReactorClientHttpConnector(singleSend)).build();

            Logger.info(
                    true,
                    "Vortex",
                    "Outbound HTTP client initialized: implementation={}, transport={}",
                    "reactor-netty",
                    "nio");
            return new Clients(standard, once);
        }

        /**
         * Holds the two outbound facades with their respective transport replay settings.
         *
         * @param standard ordinary proxy client
         * @param once     client for requests that require a single send
         */
        private record Clients(WebClient standard, WebClient once) {
        }

        /**
         * Lazy holder for the outbound HTTP client.
         * <p>
         * The holder uses double-checked locking so the connection provider is not touched during class loading. This
         * avoids creating HTTP resources before {@link Holder#of(Performance)} has applied the runtime performance
         * configuration.
         */
        private static final class ClientHolder {

            /**
             * Shared outbound WebClients, initialized on the first outbound proxy request.
             */
            private static volatile Clients clients;

            /**
             * Keeps the shared outbound HTTP client inside its holder.
             */
            private ClientHolder() {
                // No initialization required.
            }

            /**
             * Returns the shared clients, creating them together when first requested.
             *
             * @return shared outbound WebClients
             */
            private static Clients get() {
                Clients current = clients;
                if (current == null) {
                    synchronized (ClientHolder.class) {
                        current = clients;
                        if (current == null) {
                            current = create();
                            clients = current;
                        }
                    }
                }
                return current;
            }

            /**
             * Checks whether the lazy holder has already created the shared resources.
             *
             * @return {@code true} if resources are already initialized.
             */
            private static boolean initialized() {
                return clients != null;
            }

        }

    }

    /**
     * Owns the outbound HTTP/2 clients and connection pool used by native gRPC. Cleartext targets use h2c and HTTPS
     * targets negotiate HTTP/2 with TLS. Each exchange opens one stream without automatic replay.
     */
    public static final class Grpc {

        /**
         * Keeps the gRPC transport on the shared static entry points.
         */
        private Grpc() {
            // No initialization required.
        }

        /**
         * Opens one upstream HTTP/2 stream using the client for the endpoint scheme. The relay handles the upstream
         * response while the stream is open, including any trailers after the DATA frames.
         *
         * @param <T>      element type returned by the response relay
         * @param endpoint authorized upstream origin and exact RPC path
         * @param timeout  maximum interval between network reads from the upstream response
         * @param headers  callback that supplies approved outbound metadata
         * @param body     stream of outbound gRPC DATA buffers
         * @param relay    handler for upstream response headers, body and trailers
         * @return results produced by the response relay
         */
        public static <T> Flux<T> exchange(
                URI endpoint,
                Duration timeout,
                ConsumerX<HttpHeaders> headers,
                CorePublisher<ByteBuf> body,
                BiFunctionX<HttpClientResponse, ByteBufFlux, ? extends CorePublisher<T>> relay) {
            return GrpcExecutor.Transport.exchange(endpoint, timeout, headers, body, relay);
        }

        /**
         * Releases the protocol pool during gateway shutdown.
         */
        static void close() {
            GrpcExecutor.Transport.close();
        }

    }

    /**
     * Owns message broker producers and the worker pool used for blocking sends.
     */
    public static final class Mq extends MqExecutor.Transport {

        /**
         * Creates the outbound message transport managed by the gateway.
         */
        public Mq() {
            // No initialization required.
        }

    }

}
