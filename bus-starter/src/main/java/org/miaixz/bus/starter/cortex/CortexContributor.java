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
package org.miaixz.bus.starter.cortex;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.*;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesBindHandlerAdvisor;
import org.springframework.boot.context.properties.bind.AbstractBindHandler;
import org.springframework.boot.context.properties.bind.BindContext;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.IterableConfigurationPropertySource;
import org.springframework.boot.env.RandomValuePropertySource;
import org.springframework.context.aot.AbstractAotProcessor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.cortex.registry.RegistryEndpoint;
import org.miaixz.bus.cortex.registry.RegistryManifest;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.spring.boot.environment.EnvironmentContributor;
import org.miaixz.bus.spring.boot.environment.EnvironmentSnapshotPropertySource;
import org.miaixz.bus.starter.annotation.EnableCortex;

/**
 * Selects local or published Cortex configuration for a Spring Boot application.
 *
 * @author Kimi Liu
 */
public class CortexContributor implements EnvironmentContributor {

    /**
     * Name of the published startup snapshot.
     */
    private static final String SOURCE = "bus.cortex.config.snapshot";

    /**
     * Namespace of the Cortex bootstrap properties.
     */
    private static final String PREFIX = "bus.cortex.config";

    /**
     * Name of the filtered startup parameters retained in remote mode.
     */
    private static final String BOOTSTRAP_SOURCE = PREFIX + ".bootstrap";

    /**
     * Boot controls used during or immediately after Config Data processing.
     */
    private static final List<ConfigurationPropertyName> BOOT_CONTROLS = List
            .of("spring.config", "spring.profiles", "spring.main").stream().map(ConfigurationPropertyName::of).toList();

    /**
     * Deployment values accessed by their existing environment variable names.
     */
    private static final List<String> DEPLOYMENT_KEYS = List.of(
            RegistryEndpoint.REGISTER_URL,
            "SECRET_KEY",
            "SERVICE_NAME",
            "SERVICE_HOST",
            "GATEWAY_NAME",
            "GATEWAY_URL",
            "DISCOVERY_URL",
            "API_PREFIX");

    /**
     * Name of the property source created by the Bus logging namespace bridge.
     */
    private static final String LOGGING_BRIDGE = "busLoggingNamespaceBridge";

    /**
     * Name of Boot's process and application version metadata.
     */
    private static final String APPLICATION_INFO = "applicationInfo";

    /**
     * Snapshot installed by this contributor and pending completion.
     */
    private Source pendingSnapshot;

    /**
     * Creates the contributor discovered through the JDK service loader.
     */
    public CortexContributor() {
        // No initialization required.
    }

    /**
     * Selects and installs a published snapshot for an enabled application.
     *
     * @param environment the environment for this startup
     * @param application the Spring Boot application being prepared
     * @throws IllegalStateException if the required published configuration cannot be loaded
     */
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (Boolean.getBoolean(AbstractAotProcessor.AOT_PROCESSING)
                || environment.getPropertySources().contains(SOURCE)) {
            return;
        }
        Class<?> main = application.getMainApplicationClass();
        EnableCortex cortex = main == null ? null
                : AnnotatedElementUtils.findMergedAnnotation(main, EnableCortex.class);
        if (cortex != null && (!cortex.registry() || cortex.server())) {
            return;
        }

        Binder binder = Binder.get(environment);
        String app = value(binder, "app.id");
        String token = value(binder, "token");
        if (cortex == null && app.isBlank() && token.isBlank()) {
            return;
        }
        Options options = Options.read(binder, environment.getProperty(RegistryEndpoint.REGISTER_URL), app, token);
        Map<String, Object> bootstrap = bootstrap(environment, options);

        Source selected;
        try {
            selected = load(options);
        } catch (IOException error) {
            throw new IllegalStateException("Could not load Cortex startup configuration", error);
        }
        install(environment, selected, bootstrap);
        this.pendingSnapshot = selected;
        Logger.info("Cortex startup configuration loaded");
    }

    /**
     * Returns the order for selecting the configuration source before Bus derives other properties.
     *
     * @return the configuration source order
     */
    @Override
    public int getOrder() {
        return CONFIGURATION_SOURCE_ORDER;
    }

    /**
     * Preserves the selected source boundary across Spring Boot environment conversion and configuration parsing.
     *
     * @param application the Spring Boot application being prepared
     * @param environment the prepared environment for this startup
     * @throws IllegalStateException if a derived logging key conflicts with the remote snapshot
     */
    @Override
    public void afterContributions(SpringApplication application, ConfigurableEnvironment environment) {
        Source selected = this.pendingSnapshot;
        if (selected == null) {
            return;
        }
        this.pendingSnapshot = null;

        var propertySources = environment.getPropertySources();
        if (propertySources.get(LOGGING_BRIDGE) instanceof MapPropertySource bridge) {
            for (String key : bridge.getPropertyNames()) {
                if (selected.declares(ConfigurationPropertyName.of(key))) {
                    throw new IllegalStateException("Cortex configuration has another source for " + key);
                }
            }
        }
        Set<PropertySource<?>> accepted = Collections.newSetFromMap(new IdentityHashMap<>());
        propertySources.forEach(accepted::add);
        Class<?> attachedType = propertySources.stream()
                .filter(ConfigurationPropertySources::isAttachedConfigurationPropertySource).map(Object::getClass)
                .findFirst().orElseThrow();
        application.addInitializers(context -> {
            validateSources(context.getEnvironment(), selected, accepted, attachedType);
            context.addBeanFactoryPostProcessor(factory -> {
                validateSources(context.getEnvironment(), selected, accepted, attachedType);
                factory.registerSingleton("busCortexConfigBindingAdvisor", selected.advisor());
            });
        });
    }

    /**
     * Projects the existing startup inputs without retaining their original property sources.
     *
     * @param environment original Spring environment
     * @param options     validated SDC startup settings
     * @return startup parameters keyed by their existing lookup names
     */
    private static Map<String, Object> bootstrap(ConfigurableEnvironment environment, Options options) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(PREFIX + ".app.id", options.app());
        values.put(PREFIX + ".token", options.token());
        if (options.ca() != null) {
            values.put(PREFIX + ".ca.file", options.ca().toString());
        }
        for (String key : DEPLOYMENT_KEYS) {
            String value = environment.getProperty(key);
            if (value != null && !value.isBlank()) {
                values.put(key, value);
            }
        }
        Set<ConfigurationPropertyName> controls = new LinkedHashSet<>();
        for (var source : ConfigurationPropertySources.get(environment)) {
            if (source instanceof IterableConfigurationPropertySource iterable) {
                iterable.stream().filter(name -> belongs(name, BOOT_CONTROLS)).forEach(controls::add);
            }
        }
        for (var key : controls) {
            Object value = environment.getProperty(key.toString(), Object.class);
            if (value != null) {
                values.put(key.toString(), value);
            }
        }
        return values;
    }

    /**
     * Replaces business property sources with the selected snapshot and minimal boot inputs.
     *
     * @param environment application startup environment
     * @param selected    validated Cortex snapshot
     * @param bootstrap   filtered bootstrap values
     */
    private static void install(ConfigurableEnvironment environment, Source selected, Map<String, Object> bootstrap) {
        var sources = environment.getPropertySources();
        List<PropertySource<?>> metadata = new ArrayList<>();
        for (var source : sources) {
            if (source instanceof RandomValuePropertySource) {
                metadata.add(source);
            } else if (APPLICATION_INFO.equals(source.getName())) {
                Map<String, Object> info = new LinkedHashMap<>();
                for (String key : List.of("spring.application.pid", "spring.application.version")) {
                    Object value = source.getProperty(key);
                    if (value != null) {
                        info.put(key, value);
                    }
                }
                metadata.add(new MapPropertySource(APPLICATION_INFO, Map.copyOf(info)));
            }
        }

        sources.stream().map(PropertySource::getName).toList().forEach(sources::remove);
        sources.addLast(selected);
        sources.addLast(new MapPropertySource(BOOTSTRAP_SOURCE, Map.copyOf(bootstrap)));
        metadata.forEach(sources::addLast);
        ConfigurationPropertySources.attach(environment);
    }

    /**
     * Rejects properties introduced outside the selected startup sources.
     *
     * @param environment  current application environment
     * @param selected     selected remote snapshot
     * @param accepted     accepted startup sources by identity
     * @param attachedType Boot's attached property source type
     * @throws IllegalStateException if the snapshot was replaced or a local source was added
     */
    private static void validateSources(
            ConfigurableEnvironment environment,
            Source selected,
            Set<PropertySource<?>> accepted,
            Class<?> attachedType) {
        var sources = environment.getPropertySources();
        if (sources.get(SOURCE) != selected) {
            throw new IllegalStateException("Cortex startup configuration snapshot was replaced");
        }
        for (var source : sources) {
            if (!accepted.contains(source)
                    && !(source.getClass() == attachedType
                            && ConfigurationPropertySources.isAttachedConfigurationPropertySource(source))
                    && !(source instanceof PropertySource.StubPropertySource)) {
                throw new IllegalStateException(
                        "Unexpected property source in Cortex remote mode: " + source.getName());
            }
        }
    }

    /**
     * Matches a property name against complete namespace segments.
     *
     * @param name     canonical property name
     * @param prefixes namespace roots
     * @return {@code true} when the name is a namespace root or one of its descendants
     */
    private static boolean belongs(ConfigurationPropertyName name, List<ConfigurationPropertyName> prefixes) {
        return prefixes.stream().anyMatch(prefix -> prefix.equals(name) || prefix.isAncestorOf(name));
    }

    /**
     * Reads one Cortex bootstrap parameter.
     *
     * @param binder binder for the initial Spring environment
     * @param key    property name relative to the Cortex startup namespace
     * @return configured value, or an empty string when absent
     */
    private static String value(Binder binder, String key) {
        return binder.bind(PREFIX + Symbol.DOT + key, String.class).orElse(Normal.EMPTY);
    }

    /**
     * Reads a required deployment field name or status for the startup configuration protocol.
     *
     * @param binder local startup binder
     * @param name   field relative to the wire namespace
     * @return configured name or status
     */
    private static String requiredWireField(Binder binder, String name) {
        String configured = value(binder, "wire." + name);
        if (configured.isBlank()) {
            throw new IllegalStateException("Cortex startup configuration requires " + PREFIX + ".wire." + name);
        }
        return configured;
    }

    /**
     * Holds the validated settings for reading a startup snapshot.
     *
     * @param endpoint complete Vortex HTTPS registration URL
     * @param app      registered application code
     * @param token    application reader credential
     * @param ca       optional Vortex trust root file
     * @param wire     deployment request and response fields
     * @author Kimi Liu
     */
    private record Options(URI endpoint, String app, String token, Path ca, CortexFetcher.Wire wire) {

        /**
         * Validates the endpoint, application identity, and optional trust file.
         *
         * @param binder     binder for local startup settings
         * @param configured shared registration URL
         * @param app        registered application code
         * @param token      application reader credential
         * @return validated startup settings
         * @throws IllegalArgumentException if the endpoint or trust file is invalid
         * @throws IllegalStateException    if the configuration violates the startup contract
         */
        static Options read(Binder binder, String configured, String app, String token) {
            URI endpoint = RegistryEndpoint.parse(configured);
            if (!"https".equalsIgnoreCase(endpoint.getScheme()) || !RegistryManifest.validCoordinate(app)
                    || !RegistryManifest.validCredential(token)) {
                throw new IllegalStateException(
                        "Cortex startup configuration requires an HTTPS registration URL, a registered app ID and a reader token");
            }
            String caFile = value(binder, "ca.file");
            Path ca = caFile.isBlank() ? null : Path.of(caFile);
            if (ca != null && !ca.isAbsolute()) {
                throw new IllegalStateException("SDC trust file location must be absolute");
            }
            var nodes = new RegistryManifest.NodeFields(requiredWireField(binder, "node-code"),
                    requiredWireField(binder, "node-format"), requiredWireField(binder, "node-content"),
                    requiredWireField(binder, "node-value"), requiredWireField(binder, "node-fallback"));
            var protocol = new CortexFetcher.Wire(requiredWireField(binder, "application"),
                    value(binder, "wire.selector"), value(binder, "wire.selection"),
                    requiredWireField(binder, "configurations"), requiredWireField(binder, "status"),
                    requiredWireField(binder, "success"), requiredWireField(binder, "data"), nodes);
            return new Options(endpoint, app, token, ca, protocol);
        }

    }

    /**
     * Fetches a published release and converts it into a startup property source.
     *
     * @param options validated startup settings
     * @return property source containing the selected snapshot
     * @throws IOException           if the configured gateway trust file cannot be read
     * @throws IllegalStateException if the release is unavailable or invalid
     */
    private static Source load(Options options) throws IOException {
        var remote = new CortexFetcher(options.endpoint(), options.app(), options.token(), options.ca(), options.wire())
                .fetch();
        if (remote.unavailable() != null) {
            throw new IllegalStateException("SDC startup configuration unavailable: " + remote.unavailable());
        }

        Map<String, Object> values = new LinkedHashMap<>();
        Set<ConfigurationPropertyName> emptyLists = new LinkedHashSet<>();
        for (var node : remote.configs().values()) {
            flatten(Normal.EMPTY, node, values, emptyLists);
        }
        return new Source(values, validate(values, emptyLists));
    }

    /**
     * Expands JSON objects and lists into dotted and indexed Spring property names.
     *
     * @param parent     flattened path or an empty string at the item root
     * @param value      JSON value represented as a Java object
     * @param target     destination shared by all items in the release
     * @param emptyLists canonical paths of explicitly empty lists
     * @throws IllegalStateException if a property name is blank or a leaf is null or already defined
     */
    private static void flatten(
            String parent,
            Object value,
            Map<String, Object> target,
            Set<ConfigurationPropertyName> emptyLists) {
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, child) -> {
                String name = String.valueOf(key);
                if (name.isBlank()) {
                    throw new IllegalStateException("SDC configuration contains an invalid property name");
                }
                flatten(
                        parent.isEmpty() || name.startsWith(Symbol.BRACKET_LEFT) ? parent + name
                                : parent + Symbol.DOT + name,
                        child,
                        target,
                        emptyLists);
            });
            return;
        }
        if (value instanceof List<?> list) {
            if (!list.isEmpty()) {
                for (int index = 0; index < list.size(); index++) {
                    flatten(
                            parent + Symbol.BRACKET_LEFT + index + Symbol.BRACKET_RIGHT,
                            list.get(index),
                            target,
                            emptyLists);
                }
                return;
            }
            emptyLists.add(ConfigurationPropertyName.adapt(parent, Symbol.C_DOT));
            value = Normal.EMPTY;
        }
        if (parent.isEmpty() || value == null || target.putIfAbsent(parent, value) != null) {
            throw new IllegalStateException("SDC configuration contains an unnamed, duplicate or null property");
        }
    }

    /**
     * Validates canonical keys, reserved bootstrap names and explicit empty-list boundaries.
     *
     * @param values     flattened snapshot
     * @param emptyLists canonical paths of explicitly empty lists
     * @return immutable set of canonical property names
     * @throws IllegalStateException if the snapshot is empty or contains an invalid or conflicting name
     */
    private static Set<ConfigurationPropertyName> validate(
            Map<String, Object> values,
            Set<ConfigurationPropertyName> emptyLists) {
        Set<ConfigurationPropertyName> canonical = new LinkedHashSet<>();
        if (values.isEmpty()) {
            throw new IllegalStateException("SDC startup configuration is empty");
        }
        for (String property : values.keySet()) {
            var name = ConfigurationPropertyName.adapt(property, Symbol.C_DOT);
            if (name.isEmpty() || !canonical.add(name) || isBootstrapKey(name)) {
                throw new IllegalStateException("Invalid, duplicate or bootstrap SDC property: " + name);
            }
        }
        for (var name : canonical) {
            var parent = name.getParent();
            while (parent != null && !parent.isEmpty()) {
                if (emptyLists.contains(parent)) {
                    throw new IllegalStateException("SDC empty list conflicts with property: " + name);
                }
                parent = parent.getParent();
            }
        }
        return Set.copyOf(canonical);
    }

    /**
     * Identifies bootstrap properties and existing deployment aliases that a release cannot replace.
     *
     * @param name canonical property name
     * @return whether the property belongs to the deployment bootstrap
     */
    private static boolean isBootstrapKey(ConfigurationPropertyName name) {
        if (belongs(name, BOOT_CONTROLS) || belongs(
                name,
                List.of(
                        ConfigurationPropertyName.of(PREFIX),
                        ConfigurationPropertyName.of(RegistryEndpoint.PATH_PROPERTY)))) {
            return true;
        }
        for (String key : DEPLOYMENT_KEYS) {
            String dotted = key.toLowerCase(Locale.ROOT).replace(Symbol.C_UNDERLINE, Symbol.C_DOT);
            if (name.equals(ConfigurationPropertyName.of(dotted))
                    || name.equals(ConfigurationPropertyName.adapt(key, Symbol.C_DOT))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Contains the validated published startup configuration.
     *
     * @author Kimi Liu
     */
    private static final class Source extends EnvironmentSnapshotPropertySource {

        /**
         * Creates the startup source for a validated publication.
         *
         * @param values flattened startup values
         * @param names  canonical startup property names
         */
        Source(Map<String, Object> values, Set<ConfigurationPropertyName> names) {
            super(SOURCE, values, names);
        }

        /**
         * Ensures a configuration object owned by the snapshot binds from that source alone.
         *
         * @return advisor for Spring Boot configuration-property binding
         */
        ConfigurationPropertiesBindHandlerAdvisor advisor() {
            return parent -> new AbstractBindHandler(parent) {

                /**
                 * Whether the snapshot owns the current top-level binding.
                 */
                private boolean managed;

                /**
                 * Determines at the root binding whether the published snapshot owns the current property tree.
                 *
                 * @param name    name of the property being bound
                 * @param target  current binding target
                 * @param context binding context containing the current depth
                 * @param <T>     type of the binding target
                 * @return the binding target returned by the parent handler
                 */
                @Override
                public <T> Bindable<T> onStart(
                        ConfigurationPropertyName name,
                        Bindable<T> target,
                        BindContext context) {
                    if (context.getDepth() == 0) {
                        managed = owns(name);
                    }
                    return super.onStart(name, target, context);
                }

                /**
                 * Verifies that a property in a snapshot-owned tree was supplied by the published snapshot.
                 *
                 * @param name    name of the property just bound
                 * @param target  current binding target
                 * @param context binding context containing the resolved property and source
                 * @param result  successfully bound value
                 * @return the value returned by the parent handler
                 * @throws IllegalStateException if the property in a snapshot-owned tree came from another source
                 */
                @Override
                public Object onSuccess(
                        ConfigurationPropertyName name,
                        Bindable<?> target,
                        BindContext context,
                        Object result) {
                    var property = context.getConfigurationProperty();
                    if (managed && property != null && property.getName().equals(name) && property.getSource() != null
                            && property.getSource().getUnderlyingSource() != Source.this) {
                        throw new IllegalStateException("SDC binding mixes configuration sources at " + name);
                    }
                    return super.onSuccess(name, target, context, result);
                }

            };
        }

    }

}
