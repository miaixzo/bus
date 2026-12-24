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
package org.miaixz.bus.vortex.registry;

import java.net.URI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatusCode;
import org.springframework.web.server.ResponseStatusException;

import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.access.AccessRequest.Policy;
import org.miaixz.bus.core.basic.normal.Consts;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.Signing;
import org.miaixz.bus.cortex.Type;
import org.miaixz.bus.cortex.registry.MetadataCodec;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.vortex.Egress;

/**
 * Validates native gRPC route definitions and indexes them by canonical asset key and inbound RPC coordinates.
 * {@link AssetsRegistry} guards index operations with its instance-pool lock so route publication and instance
 * selection share the same boundary.
 *
 * @author Kimi Liu
 */
public final class GrpcRegistry {

    /**
     * Matches a protobuf service name and one exact method name.
     */
    private static final Pattern RPC_PATH = Pattern
            .compile(Symbol.SLASH + "(?:[A-Za-z_]\\w*\\.)*[A-Za-z_]\\w*" + Symbol.SLASH + "[A-Za-z_]\\w*");

    /**
     * Routes keyed by the canonical registry key that owns each entry.
     */
    private final Map<String, Route> routes = new HashMap<>();
    /**
     * Canonical asset keys claiming each hostname and RPC path.
     */
    private final Map<Key, Set<String>> keys = new HashMap<>();

    /**
     * Creates the native route index owned by the assets registry.
     */
    GrpcRegistry() {
        // No initialization required.
    }

    /**
     * Replaces a route and its lookup entry for the given asset key.
     *
     * @param primary canonical asset key
     * @param route   new native gRPC route or {@code null} to remove the old entry
     */
    void put(String primary, Route route) {
        remove(primary);
        if (route != null) {
            routes.put(primary, route);
            keys.computeIfAbsent(route.key(), ignored -> new HashSet<>()).add(primary);
        }
    }

    /**
     * Removes an asset key and its entry in the inbound lookup index.
     *
     * @param primary canonical asset key to remove
     */
    void remove(String primary) {
        Route previous = routes.remove(primary);
        if (previous != null) {
            Set<String> matching = keys.get(previous.key());
            matching.remove(primary);
            if (matching.isEmpty()) {
                keys.remove(previous.key());
            }
        }
    }

    /**
     * Removes all route entries and lookup keys.
     */
    void clear() {
        keys.clear();
        routes.clear();
    }

    /**
     * Resolves a unique route for the supplied inbound coordinates.
     *
     * @param key normalized hostname and exact RPC path
     * @return matched route with its owner key or {@code null} if absent
     * @throws ResponseStatusException if multiple assets claim the coordinates
     */
    Match lookup(Key key) {
        Set<String> matching = keys.get(key);
        if (matching == null) {
            return null;
        }
        if (matching.size() != Normal._1) {
            throw new ResponseStatusException(HttpStatusCode.valueOf(Http.Status.SERVICE_UNAVAILABLE),
                    "Ambiguous gRPC route");
        }
        String primary = matching.iterator().next();
        return new Match(primary, routes.get(primary));
    }

    /**
     * Reads {@code metadata.grpc} and validates the API path, visibility, authorization and origin settings. A private
     * route requires a restricted service caller. A protected route requires an action scope.
     *
     * @param asset gRPC API asset
     * @return validated route or {@code null} when the asset has no gRPC routing metadata
     * @throws IllegalArgumentException if the native route configuration is invalid
     */
    public static Route from(Assets asset) {
        Metadata metadata = Egress.configuration(asset.getMetadata(), Metadata.class);
        if (metadata == null || metadata.grpc() == null) {
            return null;
        }
        if (!(metadata.grpc() instanceof JsonValue.ObjectValue settings)) {
            throw new IllegalArgumentException("gRPC route metadata must be an object");
        }
        Options options = Egress.configuration(settings, Options.class);
        if (!(options.authority() instanceof JsonValue.StringValue host)) {
            throw new IllegalArgumentException("gRPC asset requires metadata.grpc.authority");
        }
        String path = asset.getUrl();
        if (path == null || !RPC_PATH.matcher(path).matches()
                || !Integer.valueOf(Http.Method.POST.verb()).equals(asset.getVerb())
                || !Integer.valueOf(Type.API.key()).equals(asset.getType()) || asset.getId() == null
                || asset.getId().isBlank() || asset.getApp_id() == null || asset.getApp_id().isBlank()) {
            throw new IllegalArgumentException("gRPC asset requires a registered API and an exact POST RPC path");
        }
        Policy policy = Policy.of(asset.getPolicy());
        boolean privateRoute = Consts.FALSE.equals(asset.getVisible());
        if ((!privateRoute && !Consts.TRUE.equals(asset.getVisible())) || policy == null || policy == Policy.CREDENTIAL
                || !Integer.valueOf(Signing.NONE.code()).equals(asset.getSigning())
                || asset.getMock() != null && asset.getMock() != Normal._0) {
            throw new IllegalArgumentException("Invalid gRPC visibility, policy, signing or mock");
        }
        if (policy != Policy.ANONYMOUS
                && (asset.getScope() == null || !asset.getScope().matches("[a-z][a-z0-9._:-]{0,63}"))) {
            throw new IllegalArgumentException("Protected gRPC routes require an action scope");
        }
        var identity = GuardEvaluator.asset(MetadataCodec.serviceIdentity(asset.getMetadata()), true, true);
        if (identity != null && identity.inbound() != null && identity.inbound() != GuardEvaluator.Mode.REQUIRED) {
            throw new IllegalArgumentException("gRPC assets can only require service identity");
        }
        if (policy == Policy.ANONYMOUS && !privateRoute
                || privateRoute && (identity == null || !identity.requiresRestrictedCaller())) {
            throw new IllegalArgumentException("Private gRPC routes require a restricted service caller");
        }
        URI upstream = null;
        if (options.upstream() != null) {
            if (!(options.upstream() instanceof JsonValue.StringValue target)) {
                throw new IllegalArgumentException("gRPC upstream must be an HTTP or HTTPS origin");
            }
            upstream = parseOrigin(target.value());
        }
        return new Route(new Key(authority(host.value()), path), upstream);
    }

    /**
     * Builds a match key for a concrete wire RPC path.
     *
     * @param host request authority
     * @param path unmodified RPC path
     * @return key with a normalized hostname and the exact case-sensitive path
     * @throws IllegalArgumentException if the authority or RPC path is invalid
     */
    public static Key requestKey(String host, String path) {
        if (path == null || !RPC_PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("Invalid gRPC request path");
        }
        return new Key(authority(host), path);
    }

    /**
     * Parses a configured HTTP or HTTPS origin for a gRPC upstream.
     *
     * @param target textual upstream origin
     * @return validated and normalized origin
     * @throws IllegalArgumentException if the input is malformed or is outside the supported origin format
     */
    public static URI parseOrigin(String target) {
        return origin(URI.create(target));
    }

    /**
     * Validates and normalizes a target HTTP/2 origin.
     *
     * @param target requested upstream origin
     * @return origin with a lowercase scheme and host, an optional explicit port and no path
     * @throws IllegalArgumentException if the URI contains unsupported components
     */
    public static URI origin(URI target) {
        boolean https = Protocol.HTTPS.name.equalsIgnoreCase(target.getScheme());
        if ((!https && !Protocol.HTTP.name.equalsIgnoreCase(target.getScheme())) || target.getHost() == null
                || target.getRawUserInfo() != null || target.getRawQuery() != null || target.getRawFragment() != null
                || target.getPort() == Normal._0 || target.getPort() > Normal._65535
                || target.getRawAuthority().endsWith(Symbol.COLON)
                || !(target.getRawPath().isEmpty() || Symbol.SLASH.equals(target.getRawPath()))) {
            throw new IllegalArgumentException("gRPC upstream must be an HTTP or HTTPS origin");
        }
        String prefix = https ? Protocol.HTTPS_PREFIX : Protocol.HTTP_PREFIX;
        return URI.create(
                prefix + target.getHost().toLowerCase(Locale.ROOT)
                        + (target.getPort() == Normal.__1 ? Normal.EMPTY : Symbol.COLON + target.getPort()));
    }

    /**
     * Extracts the normalized hostname used for inbound route matching.
     *
     * @param host incoming or configured authority
     * @return lowercase hostname without a port
     * @throws IllegalArgumentException if the authority is malformed
     */
    private static String authority(String host) {
        if (host == null || host.contains(Symbol.SLASH) || host.endsWith(Symbol.COLON)) {
            throw new IllegalArgumentException("Invalid gRPC authority");
        }
        return origin(URI.create(Protocol.HTTP_PREFIX + host)).getHost().toLowerCase(Locale.ROOT);
    }

    /**
     * Describes the exact routing coordinates and optional fixed origin for a native gRPC asset.
     *
     * @param key      inbound routing coordinates
     * @param upstream fixed target origin, or {@code null} to use the shared application instance selector
     */
    public record Route(Key key, URI upstream) {

    }

    /**
     * Identifies the route for one named RPC within an inbound hostname.
     *
     * @param authority normalized hostname without the inbound port
     * @param path      exact, case-sensitive gRPC method path
     */
    public record Key(String authority, String path) {

    }

    /**
     * Associates an exact gRPC match with its canonical asset key.
     *
     * @param primary canonical key used to look up the backing asset
     * @param route   matched gRPC route
     */
    record Match(String primary, Route route) {

    }

    /**
     * Route metadata containing the native gRPC configuration.
     *
     * @param grpc native route configuration, preserving a malformed value for validation
     */
    private record Metadata(JsonValue grpc) {
    }

    /**
     * gRPC authority and origin declarations. The binder preserves their JSON types for strict validation.
     *
     * @param authority published wire authority
     * @param upstream  optional fixed origin
     */
    private record Options(JsonValue authority, JsonValue upstream) {
    }

}
