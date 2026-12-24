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
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.web.server.ServerWebExchange;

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
     * Pre-built ordered strategy chains keyed by family.
     */
    private final Map<Family, List<Strategy>> chains;

    /**
     * Pre-built dynamic strategy chains keyed by protocol.
     */
    private final Map<Integer, List<Strategy>> dynamicChains;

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
        List<Strategy> ordered = new ArrayList<>(chain);
        ordered.sort(AnnotationAwareOrderComparator.INSTANCE);
        Map<Family, List<Strategy>> families = new EnumMap<>(Family.class);
        for (Family family : Family.values()) {
            List<Strategy> selected = ordered.stream().filter(strategy -> includes(family, strategy)).toList();
            if (selected.stream().noneMatch(strategy -> strategy.supports(family))) {
                continue;
            }
            if (defaultQualifier != null && defaultQualifier.supports(family)) {
                selected = selectQualifier(selected, family, defaultQualifier);
            }
            if (!complete(selected, family)) {
                if (family == Family.SDC) {
                    continue;
                }
                throw new IllegalStateException("Missing required gateway stages for " + family);
            }
            families.put(family, selected);
            Logger.info(
                    false,
                    "Vortex",
                    "Strategy chain built: family={}, strategies={}",
                    family,
                    selected.stream().map(strategy -> strategy.getClass().getSimpleName()).toList());
        }
        this.chains = Collections.unmodifiableMap(families);
        this.dynamicChains = buildDynamicChains(ordered);
    }

    /**
     * Selects a native call first, then a fixed entry point, then a registered dynamic route. A fixed entry with no
     * active chain remains reserved.
     *
     * @param exchange current gateway request
     * @return ordered immutable strategies, or an empty list when no chain handles the request
     */
    public List<Strategy> getStrategiesFor(ServerWebExchange exchange) {
        Family family = GrpcCall.isCandidate(exchange) ? Family.GRPC
                : Family.resolve(exchange.getRequest().getPath().pathWithinApplication().value());
        if (family != null) {
            return chains.getOrDefault(family, List.of());
        }
        for (List<Strategy> chain : dynamicChains.values()) {
            for (Strategy strategy : chain) {
                if (strategy instanceof RequestStrategy request && request.matches(exchange)) {
                    return chain;
                }
            }
        }
        return List.of();
    }

    /**
     * Combines explicit strategy declarations with shared response handling and the existing resource limiter policy.
     *
     * @param family   requested gateway family
     * @param strategy candidate strategy
     * @return whether the strategy belongs to this chain
     */
    private static boolean includes(Family family, Strategy strategy) {
        return strategy.supports(family) || strategy instanceof ResponseStrategy || strategy instanceof LimiterStrategy;
    }

    /**
     * Reports whether the candidate participates in the {@link Family#REST} chain.
     *
     * @param strategy candidate strategy
     * @return whether the chain includes the strategy
     */
    public boolean isRestStrategy(Strategy strategy) {
        return includes(Family.REST, strategy);
    }

    /**
     * Reports whether the candidate participates in the {@link Family#CST} chain.
     *
     * @param strategy candidate strategy
     * @return whether the chain includes the strategy
     */
    public boolean isCstStrategy(Strategy strategy) {
        return includes(Family.CST, strategy);
    }

    /**
     * Reports whether the candidate participates in the {@link Family#MCP} chain.
     *
     * @param strategy candidate strategy
     * @return whether the chain includes the strategy
     */
    public boolean isMcpStrategy(Strategy strategy) {
        return includes(Family.MCP, strategy);
    }

    /**
     * Reports whether the candidate participates in the {@link Family#MQ} chain.
     *
     * @param strategy candidate strategy
     * @return whether the chain includes the strategy
     */
    public boolean isMqStrategy(Strategy strategy) {
        return includes(Family.MQ, strategy);
    }

    /**
     * Reports whether the candidate participates in the {@link Family#GRPC} chain.
     *
     * @param strategy candidate strategy
     * @return whether the chain includes the strategy
     */
    public boolean isGrpcStrategy(Strategy strategy) {
        return includes(Family.GRPC, strategy);
    }

    /**
     * Reports whether the candidate participates in the {@link Family#WS} chain.
     *
     * @param strategy candidate strategy
     * @return whether the chain includes the strategy
     */
    public boolean isWsStrategy(Strategy strategy) {
        return includes(Family.WS, strategy);
    }

    /**
     * Reports whether the candidate participates in the {@link Family#LLM} chain.
     *
     * @param strategy candidate strategy
     * @return whether the chain includes the strategy
     */
    public boolean isLlmStrategy(Strategy strategy) {
        return includes(Family.LLM, strategy);
    }

    /**
     * Checks required stages for an active family. A partial SDC installation must leave its endpoint unavailable.
     *
     * @param chain  selected stages
     * @param family family being assembled
     * @return whether the chain can process requests
     */
    private static boolean complete(List<Strategy> chain, Family family) {
        if (family == Family.GRPC) {
            return chain.stream().anyMatch(GrpcRequestStrategy.class::isInstance)
                    && chain.stream().anyMatch(GrpcVettingStrategy.class::isInstance)
                    && chain.stream().filter(GrpcQualifierStrategy.class::isInstance).count() == 1;
        }
        return chain.stream().anyMatch(RequestStrategy.class::isInstance)
                && chain.stream().filter(QualifierStrategy.class::isInstance).count() == 1
                && (family == Family.LLM || chain.stream().anyMatch(VettingStrategy.class::isInstance))
                && (family != Family.SDC || chain.stream().anyMatch(LimiterStrategy.class::isInstance)
                        && chain.stream().anyMatch(ResponseStrategy.class::isInstance));
    }

    /**
     * Selects one qualifier for a family that supports the shared default.
     *
     * @param chain            strategies selected for the family
     * @param family           family reported when multiple qualifiers claim the chain
     * @param defaultQualifier qualifier used when no override claims the family
     * @return chain with either its override or the default qualifier
     */
    private static List<Strategy> selectQualifier(
            List<Strategy> chain,
            Family family,
            QualifierStrategy defaultQualifier) {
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
     * Reuses validated built-in chains for dynamic requests and preserves the order of custom protocol declarations.
     *
     * @param strategies all stages sorted by execution order
     * @return immutable dynamic chains in matching order
     */
    private Map<Integer, List<Strategy>> buildDynamicChains(List<Strategy> strategies) {
        Map<Integer, List<Strategy>> dynamic = new LinkedHashMap<>();
        for (Strategy strategy : strategies) {
            Integer protocol = strategy.protocol();
            if (!(strategy instanceof RequestStrategy) || protocol == null || Family.SDC.matches(protocol)
                    || dynamic.containsKey(protocol)) {
                continue;
            }
            Family family = Family.of(protocol);
            List<Strategy> selected = family == null
                    ? strategies.stream()
                            .filter(
                                    stage -> protocol.equals(stage.protocol()) || stage instanceof LimiterStrategy
                                            || stage instanceof ResponseStrategy)
                            .toList()
                    : chains.getOrDefault(family, List.of());
            if (family == null && selected.stream().filter(QualifierStrategy.class::isInstance).count() != 1) {
                throw new IllegalStateException("Dynamic route requires exactly one qualifier");
            }
            dynamic.put(protocol, selected);
        }
        return Collections.unmodifiableMap(dynamic);
    }

}
