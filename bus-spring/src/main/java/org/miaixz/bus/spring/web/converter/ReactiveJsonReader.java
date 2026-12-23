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
package org.miaixz.bus.spring.web.converter;

import static org.miaixz.bus.core.net.MediaType.APPLICATION_JSON;
import static org.miaixz.bus.core.net.MediaType.APPLICATION_JSON_TYPE;
import static org.miaixz.bus.core.net.MediaType.JSON;
import static org.miaixz.bus.core.net.MediaType.isJson;

import java.util.List;
import java.util.Map;

import org.springframework.core.MethodParameter;
import org.springframework.core.ReactiveAdapterRegistry;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.ByteArrayDecoder;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.MediaType;
import org.springframework.http.ReactiveHttpInputMessage;
import org.springframework.http.codec.HttpMessageReader;

import org.miaixz.bus.core.center.function.BiFunctionX;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.extra.json.JsonProvider;
import org.miaixz.bus.extra.json.JsonReadOptions;
import org.miaixz.bus.spring.context.ContextState;
import org.miaixz.bus.spring.web.binding.RequestBinding;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Reads bounded JSON request objects with the selected Bus provider. Multi-value streams retain their native codecs.
 *
 * @author Kimi Liu
 */
public class ReactiveJsonReader implements HttpMessageReader<Object> {

    /**
     * Codec hint indicating that the implicit argument resolver will bind identity to the final DTO, including the
     * default instance created for an empty request body.
     */
    public static final String IMPLICIT_ARGUMENT = ReactiveJsonReader.class.getName() + ".implicit";

    /**
     * JSON documents accepted by the application.
     */
    private static final List<MediaType> TYPES = List.of(
            MediaType.parseMediaType(APPLICATION_JSON),
            new MediaType(APPLICATION_JSON_TYPE.getType(), Symbol.STAR + Symbol.PLUS + JSON));

    /**
     * Spring decoder that owns the incoming buffers and enforces the document limit.
     */
    private final BiFunctionX<ReactiveHttpInputMessage, Map<String, Object>, Mono<byte[]>> body;

    /**
     * Application JSON provider.
     */
    private final JsonProvider provider;

    /**
     * Allowed target types for this application.
     */
    private final JsonReadOptions options;

    /**
     * Whether to replace submitted identity fields with the resolved subject.
     */
    private final boolean bind;

    /**
     * Configures the reader for single request bodies.
     *
     * @param provider application JSON provider
     * @param options  JSON read policy
     * @param limit    maximum document size in bytes
     * @param bind     whether request identity binding is enabled
     */
    public ReactiveJsonReader(JsonProvider provider, JsonReadOptions options, int limit, boolean bind) {
        this.provider = provider;
        this.options = options;
        this.bind = bind;
        this.body = bodyReader(limit);
    }

    /**
     * Creates a bounded reader shared by request context extraction and typed JSON binding.
     *
     * @param limit maximum document size in bytes
     * @return reader of the original document bytes with the supplied codec hints
     */
    public static BiFunctionX<ReactiveHttpInputMessage, Map<String, Object>, Mono<byte[]>> bodyReader(int limit) {
        var decoder = new ByteArrayDecoder();
        decoder.setMaxInMemorySize(limit);
        return (input, hints) -> decoder.decodeToMono(
                input.getBody(),
                ResolvableType.forClass(byte[].class),
                input.getHeaders().getContentType(),
                hints).onErrorMap(DataBufferLimitException.class, error -> RouteFailure.contentTooLarge(error));
    }

    /**
     * Lists the media types accepted by this reader.
     *
     * @return supported JSON types
     */
    @Override
    public List<MediaType> getReadableMediaTypes() {
        return TYPES;
    }

    /**
     * Leaves raw request bytes, text and multi-value streams to WebFlux.
     *
     * @param type  requested element type
     * @param media request content type
     * @return whether to deserialize a single document
     */
    @Override
    public boolean canRead(ResolvableType type, MediaType media) {
        if (media == null || !isJson(media.toString())) {
            return false;
        }
        if (type.getSource() instanceof MethodParameter parameter) {
            var adapter = ReactiveAdapterRegistry.getSharedInstance().getAdapter(parameter.getParameterType());
            if (adapter != null && adapter.isMultiValue()) {
                return false;
            }
        }
        return RequestBinding.jsonValue(type.resolve());
    }

    /**
     * Reads the single document as a sequence of at most one value.
     *
     * @param type  target type
     * @param input incoming HTTP message
     * @param hints codec hints
     * @return decoded value when present
     */
    @Override
    public Flux<Object> read(ResolvableType type, ReactiveHttpInputMessage input, Map<String, Object> hints) {
        return readMono(type, input, hints).flux();
    }

    /**
     * Decodes a document and applies the trusted identity before controller validation.
     *
     * @param type  target type including generic parameters
     * @param input incoming HTTP message
     * @param hints codec hints
     * @return the decoded request or an empty publisher for an absent body
     */
    @Override
    public Mono<Object> readMono(ResolvableType type, ReactiveHttpInputMessage input, Map<String, Object> hints) {
        return Mono.deferContextual(context -> body.apply(input, hints).mapNotNull(bytes -> {
            if (bytes.length == 0) {
                return null;
            }
            boolean implicit = Boolean.TRUE.equals(hints.get(IMPLICIT_ARGUMENT));
            Object target;
            try {
                target = provider.read(bytes, type.getType(), options);
                if (implicit && target == null) {
                    throw new IllegalArgumentException("A JSON object is required");
                }
            } catch (RuntimeException error) {
                throw RouteFailure.badRequest(error);
            }
            if (bind && !implicit) {
                ContextState state = context.getOrDefault(ContextState.class, ContextState.empty());
                RequestBinding.bindAuthorize(target, state.getAuthorize());
            }
            return target;
        }));
    }

}
