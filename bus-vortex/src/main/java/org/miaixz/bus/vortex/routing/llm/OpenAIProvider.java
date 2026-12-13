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

import java.net.URI;
import java.util.HashMap;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.server.ResponseStatusException;

import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.core.xyz.UrlKit;
import org.miaixz.bus.errors.transport.reactive.ReactiveErrorHandler;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Egress;
import org.miaixz.bus.vortex.Holder;
import org.miaixz.bus.vortex.Octets;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A unified provider implementation for all OpenAIProvider-compatible LLM services.
 * <p>
 * This provider supports multiple LLM services that implement the OpenAIProvider Chat Completions API:
 * <ul>
 * <li>OpenAIProvider</li>
 * <li>Google Gemini (via OpenAIProvider-compatible endpoint)</li>
 * <li>Alibaba Qwen</li>
 * <li>VLLM</li>
 * <li>Ollama</li>
 * <li>Azure OpenAIProvider</li>
 * <li>LocalAI</li>
 * <li>LM Studio</li>
 * <li>Text Generation WebUI</li>
 * </ul>
 *
 * @author Kimi Liu
 */
public class OpenAIProvider implements LlmProvider {

    /**
     * Binds the complete SSE frame so errors cannot be split across transport chunks.
     */
    private static final ParameterizedTypeReference<ServerSentEvent<String>> STREAM_EVENT = new ParameterizedTypeReference<>() {
    };

    /**
     * The provider type identifier.
     * <p>
     * Examples: "openai", "gemini", "qwen", "vllm", "ollama", "azure", "localai".
     * </p>
     */
    private final String type;

    /**
     * The base endpoint URL of the LLM service.
     * <p>
     * Trailing slashes are automatically removed during initialization. Example: "https://api.openai.com".
     * </p>
     */
    private final String endpoint;

    /**
     * The API key for authenticating requests to the LLM service.
     * <p>
     * This key is included in the Authorization header as "Bearer {apiKey}".
     * </p>
     */
    private final String apiKey;

    /**
     * The default model name to use when not specified in the request.
     * <p>
     * Examples: "gpt-4", "gemini-pro", "qwen-turbo". Can be null if the model is always specified in requests.
     * </p>
     */
    private final String model;

    /**
     * Constructs a new {@code OpenAIProvider} instance.
     * <p>
     * This constructor initializes the provider with the specified configuration. Outbound calls are executed through
     * the shared {@link Egress.Http} client so LLM traffic reuses the same connection pool and codec settings as REST
     * and MCP routing. The endpoint URL is normalized by removing any trailing slashes.
     * </p>
     *
     * @param type     The provider type identifier (e.g., "openai", "gemini", "qwen", "vllm", "ollama"). Must not be
     *                 blank.
     * @param endpoint The base endpoint URL of the LLM service (e.g., "https://api.openai.com"). Must not be blank.
     *                 Trailing slashes are automatically removed.
     * @param apiKey   The API key for authentication. Must not be blank. This key is used in the Authorization header
     *                 as "Bearer {apiKey}".
     * @param model    The default model name to use when not specified in requests (e.g., "gpt-4", "gemini-pro"). Can
     *                 be null if the model is always provided in requests.
     * @throws IllegalArgumentException if type, endpoint, or apiKey is blank.
     */
    public OpenAIProvider(final String type, final String endpoint, final String apiKey, final String model) {
        this(type, endpoint, apiKey, model, false);
    }

    /**
     * Creates a provider that uses a stored API key or a caller credential supplied with each request.
     *
     * @param type     provider type
     * @param endpoint configured provider endpoint
     * @param apiKey   provider key in configured-key mode
     * @param model    default model
     * @param relay    whether the provider requires a per-call credential
     */
    OpenAIProvider(String type, String endpoint, String apiKey, String model, boolean relay) {
        Assert.notBlank(type, "Provider type must not be blank");
        Assert.notBlank(endpoint, "Endpoint URL must not be blank");
        if (!relay) {
            Assert.notBlank(apiKey, "API key must not be blank");
        }

        this.type = type;
        String normalizedEndpoint = UrlKit.normalize(endpoint, false);
        this.endpoint = normalizedEndpoint.endsWith(Symbol.SLASH)
                ? normalizedEndpoint.substring(0, normalizedEndpoint.length() - 1)
                : normalizedEndpoint;
        this.apiKey = relay ? null : apiKey;
        this.model = model;

        Logger.info(true, "Vortex", "Initialized {} provider: endpoint={}", type, endpoint);
    }

    /**
     * Checks whether the cached client still uses the configured credential.
     *
     * @param credential current provider key, or {@code null} for caller relay
     * @return whether this client can be reused
     */
    boolean accepts(String credential) {
        return java.util.Objects.equals(apiKey, credential);
    }

    /**
     * Sends a non-streaming chat completion request to the LLM service.
     * <p>
     * This method sends a POST request to the {@code /v1/chat/completions} endpoint with the provided request
     * parameters. The response may use either Content-Length or chunked transfer encoding, is read under the bounded
     * response budget, and retains its response-byte lease until parsing completes.
     * </p>
     *
     * @param request The LLM request containing messages, model, and optional parameters (temperature, max_tokens,
     *                etc.).
     * @return A {@link Mono} emitting the complete {@link LlmResponse} when the request completes successfully.
     * @throws RuntimeException if the request fails or the response cannot be parsed.
     */
    @Override
    public Mono<LlmResponse> chat(final LlmRequest request) {
        return chat(request, null);
    }

    /**
     * Sends a non-streaming completion using the authorization selected for this call.
     *
     * @param request       chat completion request
     * @param authorization caller's Authorization value, or null for the configured provider key
     * @return provider response
     */
    @Override
    public Mono<LlmResponse> chat(final LlmRequest request, final String authorization) {
        final Map<String, Object> requestBody = toRequestBody(request, false);

        Logger.debug(true, "Vortex", "Sending non-streaming request to {}: model={}", type, request.getModel());

        return Egress.Http.authorizedRequest(chatCompletionsUri(), apiKey, authorization)
                .header(Http.Header.CONTENT_TYPE, MediaType.APPLICATION_JSON)
                .bodyValue(JsonKit.toJsonString(requestBody)).retrieve()
                .onStatus(
                        status -> status.isError() || authorization != null && !status.is2xxSuccessful(),
                        ReactiveErrorHandler::upstreamFailure)
                .toEntityFlux(
                        DataBuffer.class)
                .flatMap(
                        responseEntity -> Octets
                                .readForParsing(
                                        responseEntity.getBody() == null ? Flux.empty() : responseEntity.getBody(),
                                        Math.toIntExact(Holder.get().getMaxBufferedResponseSize()),
                                        Holder.responseBufferBudget(),
                                        responseEntity.getHeaders().getContentLength())
                                .flatMap(bufferedBody -> Mono.fromCallable(() -> {
                                    if (!responseEntity.getStatusCode().is2xxSuccessful()) {
                                        throw new IllegalStateException(
                                                "LLM provider returned HTTP " + responseEntity.getStatusCode().value());
                                    }
                                    rejectProviderError(bufferedBody.bytes());
                                    return this.parseResponse(new String(bufferedBody.bytes(), Charset.UTF_8));
                                }).doFinally(signalType -> bufferedBody.close())));
    }

    /**
     * Sends a streaming chat completion request to the LLM service.
     * <p>
     * This method sends a POST request to the {@code /v1/chat/completions} endpoint with streaming enabled. The
     * response is returned as a {@link Flux} of Server-Sent Events (SSE) formatted strings, allowing real-time
     * processing of the LLM's output as it is generated.
     * </p>
     * <p>
     * Each chunk is formatted as SSE data: {@code "data: {json}\n\n"}.
     * </p>
     *
     * @param request The LLM request containing messages, model, and optional parameters.
     * @return A {@link Flux} emitting SSE-formatted strings as the LLM generates the response. Each emission represents
     *         a chunk of the streaming response.
     * @throws RuntimeException if the streaming request fails.
     */
    @Override
    public Flux<String> stream(final LlmRequest request) {
        return stream(request, null);
    }

    /**
     * Sends a streaming completion using the authorization selected for this call.
     *
     * @param request       chat completion request
     * @param authorization caller's Authorization value, or null for the configured provider key
     * @return provider response
     */
    @Override
    public Flux<String> stream(final LlmRequest request, final String authorization) {
        final Map<String, Object> requestBody = toRequestBody(request, true);

        Logger.debug(true, "Vortex", "Sending streaming request to {}: model={}", type, request.getModel());

        return Egress.Http.authorizedRequest(chatCompletionsUri(), apiKey, authorization)
                .header(Http.Header.CONTENT_TYPE, MediaType.APPLICATION_JSON)
                .bodyValue(JsonKit.toJsonString(requestBody)).retrieve()
                .onStatus(
                        status -> status.isError() || authorization != null && !status.is2xxSuccessful(),
                        ReactiveErrorHandler::upstreamFailure)
                .bodyToFlux(STREAM_EVENT).<String>handle((event, sink) -> {
                    if ("error".equalsIgnoreCase(event.event())) {
                        sink.error(new ResponseStatusException(HttpStatus.BAD_GATEWAY));
                    } else if (event.data() != null) {
                        if (!"[DONE]".equals(event.data())) {
                            rejectProviderError(event.data().getBytes(Charset.UTF_8));
                        }
                        sink.next("data: " + event.data().replace(Symbol.LF, "\ndata: ") + Symbol.LF + Symbol.LF);
                    }
                });
    }

    /**
     * Rejects an error payload sent under a successful provider HTTP status.
     *
     * @param body detached provider JSON or event data
     */
    private static void rejectProviderError(byte[] body) {
        if (JsonKit.readValue(body, 64, true) instanceof JsonValue.ObjectValue object
                && object.values().containsKey("error")) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
        }
    }

    /**
     * Returns the provider type identifier.
     * <p>
     * This identifier is used to distinguish between different LLM service providers in the system.
     * </p>
     *
     * @return The provider type (e.g., "openai", "gemini", "qwen", "vllm", "ollama").
     */
    @Override
    public String getType() {
        return type;
    }

    /**
     * Returns the base endpoint URL of the LLM service.
     * <p>
     * This URL is used as the base for all API requests to the LLM service.
     * </p>
     *
     * @return The endpoint URL (e.g., "https://api.openai.com").
     */
    @Override
    public String getUrl() {
        return endpoint;
    }

    /**
     * Converts an {@link LlmRequest} to a request body map for the OpenAI-compatible API.
     * <p>
     * This method builds a request body map containing all the parameters required by the OpenAI Chat Completions API.
     * It includes the model name, messages, streaming flag, and optional parameters such as temperature, max_tokens,
     * top_p, frequency_penalty, presence_penalty, stop sequences, and user identifier.
     * </p>
     * <p>
     * If the request does not specify a model, the default model configured in this provider is used. Optional
     * parameters are only included in the request body if they are not null.
     * </p>
     *
     * @param request The LLM request containing the parameters to convert.
     * @param stream  Whether to enable streaming mode. If {@code true}, the API will return a stream of partial
     *                responses; if {@code false}, it will return a single complete response.
     * @return A map representing the request body to be sent to the LLM service. The map contains keys such as "model",
     *         "messages", "stream", "temperature", "max_tokens", etc.
     */
    private Map<String, Object> toRequestBody(final LlmRequest request, final boolean stream) {
        final Map<String, Object> body = new HashMap<>();
        body.put("model", StringKit.isNotBlank(request.getModel()) ? request.getModel() : model);
        body.put("messages", request.getMessages());
        body.put("stream", stream);

        if (request.getTemperature() != null) {
            body.put("temperature", request.getTemperature());
        }
        if (request.getMaxTokens() != null) {
            body.put("max_tokens", request.getMaxTokens());
        }
        if (request.getTopP() != null) {
            body.put("top_p", request.getTopP());
        }
        if (request.getFrequencyPenalty() != null) {
            body.put("frequency_penalty", request.getFrequencyPenalty());
        }
        if (request.getPresencePenalty() != null) {
            body.put("presence_penalty", request.getPresencePenalty());
        }
        if (request.getStop() != null) {
            body.put("stop", request.getStop());
        }
        if (request.getUser() != null) {
            body.put("user", request.getUser());
        }

        return body;
    }

    /**
     * Builds the absolute OpenAI-compatible chat completions endpoint.
     *
     * @return chat completions endpoint URI
     */
    private URI chatCompletionsUri() {
        return UrlKit.toURI(endpoint + Symbol.SLASH + "v1" + Symbol.SLASH + "chat" + Symbol.SLASH + "completions");
    }

    /**
     * Parses the JSON response string into an {@link LlmResponse} object.
     * <p>
     * This method deserializes the JSON response received from the LLM service into a structured {@link LlmResponse}
     * object. If parsing fails, an error is logged and a {@link RuntimeException} is thrown.
     * </p>
     *
     * @param json The JSON response string received from the LLM service.
     * @return The parsed {@link LlmResponse} object containing the completion result, usage statistics, and other
     *         metadata.
     * @throws RuntimeException if the JSON cannot be parsed into an {@link LlmResponse} object.
     */
    private LlmResponse parseResponse(final String json) {
        try {
            return JsonKit.toPojo(json, LlmResponse.class);
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse LLM response", e);
        }
    }

}
