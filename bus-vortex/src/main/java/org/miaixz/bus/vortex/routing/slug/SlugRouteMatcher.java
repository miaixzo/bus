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
package org.miaixz.bus.vortex.routing.slug;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.http.HttpMethod;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.core.xyz.UrlKit;
import org.miaixz.bus.cortex.Assets;
import org.miaixz.bus.cortex.Keying;
import org.miaixz.bus.cortex.Type;
import org.miaixz.bus.extra.json.JsonValue;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Egress;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.registry.AssetsRegistry;

/**
 * Matches public slug requests to one registry asset and target template.
 *
 * @author Kimi Liu
 */
public class SlugRouteMatcher {

    /**
     * Passes the qualified route to the identity guard and executor through request-local state.
     */
    public static final String MATCH_ATTRIBUTE = SlugRouteMatcher.class.getName() + ".match";

    /**
     * Runtime registry used to resolve slug forwarding assets.
     */
    private final AssetsRegistry registry;

    /**
     * Registry method that identifies public slug forwarding assets.
     */
    private final String slugMethod;

    /**
     * Creates a public slug route matcher.
     *
     * @param registry   runtime asset registry
     * @param slugMethod registry method for slug forwarding assets
     */
    public SlugRouteMatcher(AssetsRegistry registry, String slugMethod) {
        this.registry = registry;
        this.slugMethod = StringKit.isBlank(slugMethod) ? null : slugMethod.trim();
    }

    /**
     * Renders one slug target template by replacing its single placeholder with the matched slug.
     *
     * @param template target template
     * @param slug     matched slug value
     * @return rendered target string
     */
    public static String render(String template, String slug) {
        String placeholder = placeholder(template);
        if (placeholder == null) {
            return template;
        }
        return template.replace(placeholder, StringKit.toStringOrEmpty(slug));
    }

    /**
     * Resolves the operation before the deployment prefix is applied, for identity checks and forwarding.
     *
     * @param match qualified slug route
     * @param path  original request path
     * @return rendered operation URI
     */
    public static URI operation(SlugRouteMatcher.Match match, String path) {
        String rendered = SlugRouteMatcher.render(match.template(), match.slug());
        URI template = UrlKit.toURI(rendered);
        String operation = joinPath(stripQueryAndFragment(rendered), remaining(path, match));
        if (template.getRawQuery() != null) {
            operation += Symbol.QUESTION_MARK + template.getRawQuery();
        }
        return URI.create(operation);
    }

    /**
     * Joins two path fragments without duplicating or losing the separator.
     *
     * @param base base path or URL
     * @param path child path
     * @return joined path
     */
    static String joinPath(String base, String path) {
        if (StringKit.isBlank(path)) {
            return base;
        }
        boolean baseEnds = base.endsWith(Symbol.SLASH);
        boolean pathStarts = path.startsWith(Symbol.SLASH);
        if (baseEnds && pathStarts) {
            return base + path.substring(1);
        }
        if (!baseEnds && !pathStarts) {
            return base + Symbol.SLASH + path;
        }
        return base + path;
    }

    /**
     * Returns the path suffix after the matched public prefix and slug value.
     *
     * @param path  original request path
     * @param match resolved slug match
     * @return remaining path suffix, or an empty string
     */
    private static String remaining(String path, SlugRouteMatcher.Match match) {
        if (StringKit.isBlank(path) || match == null) {
            return Normal.EMPTY;
        }
        String matched = match.prefix() + Symbol.SLASH + match.slug();
        if (path.length() <= matched.length() || !path.startsWith(matched)) {
            return Normal.EMPTY;
        }
        String remaining = path.substring(matched.length());
        return remaining.startsWith(Symbol.SLASH) ? remaining : Normal.EMPTY;
    }

    /**
     * Removes query and fragment components from a rendered target string.
     *
     * @param value rendered target string
     * @return path portion without query or fragment
     */
    static String stripQueryAndFragment(String value) {
        int queryIndex = value.indexOf(Symbol.C_QUESTION_MARK);
        int fragmentIndex = value.indexOf(Symbol.C_HASH);
        int end = value.length();
        if (queryIndex >= 0) {
            end = Math.min(end, queryIndex);
        }
        if (fragmentIndex >= 0) {
            end = Math.min(end, fragmentIndex);
        }
        return value.substring(0, end);
    }

    /**
     * Finds the single placeholder token in a slug target template.
     *
     * @param template target template
     * @return placeholder token including braces, or {@code null} when the template is invalid
     */
    private static String placeholder(String template) {
        if (StringKit.isBlank(template)) {
            return null;
        }
        int left = template.indexOf(Symbol.C_BRACE_LEFT);
        int right = template.indexOf(Symbol.C_BRACE_RIGHT, left + 1);
        if (left < 0 || right < 0 || right == left + 1) {
            return null;
        }
        if (template.indexOf(Symbol.C_BRACE_LEFT, right + 1) >= 0
                || template.indexOf(Symbol.C_BRACE_RIGHT, right + 1) >= 0) {
            return null;
        }
        return template.substring(left, right + 1);
    }

    /**
     * Matches a WebFlux exchange to one stored public slug route definition.
     *
     * @param exchange current server exchange
     * @return route match, or {@code null} when no slug route matches
     */
    public Match match(ServerWebExchange exchange) {
        return match(exchange, false);
    }

    /**
     * Matches a WebFlux exchange and binds its upstream using the same registry view.
     *
     * @param exchange current server exchange
     * @return route for forwarding, or {@code null} on a miss
     */
    public Match resolve(ServerWebExchange exchange) {
        return match(exchange, true);
    }

    /**
     * Reads the request coordinates for path matching or forwarding.
     *
     * @param exchange current server exchange
     * @param forward  whether a confirmed match needs an upstream
     * @return matched slug route, or {@code null} on a miss
     */
    private Match match(ServerWebExchange exchange, boolean forward) {
        if (slugMethod == null || exchange == null) {
            return null;
        }
        String appId = exchange.getRequest().getQueryParams().getFirst(Args.APP_ID);
        if (StringKit.isBlank(appId)) {
            appId = exchange.getRequest().getHeaders().getFirst(Args.APP_ID);
        }
        return match(
                exchange.getRequest().getPath().value(),
                spec(appId, exchange.getRequest().getMethod().name()),
                forward);
    }

    /**
     * Finds methods that actually own the same public slug path and registry scope.
     *
     * @param exchange request whose current method did not match
     * @return visible alternate methods, empty if the path is unowned or ambiguous
     */
    public Set<HttpMethod> publicMethods(ServerWebExchange exchange) {
        if (slugMethod == null) {
            return Set.of();
        }
        var request = exchange.getRequest();
        String appId = request.getQueryParams().getFirst(Args.APP_ID);
        if (StringKit.isBlank(appId)) {
            appId = request.getHeaders().getFirst(Args.APP_ID);
        }
        return this.registry.publicMethods(
                spec(appId, request.getMethod().name()),
                asset -> match(request.getPath().value(), asset) != null);
    }

    /**
     * Matches a functional server request to one stored public slug route definition.
     *
     * @param request current server request
     * @return route match, or {@code null} when no slug route matches
     */
    public Match match(ServerRequest request) {
        return match(request, false);
    }

    /**
     * Matches a functional server request and binds its upstream using the same registry view.
     *
     * @param request current server request
     * @return route for forwarding, or {@code null} on a miss
     */
    public Match resolve(ServerRequest request) {
        return match(request, true);
    }

    /**
     * Reads the functional request coordinates for path matching or forwarding.
     *
     * @param request current server request
     * @param forward whether a confirmed match needs an upstream
     * @return matched slug route, or {@code null} on a miss
     */
    private Match match(ServerRequest request, boolean forward) {
        if (slugMethod == null || request == null) {
            return null;
        }
        String appId = request.queryParam(Args.APP_ID).orElse(null);
        if (StringKit.isBlank(appId)) {
            appId = request.headers().firstHeader(Args.APP_ID);
        }
        return match(request.path(), spec(appId, request.method().name()), forward);
    }

    /**
     * Confirms the slug path before selection and preserves its routing coordinates when binding an upstream.
     *
     * @param path    request path
     * @param spec    registry lookup key
     * @param forward whether a confirmed match needs an upstream
     * @return matched slug route, or {@code null} on a miss
     * @throws org.springframework.web.server.ResponseStatusException if the matched pool has no eligible upstream
     */
    private Match match(String path, Keying.RegistrySpec spec, boolean forward) {
        if (!forward) {
            AssetsRegistry.RouteMatch route = registry.get(spec);
            return route == null ? null : match(path, route.assets());
        }
        var matchedPath = new AtomicReference<Match>();
        AssetsRegistry.RouteMatch route = registry.resolve(spec, definition -> {
            Match match = match(path, definition);
            matchedPath.set(match);
            return match != null;
        });
        if (route == null) {
            return null;
        }
        Match match = matchedPath.get();
        return new Match(route.assets(), match.prefix(), match.slug(), match.template());
    }

    /**
     * Builds the registry lookup key for one slug request.
     *
     * @param appId  application id from query or header
     * @param method HTTP method name
     * @return registry lookup key
     */
    private Keying.RegistrySpec spec(String appId, String method) {
        Integer verb = null;
        try {
            verb = Http.Method.of(method).verb();
        } catch (IllegalArgumentException e) {
            Logger.warn(false, "Vortex", e, "HTTP method mapping failed: method={}", method);
        }
        return Keying.RegistrySpec.route(null, Type.API, appId, this.slugMethod, Args.DEFAULT_VERSION, verb);
    }

    /**
     * Matches a request path against all route definitions from one asset.
     *
     * @param path   request path
     * @param assets resolved slug asset
     * @return best route match, or {@code null} when no route matches
     */
    private Match match(String path, Assets assets) {
        if (assets == null || !Objects.equals(Type.API.key(), assets.getType())
                || !Family.SLUG.matches(assets.getProtocol())) {
            return null;
        }
        Match best = null;
        boolean ambiguous = false;
        for (Route route : routes(assets)) {
            Match match = match(path, assets, route);
            if (match == null) {
                continue;
            }
            if (best == null || match.prefix().length() > best.prefix().length()) {
                best = match;
                ambiguous = false;
            } else if (match.prefix().length() == best.prefix().length()) {
                ambiguous = true;
            }
        }
        if (ambiguous) {
            Logger.warn(false, "Vortex", "Public slug route is ambiguous: path={}", path);
            return null;
        }
        return best;
    }

    /**
     * Matches one request path against one normalized slug route definition.
     *
     * @param path   request path
     * @param assets resolved slug asset
     * @param route  normalized route definition
     * @return route match, or {@code null} when the path does not match
     */
    private Match match(String path, Assets assets, Route route) {
        if (StringKit.isBlank(path) || route == null) {
            return null;
        }
        String prefix = normalizePrefix(route.prefix());
        String boundary = prefix + Symbol.SLASH;
        if (!path.startsWith(boundary)) {
            return null;
        }
        String tail = path.substring(boundary.length());
        int slash = tail.indexOf(Symbol.SLASH);
        String slug = slash < 0 ? tail : tail.substring(0, slash);
        if (StringKit.isBlank(slug) || slug.contains(Symbol.SLASH) || !slug.matches("[A-Za-z0-9_-]+")) {
            return null;
        }
        return new Match(assets, prefix, slug, route.template());
    }

    /**
     * Resolves all slug route definitions from one asset metadata object.
     *
     * @param assets resolved slug asset
     * @return normalized route definitions
     */
    private List<Route> routes(Assets assets) {
        Metadata metadata = metadata(assets);
        if (metadata == null) {
            return List.of();
        }
        List<Route> resolved = new ArrayList<>();
        JsonValue routeDefinitions = metadata.routes();
        if (routeDefinitions instanceof JsonValue.ArrayValue values) {
            for (JsonValue value : values.values()) {
                Route route = route(value, assets.getUrl());
                if (route != null) {
                    resolved.add(route);
                }
            }
        } else {
            Route route = route(routeDefinitions, assets.getUrl());
            if (route != null) {
                resolved.add(route);
            }
        }
        for (String prefix : prefixes(metadata.prefix())) {
            resolved.add(new Route(prefix, assets.getUrl()));
        }
        for (String prefix : prefixes(metadata.prefixes())) {
            resolved.add(new Route(prefix, assets.getUrl()));
        }
        return resolved.stream().filter(route -> StringKit.isNotBlank(route.prefix()))
                .filter(route -> placeholder(route.template()) != null).toList();
    }

    /**
     * Parses and normalizes slug metadata from an asset.
     *
     * @param assets resolved slug asset
     * @return normalized metadata, or null for a missing or invalid declaration
     */
    private Metadata metadata(Assets assets) {
        if (assets == null) {
            return null;
        }
        try {
            return Egress.configuration(assets.getMetadata(), Metadata.class);
        } catch (RuntimeException e) {
            Logger.warn(false, "Vortex", "Public slug metadata cannot be parsed: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Resolves one route definition from a metadata map.
     *
     * @param value           raw route definition
     * @param defaultTemplate asset URL used when the route does not declare a template
     * @return normalized route definition, or {@code null} when invalid
     */
    private Route route(JsonValue value, String defaultTemplate) {
        if (!(value instanceof JsonValue.ObjectValue object)) {
            return null;
        }
        Definition definition = Egress.configuration(object, Definition.class);
        String prefix = normalizePrefix(text(definition.prefix()));
        if (StringKit.isBlank(prefix)) {
            return null;
        }
        String template = text(definition.template());
        return new Route(prefix, StringKit.isBlank(template) ? defaultTemplate : template);
    }

    /**
     * Resolves route prefixes from either an iterable value or a comma-separated string.
     *
     * @param value raw prefix metadata value
     * @return normalized prefix list
     */
    private List<String> prefixes(JsonValue value) {
        if (value instanceof JsonValue.ArrayValue values) {
            List<String> prefixes = new ArrayList<>();
            for (JsonValue item : values.values()) {
                String prefix = normalizePrefix(text(item));
                if (StringKit.isNotBlank(prefix)) {
                    prefixes.add(prefix);
                }
            }
            return prefixes;
        }
        String text = text(value);
        if (StringKit.isBlank(text)) {
            return List.of();
        }
        List<String> prefixes = new ArrayList<>();
        for (String item : text.split(Symbol.COMMA)) {
            String prefix = normalizePrefix(item);
            if (StringKit.isNotBlank(prefix)) {
                prefixes.add(prefix);
            }
        }
        return prefixes;
    }

    /**
     * Normalizes a public slug prefix to start with one slash and contain no trailing slash.
     *
     * @param prefix raw public prefix
     * @return normalized prefix, or {@code null} when blank
     */
    private String normalizePrefix(String prefix) {
        if (StringKit.isBlank(prefix)) {
            return null;
        }
        String normalized = prefix.trim();
        if (!normalized.startsWith(Symbol.SLASH)) {
            normalized = Symbol.SLASH + normalized;
        }
        while (normalized.length() > 1 && normalized.endsWith(Symbol.SLASH)) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    /**
     * Describes one matched public slug route.
     *
     * @param assets   resolved slug asset
     * @param prefix   matched public prefix
     * @param slug     matched slug value
     * @param template target template from the asset
     * @author Kimi Liu
     */
    public record Match(Assets assets, String prefix, String slug, String template) {

    }

    /**
     * Describes one normalized slug route definition from asset metadata.
     *
     * @param prefix   public prefix to match
     * @param template target template to render
     * @author Kimi Liu
     */
    private record Route(String prefix, String template) {

    }

    /**
     * Reads only string-valued short-link paths.
     *
     * @param value declared path
     * @return path text, or null for an invalid representation
     */
    private static String text(JsonValue value) {
        return value instanceof JsonValue.StringValue text ? text.value() : null;
    }

    /**
     * Accepts the existing route object or list and the single or multiple prefix declarations.
     *
     * @param routes   declared route object or list
     * @param prefix   single prefix or its historical list form
     * @param prefixes additional prefixes
     */
    private record Metadata(JsonValue routes, JsonValue prefix, JsonValue prefixes) {
    }

    /**
     * Declares the prefix and optional target template for a short link.
     *
     * @param prefix   public path prefix
     * @param template optional target template
     */
    private record Definition(JsonValue prefix, JsonValue template) {
    }

}
