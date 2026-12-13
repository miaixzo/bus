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
package org.miaixz.bus.vortex.strategy.qualifier;

import java.util.LinkedHashSet;
import java.util.Objects;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.Order;
import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.cortex.Keying;
import org.miaixz.bus.cortex.Type;
import org.miaixz.bus.errors.transport.http.RouteFailure;
import org.miaixz.bus.vortex.Args;
import org.miaixz.bus.vortex.Channel;
import org.miaixz.bus.vortex.Context;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Formats;
import org.miaixz.bus.vortex.guard.IdentityGuard;
import org.miaixz.bus.vortex.magic.ErrorCode;
import org.miaixz.bus.vortex.provider.AuthorizeProvider;
import org.miaixz.bus.vortex.registry.AssetsRegistry;
import org.miaixz.bus.vortex.strategy.QualifierStrategy;

import reactor.core.publisher.Mono;

/**
 * Qualifies the SDC route from the in-memory route assets after verifying the service identity.
 *
 * @author Kimi Liu
 */
@org.springframework.core.annotation.Order(Order.THIRD)
public class SdcQualifierStrategy extends QualifierStrategy {

    /**
     * Creates the SDC qualification stage.
     *
     * @param provider shared authorization provider
     * @param registry shared runtime asset registry
     */
    public SdcQualifierStrategy(AuthorizeProvider provider, AssetsRegistry registry) {
        super(provider, registry);
    }

    /**
     * Creates the SDC qualifier with the gateway identity adapter.
     *
     * @param provider   credential validation provider
     * @param registry   runtime asset registry
     * @param identities shared service identity adapter
     */
    public SdcQualifierStrategy(AuthorizeProvider provider, AssetsRegistry registry, IdentityGuard identities) {
        super(provider, registry, identities);
    }

    /**
     * Identifies this stage as part of the SDC strategy chain.
     *
     * @return the SDC route identifier
     */
    @Override
    public Integer protocol() {
        return Family.SDC.code();
    }

    /**
     * Selects the registered SDC endpoint by path and verb. The application in the query identifies the data requested
     * from the registry and must not select the upstream service.
     *
     * @param exchange incoming registry request
     * @param context  parsed request context
     * @return coordinates of the registry operation
     */
    @Override
    protected Keying.RegistrySpec route(ServerWebExchange exchange, Context context) {
        context.setFormat(Formats.get(value(context, Args.FORMAT)));
        context.setChannel(Channel.get(value(context, Args.X_REMOTE_CHANNEL)));
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        Integer verb = context.getHttpMethod() == null ? null : context.getHttpMethod().verb();
        return Keying.RegistrySpec.route(null, Type.API, null, path, version(exchange, context), verb);
    }

    /**
     * Reports the verbs registered for the fixed endpoint after service identity verification. A missing default
     * endpoint indicates that the registry has not published its routes yet.
     *
     * @param exchange authenticated exchange
     * @param route    unmatched registry operation
     * @param legacy   standard route lookup error
     * @return method mismatch, unavailable registry or the ordinary route lookup failure
     */
    @Override
    protected ValidateException routeMiss(ServerWebExchange exchange, Keying.RegistrySpec route, Errors legacy) {
        if (!Family.SDC.path().equals(route.methodPart()) || !Args.DEFAULT_VERSION.equals(route.versionPart())) {
            return super.routeMiss(exchange, route, legacy);
        }
        var allowed = new LinkedHashSet<HttpMethod>();
        for (Http.Method method : Http.Method.values()) {
            if (method == Http.Method.ALL || method == Http.Method.NONE || method == Http.Method.BEFORE
                    || method == Http.Method.AFTER || Objects.equals(method.verb(), route.verbPart())) {
                continue;
            }
            var asset = registry.get(Type.API, route.methodPart(), route.versionPart(), method.verb());
            if (asset != null && Family.SDC.matches(asset.getProtocol())
                    && route.methodPart().equals(asset.getMethod())) {
                allowed.add(HttpMethod.valueOf(method.value()));
            }
        }
        if (allowed.isEmpty()) {
            return new RouteFailure(ErrorCode._503, HttpStatus.SERVICE_UNAVAILABLE, HttpHeaders.EMPTY);
        }
        var headers = new HttpHeaders();
        headers.setAllow(allowed);
        return new RouteFailure(legacy, HttpStatus.METHOD_NOT_ALLOWED, headers);
    }

    /**
     * Resolves the SDC route version and supplies the shared default when absent.
     *
     * @param exchange current web exchange
     * @param context  current request context
     * @return resolved route version
     */
    @Override
    protected String version(ServerWebExchange exchange, Context context) {
        String version = value(context, Args.VERSION);
        return version == null || version.isBlank() ? Args.DEFAULT_VERSION : version;
    }

    /**
     * Completes authorization for a request whose service identity was verified during route qualification.
     *
     * @param context qualified SDC context
     * @return completion of the credential stage
     */
    @Override
    protected Mono<Void> authorize(Context context) {
        return Mono.empty();
    }

}
