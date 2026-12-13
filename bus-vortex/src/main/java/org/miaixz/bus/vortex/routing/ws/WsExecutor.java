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
package org.miaixz.bus.vortex.routing.ws;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;

import jakarta.annotation.PreDestroy;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import org.springframework.web.reactive.socket.server.support.HandshakeWebSocketService;
import org.springframework.web.reactive.socket.server.upgrade.ReactorNettyRequestUpgradeStrategy;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.center.function.ConsumerX;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.net.Http.WebSocket;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.registry.ServiceRoutes;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Egress;
import org.miaixz.bus.vortex.routing.Coordinator;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.netty.http.client.HttpClient;

/**
 * Proxies qualified WebSocket upgrades and tracks the resulting downstream sessions.
 *
 * @author Kimi Liu
 */
public class WsExecutor extends Coordinator<ServerRequest, ServerResponse> {

    /**
     * Reports failures whose ws-cleanup response or lifecycle is owned by this adapter.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("vortex", "ws-cleanup");

    /**
     * A thread-safe map of active WebSocket sessions, keyed by session ID. This allows tracking and managing all active
     * connections through the gateway.
     */
    private final Map<String, WebSocketSession> activeSessions = new ConcurrentHashMap<>();

    /**
     * A thread-safe map of session metadata, keyed by session ID. Stores additional information about each session such
     * as connection time, target upstream URL, and custom attributes.
     */
    private final Map<String, SessionMetadata> sessionMetadata = new ConcurrentHashMap<>();

    /**
     * Creates a WebSocket executor.
     */
    public WsExecutor() {
        // No initialization required.
    }

    /**
     * Prepares the response that opens the upgraded connection after gateway qualification.
     *
     * @param context qualified route context
     * @param input   inbound upgrade request
     * @return response writer for the WebSocket relay
     */
    @Override
    public Mono<ServerResponse> execute(Context context, ServerRequest input) {
        Assets assets = context.getAssets();
        var endpoint = context.forwardUri(ServiceRoutes.endpoint(assets).toASCIIString(), false);
        return ServerResponse.ok().build(
                (exchange, writer) -> Egress.Ws.proxy(
                        exchange,
                        context,
                        endpoint,
                        session -> registerSession(session, assets),
                        this::unregisterSession));
    }

    /**
     * Opens the configured upstream before upgrading the downstream connection. Each hop generates its own handshake
     * headers and the downstream receives the protocol accepted by the upstream.
     *
     * @param exchange        qualified inbound exchange
     * @param context         qualified routing context
     * @param endpoint        selected upstream endpoint
     * @param opened          downstream session registration
     * @param closed          downstream session removal
     * @param clientTransport client sharing the gateway pool and event loops
     * @return completion of the upgraded connection
     */
    public static Mono<Void> proxy(
            ServerWebExchange exchange,
            org.miaixz.bus.vortex.Context context,
            URI endpoint,
            ConsumerX<WebSocketSession> opened,
            ConsumerX<String> closed,
            HttpClient clientTransport) {
        return Mono.defer(() -> {
            var incoming = exchange.getRequest().getHeaders();
            if (!handshake(exchange, incoming)) {
                return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST));
            }

            URI target = target(endpoint);
            var outgoing = new org.springframework.http.HttpHeaders();
            Egress.Http.headers(incoming, context.getHeaders(), outgoing);
            List<String> connection = tokens(incoming.getOrEmpty(org.springframework.http.HttpHeaders.CONNECTION));
            connection.forEach(outgoing::remove);
            outgoing.remove(org.springframework.http.HttpHeaders.HOST);
            outgoing.remove(org.springframework.http.HttpHeaders.CONNECTION);
            outgoing.remove(org.springframework.http.HttpHeaders.UPGRADE);
            outgoing.headerNames().stream().filter(name -> name.toLowerCase(Locale.ROOT).startsWith("sec-websocket-"))
                    .toList().forEach(outgoing::remove);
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
            var client = new ReactorNettyWebSocketClient(clientTransport.disableRetry(true).followRedirect(false),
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
                            List.of(
                                    session,
                                    upgraded.asMono()
                                            .timeout(Duration.ofSeconds(Egress.timeoutSeconds(context.getAssets())))))
                    .onErrorMap(
                            error -> exchange.getResponse().isCommitted() || error instanceof ResponseStatusException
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
                error -> Mono.whenDelayError(
                        List.of(downstream.close(CloseStatus.SERVER_ERROR), upstream.close(CloseStatus.SERVER_ERROR)))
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

    /**
     * Registers a new WebSocket session.
     * <p>
     * This method should be called when a new WebSocket connection is established through the gateway. It tracks the
     * session for management and monitoring purposes.
     *
     * @param session The WebSocket session to register.
     * @param assets  The asset configuration for this connection.
     */
    public void registerSession(WebSocketSession session, Assets assets) {
        String sessionId = session.getId();
        activeSessions.put(sessionId, session);

        SessionMetadata metadata = new SessionMetadata(sessionId, System.currentTimeMillis(),
                ServiceRoutes.endpoint(assets).toASCIIString(), assets.getMethod());

        sessionMetadata.put(sessionId, metadata);

        Logger.info(
                true,
                "Vortex",
                "WS session registered: protocol=ws, {} -> {} (Total active: {})",
                sessionId,
                metadata.getUpstreamTarget(),
                activeSessions.size());
    }

    /**
     * Unregisters a WebSocket session.
     * <p>
     * This method should be called when a WebSocket connection is closed. It removes the session from tracking and
     * cleans up associated resources.
     *
     * @param sessionId The ID of the session to unregister.
     */
    public void unregisterSession(String sessionId) {
        WebSocketSession session = activeSessions.remove(sessionId);
        SessionMetadata metadata = sessionMetadata.remove(sessionId);

        if (session != null && metadata != null) {
            long duration = System.currentTimeMillis() - metadata.getConnectedAt();
            Logger.info(
                    true,
                    "Vortex",
                    "WS session unregistered: protocol=ws, {} -> {} (Duration: {}ms, Remaining: {})",
                    sessionId,
                    metadata.getUpstreamTarget(),
                    duration,
                    activeSessions.size());
        }
    }

    /**
     * Gets the number of active WebSocket sessions.
     *
     * @return The count of currently active sessions.
     */
    public int getActiveSessionCount() {
        return activeSessions.size();
    }

    /**
     * Gets metadata for a specific session.
     *
     * @param sessionId The session ID.
     * @return The session metadata, or null if not found.
     */
    public SessionMetadata getSessionMetadata(String sessionId) {
        return sessionMetadata.get(sessionId);
    }

    /**
     * Gets all active session IDs.
     *
     * @return A map of all active sessions.
     */
    public Map<String, WebSocketSession> getActiveSessions() {
        return new ConcurrentHashMap<>(activeSessions);
    }

    /**
     * Gracefully closes all active WebSocket sessions.
     * <p>
     * This method is automatically called during application shutdown to ensure all WebSocket connections are properly
     * closed.
     *
     * @return A {@link Mono<ServerResponse>} that completes when all sessions are closed.
     */
    @PreDestroy
    @Override
    public Mono<ServerResponse> destroy() {
        Logger.info(
                false,
                "Vortex",
                "WS webSocket resources shutting down: protocol=ws, activeSessions={}",
                activeSessions.size());

        FunctionX<WebSocketSession, Mono<Void>> close = session -> {
            try {
                if (session.isOpen()) {
                    return session.close().doOnError(error -> FAILURES.failed(Errors.Type.IO_FAILURE, error))
                            .doOnSuccess(
                                    v -> Logger.debug(
                                            false,
                                            "Vortex",
                                            "WS webSocket session closed: protocol=ws, {}",
                                            session.getId()));
                } else {
                    return Mono.empty();
                }
            } catch (Exception e) {
                FAILURES.failed(Errors.Type.IO_FAILURE, e);
                return Mono.error(e);
            }
        };
        return Flux.fromIterable(activeSessions.values()).flatMap(close).doOnComplete(() -> {
            activeSessions.clear();
            sessionMetadata.clear();
            Logger.info(false, "Vortex", "WS webSocket resources stopped: protocol=ws");
        }).then(Mono.empty());
    }

    /**
     * Metadata for a WebSocket session.
     *
     * @author Kimi Liu
     */
    public static class SessionMetadata {

        /**
         * Gateway WebSocket session identifier.
         */
        private final String sessionId;

        /**
         * Connection timestamp in milliseconds since epoch.
         */
        private final long connectedAt;

        /**
         * Upstream WebSocket target URI.
         */
        private final String upstreamTarget;

        /**
         * Logical method associated with the upstream route.
         */
        private final String method;

        /**
         * Creates session metadata.
         *
         * @param sessionId      The session identifier.
         * @param connectedAt    The connection timestamp in milliseconds since epoch.
         * @param upstreamTarget The upstream target URI.
         * @param method         The upstream method.
         */
        public SessionMetadata(String sessionId, long connectedAt, String upstreamTarget, String method) {
            this.sessionId = sessionId;
            this.connectedAt = connectedAt;
            this.upstreamTarget = upstreamTarget;
            this.method = method;
        }

        /**
         * Returns the session identifier.
         *
         * @return The session identifier.
         */
        public String getSessionId() {
            return sessionId;
        }

        /**
         * Returns the connection timestamp.
         *
         * @return The connection timestamp in milliseconds since epoch.
         */
        public long getConnectedAt() {
            return connectedAt;
        }

        /**
         * Returns the upstream target URI.
         *
         * @return The upstream target URI.
         */
        public String getUpstreamTarget() {
            return upstreamTarget;
        }

        /**
         * Returns the upstream method.
         *
         * @return The upstream method.
         */
        public String getMethod() {
            return method;
        }

    }

}
