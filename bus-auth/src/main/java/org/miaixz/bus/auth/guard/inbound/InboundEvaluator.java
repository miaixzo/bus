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
package org.miaixz.bus.auth.guard.inbound;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.miaixz.bus.auth.FabricX;
import org.miaixz.bus.auth.guard.AudienceValidator;
import org.miaixz.bus.auth.guard.CallerValidator;
import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.GuardEvaluator.Asset;
import org.miaixz.bus.auth.guard.GuardEvaluator.Mode;
import org.miaixz.bus.auth.guard.GuardEvaluator.Rule;
import org.miaixz.bus.auth.guard.GuardEvaluator.Verified;
import org.miaixz.bus.auth.guard.IssuerValidator;
import org.miaixz.bus.auth.guard.TimeGuard;
import org.miaixz.bus.auth.guard.inbound.InboundDecision.Status;
import org.miaixz.bus.auth.guard.token.ServiceKeyProvider;
import org.miaixz.bus.auth.guard.token.ServiceTokenIssuer;
import org.miaixz.bus.auth.guard.token.ServiceTokenProvider;
import org.miaixz.bus.auth.guard.token.ServiceTokenVerifier;
import org.miaixz.bus.auth.shared.jose.JwaAlgorithm;
import org.miaixz.bus.auth.shared.jwt.JWT;
import org.miaixz.bus.auth.shared.jwt.JwtClaims;
import org.miaixz.bus.auth.shared.jwt.JwtValidator;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Selects the effective ingress policy and verifies the service identity for the current hop.
 *
 * @author Kimi Liu
 */
public final class InboundEvaluator {

    /**
     * Ingress policy for the local service.
     */
    private final InboundPolicy policy;

    /**
     * Supplies trusted verification candidates.
     */
    private final ServiceKeyProvider keys;

    /**
     * Performs cryptographic token operations using evaluator-selected keys and claims.
     */
    private final ServiceTokenProvider tokens;

    /**
     * Enforces the standard JWT claims for inbound callers.
     */
    private final JwtValidator claims;

    /**
     * Creates an inbound evaluator with the supplied policy and token providers.
     *
     * @param policy configured ingress policy
     * @param keys   trusted verification key source
     * @param tokens cryptographic service token provider
     */
    public InboundEvaluator(InboundPolicy policy, ServiceKeyProvider keys, ServiceTokenProvider tokens) {
        this.policy = Objects.requireNonNull(policy);
        this.keys = Objects.requireNonNull(keys);
        this.tokens = Objects.requireNonNull(tokens);
        this.claims = new JwtValidator(new IssuerValidator(), new AudienceValidator(),
                new TimeGuard(FabricX.clock(), policy.skew()));
    }

    /**
     * Reports whether the effective ingress policy enables service token verification.
     *
     * @return whether inbound verification is enabled
     */
    public boolean enabled() {
        return policy.enabled();
    }

    /**
     * Checks whether any configured path rule requires service token verification.
     *
     * @return whether any inbound rule uses {@link Mode#REQUIRED}
     */
    public boolean hasRequiredRules() {
        return policy.rules().stream().anyMatch(rule -> rule.mode() == Mode.REQUIRED);
    }

    /**
     * Determines the path-level inbound requirement without looking at any credential.
     *
     * @param path  context-relative ingress path
     * @param fixed fixed route requirement, or null for configurable paths
     * @return path-level requirement before applying asset restrictions
     */
    public Mode mode(String path, Mode fixed) {
        return inboundMode(fixed, null, Rule.match(policy.rules(), null, null, path));
    }

    /**
     * Combines the fixed boundary, the selected deployment rule and the asset restriction.
     *
     * @param fixed     fixed route requirement
     * @param assetMode resolved asset mode
     * @param rule      effective path rule
     * @return inbound verification requirement
     */
    private static Mode inboundMode(Mode fixed, Mode assetMode, Rule rule) {
        Mode pathMode = rule == null ? Mode.OFF : rule.mode();
        if (fixed == Mode.REQUIRED || assetMode == Mode.REQUIRED || pathMode == Mode.REQUIRED)
            return Mode.REQUIRED;
        if (fixed == Mode.OPTIONAL || assetMode == Mode.OPTIONAL || pathMode == Mode.OPTIONAL)
            return Mode.OPTIONAL;
        return Mode.OFF;
    }

    /**
     * Evaluates configured inbound caller identity before business authorization.
     *
     * @param path   effective context-relative route path
     * @param tokens every instance of the service identity header
     * @param fixed  fixed route boundary, or null for rule-based selection
     * @param asset  policy from the selected asset, or null
     * @return decision and verified identity, if present
     */
    public InboundDecision evaluate(String path, List<String> tokens, Mode fixed, Asset asset) {
        return evaluate(path, tokens, fixed, asset, null, false, false);
    }

    /**
     * Evaluates inbound service identity using the path rule and the matched asset policy.
     *
     * @param path                  context-relative request path or full RPC path
     * @param tokens                collected service token header values
     * @param fixed                 fixed channel mode, or {@code null} to use the applicable policy
     * @param asset                 service identity policy of the matched asset
     * @param visible               asset visibility ({@code 0} private, {@code 1} public, {@code null} unspecified)
     * @param restrictedCaller      whether the asset must restrict callers explicitly
     * @param separateAssetSubjects whether to check the asset subject allowlist separately after token verification
     * @return inbound decision and verified service identity, if present
     */
    public InboundDecision evaluate(
            String path,
            List<String> tokens,
            Mode fixed,
            Asset asset,
            Integer visible,
            boolean restrictedCaller,
            boolean separateAssetSubjects) {
        if (separateAssetSubjects && tokens.size() > Normal._1) {
            return new InboundDecision(Status.REJECTED, null);
        }
        if (visible != null && visible != Normal._0 && visible != Normal._1) {
            return new InboundDecision(Status.UNAVAILABLE, null);
        }
        Mode assetMode = asset == null ? null : asset.inbound();
        boolean requireCaller = restrictedCaller || GuardEvaluator.isPrivateAsset(visible);
        Rule rule = Rule.match(policy.rules(), null, null, path);
        Mode mode = inboundMode(requireCaller ? Mode.REQUIRED : fixed, assetMode, rule);
        if (mode == Mode.OFF)
            return new InboundDecision(Status.ACCEPTED, null);
        if (!policy.enabled())
            return new InboundDecision(mode == Mode.REQUIRED ? Status.UNAVAILABLE : Status.ACCEPTED, null);
        boolean wildcardSubject = rule != null && rule.codes().contains(Symbol.STAR);
        Set<String> subjects = rule == null || rule.codes().isEmpty() || wildcardSubject ? policy.subjects()
                : rule.codes();
        // A configured subject restriction still applies when its intersection with the asset is empty.
        boolean requireSubjects = !wildcardSubject || !subjects.isEmpty();
        if (!separateAssetSubjects && asset != null && !asset.subjects().isEmpty()) {
            Set<String> assigned = new HashSet<>(asset.subjects());
            if (!subjects.isEmpty())
                assigned.retainAll(subjects);
            subjects = assigned;
        }
        if (subjects.isEmpty() && requireSubjects)
            return new InboundDecision(Status.UNAVAILABLE, null);
        if (tokens.isEmpty() && mode == Mode.OPTIONAL)
            return new InboundDecision(Status.ACCEPTED, null);
        if (tokens.size() != Normal._1)
            return new InboundDecision(Status.REJECTED, null);
        Set<String> origins = rule == null ? Set.of() : rule.origins();
        Instant now = Instant.now();
        String compact = tokens.getFirst();
        try {
            var candidates = keys.keys(now).verification().stream().filter(key -> key.active(now)).toList();
            if (candidates.isEmpty())
                return new InboundDecision(Status.UNAVAILABLE, null);
            for (var candidate : candidates) {
                JWT verified = this.tokens.verify(compact, candidate);
                if (verified != null) {
                    Verified caller = validate(compact, verified, subjects);
                    if (!CallerValidator.matches(caller, Set.of(), origins, !origins.isEmpty())) {
                        return new InboundDecision(Status.REJECTED, null);
                    }
                    if (restrictedCaller && (asset == null || !asset.requiresRestrictedCaller())
                            || separateAssetSubjects && asset != null && !asset.subjects().isEmpty()
                                    && !asset.subjects().contains(caller.subject())) {
                        return new InboundDecision(Status.FORBIDDEN, null);
                    }
                    return new InboundDecision(Status.ACCEPTED, caller);
                }
            }
        } catch (RuntimeException failure) {
            return new InboundDecision(Status.UNAVAILABLE, null);
        }
        return new InboundDecision(Status.REJECTED, null);
    }

    /**
     * Checks the signed transport claims against the effective identity rules.
     *
     * @param compact  exact credential supplied for verification
     * @param verified JWT authenticated by the cryptographic provider
     * @param subjects caller identities configured for this request
     * @return verified service identity or null when the claims are invalid
     */
    private Verified validate(String compact, JWT verified, Set<String> subjects) {
        if (!compact.equals(verified.compact()) || !JwaAlgorithm.HS256.name().equals(verified.header().algorithm()))
            return null;
        JwtClaims data = verified.claims();
        String subject = data.subject().orElse(null);
        if (subject == null || subject.isBlank() || !subjects.isEmpty() && !subjects.contains(subject))
            return null;
        try {
            claims.validate(
                    verified,
                    new JwtValidator.Requirements(subject, Set.of(policy.audience()), true, true, true, false,
                            Optional.empty(), Optional.empty(), new JsonValue.ObjectValue(Map.of())));
            String origin = ServiceTokenVerifier.forwardingClaim(data, ServiceTokenIssuer.ORIGIN);
            String asset = ServiceTokenVerifier.forwardingClaim(data, ServiceTokenIssuer.ASSET);
            return asset != null && origin == null ? null : new Verified(subject, policy.audience(), origin, asset);
        } catch (IllegalArgumentException | ValidateException invalid) {
            return null;
        }
    }

    /**
     * Request-local result of collecting the gateway's ingress service header.
     *
     * @param present whether the transport supplied the reserved header
     * @param values  preserved credential values for the identity check
     */
    public record Received(boolean present, List<String> values) {

        /**
         * Copies the values before the adapter changes its HTTP header view.
         *
         * @param present whether the transport supplied the reserved header
         * @param values  credential values to preserve
         */
        public Received {
            values = List.copyOf(values);
        }

        /**
         * Returns a safe description for diagnostics.
         *
         * @return header presence without credential values
         */
        @Override
        public String toString() {
            return "Received[present=" + present + Symbol.BRACKET_RIGHT;
        }

    }

}
