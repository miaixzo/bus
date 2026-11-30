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
package org.miaixz.bus.cortex.registry;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.lang.exception.NotFoundException;
import org.miaixz.bus.core.xyz.ResourceKit;
import org.miaixz.bus.cortex.setting.secret.SealingSecretCodec;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.extra.json.JsonValue.ObjectValue;

/**
 * An immutable application registration manifest containing an application identity and its registration definitions.
 *
 * @param app_id   application code
 * @param routes   route definitions in declaration order
 * @param configs  configuration definitions in declaration order
 * @param instance instance template, which may be empty
 */
public record RegistryManifest(String app_id, List<ObjectValue> routes, List<ObjectValue> configs,
        ObjectValue instance) {

    /**
     * Environment variable used by deployments that resolve the application code at runtime.
     */
    private static final String SERVICE_NAME = "SERVICE_NAME";

    /**
     * Manifest placeholder for the deployment's service name.
     */
    private static final String SERVICE_NAME_PLACEHOLDER = "${SERVICE_NAME}";

    /**
     * Maximum size of a complete manifest in bytes.
     */
    private static final int MAXIMUM_BYTES = 256 * 1024;

    /**
     * Maximum number of nested JSON object and array levels.
     */
    private static final int MAXIMUM_DEPTH = 32;

    /**
     * Creates a manifest with immutable copies of its definition lists.
     *
     * @param app_id   application code
     * @param routes   route definitions
     * @param configs  configuration definitions
     * @param instance instance template, which may be empty
     * @throws NullPointerException     if a section or definition entry is {@code null}
     * @throws IllegalArgumentException if the application code is invalid
     */
    public RegistryManifest {
        if (!SealingSecretCodec.validCoordinate(app_id)) {
            throw new IllegalArgumentException("Registry manifest application code is invalid");
        }
        routes = List.copyOf(routes);
        configs = List.copyOf(configs);
        Objects.requireNonNull(instance, "Instance template is required");
    }

    /**
     * Reads one UTF-8 registration manifest from a resource path and closes the stream. The manifest declares
     * {@code app_id} and an {@code instance} object. The literal placeholder {@code ${SERVICE_NAME}} resolves from the
     * process environment. The optional {@code routes} and {@code configs} arrays default to empty. Duplicate keys,
     * documents larger than 256 KiB and nesting deeper than 32 levels are rejected.
     *
     * @param path classpath resource or absolute local file path
     * @return immutable manifest preserving definition order and values
     * @throws IOException if the input cannot be read or the manifest is invalid
     */
    public static RegistryManifest read(String path) throws IOException {
        if (path == null || path.isBlank()) {
            throw new IOException("Registry manifest path is required");
        }
        try (var input = ResourceKit.getStream(path)) {
            return parse(input);
        } catch (InternalException | NotFoundException failure) {
            throw new IOException("Could not open registry manifest", failure);
        }
    }

    /**
     * Parses one bounded registration resource.
     *
     * @param input open resource stream
     * @return validated manifest
     * @throws IOException if the document is invalid or unreadable
     */
    private static RegistryManifest parse(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(MAXIMUM_BYTES + 1);
        if (bytes.length > MAXIMUM_BYTES) {
            throw new IOException("Registry manifest exceeds " + MAXIMUM_BYTES + " bytes");
        }
        JsonValue document;
        try {
            document = JsonKit.readValue(bytes, MAXIMUM_DEPTH, true);
        } catch (InternalException failure) {
            throw new IOException("Invalid registry manifest JSON", failure);
        }
        if (!(document instanceof ObjectValue root)) {
            throw new IOException("Registry manifest must be a JSON object");
        }
        var fields = root.values();
        if (!(fields.get("app_id") instanceof JsonValue.StringValue code)) {
            throw new IOException("Registry manifest app_id must be a string");
        }
        String appId = SERVICE_NAME_PLACEHOLDER.equals(code.value()) ? System.getenv(SERVICE_NAME) : code.value();
        if (!SealingSecretCodec.validCoordinate(appId)) {
            throw new IOException("Registry manifest app_id is invalid or unresolved");
        }
        var routes = definitions(fields.get("routes"), "routes");
        var configs = definitions(fields.get("configs"), "configs");
        var instance = fields.get("instance");
        if (instance instanceof ObjectValue template) {
            return new RegistryManifest(appId, routes, configs, template);
        }
        throw new IOException("Registry manifest instance must be an object");
    }

    /**
     * Reads a definition array while retaining its original JSON objects.
     *
     * @param value manifest field value
     * @param field manifest field name used in errors
     * @return ordered definition objects or an empty list when the section is absent
     * @throws IOException if the field is present and contains an invalid definition
     */
    private static List<ObjectValue> definitions(JsonValue value, String field) throws IOException {
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof JsonValue.ArrayValue array)) {
            throw new IOException("Registry manifest " + field + " must be an array");
        }
        var definitions = new ArrayList<ObjectValue>(array.values().size());
        for (JsonValue entry : array.values()) {
            if (!(entry instanceof ObjectValue definition)) {
                throw new IOException("Registry manifest " + field + " entries must be objects");
            }
            definitions.add(definition);
        }
        return definitions;
    }

}
