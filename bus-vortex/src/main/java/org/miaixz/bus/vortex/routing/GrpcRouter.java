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

import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;

import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Router;
import org.miaixz.bus.vortex.routing.grpc.GrpcExecutor;

import reactor.core.publisher.Mono;

/**
 * Dispatches an authorized native RPC from the normal Vortex handler to its streaming executor.
 *
 * @author Kimi Liu
 */
public final class GrpcRouter implements Router<ServerRequest, ServerResponse> {

    /**
     * Executor that prepares the native streaming response.
     */
    private final GrpcExecutor executor;

    /**
     * Creates the router for {@link org.miaixz.bus.vortex.Family#GRPC}.
     *
     * @param executor native streaming executor
     */
    public GrpcRouter(GrpcExecutor executor) {
        this.executor = executor;
    }

    /**
     * Identifies the protocol used for automatic router registration.
     *
     * @return the {@link Family#GRPC} dispatch family
     */
    @Override
    public Family family() {
        return Family.GRPC;
    }

    /**
     * Uses the request context created by the common pipeline to prepare the native response without reading DATA.
     *
     * @param request authorized RPC request
     * @return response descriptor whose writer opens the upstream stream
     */
    @Override
    public Mono<ServerResponse> route(ServerRequest request) {
        return Mono.deferContextual(view -> executor.execute(view.get(Context.class), request));
    }

}
