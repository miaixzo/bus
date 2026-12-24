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
package org.miaixz.bus.starter.auth;

import java.net.URI;
import java.time.Duration;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import lombok.Getter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.convert.ApplicationConversionService;

import org.miaixz.bus.auth.guard.GuardConfig;
import org.miaixz.bus.auth.guard.GuardEvaluator;
import org.miaixz.bus.auth.guard.GuardEvaluator.Mode;
import org.miaixz.bus.auth.source.vendor.Vendor;
import org.miaixz.bus.auth.source.vendor.VendorLocator;
import org.miaixz.bus.cache.Options;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.spring.bean.EnvironmentResolver;
import org.miaixz.bus.starter.GeniusBuilder;

/**
 * Binds the root settings of the Spring Boot authentication integration.
 * <p>
 * Vendor clients use the direct {@code bus.auth.<vendor>} layout. {@link Clients} binds those entries dynamically from
 * the Vendor identifiers registered in bus-auth, so this class does not duplicate the platform catalog. Optional
 * {@code bus.auth.jwt} settings bind one reusable shared JWT service. {@code bus.auth.guard} defines the service token
 * policy independently of the JWT service.
 * </p>
 *
 * @author Kimi Liu
 */
@Getter
@ConfigurationProperties(prefix = GeniusBuilder.AUTH)
public class AuthProperties {

    /**
     * Whether the complete authentication integration is enabled.
     */
    private final boolean enabled;

    /**
     * Optional authentication-specific atomic cache backend settings.
     */
    @NestedConfigurationProperty
    private final Options cache;

    /**
     * Optional shared JWT service settings.
     */
    @NestedConfigurationProperty
    private final Jwt jwt;

    /**
     * Service identity configuration used by the Auth Guard.
     */
    @NestedConfigurationProperty
    private final GuardConfig guard;

    /**
     * Effective authentication capability after translating legacy settings.
     */
    private final boolean guardAvailable;

    /**
     * Effective filter and dedicated gateway client settings.
     */
    private final Transport transport;

    /**
     * Limits the transition notice to one per application class loader.
     */
    private static final AtomicBoolean NOTIFIED = new AtomicBoolean();

    /**
     * Creates immutable root authentication settings.
     *
     * @param enabled whether the complete authentication integration is enabled
     * @param cache   optional authentication-specific atomic cache backend settings
     * @param jwt     optional shared JWT service settings
     * @param guard   optional request and service identity settings from {@code bus.auth.guard}
     */
    @ConstructorBinding
    public AuthProperties(@DefaultValue(Normal.TRUE) boolean enabled, Options cache, Jwt jwt, Guard guard) {
        this.enabled = enabled;
        this.cache = cache;
        this.jwt = jwt;
        boolean legacy = guard != null && guard.legacy();
        this.guardAvailable = enabled || legacy;
        this.guard = guard == null ? new GuardConfig() : guard.config();
        this.transport = guard == null ? new Transport(false, new Gateway(null, null, null), null, false)
                : guard.transport(this.guard, legacy);
        if (!guardAvailable
                && (this.guard.inboundEnabled() || this.guard.outboundEnabled() || transport.identitySource() != null
                        || this.guard.getInbound().rules().stream().anyMatch(rule -> rule.mode() == Mode.REQUIRED)
                        || this.guard.getOutbound().rules().stream().anyMatch(rule -> rule.mode() == Mode.REQUIRED))) {
            throw new IllegalArgumentException("Disabled authentication conflicts with required service identity");
        }
        if (legacy && NOTIFIED.compareAndSet(false, true)) {
            Logger.warn(
                    false,
                    "Starter",
                    "Legacy bus.auth.guard properties are deprecated. Service protection and gateway authentication remain independent of bus.auth.enabled.");
        }
    }

    /**
     * Creates root authentication settings with the default service identity configuration.
     *
     * @param enabled whether the complete authentication integration is enabled
     * @param cache   optional authentication-specific atomic cache backend settings
     * @param jwt     optional shared JWT service settings
     */
    public AuthProperties(boolean enabled, Options cache, Jwt jwt) {
        this(enabled, cache, jwt, null);
    }

    /**
     * Preserves the source-level constructor used before shared JWT settings were introduced.
     *
     * @param enabled whether the complete authentication integration is enabled
     * @param cache   optional authentication-specific atomic cache backend settings
     */
    public AuthProperties(final boolean enabled, final Options cache) {
        this(enabled, cache, null);
    }

    /**
     * Returns a diagnostic representation without exposing cache credentials.
     *
     * @return safe root authentication setting summary
     */
    @Override
    public String toString() {
        return "AuthProperties[enabled=" + enabled + ", cache=<masked>, jwt=<masked>, guard=<masked>]";
    }

    /**
     * Effective transport decisions with no dependency on the original property layout.
     *
     * @param filterRequested whether to install inbound service validation
     * @param outbound        dedicated gateway client settings
     * @param identitySource  optional direct service authorized to delegate user identity
     * @param gatewayClient   whether the dedicated gateway client is required
     */
    public record Transport(boolean filterRequested, Gateway outbound, String identitySource, boolean gatewayClient) {

        /**
         * Checks the effective service policy, including mandatory rules with no verification capability.
         *
         * @param guard application evaluator
         * @return whether inbound checks must run
         */
        public boolean active(GuardEvaluator guard) {
            boolean active = filterRequested || guard.hasRequiredInboundRules();
            Assert.isTrue(
                    identitySource == null || active && guard.inboundEnabled(),
                    "An identity source requires an active inbound service guard");
            return active;
        }

    }

    /**
     * Binds gateway settings without parsing limits for clients that are not installed or enabled.
     *
     * @param gatewayEndpoint      configured gateway URI
     * @param gatewayTimeout       Fabric request timeout in seconds
     * @param gatewayResponseBytes maximum response size buffered by the reactive client in bytes
     */
    public record Gateway(String gatewayEndpoint, String gatewayTimeout, String gatewayResponseBytes) {

        /**
         * Parses the configured endpoint when a gateway client is created.
         *
         * @return gateway URI for the client's origin checks
         * @throws IllegalArgumentException if the endpoint is malformed
         */
        public URI endpoint() {
            return URI.create(gatewayEndpoint);
        }

        /**
         * Resolves the Fabric connection and read timeout.
         *
         * @return configured timeout or 30 seconds when absent
         */
        public Duration timeout() {
            Long seconds = ApplicationConversionService.getSharedInstance().convert(gatewayTimeout, Long.class);
            return Duration.ofSeconds(seconds == null ? Normal._30 : seconds);
        }

        /**
         * Resolves the reactive client's response buffering limit.
         *
         * @return configured byte limit or 16 MiB when absent
         */
        public int responseBytes() {
            Integer bytes = ApplicationConversionService.getSharedInstance()
                    .convert(gatewayResponseBytes, Integer.class);
            return bytes == null ? Normal._16 * Normal._1024 * Normal._1024 : bytes;
        }

    }

    /**
     * Raw settings. Nullable legacy members retain explicit false and empty collection values during binding.
     *
     * @param enabled        legacy transport switch
     * @param inbound        legacy inbound settings
     * @param outbound       legacy outbound settings
     * @param secret         legacy key material
     * @param rotate         legacy rotation period in seconds
     * @param label          legacy key label
     * @param identitySource legacy delegation source
     * @param bearer         legacy bearer settings
     * @param apiKey         legacy API key settings
     * @param signing        legacy signing settings
     * @param service        grouped service settings
     * @param access         grouped client settings
     */
    public record Guard(Boolean enabled, Inbound inbound, Outbound outbound, String secret, Long rotate, String label,
            String identitySource, Bearer bearer, ApiKey apiKey, Signing signing, Service service, Access access) {

        /**
         * Describes service authentication and delegation.
         *
         * @param enabled        unsupported group switch retained only to reject invalid input
         * @param inbound        caller verification
         * @param outbound       service issuance
         * @param secret         base64 key material
         * @param rotate         rotation period in seconds
         * @param label          key derivation label
         * @param identitySource direct delegating service
         */
        public record Service(Boolean enabled, Inbound inbound, Outbound outbound, String secret, Long rotate,
                String label, String identitySource) {

            /**
             * Describes the service without exposing key material.
             *
             * @return masked description
             */
            @Override
            public String toString() {
                return "Service[secret=<masked>]";
            }

        }

        /**
         * Describes client credential and signature capabilities.
         *
         * @param enabled unsupported group switch retained only to reject invalid input
         * @param bearer  bearer credential channel
         * @param apiKey  API key channel
         * @param signing signature capabilities
         */
        public record Access(Boolean enabled, Bearer bearer, ApiKey apiKey, Signing signing) {
        }

        /**
         * Validates property families before applying defaults.
         *
         * @return whether flat compatibility settings were supplied
         */
        boolean legacy() {
            boolean flat = enabled != null || inbound != null || outbound != null || secret != null || rotate != null
                    || label != null || identitySource != null || bearer != null || apiKey != null || signing != null;
            if (flat && (service != null || access != null)) {
                throw new IllegalArgumentException("Conflicting flat and grouped bus.auth.guard properties");
            }
            if (service != null && service.enabled() != null || access != null && access.enabled() != null) {
                throw new IllegalArgumentException(
                        "Unsupported bus.auth.guard.service.enabled or bus.auth.guard.access.enabled");
            }
            return flat;
        }

        /**
         * Projects transport settings without retaining raw key material.
         *
         * @param config normalized rules
         * @param legacy whether compatibility semantics apply
         * @return immutable transport settings
         */
        private Transport transport(GuardConfig config, boolean legacy) {
            var output = service == null ? outbound : service.outbound();
            var source = service == null ? identitySource : service.identitySource();
            if (source != null) {
                Assert.notBlank(source, "Identity source must not be blank");
            }
            var gateway = output == null ? new Gateway(null, null, null)
                    : new Gateway(output.gatewayEndpoint(), output.gatewayTimeout(), output.gatewayResponseBytes());
            boolean client = client();
            if (client) {
                Assert.notBlank(config.getOutbound().gateway(), "Dedicated client requires a gateway audience");
                Assert.notBlank(gateway.gatewayEndpoint(), "Dedicated client requires a gateway endpoint");
            }
            return new Transport(legacy ? Boolean.TRUE.equals(enabled) : config.inboundEnabled(), gateway, source,
                    client);
        }

        /**
         * Determines the client condition without constructing providers or decoding the configured key.
         *
         * @return whether the effective outbound switch and endpoint request a client
         */
        boolean client() {
            var output = service == null ? outbound : service.outbound();
            return output != null && output.gatewayEndpoint() != null
                    && Boolean.TRUE.equals(legacy() ? enabled : output.enabled());
        }

        /**
         * Converts both configuration layouts to a single evaluator configuration.
         *
         * @return effective immutable guard settings
         */
        private GuardConfig config() {
            var defaults = new GuardConfig();
            var in = service == null ? inbound : service.inbound();
            var out = service == null ? outbound : service.outbound();
            var period = service == null ? rotate : service.rotate();
            if (service != null && period != null && period <= 0) {
                throw new IllegalArgumentException("Service key rotation period must be positive");
            }
            var token = access == null ? bearer : access.bearer();
            var key = access == null ? apiKey : access.apiKey();
            var signature = access == null ? signing : access.signing();
            return new GuardConfig(
                    in == null ? defaults.getInbound()
                            : new GuardConfig.Inbound(in.enabled(), in.subjects(), in.audience(), in.skew(),
                                    in.rules()),
                    out == null ? defaults.getOutbound()
                            : new GuardConfig.Outbound(out.enabled(), out.subject(), out.ttl(), out.gateway(),
                                    out.rules()),
                    Objects.requireNonNullElse(service == null ? secret : service.secret(), defaults.getSecret()),
                    period == null ? defaults.getRotate() : period,
                    Objects.requireNonNullElse(service == null ? label : service.label(), defaults.getLabel()),
                    token == null ? defaults.getBearer()
                            : new GuardConfig.Bearer(token.enabled(),
                                    Objects.requireNonNullElse(token.maxLength(), defaults.getBearer().maxLength())),
                    key == null ? defaults.getApiKey()
                            : new GuardConfig.ApiKey(key.enabled(),
                                    Objects.requireNonNullElse(key.maxLength(), defaults.getApiKey().maxLength())),
                    signature == null ? defaults.getSigning()
                            : new GuardConfig.Signing(signature.enabled(), Objects
                                    .requireNonNullElse(signature.skewMinutes(), defaults.getSigning().skewMinutes())));
        }

        /**
         * Returns a diagnostic representation with key material masked.
         *
         * @return safe service identity setting summary
         */
        @Override
        public String toString() {
            return "Guard[secret=<masked>]";
        }

        /**
         * Binds the global verification switch and ingress rules.
         *
         * @param enabled  whether inbound verification is enabled
         * @param subjects accepted caller codes separated by commas
         * @param audience required audience of received tokens
         * @param skew     permitted clock displacement in seconds
         * @param rules    inbound path rules
         */
        public record Inbound(Boolean enabled, @DefaultValue(Normal.EMPTY) String subjects,
                @DefaultValue(Normal.EMPTY) String audience, @DefaultValue(Symbol.FIVE) int skew,
                List<GuardConfig.Incoming> rules) {
        }

        /**
         * Binds the global signing switch and next-hop rules.
         *
         * @param enabled              whether outbound issuance is enabled
         * @param subject              subject assigned to issued tokens
         * @param ttl                  maximum lifetime of an issued token in seconds
         * @param gateway              audience of the configured gateway client
         * @param gatewayEndpoint      gateway URI
         * @param gatewayTimeout       request timeout in seconds
         * @param gatewayResponseBytes response size limit in bytes
         * @param rules                outbound target rules
         */
        public record Outbound(Boolean enabled, @DefaultValue(Normal.EMPTY) String subject,
                @DefaultValue("300") int ttl, @DefaultValue(Normal.EMPTY) String gateway, String gatewayEndpoint,
                String gatewayTimeout, String gatewayResponseBytes, List<GuardConfig.Outgoing> rules) {
        }

        /**
         * Binds direct client Bearer authentication settings.
         *
         * @param enabled   whether the Bearer authentication channel is enabled
         * @param maxLength maximum credential length for V1 request signing
         */
        public record Bearer(@DefaultValue(Normal.TRUE) boolean enabled, Integer maxLength) {
        }

        /**
         * Binds client API key authentication settings.
         *
         * @param enabled   whether the API key authentication channel is enabled
         * @param maxLength maximum credential length for V1 request signing
         */
        public record ApiKey(@DefaultValue(Normal.TRUE) boolean enabled, Integer maxLength) {
        }

        /**
         * Binds client request-signature verification settings.
         *
         * @param enabled     whether request-signature verification is enabled
         * @param skewMinutes maximum accepted client timestamp difference in minutes
         */
        public record Signing(@DefaultValue(Normal.TRUE) boolean enabled, Integer skewMinutes) {
        }

    }

    /**
     * Controls whether Spring configuration accepts short JWT String key material.
     */
    public enum SecretPolicy {
        /**
         * Accepts every non-empty String and warns once for values shorter than 32 UTF-8 bytes.
         */
        COMPATIBLE,
        /**
         * Rejects values shorter than 32 UTF-8 bytes during context initialization.
         */
        STRICT
    }

    /**
     * Carries optional shared HS256 JWT settings from {@code bus.auth.jwt}.
     *
     * @param secret       exact non-empty String key material
     * @param secretPolicy compatibility or strict input-length policy
     */
    public record Jwt(String secret, SecretPolicy secretPolicy) {

        /**
         * Applies the compatibility policy when no explicit policy is configured.
         *
         * @param secret       exact non-empty String key material
         * @param secretPolicy compatibility or strict input-length policy
         */
        public Jwt {
            secretPolicy = secretPolicy == null ? SecretPolicy.COMPATIBLE : secretPolicy;
        }

        /**
         * Returns a diagnostic representation without exposing key material.
         *
         * @return masked JWT setting summary
         */
        @Override
        public String toString() {
            return "Jwt[secret=<masked>, secretPolicy=" + secretPolicy + Symbol.C_BRACKET_RIGHT;
        }

    }

    /**
     * Validated authentication settings for the vendors registered in one frozen source aggregate.
     */
    public static final class Clients {

        /**
         * Enabled clients in vendor discovery order.
         */
        private final Map<Vendor.Id, Client> clients;

        /**
         * Deployment identifier used to isolate authentication cache entries.
         */
        private final String deployment;

        /**
         * Binds only registered vendor blocks and validates enabled clients before publishing the settings.
         *
         * @param bindings application properties and deployment name
         * @param locator  registered vendors from the frozen source aggregate
         */
        public Clients(EnvironmentResolver bindings, VendorLocator locator) {
            Binder binder = bindings.binder();
            Map<Vendor.Id, Client> configured = new LinkedHashMap<>();
            for (var manifest : locator.manifests()) {
                Vendor.Id vendor = manifest.vendor();
                String prefix = GeniusBuilder.AUTH + Symbol.DOT + vendor.value();
                binder.bind(prefix, Client.class).ifBound(client -> {
                    if (client.enabled()) {
                        client.validate(prefix);
                        configured.put(vendor, client);
                    }
                });
            }
            this.clients = Collections.unmodifiableMap(configured);
            String application = bindings.getApplicationName();
            this.deployment = application == null || application.isBlank() ? Normal.DEFAULT : application.trim();
        }

        /**
         * Returns enabled clients in registration order.
         *
         * @return immutable client settings
         */
        Map<Vendor.Id, Client> clients() {
            return clients;
        }

        /**
         * Returns the deployment key for authentication caches.
         *
         * @return normalized application name or the default deployment
         */
        String deployment() {
            return deployment;
        }

    }

    /**
     * Carries the standard client fields bound from one {@code bus.auth.<vendor>} block.
     *
     * @param enabled      whether this Vendor client is enabled
     * @param clientId     public client identifier issued by the external platform
     * @param clientSecret client secret supplied by the protected configuration source
     * @param redirectUri  exact callback URI registered with the external platform
     * @param scopes       ordered explicit scopes, or an empty list for manifest defaults
     */
    public record Client(boolean enabled, String clientId, String clientSecret, String redirectUri,
            List<String> scopes) {

        /**
         * Normalizes the optional scope collection without exposing or transforming secret material.
         *
         * @param enabled      whether this Vendor client is enabled
         * @param clientId     public client identifier issued by the external platform
         * @param clientSecret client secret supplied by the protected configuration source
         * @param redirectUri  exact callback URI registered with the external platform
         * @param scopes       ordered explicit scopes, or an empty list for manifest defaults
         */
        public Client {
            scopes = scopes == null ? List.of() : List.copyOf(scopes);
        }

        /**
         * Checks the credentials and scopes of an enabled client without exposing credential values.
         *
         * @param prefix vendor configuration prefix used in diagnostics
         */
        private void validate(String prefix) {
            Assert.notBlank(clientId, prefix + ".client-id must not be blank");
            Assert.notBlank(clientSecret, prefix + ".client-secret must not be blank");
            var distinct = new HashSet<String>();
            for (String scope : scopes) {
                String checked = Assert.notBlank(scope, prefix + ".scopes must not contain blanks");
                if (!distinct.add(checked)) {
                    throw new ValidateException(prefix + ".scopes must not contain duplicates");
                }
            }
        }

        /**
         * Returns a diagnostic representation that never exposes the client secret.
         *
         * @return safe Vendor client setting summary
         */
        @Override
        public String toString() {
            return "Client[enabled=" + enabled + ", clientId=" + clientId + ", clientSecret=<masked>, redirectUri="
                    + redirectUri + ", scopeCount=" + scopes.size() + Symbol.BRACKET_RIGHT;
        }

    }

}
