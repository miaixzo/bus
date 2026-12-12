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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.PreDestroy;

import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.reactive.socket.WebSocketSession;

import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.registry.ServiceRoutes;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Egress;
import org.miaixz.bus.vortex.routing.Coordinator;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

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
        var endpoint = ServiceRoutes.endpoint(assets);
        return ServerResponse.ok().build(
                (exchange, writer) -> Egress.Ws.proxy(
                        exchange,
                        context,
                        endpoint,
                        session -> registerSession(session, assets),
                        this::unregisterSession));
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

        return Flux.fromIterable(activeSessions.values()).flatMap(session -> {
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
        }).doOnComplete(() -> {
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
