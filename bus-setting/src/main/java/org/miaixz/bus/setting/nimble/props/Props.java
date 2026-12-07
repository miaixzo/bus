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
package org.miaixz.bus.setting.nimble.props;

import java.io.File;
import java.io.IOException;
import java.io.Serial;
import java.io.Writer;
import java.net.URL;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.util.Arrays;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.center.function.LambdaX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.io.file.FileName;
import org.miaixz.bus.core.io.resource.Resource;
import org.miaixz.bus.core.io.watch.SimpleWatcher;
import org.miaixz.bus.core.io.watch.WatchMonitor;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.lang.getter.TypeGetter;
import org.miaixz.bus.core.xyz.*;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.setting.Setting;

/**
 * A wrapper class for reading and handling {@code .properties} files. It extends {@code Properties} with additional
 * convenience methods for typed data retrieval, automatic reloading, and bean mapping.
 *
 * @author Kimi Liu
 */
public class Props extends Properties implements TypeGetter<CharSequence> {

    @Serial
    private static final long serialVersionUID = 2552550000001L;

    /**
     * A cache for {@code Props} instances, keyed by file path.
     */
    private static final Map<String, Props> CACHE_PROPS = new ConcurrentHashMap<>();

    /**
     * The {@link Resource} object representing the properties file.
     */
    private Resource resource;

    /**
     * A monitor for watching file changes to support auto-reloading.
     */
    private WatchMonitor watchMonitor;

    /**
     * The character set used for reading the properties file.
     */
    private transient java.nio.charset.Charset charset = Charset.ISO_8859_1;

    /**
     * Constructs a new, empty {@code Props} object.
     */
    public Props() {
        // No initialization required.
    }

    /**
     * Constructs a {@code Props} object by loading a properties file from the classpath.
     *
     * @param path The path to the properties file, relative to the classpath root, or an absolute path.
     */
    public Props(final String path) {
        this(path, null);
    }

    /**
     * Constructs a {@code Props} object by loading a properties file with a specified charset.
     *
     * @param path    The path to the properties file (relative or absolute).
     * @param charset The character set to use for reading the file.
     */
    public Props(final String path, final java.nio.charset.Charset charset) {
        Assert.notBlank(path, "Blank properties file path!");
        if (null != charset) {
            this.charset = charset;
        }
        this.load(ResourceKit.getResource(path));
    }

    /**
     * Constructs a {@code Props} object from a {@link File}.
     *
     * @param propertiesFile The properties file.
     */
    public Props(final File propertiesFile) {
        this(propertiesFile, null);
    }

    /**
     * Constructs a {@code Props} object from a {@link File} with a specified charset.
     *
     * @param propertiesFile The properties file.
     * @param charset        The character set to use.
     */
    public Props(final File propertiesFile, final java.nio.charset.Charset charset) {
        Assert.notNull(propertiesFile, "Null properties file!");
        if (null != charset) {
            this.charset = charset;
        }
        this.load(ResourceKit.getResource(propertiesFile));
    }

    /**
     * Constructs a {@code Props} object from a {@link Resource} with a specified charset.
     *
     * @param resource The resource representing the properties file.
     * @param charset  The character set to use.
     */
    public Props(final Resource resource, final java.nio.charset.Charset charset) {
        Assert.notNull(resource, "Null properties resource!");
        if (null != charset) {
            this.charset = charset;
        }
        this.load(resource);
    }

    /**
     * Constructs a {@code Props} object from an existing {@link Properties} object.
     *
     * @param properties The properties to copy.
     */
    public Props(final Properties properties) {
        if (MapKit.isNotEmpty(properties)) {
            this.putAll(properties);
        }
    }

    /**
     * Creates a new, empty {@code Props} object.
     *
     * @return A new {@code Props} instance.
     */
    public static Props of() {
        return new Props();
    }

    /**
     * Creates a {@code Props} object by loading a file from the classpath.
     *
     * @param resource The path to the resource, relative to the classpath root.
     * @return A new {@code Props} instance.
     */
    public static Props of(final String resource) {
        return new Props(resource);
    }

    /**
     * Creates a {@code Props} object by loading a file from the classpath with a specified charset.
     *
     * @param resource The path to the resource.
     * @param charset  The character set to use.
     * @return A new {@code Props} instance.
     */
    public static Props of(final String resource, final java.nio.charset.Charset charset) {
        return new Props(resource, charset);
    }

    /**
     * Creates a copy of an existing {@code Props} object.
     *
     * @param properties The {@code Props} object to copy.
     * @return A new {@code Props} instance.
     */
    public static Props of(final Props properties) {
        return new Props(properties);
    }

    /**
     * Gets a cached {@code Props} instance for a given resource name. If the name has no extension, {@code .properties}
     * is assumed.
     *
     * @param name The name of the properties file.
     * @return A cached or new {@code Props} instance.
     */
    public static Props get(final String name) {
        return CACHE_PROPS.computeIfAbsent(name, (filePath) -> {
            final String extName = FileName.extName(filePath);
            if (StringKit.isEmpty(extName)) {
                filePath = filePath + Symbol.DOT + Setting.EXT_NAME;
            }
            return new Props(filePath);
        });
    }

    /**
     * Parses a string content in {@code .properties} format and populates a map.
     *
     * @param result  The map to populate with the parsed key-value pairs.
     * @param content The string content to parse.
     */
    public static void parse(Map<String, Object> result, String content) {
        final long startedAt = System.nanoTime();
        int lineCount = 0;
        int ignoredLineCount = 0;
        Logger.debug(
                true,
                "Setting",
                "Properties content parse started: contentLength={}, targetPresent={}",
                content == null ? 0 : content.length(),
                result != null);
        String[] lines = content.split(Symbol.LF);
        for (String line : lines) {
            lineCount++;
            if (StringKit.isBlank(line) || line.startsWith(Symbol.HASH) || !line.contains(Symbol.EQUAL)) {
                ignoredLineCount++;
                continue;
            }
            String key = line.substring(0, line.indexOf(Symbol.EQUAL)).trim();
            String value = line.substring(line.indexOf(Symbol.EQUAL) + 1).trim();
            if (StringKit.isNotBlank(value)) {
                result.put(key, value);
            }
        }
        Logger.debug(
                false,
                "Setting",
                "Properties content parse completed: lineCount={}, ignoredLineCount={}, keyCount={}, elapsedMs={}",
                lineCount,
                ignoredLineCount,
                result == null ? 0 : result.size(),
                (System.nanoTime() - startedAt) / 1_000_000L);
    }

    /**
     * Gets the first {@code Props} instance that can be successfully loaded from a list of resource names.
     *
     * @param names The resource names to try.
     * @return The first found {@code Props} instance, or null if none are found.
     */
    public static Props getFirstFound(final String... names) {
        Logger.info(
                true,
                "Setting",
                "Properties first-found lookup started: candidateCount={}",
                names == null ? 0 : names.length);
        for (final String name : names) {
            try {
                final Props props = get(name);
                Logger.info(
                        false,
                        "Setting",
                        "Properties first-found lookup completed: resource={}, keyCount={}",
                        name,
                        props == null ? 0 : props.size());
                return props;
            } catch (final InternalException e) {
                // Ignore and try the next name.
                Logger.debug(
                        false,
                        "Setting",
                        "Properties first-found candidate ignored: resource={}, exception={}",
                        name,
                        e.getClass().getSimpleName());
            }
        }
        Logger.warn(
                false,
                "Setting",
                "Properties first-found lookup failed: candidateCount={}",
                names == null ? 0 : names.length);
        return null;
    }

    /**
     * Gets a {@code Props} instance containing the current system properties.
     *
     * @return A new {@code Props} instance with system properties.
     */
    public static Props getProperties() {
        return new Props(System.getProperties());
    }

    /**
     * Initializes this {@code Props} object by loading from the given {@link URL}.
     *
     * @param url The URL of the properties file.
     */
    public void load(final URL url) {
        load(ResourceKit.getResource(url));
    }

    /**
     * Initializes this {@code Props} object by loading from the given {@link Resource}.
     *
     * @param resource The resource to load.
     */
    public void load(final Resource resource) {
        Assert.notNull(resource, "Properties resource must be not null!");
        final long startedAt = System.nanoTime();
        Logger.info(
                true,
                "Setting",
                "Properties resource load started: resourceUrl={}, charset={}",
                resource.getUrl(),
                this.charset);
        this.resource = resource;
        try {
            ResourceKit.loadTo(this, resource, this.charset);
        } catch (final RuntimeException e) {
            Logger.warn(
                    false,
                    "Setting",
                    e,
                    "Properties resource load failed: resourceUrl={}, charset={}, exception={}, elapsedMs={}",
                    resource.getUrl(),
                    this.charset,
                    e.getClass().getSimpleName(),
                    (System.nanoTime() - startedAt) / 1_000_000L);
            throw e;
        }
        Logger.info(
                false,
                "Setting",
                "Properties resource load completed: resourceUrl={}, keyCount={}, elapsedMs={}",
                resource.getUrl(),
                this.size(),
                (System.nanoTime() - startedAt) / 1_000_000L);
    }

    /**
     * Reloads the properties from the original resource.
     */
    public void load() {
        Logger.info(
                true,
                "Setting",
                "Properties reload requested: resourceUrl={}",
                this.resource == null ? null : this.resource.getUrl());
        this.load(this.resource);
        Logger.info(
                false,
                "Setting",
                "Properties reload completed: resourceUrl={}, keyCount={}",
                this.resource == null ? null : this.resource.getUrl(),
                this.size());
    }

    /**
     * Enables or disables automatic reloading of the properties file when it changes on the filesystem.
     *
     * @param autoReload {@code true} to enable auto-reloading, {@code false} to disable it.
     */
    public void autoLoad(final boolean autoReload) {
        if (autoReload) {
            Assert.notNull(this.resource, "Properties resource must be not null for auto-reloading!");
            Logger.info(true, "Setting", "Properties auto-load setup started: resourceUrl={}", this.resource.getUrl());
            IoKit.closeQuietly(this.watchMonitor); // Close any existing monitor.
            this.watchMonitor = WatchKit.ofModify(this.resource.getUrl(), new SimpleWatcher() {

                @Serial
                private static final long serialVersionUID = 2552552161081L;

                /**
                 * Called when the watched file is modified. Reloads the properties from the file.
                 *
                 * @param event the watch event that occurred
                 * @param key   the watch key representing the directory being watched
                 */
                @Override
                public void onModify(final WatchEvent<?> event, final WatchKey key) {
                    Logger.info(
                            true,
                            "Setting",
                            "Properties auto-load event received: resourceUrl={}, eventKind={}",
                            resource.getUrl(),
                            event == null ? null : event.kind());
                    load();
                    Logger.info(
                            false,
                            "Setting",
                            "Properties auto-load event handled: resourceUrl={}, keyCount={}",
                            resource.getUrl(),
                            size());
                }

            });
            this.watchMonitor.start();
            Logger.info(false, "Setting", "Properties auto-load enabled: resourceUrl={}", this.resource.getUrl());
        } else {
            Logger.info(
                    true,
                    "Setting",
                    "Properties auto-load stop requested: monitorPresent={}",
                    this.watchMonitor != null);
            IoKit.closeQuietly(this.watchMonitor);
            this.watchMonitor = null;
            Logger.info(false, "Setting", "Properties auto-load stopped");
        }
    }

    /**
     * Returns the object value for the given key, or the default value when absent.
     *
     * @param key          the key
     * @param defaultValue the default value
     * @return the object value, or the default value
     */
    @Override
    public Object getObject(final CharSequence key, final Object defaultValue) {
        Assert.notNull(key, "Key must be not null!");
        return ObjectKit.defaultIfNull(getProperty(key.toString()), defaultValue);
    }

    /**
     * Gets a value using a lambda method reference to resolve the property name and return type.
     *
     * @param func The method reference (e.g., {@code Config::getUsername}).
     * @param <P>  The type of the class containing the method.
     * @param <T>  The return type of the method.
     * @return The property value converted to the specified type.
     */
    public <P, T> T get(final FunctionX<P, T> func) {
        final LambdaX lambdaX = LambdaKit.resolve(func);
        return get(lambdaX.getFieldName(), lambdaX.getReturnType());
    }

    /**
     * Gets and removes a property value. It tries each key in the provided list until a non-null value is found, which
     * is then returned and removed.
     *
     * @param keys A list of keys to try, often used for aliases.
     * @return The string value, or null if no key is found.
     */
    public String getAndRemoveString(final String... keys) {
        Logger.debug(
                true,
                "Setting",
                "Properties get-and-remove requested: candidateCount={}",
                keys == null ? 0 : keys.length);
        Object value = null;
        String matchedKey = null;
        for (final String key : keys) {
            value = remove(key);
            if (null != value) {
                matchedKey = key;
                break;
            }
        }
        Logger.debug(
                false,
                "Setting",
                "Properties get-and-remove completed: matchedKey={}, removed={}",
                matchedKey,
                value != null);
        return (String) value;
    }

    /**
     * Extracts a subset of properties that share a common prefix. The prefix is removed from the keys in the resulting
     * {@code Props} object.
     * <p>
     * Example:
     *
     * <pre>
     * a.b = 1
     * a.c = 2
     * b.a = 3
     * </pre>
     * <p>
     * Calling {@code getSubProps("a")} would return a {@code Props} object containing:
     *
     * <pre>
     * b = 1
     * c = 2
     * </pre>
     *
     * @param prefix The prefix to match. A dot is automatically appended if not present.
     * @return A new {@code Props} object containing the subset of properties.
     */
    public Props getSubProps(final String prefix) {
        Logger.debug(
                true,
                "Setting",
                "Properties sub view requested: prefix={}, sourceKeyCount={}",
                prefix,
                this.size());
        final Props subProps = new Props();
        final String finalPrefix = StringKit.addSuffixIfNot(prefix, Symbol.DOT);
        final int prefixLength = finalPrefix.length();

        forEach((key, value) -> {
            final String keyStr = key.toString();
            if (StringKit.startWith(keyStr, finalPrefix)) {
                subProps.set(StringKit.subSuf(keyStr, prefixLength), value);
            }
        });

        Logger.debug(false, "Setting", "Properties sub view created: prefix={}, keyCount={}", prefix, subProps.size());
        return subProps;
    }

    /**
     * Creates a new {@code Props} instance containing all the properties from this one.
     *
     * @return A new {@code Props} instance.
     */
    public Props toProperties() {
        Logger.debug(true, "Setting", "Properties copy requested: keyCount={}", this.size());
        final Props properties = new Props();
        properties.putAll(this);
        Logger.debug(false, "Setting", "Properties copy completed: keyCount={}", properties.size());
        return properties;
    }

    /**
     * Maps the properties to a new Java Bean object. Supports nested properties.
     *
     * @param <T>       The type of the bean.
     * @param beanClass The class of the Java Bean to create and populate.
     * @return The newly created and populated bean object.
     */
    public <T> T toBean(final Class<T> beanClass) {
        return toBean(beanClass, null);
    }

    /**
     * Maps a subset of properties (filtered by a prefix) to a new Java Bean object.
     *
     * @param <T>       The type of the bean.
     * @param beanClass The class of the Java Bean to create and populate.
     * @param prefix    The prefix to filter properties by. Only properties starting with this prefix will be mapped.
     * @return The newly created and populated bean object.
     */
    public <T> T toBean(final Class<T> beanClass, final String prefix) {
        final T bean = ReflectKit.newInstanceIfPossible(beanClass);
        return toBean(bean, prefix);
    }

    /**
     * Maps the properties to an existing Java Bean object.
     *
     * @param <T>  The type of the bean.
     * @param bean The Java Bean object to populate.
     * @return The populated bean object.
     */
    public <T> T toBean(final T bean) {
        return toBean(bean, null);
    }

    /**
     * Maps a subset of properties (filtered by a prefix) to an existing Java Bean object.
     *
     * @param <T>    The type of the bean.
     * @param bean   The Java Bean object to populate.
     * @param prefix The prefix to filter properties by.
     * @return The populated bean object.
     */
    public <T> T toBean(final T bean, String prefix) {
        prefix = StringKit.toStringOrEmpty(StringKit.addSuffixIfNot(prefix, Symbol.DOT));
        Logger.debug(
                true,
                "Setting",
                "Properties bean binding started: beanType={}, prefix={}, sourceKeyCount={}",
                bean == null ? "null" : bean.getClass().getName(),
                prefix,
                this.size());
        int boundCount = 0;
        int ignoredCount = 0;

        for (final Entry<Object, Object> entry : this.entrySet()) {
            String key = (String) entry.getKey();
            if (!StringKit.startWith(key, prefix)) {
                continue; // Ignore properties that don't match the prefix
            }
            try {
                BeanKit.setProperty(bean, StringKit.subSuf(key, prefix.length()), entry.getValue());
                boundCount++;
            } catch (final Exception e) {
                // Ignore fields that fail to set (they might be for other configurations)
                ignoredCount++;
                Logger.debug(
                        false,
                        "Setting",
                        "Property ignored during bean binding: key={}, exception={}",
                        key,
                        e.getClass().getSimpleName());
            }
        }

        Logger.debug(
                false,
                "Setting",
                "Properties bean binding completed: beanType={}, prefix={}, boundCount={}, ignoredCount={}",
                bean == null ? "null" : bean.getClass().getName(),
                prefix,
                boundCount,
                ignoredCount);
        return bean;
    }

    /**
     * Sets a property value. If the key does not exist, it is created. This change is not persisted to the file until
     * {@link #store(String)} is called.
     *
     * @param key   The property key.
     * @param value The property value.
     */
    public void set(final String key, final Object value) {
        Logger.debug(true, "Setting", "Properties set requested: key={}, valuePresent={}", key, value != null);
        super.setProperty(key, value.toString());
        Logger.debug(false, "Setting", "Properties set completed: key={}, keyCount={}", key, this.size());
    }

    /**
     * Sets multiple properties using an array of lambda method reference suppliers. This is useful for setting
     * properties from a bean's getters.
     * <p>
     * Example:
     *
     * <pre>
     * User user = new User("test", "Test User");
     * Props.of().setFields(user::getUsername, user::getNickname);
     * </pre>
     *
     * @param fields An array of suppliers, where each supplier returns a property value.
     * @return This {@code Props} instance for chaining.
     */
    public Props setFields(final SupplierX<?>... fields) {
        Arrays.stream(fields).forEach(f -> set(LambdaKit.getFieldName(f), f.get()));
        return this;
    }

    /**
     * Stores the current properties to a file at the specified absolute path, overwriting its previous content.
     *
     * @param absolutePath The absolute path to the destination file.
     * @throws InternalException if an I/O error occurs.
     */
    public void store(final String absolutePath) throws InternalException {
        final long startedAt = System.nanoTime();
        Logger.info(true, "Setting", "Properties store started: file={}, keyCount={}", absolutePath, this.size());
        try (Writer writer = FileKit.getWriter(absolutePath, charset, false)) {
            super.store(writer, null);
        } catch (final IOException e) {
            Logger.warn(
                    false,
                    "Setting",
                    e,
                    "Properties store failed: file={}, keyCount={}, exception={}, elapsedMs={}",
                    absolutePath,
                    this.size(),
                    e.getClass().getSimpleName(),
                    (System.nanoTime() - startedAt) / 1_000_000L);
            throw new InternalException(e, "Store properties to [{}] error!", absolutePath);
        }
        Logger.info(
                false,
                "Setting",
                "Properties store completed: file={}, keyCount={}, elapsedMs={}",
                absolutePath,
                this.size(),
                (System.nanoTime() - startedAt) / 1_000_000L);
    }

    /**
     * Stores the current properties to a file path relative to a given class.
     *
     * @param path  The path relative to the class.
     * @param clazz The class to which the path is relative.
     */
    public void store(final String path, final Class<?> clazz) {
        this.store(FileKit.getAbsolutePath(path, clazz));
    }

}
