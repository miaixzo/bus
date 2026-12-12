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
package org.miaixz.bus.vortex.strategy;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.center.function.PredicateX;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.vortex.Family;
import org.miaixz.bus.vortex.Strategy;
import org.miaixz.bus.vortex.magic.GrpcCall;
import org.miaixz.bus.vortex.strategy.qualifier.GrpcQualifierStrategy;
import org.miaixz.bus.vortex.strategy.request.GrpcRequestStrategy;
import org.miaixz.bus.vortex.strategy.vetting.GrpcVettingStrategy;

/**
 * A factory that provides the correct, ordered chain of {@link Strategy} instances for a given request.
 * <p>
 * This class acts as a singleton service. Upon construction, it receives all {@code Strategy} beans from the Spring
 * context. It then pre-calculates and caches different strategy chains (e.g., for REST, MCP) based on their
 * applicability. This pre-calculation ensures that the selection of strategies for each request is highly efficient,
 * avoiding repeated computations.
 *
 * @author Kimi Liu
 */
public class StrategyFactory {

    /**
     * Route specifications in selection order.
     */
    private final List<ChainSpec> chainSpecs;

    /**
     * Pre-built ordered strategy chains keyed by family.
     */
    private final Map<Family, List<Strategy>> chains;

    /**
     * Pre-built dynamic strategy chains keyed by protocol.
     */
    private final Map<Integer, List<Strategy>> dynamicChains;

    /** Ordered native gRPC strategies and the shared limiter and response stages. */
    private final List<Strategy> grpcChain;

    /**
     * Constructs a new {@code StrategyFactory} and pre-calculates the strategy chains.
     *
     * @param chain A list of all available {@link Strategy} beans, injected by the Spring container.
     */
    public StrategyFactory(List<Strategy> chain) {
        this(chain, null);
    }

    /**
     * Builds the strategy chains and supplies the default qualifier to active families that use it.
     *
     * @param chain            available strategies
     * @param defaultQualifier shared qualifier used when an active family has no override, or {@code null}
     */
    public StrategyFactory(List<Strategy> chain, QualifierStrategy defaultQualifier) {
        Logger.info(true, "Vortex", "Strategy chain initialization started: discoveredStrategies={}", chain.size());
        chain = new ArrayList<>(chain);
        chain.sort(AnnotationAwareOrderComparator.INSTANCE);
        Logger.debug(true, "Vortex", "Strategy beans sorted by order: strategies={}", getStrategyNames(chain));

        List<Strategy> sdcStrategies = chain.stream().filter(strategy -> Family.SDC.matches(strategy.protocol()))
                .toList();
        boolean sdcReady = sdcStrategies.stream().anyMatch(RequestStrategy.class::isInstance)
                && sdcStrategies.stream().anyMatch(VettingStrategy.class::isInstance)
                && sdcStrategies.stream().anyMatch(QualifierStrategy.class::isInstance)
                && chain.stream().anyMatch(LimiterStrategy.class::isInstance)
                && chain.stream().anyMatch(ResponseStrategy.class::isInstance);
        this.grpcChain = buildChain(chain, this::isGrpcStrategy);
        validate(this.grpcChain, Family.GRPC, Family.GRPC.name());
        this.chainSpecs = List.of(
                new ChainSpec(Family.REST, this::isRestStrategy),
                new ChainSpec(Family.CST, this::isCstStrategy),
                new ChainSpec(Family.MCP, this::isMcpStrategy),
                new ChainSpec(Family.MQ, this::isMqStrategy),
                new ChainSpec(Family.WS, this::isWsStrategy),
                new ChainSpec(Family.LLM, this::isLlmStrategy),
                new ChainSpec(Family.SDC,
                        strategy -> sdcReady && (sdcStrategies.contains(strategy) || isSharedStrategy(strategy))));

        Map<Family, List<Strategy>> builtChains = new EnumMap<>(Family.class);
        for (ChainSpec spec : this.chainSpecs) {
            List<Strategy> routeChain = buildChain(chain, spec.strategyFilter());
            if (defaultQualifier != null && defaultQualifier.supports(spec.family())
                    && routeChain.stream().anyMatch(strategy -> strategy.supports(spec.family()))) {
                routeChain = selectQualifier(routeChain, spec.family(), defaultQualifier);
            }
            validate(routeChain, spec.family(), spec.family().path());
            builtChains.put(spec.family(), routeChain);
            Logger.info(
                    false,
                    "Vortex",
                    "Strategy chain built: route={}, strategyCount={}, strategies={}",
                    spec.family().path(),
                    routeChain.size(),
                    getStrategyNames(routeChain));
        }
        this.chains = Map.copyOf(builtChains);
        this.dynamicChains = buildDynamicChains(chain);

        StringBuilder routeSummary = new StringBuilder();
        for (ChainSpec spec : this.chainSpecs) {
            if (routeSummary.length() > 0) {
                routeSummary.append(Symbol.COMMA).append(Symbol.SPACE);
            }
            routeSummary.append(spec.family().path()).append(Symbol.EQUAL)
                    .append(this.chains.get(spec.family()).size());
        }
        for (Map.Entry<Integer, List<Strategy>> entry : this.dynamicChains.entrySet()) {
            if (routeSummary.length() > 0) {
                routeSummary.append(Symbol.COMMA).append(Symbol.SPACE);
            }
            routeSummary.append("protocol-").append(entry.getKey()).append(Symbol.EQUAL)
                    .append(entry.getValue().size());
        }
        Logger.info(false, "Vortex", "Strategy chain initialization completed: routes={}", routeSummary);
    }

    /**
     * Selects the pre-built strategy chain for the request.
     * <p>
     * The listener's native gRPC marker selects the gRPC chain. Other requests match a fixed path first and then a
     * dynamic request strategy.
     *
     * @param exchange current server exchange
     * @return ordered strategy chain, or an empty list if the request has no matching route
     */
    public List<Strategy> getStrategiesFor(ServerWebExchange exchange) {
        if (GrpcCall.isCandidate(exchange)) {
            return grpcChain;
        }
        String path = exchange.getRequest().getPath().pathWithinApplication().value();

        final String ipTag = "N/A";

        if (Logger.isDebugEnabled()) {
            Logger.debug(true, "Vortex", "Strategy chain selection started: clientIp={}, path={}", ipTag, path);
        }

        for (ChainSpec spec : this.chainSpecs) {
            if (spec.family().matchesPath(path)) {
                List<Strategy> routeChain = this.chains.get(spec.family());
                Logger.debug(
                        false,
                        "Vortex",
                        "Path matched strategy chain: clientIp={}, route={}, strategyCount={}",
                        ipTag,
                        spec.family().path(),
                        routeChain.size());
                return routeChain;
            }
        }

        List<Strategy> routeChain = dynamicChain(exchange);
        if (!routeChain.isEmpty()) {
            return routeChain;
        }

        Logger.debug(false, "Vortex", "No strategy chain matched: clientIp={}, path={}", ipTag, path);
        return List.of();
    }

    /**
     * Determines if a strategy is applicable to REST/API requests.
     *
     * @param strategy The strategy to check.
     * @return {@code true} when the strategy belongs to the REST/default chain.
     */
    public boolean isRestStrategy(Strategy strategy) {
        return strategy.supports(Family.REST) || isSharedStrategy(strategy);
    }

    /**
     * Determines if a strategy is applicable to CST URL-based requests.
     *
     * @param strategy The strategy to check.
     * @return {@code true} when the strategy belongs to the CST chain.
     */
    public boolean isCstStrategy(Strategy strategy) {
        return strategy.supports(Family.CST) || isSharedStrategy(strategy);
    }

    /**
     * Determines if a strategy is applicable to MCP requests.
     * <p>
     * MCP requests are typically simple, stateless proxies and should bypass most business-logic-heavy strategies to
     * remain lightweight and fast.
     *
     * @param strategy The strategy to check.
     * @return {@code false} if the strategy is one of the business-logic strategies to be skipped for MCP, {@code true}
     *         otherwise.
     */
    public boolean isMcpStrategy(Strategy strategy) {
        return strategy.supports(Family.MCP) || strategy instanceof ResponseStrategy;
    }

    /**
     * Determines if a strategy is applicable to MQ requests.
     *
     * @param strategy The strategy to check.
     * @return {@code true} when the strategy belongs to the MQ chain.
     */
    public boolean isMqStrategy(Strategy strategy) {
        return strategy.supports(Family.MQ) || isSharedStrategy(strategy);
    }

    /**
     * Selects native request, vetting and qualification strategies and the shared limiter and response stages.
     *
     * @param strategy The strategy to check.
     * @return {@code true} when the strategy belongs to the gRPC chain.
     */
    public boolean isGrpcStrategy(Strategy strategy) {
        return strategy.supports(Family.GRPC) || isSharedStrategy(strategy);
    }

    /**
     * Determines if a strategy is applicable to WebSocket requests.
     *
     * @param strategy The strategy to check.
     * @return {@code true} when the strategy belongs to the WebSocket chain.
     */
    public boolean isWsStrategy(Strategy strategy) {
        return strategy.supports(Family.WS) || isSharedStrategy(strategy);
    }

    /**
     * Determines if a strategy is applicable to LLM requests.
     * <p>
     * LLM requests reuse the common qualifier for route-asset resolution and policy-based credential authorization.
     * Protocol-specific request parsing, signature validation, and rate limiting remain outside the lightweight LLM
     * chain.
     *
     * @param strategy The strategy to check.
     * @return {@code false} if the strategy is one of the business-logic strategies to be skipped for LLM, {@code true}
     *         otherwise.
     */
    public boolean isLlmStrategy(Strategy strategy) {
        return strategy.supports(Family.LLM) || strategy instanceof ResponseStrategy;
    }

    /**
     * Requires the stages that make a configured chain safe to invoke. Applications may omit an entire protocol.
     *
     * @param chain  strategies selected for the family
     * @param family gateway family
     * @param route  route label for startup diagnostics
     */
    private static void validate(List<Strategy> chain, Family family, String route) {
        if (chain.stream().noneMatch(strategy -> strategy.supports(family))) {
            return;
        }
        boolean grpc = family == Family.GRPC;
        if (chain.stream().noneMatch(grpc ? GrpcRequestStrategy.class::isInstance : RequestStrategy.class::isInstance)
                || chain.stream()
                        .noneMatch(grpc ? GrpcQualifierStrategy.class::isInstance : QualifierStrategy.class::isInstance)
                || (family != Family.LLM && chain.stream()
                        .noneMatch(grpc ? GrpcVettingStrategy.class::isInstance : VettingStrategy.class::isInstance))) {
            throw new IllegalStateException("Missing required gateway stages for " + route);
        }
    }

    /**
     * Builds one immutable ordered chain from the sorted strategy list.
     *
     * @param strategies sorted strategy list
     * @param filter     route-specific strategy filter
     * @return immutable route chain
     */
    private List<Strategy> buildChain(List<Strategy> strategies, PredicateX<Strategy> filter) {
        return strategies.stream().filter(filter).collect(Collectors.toUnmodifiableList());
    }

    /**
     * Selects one qualifier for a family that supports the shared default.
     *
     * @param chain            strategies selected for the family
     * @param family           family reported when multiple qualifiers claim the chain
     * @param defaultQualifier qualifier used when no override claims the family
     * @return chain with either its override or the default qualifier
     */
    private List<Strategy> selectQualifier(List<Strategy> chain, Family family, QualifierStrategy defaultQualifier) {
        List<Strategy> overrides = chain.stream().filter(QualifierStrategy.class::isInstance)
                .filter(strategy -> strategy != defaultQualifier).toList();
        if (overrides.size() > 1) {
            List<String> names = overrides.stream().map(strategy -> strategy.getClass().getName()).toList();
            throw new IllegalStateException("Multiple qualifier strategies for " + family + ": " + names);
        }
        if (!overrides.isEmpty()) {
            return chain.stream().filter(strategy -> strategy != defaultQualifier).toList();
        }
        if (chain.stream().filter(strategy -> strategy == defaultQualifier).count() == 1) {
            return chain;
        }
        List<Strategy> completed = new ArrayList<>(chain);
        completed.removeIf(strategy -> strategy == defaultQualifier);
        completed.add(defaultQualifier);
        completed.sort(AnnotationAwareOrderComparator.INSTANCE);
        return List.copyOf(completed);
    }

    /**
     * Groups dynamic strategies by their declared protocol and adds the shared limiter and response stages.
     *
     * @param strategies sorted strategy list
     * @return immutable dynamic chains keyed by protocol
     */
    private Map<Integer, List<Strategy>> buildDynamicChains(List<Strategy> strategies) {
        Map<Integer, List<Strategy>> builtChains = new LinkedHashMap<>();
        for (Strategy strategy : strategies) {
            Integer protocol = strategy.protocol();
            if (protocol == null || Family.SDC.matches(protocol)) {
                continue;
            }
            builtChains.computeIfAbsent(protocol, key -> new ArrayList<>()).add(strategy);
        }

        List<Strategy> shared = strategies.stream().filter(this::isSharedStrategy).toList();
        Map<Integer, List<Strategy>> immutableChains = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<Strategy>> entry : builtChains.entrySet()) {
            List<Strategy> routeChain = new ArrayList<>(entry.getValue());
            for (Strategy strategy : shared) {
                if (!routeChain.contains(strategy)) {
                    routeChain.add(strategy);
                }
            }
            immutableChains.put(entry.getKey(), List.copyOf(routeChain));
            Logger.info(
                    false,
                    "Vortex",
                    "Strategy chain built: route=protocol-{}, strategyCount={}, strategies={}",
                    entry.getKey(),
                    routeChain.size(),
                    getStrategyNames(routeChain));
        }
        return Map.copyOf(immutableChains);
    }

    /**
     * Returns whether a strategy is shared by protocol chains.
     *
     * @param strategy candidate strategy
     * @return {@code true} when the strategy is shared
     */
    private boolean isSharedStrategy(Strategy strategy) {
        return strategy instanceof LimiterStrategy || strategy instanceof ResponseStrategy;
    }

    /**
     * Resolves one dynamic strategy chain for the current request.
     *
     * @param exchange current server exchange
     * @return matched chain, or an empty list
     */
    private List<Strategy> dynamicChain(ServerWebExchange exchange) {
        final String ipTag = "N/A";
        for (Map.Entry<Integer, List<Strategy>> entry : this.dynamicChains.entrySet()) {
            List<Strategy> routeChain = entry.getValue();
            boolean matched = routeChain.stream()
                    .anyMatch(strategy -> strategy instanceof RequestStrategy request && request.matches(exchange));
            if (!matched) {
                continue;
            }
            Logger.debug(
                    false,
                    "Vortex",
                    "Path matched strategy chain: clientIp={}, route=protocol-{}, strategyCount={}",
                    ipTag,
                    entry.getKey(),
                    routeChain.size());
            return routeChain;
        }
        return List.of();
    }

    /**
     * Returns a clean list of class names for logging.
     *
     * @param strategies The list of strategies.
     * @return A comma-separated string of simple class names.
     */
    private String getStrategyNames(List<Strategy> strategies) {
        if (strategies == null || strategies.isEmpty()) {
            return "[]";
        }
        return strategies.stream().map(s -> s.getClass().getSimpleName())
                .collect(Collectors.joining(Symbol.COMMA + Symbol.SPACE));
    }

    /**
     * Defines how one route selects requests and filters strategies.
     *
     * @param family         gateway family used for path selection and chain validation
     * @param strategyFilter strategy filter for the route chain
     * @author Kimi Liu
     */
    private record ChainSpec(Family family, PredicateX<Strategy> strategyFilter) {

    }

}
