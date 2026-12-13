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
package org.miaixz.bus.vortex.routing;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;

import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Router;
import org.miaixz.bus.vortex.routing.ws.WsExecutor;

import reactor.core.publisher.Mono;

/**
 * Validates WebSocket upgrade requests and delegates the qualified connection to {@link WsExecutor}.
 *
 * @author Kimi Liu
 */
public class WsRouter implements Router<ServerRequest, ServerResponse> {

    /**
     * The executor responsible for managing WebSocket connections and message forwarding.
     */
    private final WsExecutor executor;

    /**
     * Constructs a new {@code WsRouter}.
     *
     * @param executor The executor that will handle WebSocket connection management.
     */
    public WsRouter(WsExecutor executor) {
        this.executor = executor;
    }

    /**
     * Identifies the protocol used for automatic router registration.
     *
     * @return the {@link Family#WS} dispatch family
     */
    @Override
    public Family family() {
        return Family.WS;
    }

    /**
     * Checks the upgrade header and prepares the response for the selected upstream.
     *
     * @param input inbound WebSocket upgrade request
     * @return response for an upgrade or validation failure
     */
    @Override
    public Mono<ServerResponse> route(ServerRequest input) {
        return Mono.deferContextual(contextView -> {
            final Context context = contextView.get(Context.class);

            String ip = context.getX_request_ip();
            String method = input.method().name();
            String path = input.path();

            Logger.debug(
                    true,
                    "Vortex",
                    "Request header snapshot: protocol=ws, clientIp={}, method={}, path={}",
                    ip,
                    method,
                    path);
            Logger.debug(
                    true,
                    "Vortex",
                    "Request header names: protocol=ws, clientIp={}, headerNames={}",
                    ip,
                    input.headers().asHttpHeaders().headerNames());
            Logger.info(
                    true,
                    "Vortex",
                    "WebSocket target connection started: protocol=ws, clientIp={}, method={}, path={}, event=WS_ROUTER_START, target={}",
                    ip,
                    method,
                    path,
                    context.getAssets().getMethod());

            boolean isWebSocketUpgrade = input.headers().header(Http.Header.UPGRADE).stream()
                    .anyMatch(h -> h.equalsIgnoreCase(Http.WebSocket.UPGRADE_TOKEN));

            if (!isWebSocketUpgrade) {
                return ReactiveErrorHandler.render(
                        HttpStatus.BAD_REQUEST,
                        Errors.Type.INVALID_REQUEST,
                        null,
                        Errors.Entry.of(
                                ErrorCode._400.getKey(),
                                "WebSocket upgrade required. Please use WebSocket client to connect to this endpoint."),
                        error -> ServerResponse.badRequest().contentType(MediaType.APPLICATION_JSON)
                                .bodyValue(JsonKit.toJsonString(Map.of(Consts.ERROR, error.getValue()))));
            }

            Logger.info(
                    true,
                    "Vortex",
                    "WebSocket upgrade request accepted: protocol=ws, clientIp={}, method={}, path={}, event=WS_UPGRADE_DETECTED",
                    ip,
                    method,
                    path);

            return executor.execute(context, input);
        });
    }

}
