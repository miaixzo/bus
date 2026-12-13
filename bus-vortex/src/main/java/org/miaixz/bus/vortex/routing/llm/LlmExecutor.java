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
package org.miaixz.bus.vortex.routing.llm;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;

import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Egress;
import org.miaixz.bus.vortex.Holder;
import org.miaixz.bus.vortex.Octets;
import org.miaixz.bus.vortex.guard.AdmissionGate;
import org.miaixz.bus.vortex.magic.ErrorCode;
import org.miaixz.bus.vortex.routing.Coordinator;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Executor for Large Language Model (LLM) proxy requests.
 * <p>
 * Routes configured models to OpenAI-compatible HTTP endpoints. Provider credentials are read from route metadata.
 *
 * @author Kimi Liu
 */
public class LlmExecutor extends Coordinator<LlmExecutor.Input, ServerResponse> {

    /**
     * The factory for creating and caching LLM provider instances.
     * <p>
     * This factory is responsible for creating {@link LlmProvider} instances based on provider configuration extracted
     * from Assets metadata. It maintains a cache to reuse provider instances with the same configuration.
     * </p>
     */
    private final LlmFactory factory;

    /**
     * Constructs a new {@code LlmExecutor}.
     *
     * @param factory The factory for creating LLM providers.
     */
    public LlmExecutor(final LlmFactory factory) {
        this.factory = factory;
    }

    /**
     * Executes an LLM request under bounded request and streaming capacity.
     * <p>
     * The JSON request may use Content-Length or chunked transfer encoding and retains its logical-byte lease while the
     * parsed request model is live. Streaming responses additionally own a realtime-stream permit through completion,
     * failure or client cancellation.
     *
     * @param context The qualified request context containing the route asset.
     * @param args    The selected model and its inbound request.
     * @return A {@link Mono} emitting the server response.
     */
    @Override
    public Mono<ServerResponse> execute(final Context context, final Input args) {
        final String modelName = args.model();
        final Assets assets = context.getAssets();

        Logger.debug(true, "Vortex", "{} Executing LLM request for model: {}", context.getX_request_ip(), modelName);

        if (assets == null) {
            return error(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    Errors.Type.CONFIGURATION_FAILURE,
                    null,
                    "assets_not_found",
                    "Assets configuration not found");
        }

        final ProviderConfig providerConfig;
        final boolean relay;
        try {
            providerConfig = findProviderForModel(assets, modelName);
            relay = providerConfig != null && providerConfig.mode() == Egress.Authorization.RELAY;
        } catch (Exception e) {
            return error(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    Errors.Type.CONFIGURATION_FAILURE,
                    e,
                    "config_parse_error",
                    "Failed to parse provider configuration");
        }

        if (providerConfig == null) {
            return error(HttpStatus.NOT_FOUND, Errors.Type.ROUTE_NOT_FOUND, null, "model_not_found", "Model not found");
        }

        Logger.debug(
                true,
                "Vortex",
                "{} Found provider for model {}: type={}, baseUrl={}",
                context.getX_request_ip(),
                modelName,
                providerConfig.type,
                providerConfig.endpoint);

        final LlmProvider provider;
        try {
            provider = this.factory.getProvider(
                    providerConfig.type,
                    providerConfig.endpoint,
                    providerConfig.apiKey,
                    providerConfig.model,
                    relay);
        } catch (Exception e) {
            return error(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    Errors.Type.CONFIGURATION_FAILURE,
                    e,
                    "provider_creation_error",
                    "Failed to create provider");
        }

        final ServerRequest serverRequest = args.request();
        final String authorization = relay ? Egress.Authorization.relay(serverRequest.headers().asHttpHeaders()) : null;
        return Octets
                .readForParsing(
                        serverRequest.bodyToFlux(DataBuffer.class),
                        Math.toIntExact(Holder.get().getMaxBufferedRequestSize()),
                        Holder.requestBufferBudget(),
                        serverRequest.headers().contentLength().orElse(-1))
                .onErrorMap(DataBufferLimitException.class, error -> new ValidateException(ErrorCode._100530))
                .flatMap(bufferedBody -> {
                    String body = new String(bufferedBody.bytes(), Charset.UTF_8);
                    bufferedBody.discardBytes();
                    Logger.debug(
                            true,
                            "Vortex",
                            "Request parameter snapshot: clientIp={}, model={}, bodyChars={}",
                            context.getX_request_ip(),
                            modelName,
                            body.length());
                    final LlmRequest request;
                    try {
                        request = parseRequest(body, modelName);
                    } catch (Exception e) {
                        return error(
                                HttpStatus.BAD_REQUEST,
                                Errors.Type.INVALID_REQUEST,
                                e,
                                "invalid_request_body",
                                "Invalid request body").doFinally(signal -> bufferedBody.close());
                    }

                    final boolean stream = request.isStream();

                    if (stream) {
                        Logger.debug(
                                true,
                                "Vortex",
                                "{} Streaming response for model: {}",
                                context.getX_request_ip(),
                                modelName);
                        FunctionX<AdmissionGate.Lease, Flux<String>> source = lease -> provider
                                .stream(request, authorization);
                        Flux<String> streamBody = Flux.using(() -> {
                            AdmissionGate.Lease lease = Holder.admissionGate().tryAcquireRealtimeStream();
                            if (lease == null || Holder.memoryPressure().rejectStreaming()) {
                                if (lease != null) {
                                    lease.close();
                                }
                                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                                        "Realtime streaming capacity exhausted");
                            }
                            return lease;
                        }, source, AdmissionGate.Lease::close);
                        return ServerResponse.ok().contentType(MediaType.TEXT_EVENT_STREAM)
                                .body(streamBody, String.class).doFinally(signal -> bufferedBody.close());
                    } else {
                        Logger.debug(
                                true,
                                "Vortex",
                                "{} Non-streaming response for model: {}",
                                context.getX_request_ip(),
                                modelName);
                        return provider.chat(request, authorization)
                                .flatMap(
                                        response -> ServerResponse.ok().contentType(MediaType.APPLICATION_JSON)
                                                .bodyValue(response))
                                .onErrorResume(
                                        e -> error(
                                                HttpStatus.INTERNAL_SERVER_ERROR,
                                                Errors.Type.DEPENDENCY_UNAVAILABLE,
                                                e,
                                                "llm_request_failed",
                                                "LLM request failed"))
                                .doFinally(signal -> bufferedBody.close());
                    }
                });
    }

    /**
     * Renders the existing LLM envelope using a code-owned error definition.
     *
     * @param status  verified response status
     * @param type    shared classification
     * @param failure optional diagnostic cause
     * @param code    fixed LLM error code
     * @param message fixed public description
     * @return response owned by the common error boundary
     */
    public static Mono<ServerResponse> error(
            HttpStatus status,
            Errors.Type type,
            Throwable failure,
            String code,
            String message) {
        String category = status.is5xxServerError() ? "server_error" : "invalid_request_error";
        return ReactiveErrorHandler.render(
                status,
                type,
                failure,
                Errors.Entry.of(code, message),
                error -> ServerResponse.status(status).bodyValue(
                        JsonKit.toJsonString(
                                Map.of(
                                        Consts.ERROR,
                                        Map.of(
                                                Consts.MESSAGE,
                                                error.getValue(),
                                                Consts.TYPE,
                                                category,
                                                Consts.CODE,
                                                error.getKey())))));
    }

    /**
     * Finds the provider configuration that supports the specified model.
     * <p>
     * This method parses the Assets metadata JSON and searches through the providers array to find one that includes
     * the requested model.
     *
     * @param assets    The Assets configuration.
     * @param modelName The model name to search for.
     * @return The matching {@link ProviderConfig}, or {@code null} if not found.
     */
    private ProviderConfig findProviderForModel(final Assets assets, final String modelName) {
        Providers options = Egress.configuration(assets.getMetadata(), Providers.class);
        if (options != null && options.providers() != null) {
            for (ProviderConfig provider : options.providers()) {
                if (provider != null && provider.models() != null && provider.models().contains(modelName)) {
                    return provider;
                }
            }
        }
        return null;
    }

    /**
     * Parses the request body into an {@link LlmRequest}.
     *
     * @param body      The request body JSON string.
     * @param modelName The model name to use.
     * @return The parsed {@link LlmRequest}.
     */
    private LlmRequest parseRequest(final String body, final String modelName) {
        final LlmRequest request = JsonKit.toPojo(body, LlmRequest.class);

        request.setModel(modelName);

        return request;
    }

    /**
     * Carries the selected model and inbound HTTP request after qualification.
     *
     * @param model   selected model name
     * @param request qualified inbound HTTP request
     */
    public record Input(String model, ServerRequest request) {
    }

    /**
     * Providers configured for the LLM route.
     *
     * @param providers configured providers and their model capabilities
     */
    private record Providers(List<ProviderConfig> providers) {
    }

    /**
     * Configuration for one model provider.
     *
     * @param type          provider type
     * @param endpoint      upstream base URL
     * @param apiKey        provider API key
     * @param model         default model
     * @param models        model identifiers routed to the provider
     * @param authorization outbound credential policy
     */
    private record ProviderConfig(String type, String endpoint, String apiKey, String model, List<String> models,
            String authorization) {

        /**
         * Authorization modes supported by LLM providers.
         */
        private static final Set<Egress.Authorization> AUTHORIZATION_MODES = Set
                .of(Egress.Authorization.PROVIDER, Egress.Authorization.RELAY);

        /**
         * Resolves the configured authorization policy for this provider.
         *
         * @return provider-key authentication or caller Authorization relay
         */
        private Egress.Authorization mode() {
            return Egress.Authorization.read(authorization, Egress.Authorization.PROVIDER, AUTHORIZATION_MODES);
        }

    }

}
