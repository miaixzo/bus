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
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.*;
import java.util.regex.Pattern;

import org.reactivestreams.Publisher;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import org.springframework.web.reactive.socket.server.support.HandshakeWebSocketService;
import org.springframework.web.reactive.socket.server.upgrade.ReactorNettyRequestUpgradeStrategy;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.auth.source.protocol.oauth2.GrantType;
import org.miaixz.bus.auth.source.protocol.oauth2.OAuth2.Parameters;
import org.miaixz.bus.auth.source.protocol.oauth2.TokenExchangeGrant;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.bean.copier.ValueProvider;
import org.miaixz.bus.core.cache.provider.LRUCache;
import org.miaixz.bus.core.center.function.BiFunctionX;
import org.miaixz.bus.core.center.function.ConsumerX;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.convert.Convert;
import org.miaixz.bus.core.data.id.ID;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http.Auth;
import org.miaixz.bus.core.net.Http.WebSocket;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.text.NamingCase;
import org.miaixz.bus.core.xyz.ExceptionKit;
import org.miaixz.bus.core.xyz.RecordKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.registry.ServiceRoutes;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.errors.ErrorBoundary;
import org.miaixz.bus.errors.ErrorContext;
import org.miaixz.bus.errors.FailureFacts;
import org.miaixz.bus.errors.recovery.RecoveryCoordinator;
import org.miaixz.bus.errors.recovery.RecoveryPlan;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.extra.mq.*;
import org.miaixz.bus.extra.mq.provider.activemq.ActiveMQProvider;
import org.miaixz.bus.extra.mq.provider.kafka.KafkaProvider;
import org.miaixz.bus.extra.mq.provider.rabbitmq.RabbitMQProvider;
import org.miaixz.bus.extra.mq.provider.rocketmq.RocketMQProvider;
import org.miaixz.bus.fabric.Context;
import org.miaixz.bus.fabric.Fabric;
import org.miaixz.bus.fabric.protocol.http.HttpResponse;
import org.miaixz.bus.fabric.protocol.http.HttpX;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.magic.Performance;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelOption;
import io.netty.handler.codec.http.HttpHeaders;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.netty.ByteBufFlux;
import reactor.netty.http.Http2SslContextSpec;
import reactor.netty.http.HttpProtocol;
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
     * Creates the shared Reactor Netty HTTP client from the gateway runtime resources.
     */
    private static HttpClient reactorClient() {
        return HttpClient.create(Holder.connectionProvider()).runOn(Holder.loopResources(), false)
                .option(ChannelOption.ALLOCATOR, Holder.allocator());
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

        }));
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
     * Ensures a configured credential recipient is an absolute HTTP endpoint without embedded credentials.
     *
     * @param target configured provider or token endpoint
     */
    private static void validateHttpTarget(URI target) {
        String scheme = target.getScheme();
        if (!(Protocol.HTTP.toString().equalsIgnoreCase(scheme) || Protocol.HTTPS.toString().equalsIgnoreCase(scheme))
                || target.getHost() == null || target.getUserInfo() != null || target.getFragment() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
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
            List<String> values = headers.getOrEmpty(org.springframework.http.HttpHeaders.AUTHORIZATION);
            if (values.size() != 1 || !BEARER.matcher(values.getFirst()).matches()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
            }
            return values.getFirst();
        }

        /**
         * Exchanges the qualified Bearer token for a short-lived token scoped to the configured consumer.
         *
         * @param headers        qualified inbound headers
         * @param exchange       configured OAuth token endpoint and registered client
         * @param timeoutSeconds route deadline
         * @return Bearer credential to place in the native message header
         */
        private static Mono<String> exchange(
                org.springframework.http.HttpHeaders headers,
                Mq.TokenExchange exchange,
                long timeoutSeconds) {
            String subject = Auth
                    .bearerToken(Map.of(org.springframework.http.HttpHeaders.AUTHORIZATION, relay(headers)));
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
                                                    : Mono.error(new ResponseStatusException(HttpStatus.BAD_GATEWAY)))
                                    .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_GATEWAY))),
                            timeoutSeconds)
                    .onErrorMap(
                            error -> new ResponseStatusException(
                                    error instanceof TimeoutException ? HttpStatus.GATEWAY_TIMEOUT
                                            : HttpStatus.BAD_GATEWAY));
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
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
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

    }

    /**
     * Upgrades both connections and relays WebSocket frames between them.
     */
    public static final class Ws {

        /**
         * Keeps transport setup on the shared gateway resources.
         */
        private Ws() {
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
            return Mono.defer(() -> {
                var incoming = exchange.getRequest().getHeaders();
                if (!handshake(exchange, incoming)) {
                    return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST));
                }

                URI target = target(endpoint);
                var outgoing = new org.springframework.http.HttpHeaders();
                Http.headers(incoming, context.getHeaders(), outgoing);
                List<String> connection = tokens(incoming.getOrEmpty(org.springframework.http.HttpHeaders.CONNECTION));
                connection.forEach(outgoing::remove);
                outgoing.remove(org.springframework.http.HttpHeaders.HOST);
                outgoing.remove(org.springframework.http.HttpHeaders.CONNECTION);
                outgoing.remove(org.springframework.http.HttpHeaders.UPGRADE);
                outgoing.headerNames().stream()
                        .filter(name -> name.toLowerCase(Locale.ROOT).startsWith("sec-websocket-")).toList()
                        .forEach(outgoing::remove);
                String serviceHeader = org.miaixz.bus.core.net.Http.Auth.SERVICE_TOKEN_HEADER;
                outgoing.remove(serviceHeader);
                String serviceToken = context.outboundIdentity(endpoint);
                if (serviceToken != null) {
                    outgoing.set(serviceHeader, serviceToken);
                }

                List<String> protocols = tokens(incoming.getOrEmpty(WebSocket.PROTOCOL));
                var upgrade = exchange.mutate().request(request -> request.headers(headers -> {
                    headers.setConnection(org.springframework.http.HttpHeaders.UPGRADE);
                    if (!protocols.isEmpty()) {
                        headers.set(WebSocket.PROTOCOL, String.join(",", protocols));
                    }
                })).build();
                var upgraded = Sinks.<Void>empty();
                var finished = Sinks.<Void>empty();
                var client = new ReactorNettyWebSocketClient(reactorClient().disableRetry(true).followRedirect(false),
                        () -> reactor.netty.http.client.WebsocketClientSpec.builder().handlePing(true));
                var server = new HandshakeWebSocketService(new ReactorNettyRequestUpgradeStrategy(
                        () -> reactor.netty.http.server.WebsocketServerSpec.builder().handlePing(true)));

                Mono<Void> session = client.execute(target, outgoing, new WebSocketHandler() {

                    /**
                     * Offers the upstream the subprotocols advertised by the client.
                     *
                     * @return the client's subprotocols in request order
                     */
                    @Override
                    public List<String> getSubProtocols() {
                        return protocols;
                    }

                    /**
                     * Starts the downstream upgrade after the upstream handshake has succeeded.
                     *
                     * @param upstream connected upstream session
                     * @return completion of the downstream upgrade and frame relay
                     */
                    @Override
                    public Mono<Void> handle(WebSocketSession upstream) {
                        String protocol = upstream.getHandshakeInfo().getSubProtocol();
                        return server.handleRequest(upgrade, new WebSocketHandler() {

                            /**
                             * Offers the downstream the subprotocol selected by the upstream.
                             *
                             * @return the negotiated subprotocol, or an empty list if none was selected
                             */
                            @Override
                            public List<String> getSubProtocols() {
                                return protocol == null ? List.of() : List.of(protocol);
                            }

                            /**
                             * Registers the downstream session and relays frames until the connection closes.
                             *
                             * @param downstream upgraded client session
                             * @return completion of the bidirectional relay
                             */
                            @Override
                            public Mono<Void> handle(WebSocketSession downstream) {
                                opened.accept(downstream);
                                upgraded.tryEmitEmpty();
                                return relay(downstream, upstream).doOnSuccess(value -> finished.tryEmitEmpty())
                                        .doOnError(finished::tryEmitError).doOnCancel(finished::tryEmitEmpty)
                                        .doFinally(signal -> closed.accept(downstream.getId()));
                            }

                        }).then(finished.asMono());
                    }

                });
                return Mono
                        .when(
                                session,
                                upgraded.asMono().timeout(Duration.ofSeconds(timeoutSeconds(context.getAssets()))))
                        .onErrorMap(
                                error -> exchange.getResponse().isCommitted()
                                        || error instanceof ResponseStatusException
                                                ? error
                                                : new ResponseStatusException(
                                                        error instanceof TimeoutException ? HttpStatus.GATEWAY_TIMEOUT
                                                                : HttpStatus.BAD_GATEWAY));
            });
        }

        /**
         * Validates the client upgrade before opening a connection to the upstream.
         *
         * @param exchange qualified inbound exchange
         * @param headers  original handshake headers retained by the request strategy
         * @return whether the request is an RFC 6455 upgrade
         */
        private static boolean handshake(ServerWebExchange exchange, org.springframework.http.HttpHeaders headers) {
            String key = headers.getFirst(WebSocket.KEY);
            if (!HttpMethod.GET.equals(exchange.getRequest().getMethod())
                    || !WebSocket.UPGRADE_TOKEN.equalsIgnoreCase(headers.getUpgrade())
                    || tokens(headers.getConnection()).stream().noneMatch("upgrade"::equalsIgnoreCase)
                    || !WebSocket.VERSION_13.equals(headers.getFirst(WebSocket.VERSION)) || key == null) {
                return false;
            }
            try {
                return Base64.getDecoder().decode(key).length == 16;
            } catch (IllegalArgumentException invalidKey) {
                return false;
            }
        }

        /**
         * Parses the comma-separated tokens across repeated handshake headers.
         *
         * @param values header values
         * @return tokens in the order offered by the client
         */
        private static List<String> tokens(List<String> values) {
            return values.stream().flatMap(value -> Arrays.stream(value.split(","))).map(String::trim)
                    .filter(value -> !value.isEmpty()).toList();
        }

        /**
         * Converts the qualified HTTP listener address into its equivalent WebSocket transport.
         *
         * @param endpoint actual qualified upstream endpoint
         * @return WebSocket URI with the same authority, operation and query
         */
        private static URI target(URI endpoint) {
            String scheme = switch (endpoint.getScheme().toLowerCase(Locale.ROOT)) {
                case "http", "ws" -> "ws";
                case "https", "wss" -> "wss";
                default -> throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
            };
            String address = endpoint.toASCIIString();
            return URI.create(scheme + address.substring(address.indexOf(':')));
        }

        /**
         * Relays in both directions until a peer closes or one transport fails.
         *
         * @param downstream client connection
         * @param upstream   upstream connection
         * @return completion of the bidirectional relay
         */
        private static Mono<Void> relay(WebSocketSession downstream, WebSocketSession upstream) {
            return Mono.firstWithSignal(pipe(downstream, upstream), pipe(upstream, downstream)).onErrorResume(
                    error -> Mono
                            .whenDelayError(
                                    downstream.close(CloseStatus.SERVER_ERROR),
                                    upstream.close(CloseStatus.SERVER_ERROR))
                            .onErrorComplete().then(Mono.error(error)));
        }

        /**
         * Copies frames into the recipient's buffer factory and forwards the peer's close status.
         *
         * @param source    session to read
         * @param recipient session to write
         * @return completion of one direction of the relay
         */
        private static Mono<Void> pipe(WebSocketSession source, WebSocketSession recipient) {
            return recipient.send(source.receive().map(message -> {
                byte[] payload = new byte[message.getPayload().readableByteCount()];
                message.getPayload().read(payload);
                return new WebSocketMessage(message.getType(), recipient.bufferFactory().wrap(payload));
            })).then(source.closeStatus().defaultIfEmpty(CloseStatus.GOING_AWAY).flatMap(recipient::close));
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
         * Releases initialized HTTP resources in the order coordinated by the gateway lifecycle.
         *
         * @param lifecycle error reporting context for gateway shutdown
         */
        static void close(ErrorContext lifecycle) {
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
                return requestOnce(HttpMethod.POST, target)
                        .header(org.springframework.http.HttpHeaders.AUTHORIZATION, authorization);
            }
            if (StringKit.isBlank(apiKey)) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
            }
            return request(HttpMethod.POST, target)
                    .header(org.springframework.http.HttpHeaders.AUTHORIZATION, Auth.BEARER_PREFIX + apiKey);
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
            return Retry.from(signals -> {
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
            qualified.forEach((name, value) -> {
                if (StringKit.isNotBlank(name) && value != null && !value.equals(outgoing.getFirst(name))) {
                    outgoing.set(name, value);
                }
            });
            outgoing.headerNames().stream().filter(Args::isPrivateCredentialHeader).toList().forEach(outgoing::remove);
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
         * Returns the lazily initialized outbound HTTP client facade.
         *
         * @return The shared outbound WebClient.
         */
        private static WebClient client() {
            return ClientHolder.get().standard();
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
         *
         * @author Kimi Liu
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
        }

        /**
         * Opens one upstream HTTP/2 stream using the client for the endpoint scheme. The relay handles the upstream
         * response while the stream is open, including any trailers after the DATA frames.
         *
         * @param <T>      element type returned by the response relay
         * @param endpoint authorized upstream origin and exact RPC path
         * @param timeout  maximum interval between network reads from the upstream response
         * @param headers  callback that supplies approved outbound metadata
         * @param body     publisher of outbound gRPC DATA buffers
         * @param relay    handler for upstream response headers, body and trailers
         * @return publisher produced by the response relay for the exchange
         */
        public static <T> Flux<T> exchange(
                URI endpoint,
                Duration timeout,
                ConsumerX<HttpHeaders> headers,
                Publisher<ByteBuf> body,
                BiFunctionX<HttpClientResponse, ByteBufFlux, Publisher<T>> relay) {
            Clients available = clients();
            HttpClient client = Protocol.HTTPS.name.equals(endpoint.getScheme()) ? available.tls : available.cleartext;
            return client.responseTimeout(timeout).headers(headers).post().uri(endpoint.toASCIIString()).send(body)
                    .response(relay);
        }

        /**
         * Lazily initialized clients and their pool, guarded by the class monitor.
         */
        private static Clients active;

        /**
         * Initializes the outbound clients on first use and returns the active pair.
         */
        private static synchronized Clients clients() {
            if (active == null) {
                active = new Clients();
            }
            return active;
        }

        /**
         * Disposes the active gRPC pool and permits reinitialization on a later listener start.
         */
        static synchronized void close() {
            if (active != null) {
                active.pool.dispose();
                active = null;
            }
        }

        /**
         * Owns the two HTTP/2 clients that share the dedicated gRPC connection provider.
         */
        private static final class Clients {

            /**
             * Dedicated gRPC pool managed independently of the general HTTP pool.
             */
            private final ConnectionProvider pool;
            /**
             * Client for HTTP/2 prior knowledge on cleartext origins.
             */
            private final HttpClient cleartext;
            /**
             * Client for HTTP/2 over TLS.
             */
            private final HttpClient tls;

            /**
             * Creates the pool from the runtime performance profile and disables request replay.
             */
            private Clients() {
                var performance = Holder.get();
                pool = ConnectionProvider.builder("vortex-grpc").maxConnections(performance.getMaxConnections())
                        .pendingAcquireMaxCount(
                                performance.getPendingAcquireMaxCount() > Normal._0
                                        ? performance.getPendingAcquireMaxCount()
                                        : performance.getMaxConnections())
                        .pendingAcquireTimeout(Duration.ofSeconds(performance.getPendingAcquireTimeoutSeconds()))
                        .maxIdleTime(Duration.ofSeconds(performance.getOutboundMaxIdleSeconds()))
                        .maxLifeTime(Duration.ofMinutes(performance.getOutboundMaxLifeMinutes()))
                        .evictInBackground(Duration.ofSeconds(performance.getOutboundEvictSeconds())).build();
                HttpClient base = HttpClient.create(pool).runOn(Holder.loopResources(), false)
                        .option(ChannelOption.ALLOCATOR, Holder.allocator()).disableRetry(true);
                cleartext = base.protocol(HttpProtocol.H2C);
                tls = base.protocol(HttpProtocol.H2).secure(ssl -> ssl.sslContext(Http2SslContextSpec.forClient()));
            }

        }

    }

    /**
     * Owns message broker producers and the worker pool used for blocking sends.
     */
    public static final class Mq implements AutoCloseable {

        /**
         * Reports producer cleanup failures without interrupting release of other producers.
         */
        private static final ComponentFailure FAILURES = new ComponentFailure("vortex", "mq-cleanup");

        /**
         * MQ modes supported by the gateway's native message delivery.
         */
        private static final Set<Authorization> AUTHORIZATION_MODES = Set
                .of(Authorization.NONE, Authorization.RELAY, Authorization.EXCHANGE);

        /**
         * Broker resources cached by destination and synchronized to protect active sends during eviction.
         */
        private final LRUCache<Destination, CachedProducer> producerCache;

        /**
         * Worker pool that drains accepted sends before closing the producer cache.
         */
        private final ThreadPoolExecutor workers;

        /**
         * Maximum wait for accepted MQ sends on shutdown.
         */
        private final int shutdownSeconds;

        /**
         * Creates the bounded producer cache and the dedicated sending pool.
         */
        public Mq() {
            this.producerCache = new LRUCache<>(Holder.getMaxProducerCacheSize(), 0);
            this.producerCache.setListener((key, entry) -> {
                entry.evicted = true;
                if (entry.activeSends == 0) {
                    closeEntry(entry);
                }
            });

            Performance performance = Holder.get();
            int processors = Runtime.getRuntime().availableProcessors();
            int core = performance.getMqCoreThreads() == 0 ? processors * 2 : performance.getMqCoreThreads();
            int maximum = performance.getMqMaxThreads() == 0 ? Math.max(core, processors * 4)
                    : performance.getMqMaxThreads();
            this.shutdownSeconds = performance.getMqShutdownSeconds();
            this.workers = new ThreadPoolExecutor(core, maximum, performance.getMqWorkerIdleSeconds(), TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(performance.getMqQueueCapacity()), task -> {
                        Thread thread = new Thread(task, "vortex-mq-producer-pool");
                        thread.setDaemon(true);
                        thread.setPriority(Thread.NORM_PRIORITY);
                        return thread;
                    }, new ThreadPoolExecutor.AbortPolicy()) {

                /**
                 * Closes the cache after all admitted sends have finished.
                 */
                @Override
                protected void terminated() {
                    synchronized (producerCache) {
                        producerCache.clear();
                    }
                    Logger.info(false, "Vortex", "MQ resources stopped: protocol=mq");
                }

            };
        }

        /**
         * Sends a qualified gateway request to its selected broker and topic. Enabled credentials travel solely in
         * native message metadata.
         *
         * @param asset   qualified broker route
         * @param headers qualified request headers
         * @param payload unchanged message payload
         * @return completion after the producer accepts the message
         */
        public Mono<Void> send(Assets asset, org.springframework.http.HttpHeaders headers, byte[] payload) {
            return Mono.defer(() -> {
                URI endpoint = asset.getInstances() == null ? ServiceRoutes.endpoint(asset)
                        : ServiceRoutes.resolve(asset);
                Options options = configuration(asset.getMetadata(), Options.class);
                Broker provider = Broker.of(endpoint, options == null ? null : options.provider());
                String broker = provider.address(endpoint);
                Map<String, String> properties = options == null || options.properties() == null ? Map.of()
                        : Map.copyOf(options.properties());
                String producerGroup = options == null ? null : options.producerGroup();
                Authorization authorization = options == null ? Authorization.NONE
                        : Authorization.read(options.authorization(), Authorization.NONE, AUTHORIZATION_MODES);
                return switch (authorization) {
                    case NONE -> send(
                            broker,
                            provider,
                            properties,
                            producerGroup,
                            new RawMessage(asset.getMethod(), payload));
                    case RELAY -> send(
                            broker,
                            provider,
                            properties,
                            producerGroup,
                            message(asset, payload, Authorization.relay(headers)));
                    case EXCHANGE -> {
                        if (options.tokenExchange() == null) {
                            yield Mono.error(new IllegalArgumentException("Missing MQ token exchange configuration"));
                        }
                        yield Authorization.exchange(headers, options.tokenExchange(), timeoutSeconds(asset)).flatMap(
                                token -> send(
                                        broker,
                                        provider,
                                        properties,
                                        producerGroup,
                                        message(asset, payload, token)));
                    }
                    case PROVIDER -> Mono.error(new IllegalArgumentException("Unsupported MQ authorization mode"));
                };
            });
        }

        /**
         * Builds the native broker message after selecting the standard credential for this send.
         *
         * @param asset         qualified MQ route
         * @param payload       unchanged message payload
         * @param authorization selected standard Authorization value
         * @return message with a single credential header
         */
        private static RawMessage message(Assets asset, byte[] payload, String authorization) {
            return new RawMessage(asset.getMethod(), payload,
                    Map.of(org.springframework.http.HttpHeaders.AUTHORIZATION, authorization));
        }

        /**
         * Sends a message using a cached producer on the MQ worker pool.
         *
         * @param brokerUrl broker address and port
         * @param message   message to send
         * @return completion after the producer accepts the message
         */
        public Mono<Void> send(String brokerUrl, Message message) {
            URI endpoint = URI.create(brokerUrl);
            Broker provider = Broker.of(endpoint, null);
            return send(provider.address(endpoint), provider, Map.of(), null, message);
        }

        /**
         * Enqueues a message for the previously selected provider and destination.
         *
         * @param brokerUrl     validated native broker address
         * @param broker        selected provider
         * @param properties    adapter-specific settings
         * @param producerGroup configured RocketMQ producer group, or {@code null} to generate one
         * @param message       message and native headers
         * @return completion of the send
         */
        private Mono<Void> send(
                String brokerUrl,
                Broker broker,
                Map<String, String> properties,
                String producerGroup,
                Message message) {
            return Mono.create(sink -> {
                try {
                    workers.execute(() -> {
                        try {
                            sendMessage(brokerUrl, broker, properties, producerGroup, message);
                            sink.success();
                        } catch (Throwable error) {
                            sink.error(error);
                        }
                    });
                } catch (RejectedExecutionException error) {
                    sink.error(error);
                }
            });
        }

        /**
         * Pins the producer until the blocking send finishes so cache eviction can defer closing it.
         *
         * @param brokerUrl     broker address and port
         * @param broker        selected broker provider
         * @param properties    adapter-specific settings
         * @param producerGroup configured RocketMQ producer group, or {@code null} to generate one
         * @param message       message to send
         */
        private void sendMessage(
                String brokerUrl,
                Broker broker,
                Map<String, String> properties,
                String producerGroup,
                Message message) {
            boolean headed = !message.headers().isEmpty();
            String topic = headed && broker == Broker.ACTIVEMQ ? message.topic() : null;
            var destination = new Destination(brokerUrl, broker, properties, producerGroup, topic);
            CachedProducer entry;
            synchronized (producerCache) {
                entry = producerCache.get(destination, true, 0, () -> {
                    Logger.info(true, "Vortex", "Creating MQ producer: brokerUrlChars={}", brokerUrl.length());
                    Properties settings = new Properties();
                    settings.putAll(properties);
                    MQProvider provider = MQFactory.createEngine(
                            MQConfig.of(brokerUrl).setCustomEngine(broker.engine).setProperties(settings));
                    try {
                        if (provider instanceof RocketMQProvider rocket) {
                            rocket.setProducerGroup(StringKit.isBlank(producerGroup) ? ID.objectId() : producerGroup);
                        }
                        Producer producer = topic == null ? provider.getProducer() : provider.getProducer(topic);
                        return new CachedProducer(provider, Objects.requireNonNull(producer));
                    } catch (RuntimeException | Error error) {
                        if (provider instanceof AutoCloseable resource) {
                            closeResource(resource);
                        }
                        throw error;
                    }
                });
                entry.activeSends++;
            }
            try {
                synchronized (entry) {
                    if (headed && !entry.producer.headers()) {
                        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
                    }
                    entry.producer.send(message);
                }
            } finally {
                boolean close;
                synchronized (producerCache) {
                    close = --entry.activeSends == 0 && entry.evicted;
                }
                if (close) {
                    closeEntry(entry);
                }
            }
        }

        /**
         * Closes the producer and any connections owned by its provider.
         *
         * @param entry retired broker resources
         */
        private void closeEntry(CachedProducer entry) {
            closeResource(entry.producer);
            if (entry.provider instanceof AutoCloseable resource && resource != entry.producer) {
                closeResource(resource);
            }
        }

        /**
         * Closes one MQ resource and reports cleanup failures.
         *
         * @param resource producer or provider
         */
        private void closeResource(AutoCloseable resource) {
            try {
                resource.close();
            } catch (Exception error) {
                FAILURES.failed(Errors.Type.IO_FAILURE, error);
            }
        }

        /**
         * Stops accepting new sends and waits for the workers to finish the sends they already accepted.
         */
        @Override
        public void close() {
            workers.shutdown();
            try {
                if (!workers.awaitTermination(shutdownSeconds, TimeUnit.SECONDS)) {
                    Logger.warn("MQ workers are still draining accepted sends");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }

        /**
         * Configuration for a broker route.
         *
         * @param provider      broker engine name, inferred from an unambiguous URL when absent
         * @param properties    native broker adapter properties
         * @param producerGroup optional RocketMQ producer group
         * @param authorization outbound credential policy
         * @param tokenExchange OAuth settings for the exchange policy
         */
        private record Options(String provider, Map<String, String> properties, String producerGroup,
                String authorization, TokenExchange tokenExchange) {
        }

        /**
         * Broker engines and the address formats accepted by their respective adapters.
         */
        private enum Broker {

            /**
             * ActiveMQ adapter for TCP and SSL broker URLs.
             */
            ACTIVEMQ(ActiveMQProvider.class, Protocol.TCP.toString(),
                    Set.of(Protocol.TCP.toString(), Protocol.SSL.toString())),

            /**
             * RabbitMQ adapter for AMQP and AMQPS broker URLs.
             */
            RABBITMQ(RabbitMQProvider.class, "amqp", Set.of("amqp", "amqps")),

            /**
             * Kafka adapter that takes the broker authority from the configured URL.
             */
            KAFKA(KafkaProvider.class, null, Set.of(Protocol.KAFKA.toString().toLowerCase(Locale.ROOT))),

            /**
             * RocketMQ adapter that takes the name server authority from the configured URL.
             */
            ROCKETMQ(RocketMQProvider.class, null, Set.of("rocketmq"));

            /**
             * Provider class selected by the MQ factory.
             */
            private final Class<? extends MQProvider> engine;

            /**
             * Native scheme used for an HTTP-style address, or {@code null} if the adapter takes an authority.
             */
            private final String defaultScheme;

            /**
             * URL schemes that identify this broker adapter.
             */
            private final Set<String> schemes;

            /**
             * Associates a broker provider with the URL schemes and address format it accepts.
             *
             * @param engine        provider class selected by the MQ factory
             * @param defaultScheme native scheme for HTTP-style addresses, or {@code null} for an authority
             * @param schemes       schemes that identify this broker
             */
            Broker(Class<? extends MQProvider> engine, String defaultScheme, Set<String> schemes) {
                this.engine = engine;
                this.defaultScheme = defaultScheme;
                this.schemes = schemes;
            }

            /**
             * Resolves an explicit provider or identifies the provider from a broker URL.
             *
             * @param endpoint broker endpoint
             * @param selected configured provider
             * @return selected adapter
             * @throws IllegalArgumentException if neither the selection nor the URL identifies a supported broker
             */
            private static Broker of(URI endpoint, String selected) {
                String scheme = endpoint.getScheme();
                for (Broker candidate : values()) {
                    if (selected != null ? candidate.name().equalsIgnoreCase(selected)
                            : scheme != null && candidate.schemes.contains(scheme.toLowerCase(Locale.ROOT))) {
                        return candidate;
                    }
                }
                throw new IllegalArgumentException("MQ route requires a supported broker provider");
            }

            /**
             * Renders an endpoint for the selected adapter and rejects conflicting protocols.
             *
             * @param endpoint configured broker URL
             * @return address in the adapter's native format
             * @throws IllegalArgumentException if the URL scheme conflicts with the selected broker
             */
            private String address(URI endpoint) {
                String scheme = endpoint.getScheme().toLowerCase(Locale.ROOT);
                if (schemes.contains(scheme)) {
                    return defaultScheme == null ? endpoint.getRawAuthority() : endpoint.toASCIIString();
                }
                if (Protocol.HTTP.toString().equalsIgnoreCase(scheme)
                        || Protocol.HTTPS.toString().equalsIgnoreCase(scheme)) {
                    return defaultScheme == null ? endpoint.getRawAuthority()
                            : defaultScheme + Symbol.COLON + Symbol.FORWARDSLASH + endpoint.getRawAuthority();
                }
                throw new IllegalArgumentException("MQ broker URL does not match its provider");
            }

        }

        /**
         * OAuth client registration used to exchange the caller credential for a consumer token.
         *
         * @param tokenEndpoint trusted token endpoint
         * @param audience      configured recipient
         * @param clientId      registered OAuth client
         * @param clientSecret  optional registered client credential
         */
        private record TokenExchange(String tokenEndpoint, String audience, String clientId, String clientSecret) {

            /**
             * Requires the token endpoint, recipient and client to be explicitly configured.
             *
             * @param tokenEndpoint trusted OAuth token endpoint
             * @param audience      configured token recipient
             * @param clientId      registered OAuth client identifier
             * @param clientSecret  optional registered client credential
             * @throws IllegalArgumentException if the endpoint, audience, or client identifier is blank
             */
            private TokenExchange {
                if (StringKit.isBlank(tokenEndpoint) || StringKit.isBlank(audience) || StringKit.isBlank(clientId)) {
                    throw new IllegalArgumentException("Incomplete MQ token exchange configuration");
                }
            }

        }

        /**
         * Identifies a broker producer and the topic to which it is bound when forwarding headers.
         *
         * @param address       broker address
         * @param broker        selected provider
         * @param properties    native broker settings
         * @param producerGroup optional RocketMQ producer group
         * @param topic         topic bound to an ActiveMQ producer for messages with headers, or {@code null}
         */
        private record Destination(String address, Broker broker, Map<String, String> properties, String producerGroup,
                String topic) {
        }

        /**
         * Holds a producer until all sends using it have finished, including sends pending during eviction.
         */
        private static final class CachedProducer {

            /**
             * Provider that owns the connection used by the producer.
             */
            private final MQProvider provider;

            /**
             * Producer associated with one broker.
             */
            private final Producer producer;

            /**
             * Number of active sends using the producer.
             */
            private int activeSends;

            /**
             * Whether the producer has been removed from the cache.
             */
            private boolean evicted;

            /**
             * Wraps a producer for use in the cache.
             *
             * @param provider initialized broker provider
             * @param producer broker producer
             */
            private CachedProducer(MQProvider provider, Producer producer) {
                this.provider = provider;
                this.producer = producer;
            }

        }

    }

}
