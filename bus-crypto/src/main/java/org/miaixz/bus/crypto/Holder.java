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
package org.miaixz.bus.crypto;

import java.io.Serial;
import java.security.*;
import java.security.Provider;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.util.function.Function;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.NoSuchPaddingException;
import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.xml.crypto.NoSuchMechanismException;
import javax.xml.crypto.dsig.XMLSignatureFactory;

import org.miaixz.bus.core.lang.Keys;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.CryptoException;
import org.miaixz.bus.core.lang.loader.spi.NormalSpiLoader;
import org.miaixz.bus.core.net.tls.AnyKeyManager;
import org.miaixz.bus.core.net.tls.SSLContextBuilder;
import org.miaixz.bus.core.xyz.RandomKit;
import org.miaixz.bus.crypto.nimble.BouncyCastleProvider;
import org.miaixz.bus.logger.Logger;

/**
 * Selects security providers without changing the host JVM's provider order. Platform factories remain usable before
 * the encrypted application and its provider SPI are available. Custom provider discovery is lazy on the JVM and
 * performed during Native Image generation.
 *
 * @author Kimi Liu
 */
public class Holder implements org.miaixz.bus.core.Holder {

    @Serial
    private static final long serialVersionUID = 2539209201638L;

    /**
     * Standard Bouncy Castle provider name.
     */
    static final String BOUNCY_CASTLE_PROVIDER_NAME = BouncyCastleProvider.NAME;

    /**
     * Controls provider selection for subsequent operations without initializing the provider SPI.
     */
    private static volatile boolean useCustomProvider = true;

    /**
     * Constructs a new Holder instance.
     */
    public Holder() {
        // No initialization required.
    }

    /**
     * Creates an {@link AlgorithmParameters} for the requested algorithm.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     */
    public static AlgorithmParameters createAlgorithmParameters(final String algorithm)
            throws NoSuchAlgorithmException {
        final Provider selected = select("AlgorithmParameters", algorithm, null, NoSuchAlgorithmException::new);
        return selected == null ? AlgorithmParameters.getInstance(algorithm)
                : AlgorithmParameters.getInstance(algorithm, selected);
    }

    /**
     * Creates a {@link javax.crypto.Mac} instance for the given algorithm. If the provider is {@code null}, it attempts
     * to find a provider using {@link Holder}; if no provider is found, the JDK's default provider is used.
     *
     * @param algorithm The algorithm name.
     * @return A new {@link javax.crypto.Mac} instance.
     * @throws CryptoException if the algorithm is not found.
     */
    public static Mac createMac(final String algorithm) {
        final Provider provider = getProvider();

        final Mac mac;
        try {
            mac = createMac(algorithm, provider);
        } catch (final NoSuchAlgorithmException e) {
            Logger.warn(
                    false,
                    "Crypto",
                    e,
                    "Crypto operation failed: provider={}, recoverable={}, exception={}",
                    "Builder",
                    false,
                    e.getClass().getSimpleName());
            throw new CryptoException(e);
        }

        return mac;
    }

    /**
     * Creates a {@link Mac} using the preferred provider when it is eligible.
     *
     * @param algorithm requested JCA name
     * @param provider  preferred provider or {@code null} for standard lookup
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     */
    public static Mac createMac(final String algorithm, final Provider provider) throws NoSuchAlgorithmException {
        final Provider selected = select("Mac", algorithm, provider, NoSuchAlgorithmException::new);
        return selected == null ? Mac.getInstance(algorithm) : Mac.getInstance(algorithm, selected);
    }

    /**
     * Creates a {@link MessageDigest} instance for the given algorithm. If the provided {@code provider} is
     * {@code null}, it attempts to find a provider using {@link Holder}; if no provider is found, the JDK's default
     * provider is used.
     *
     * @param algorithm The algorithm name.
     * @param provider  The {@link java.security.Provider} to use. If {@code null}, {@link Holder} is used to find one.
     * @return A new {@link MessageDigest} instance.
     * @throws CryptoException if the algorithm is not found.
     */
    public static MessageDigest createMessageDigest(final String algorithm, Provider provider) {
        if (null == provider) {
            provider = getProvider();
        }

        final MessageDigest messageDigest;
        try {
            messageDigest = getMessageDigest(algorithm, provider);
        } catch (final NoSuchAlgorithmException e) {
            Logger.warn(
                    false,
                    "Crypto",
                    e,
                    "Crypto operation failed: provider={}, recoverable={}, exception={}",
                    "Builder",
                    false,
                    e.getClass().getSimpleName());
            throw new CryptoException(e);
        }

        return messageDigest;
    }

    /**
     * Creates a {@link Signature} object for the given algorithm.
     *
     * @param algorithm The algorithm name.
     * @return A new {@link Signature} instance.
     * @throws CryptoException if the algorithm is not found.
     */
    public static Signature createSignature(final String algorithm) {
        final Provider provider = getProvider();

        final Signature signature;
        try {
            signature = createSignature(algorithm, provider);
        } catch (final NoSuchAlgorithmException e) {
            Logger.warn(
                    false,
                    "Crypto",
                    e,
                    "Crypto operation failed: provider={}, recoverable={}, exception={}",
                    "Builder",
                    false,
                    e.getClass().getSimpleName());
            throw new CryptoException(e);
        }

        return signature;
    }

    /**
     * Creates a {@link Signature} for the requested algorithm.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @param provider  preferred provider, subject to the custom provider switch
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     */
    public static Signature createSignature(final String algorithm, final Provider provider)
            throws NoSuchAlgorithmException {
        final Provider selected = select("Signature", algorithm, provider, NoSuchAlgorithmException::new);
        return selected == null ? Signature.getInstance(algorithm) : Signature.getInstance(algorithm, selected);
    }

    /**
     * Creates an {@link XMLSignatureFactory} for the requested mechanism.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @return a new engine
     * @throws NoSuchMechanismException if no eligible provider supports the request
     */
    public static XMLSignatureFactory createXmlSignatureFactory(final String algorithm)
            throws NoSuchMechanismException {
        final Provider selected = select("XMLSignatureFactory", algorithm, null, NoSuchMechanismException::new);
        return selected == null ? XMLSignatureFactory.getInstance(algorithm)
                : XMLSignatureFactory.getInstance(algorithm, selected);
    }

    /**
     * Creates a {@link CertificateFactory} for the requested algorithm.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @param provider  preferred provider, subject to the custom provider switch
     * @return a new engine
     * @throws CertificateException if no eligible provider supports the request
     */
    public static CertificateFactory getCertificateFactory(final String algorithm, final Provider provider)
            throws CertificateException {
        final Provider selected = select("CertificateFactory", algorithm, provider, CertificateException::new);
        return selected == null ? CertificateFactory.getInstance(algorithm)
                : CertificateFactory.getInstance(algorithm, selected);
    }

    /**
     * Retrieves a {@link CertificateFactory} instance for the given certificate type.
     *
     * @param type The type of the certificate (e.g., {@link Keeper#TYPE_X509}).
     * @return A {@link CertificateFactory} instance.
     * @throws CryptoException if the certificate type is not found.
     */
    public static CertificateFactory getCertificateFactory(final String type) {
        final Provider provider = getProvider();

        final CertificateFactory factory;
        try {
            factory = getCertificateFactory(type, provider);
        } catch (final CertificateException e) {
            Logger.warn(
                    false,
                    "Crypto",
                    e,
                    "CertificateFactory creation failed: type={}, provider={}, exception={}",
                    type,
                    provider == null ? null : provider.getName(),
                    e.getClass().getSimpleName());
            throw new CryptoException(e);
        }
        return factory;
    }

    /**
     * Creates a {@link Cipher} for the requested algorithm.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     * @throws NoSuchPaddingException   if the requested padding is unavailable
     */
    public static Cipher getCipher(final String algorithm) throws NoSuchAlgorithmException, NoSuchPaddingException {
        return getCipher(algorithm, null);
    }

    /**
     * Creates a {@link Cipher} for the requested algorithm. When BC is excluded, matching providers may advertise a
     * base cipher, a mode, a padding or the complete transformation. The JCA engine still checks the original
     * transformation and its parameters. A provider that cannot supply the requested transformation is skipped so that
     * another provider can handle it.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @param provider  preferred provider, subject to the custom provider switch
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     * @throws NoSuchPaddingException   if the requested padding is unavailable
     */
    public static Cipher getCipher(final String algorithm, final Provider provider)
            throws NoSuchAlgorithmException, NoSuchPaddingException {
        final boolean enabled = useCustomProvider;
        if (provider != null && (enabled || isAlternative(provider))) {
            return Cipher.getInstance(algorithm, provider);
        }
        if (!restrictLookup(enabled)) {
            return Cipher.getInstance(algorithm);
        }
        if (algorithm == null) {
            throw new NoSuchAlgorithmException("Null cipher transformation");
        }
        final boolean standard = algorithm.chars().noneMatch(Character::isWhitespace);
        final int separator = algorithm.indexOf(Symbol.C_SLASH);
        final String base = separator < 0 ? algorithm : algorithm.substring(0, separator).trim();
        final int last = algorithm.lastIndexOf(Symbol.C_SLASH);
        final String mode = last > separator ? algorithm.substring(0, last) : null;
        final String padded = last > separator ? base + Symbol.SLASH + algorithm.substring(last) : null;
        NoSuchPaddingException padding = null;
        for (final Provider candidate : Security.getProviders()) {
            if (isAlternative(candidate) && (!standard || candidate.getService("Cipher", base) != null
                    || candidate.getService("Cipher", algorithm) != null
                    || mode != null && (candidate.getService("Cipher", mode) != null
                            || candidate.getService("Cipher", padded) != null))) {
                try {
                    return Cipher.getInstance(algorithm, candidate);
                } catch (final NoSuchAlgorithmException ignored) {
                } catch (final NoSuchPaddingException unsupported) {
                    padding = unsupported;
                }
            }
        }
        if (padding != null) {
            throw padding;
        }
        throw new NoSuchAlgorithmException(algorithm);
    }

    /**
     * Creates a {@link KeyFactory} for the requested algorithm.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @param provider  preferred provider, subject to the custom provider switch
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     */
    public static KeyFactory getKeyFactory(final String algorithm, final Provider provider)
            throws NoSuchAlgorithmException {
        final Provider selected = select("KeyFactory", algorithm, provider, NoSuchAlgorithmException::new);
        return selected == null ? KeyFactory.getInstance(algorithm) : KeyFactory.getInstance(algorithm, selected);
    }

    /**
     * Creates a {@link KeyGenerator} for the requested algorithm.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     */
    public static KeyGenerator getKeyGenerator(final String algorithm) throws NoSuchAlgorithmException {
        return getKeyGenerator(algorithm, null);
    }

    /**
     * Creates a {@link KeyManagerFactory} for the requested algorithm.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     */
    public static KeyManagerFactory getKeyManagerFactory(final String algorithm) throws NoSuchAlgorithmException {
        final Provider selected = select("KeyManagerFactory", algorithm, null, NoSuchAlgorithmException::new);
        return AnyKeyManager.getKeyManagerFactoryChecked(algorithm, selected);
    }

    /**
     * Creates a {@link KeyStore} using the preferred provider when it is eligible.
     *
     * @param algorithm requested JCA name
     * @param provider  preferred provider or {@code null} for standard lookup
     * @return a new engine
     * @throws KeyStoreException if no eligible provider supports the request
     */
    public static KeyStore getKeyStore(final String algorithm, final Provider provider) throws KeyStoreException {
        final Provider selected = select("KeyStore", algorithm, provider, KeyStoreException::new);
        return selected == null ? KeyStore.getInstance(algorithm) : KeyStore.getInstance(algorithm, selected);
    }

    /**
     * Creates a {@link MessageDigest} for the requested algorithm.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     */
    public static MessageDigest getMessageDigest(final String algorithm) throws NoSuchAlgorithmException {
        return getMessageDigest(algorithm, null);
    }

    /**
     * Creates a {@link MessageDigest} for the requested algorithm.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @param provider  preferred provider, subject to the custom provider switch
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     */
    public static MessageDigest getMessageDigest(final String algorithm, final Provider provider)
            throws NoSuchAlgorithmException {
        final Provider selected = select("MessageDigest", algorithm, provider, NoSuchAlgorithmException::new);
        return selected == null ? MessageDigest.getInstance(algorithm) : MessageDigest.getInstance(algorithm, selected);
    }

    /**
     * Retrieves the {@link java.security.Provider} instance.
     *
     * @return The {@link java.security.Provider} instance, or {@code null} if not using a custom provider.
     */
    public static Provider getProvider() {
        return useCustomProvider ? Custom.INSTANCE : null;
    }

    /**
     * Creates a fresh random source under the current provider policy.
     *
     * @return a cryptographic random generator
     */
    public static SecureRandom getSecureRandom() {
        return getSecureRandom(null);
    }

    /**
     * Preserves the default generator selection unless a registered BC provider must be excluded. Skips advertised
     * algorithms that cannot be instantiated. A supplied seed initializes the generator before it produces any bytes.
     *
     * @param seed optional initial seed
     * @return a new generator from an eligible provider
     * @throws IllegalStateException if the host has no usable alternative
     */
    public static SecureRandom getSecureRandom(final byte[] seed) {
        if (!restrictLookup(useCustomProvider)) {
            return RandomKit.createSecureRandom(seed);
        }
        for (final Provider provider : Security.getProviders()) {
            if (!isAlternative(provider)) {
                continue;
            }
            for (final Provider.Service service : provider.getServices()) {
                if ("SecureRandom".equals(service.getType())) {
                    try {
                        final SecureRandom random = SecureRandom.getInstance(service.getAlgorithm(), provider);
                        if (seed != null) {
                            random.setSeed(seed);
                        }
                        return random;
                    } catch (final NoSuchAlgorithmException ignored) {
                    }
                }
            }
        }
        throw new IllegalStateException("No enabled SecureRandom provider");
    }

    /**
     * Creates a {@link SSLContext} for the requested algorithm.
     *
     * @param algorithm standard JCA name or protocol identifier
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     */
    public static SSLContext getSSLContext(final String algorithm) throws NoSuchAlgorithmException {
        final Provider selected = select("SSLContext", algorithm, null, NoSuchAlgorithmException::new);
        return SSLContextBuilder.getSSLContext(algorithm, selected);
    }

    /**
     * Initializes an independent TLS context with the caller's trust and identity policies.
     *
     * @param keys  client or server identities, or {@code null} for the platform defaults
     * @param trust peer verification managers, or {@code null} for the platform defaults
     * @return initialized TLS context
     * @throws NoSuchAlgorithmException if TLS is unavailable
     * @throws KeyManagementException   if the configured managers cannot initialize TLS
     */
    public static SSLContext getSSLContext(final KeyManager[] keys, final TrustManager[] trust)
            throws NoSuchAlgorithmException, KeyManagementException {
        return getSSLContext("TLS", keys, trust, getSecureRandom());
    }

    /**
     * Initializes a context after applying the active provider policy.
     *
     * @param protocol JSSE protocol name
     * @param keys     identity managers or {@code null} for platform defaults
     * @param trust    trust managers or {@code null} for platform defaults
     * @param random   random source or {@code null} for platform selection
     * @return an initialized context
     * @throws NoSuchAlgorithmException if no eligible provider supports the protocol
     * @throws KeyManagementException   if context initialization fails
     */
    public static SSLContext getSSLContext(
            final String protocol,
            final KeyManager[] keys,
            final TrustManager[] trust,
            final SecureRandom random) throws NoSuchAlgorithmException, KeyManagementException {
        final Provider selected = select("SSLContext", protocol, null, NoSuchAlgorithmException::new);
        return SSLContextBuilder.buildChecked(protocol, selected, keys, trust, random);
    }

    /**
     * Computes a single message authentication code with a fresh engine.
     *
     * @param algorithm MAC algorithm
     * @param key       signing key
     * @param data      encoded message
     * @return authentication tag
     * @throws NoSuchAlgorithmException if the algorithm is unavailable
     * @throws InvalidKeyException      if the engine rejects the key
     */
    public static byte[] mac(final String algorithm, final Key key, final byte[] data)
            throws NoSuchAlgorithmException, InvalidKeyException {
        final Mac engine = createMac(algorithm, null);
        engine.init(key);
        return engine.doFinal(data);
    }

    /**
     * Obtains the configured provider for operations that require its specific algorithms or encodings.
     *
     * @return the active provider
     * @throws CryptoException if custom algorithms are disabled or unavailable
     */
    public static Provider requireProvider() {
        final Provider current = getProvider();
        if (current == null) {
            throw new CryptoException("Custom cryptographic provider is disabled or unavailable");
        }
        return current;
    }

    /**
     * Sets whether to use the custom {@link java.security.Provider}. If disabled, Bus JCA factories exclude BC and keep
     * the host ordering of the remaining providers. Existing engines retain their provider.
     *
     * @param isUseCustomProvider {@code true} to use the custom provider, {@code false} to exclude BC.
     */
    public static void setUseCustomProvider(final boolean isUseCustomProvider) {
        Logger.info(true, "Crypto", "Crypto custom provider switch requested: enabled={}", isUseCustomProvider);
        useCustomProvider = isUseCustomProvider;
        Logger.info(false, "Crypto", "Crypto custom provider switch applied: enabled={}", useCustomProvider);
    }

    /**
     * Creates a {@link KeyGenerator} using the preferred provider when it is eligible.
     *
     * @param algorithm requested JCA name
     * @param provider  preferred provider or {@code null} for standard lookup
     * @return a new engine
     * @throws NoSuchAlgorithmException if no eligible provider supports the request
     */
    static KeyGenerator getKeyGenerator(final String algorithm, final Provider provider)
            throws NoSuchAlgorithmException {
        final Provider selected = select("KeyGenerator", algorithm, provider, NoSuchAlgorithmException::new);
        return selected == null ? KeyGenerator.getInstance(algorithm) : KeyGenerator.getInstance(algorithm, selected);
    }

    /**
     * Preserves normal JCA lookup unless a disabled provider is visible to the JVM. Cipher transformations need a
     * separate lookup because providers may advertise only the base algorithm.
     *
     * @param service     JCA service type
     * @param algorithm   requested name or alias
     * @param preferred   caller-selected provider, or {@code null} for ordinary lookup
     * @param unavailable exception factory for this service
     * @param <E>         service-specific failure type
     * @return an eligible provider or {@code null} to use standard JCA resolution
     * @throws E if no enabled provider supports the request
     */
    static <E extends Exception> Provider select(
            final String service,
            final String algorithm,
            final Provider preferred,
            final Function<String, E> unavailable) throws E {
        final boolean enabled = useCustomProvider;
        if (preferred != null && (enabled || isAlternative(preferred))) {
            return preferred;
        }
        if (restrictLookup(enabled)) {
            for (final Provider candidate : Security.getProviders()) {
                if (isAlternative(candidate) && candidate.getService(service, algorithm) != null) {
                    return candidate;
                }
            }
            throw unavailable.apply("No enabled provider for " + service + " " + algorithm);
        }
        return null;
    }

    /**
     * Creates a {@link java.security.Provider} instance via SPI (Service Provider Interface). This method attempts to
     * load the first available {@link BouncyCastleProvider} implementation.
     *
     * @return A {@link java.security.Provider} instance if found and created, otherwise {@code null} (indicating that
     *         the JDK's default JCE providers will be used).
     */
    private static Provider _createProvider() {
        final Provider registered = Security.getProvider(BOUNCY_CASTLE_PROVIDER_NAME);
        if (null != registered) {
            Logger.info(
                    false,
                    "Crypto",
                    "Crypto SPI provider reused: providerName={}, providerVersion={}",
                    registered.getName(),
                    registered.getVersionStr());
            return registered;
        }

        Logger.debug(
                true,
                "Crypto",
                "Crypto SPI provider lookup started: providerType={}",
                BouncyCastleProvider.class.getName());
        final BouncyCastleProvider factory = NormalSpiLoader.loadFirstAvailable(BouncyCastleProvider.class);
        if (null == factory) {
            Logger.info(false, "Crypto", "Crypto SPI provider lookup completed: providerFound=false");
            return null;
        }

        final Provider provider = factory.create();
        if (Keys.IS_GRAALVM_NATIVE) {
            Security.addProvider(provider);
        }
        Logger.info(
                false,
                "Crypto",
                "Crypto SPI provider initialized: providerName={}, providerVersion={}",
                provider.getName(),
                provider.getVersionStr());
        return provider;
    }

    /**
     * Checks the provider name without modifying the JVM-wide provider order.
     *
     * @param candidate registered provider
     * @return whether the candidate is independent of the disabled BC provider
     */
    private static boolean isAlternative(final Provider candidate) {
        return !BOUNCY_CASTLE_PROVIDER_NAME.equals(candidate.getName());
    }

    /**
     * Checks whether normal JCA lookup could select a disabled provider registered by the host or Native Image.
     *
     * @param enabled custom provider setting captured for this lookup
     * @return whether the engine must explicitly select another provider
     */
    private static boolean restrictLookup(final boolean enabled) {
        return !enabled && Security.getProvider(BOUNCY_CASTLE_PROVIDER_NAME) != null;
    }

    /**
     * Defers SPI discovery until an operation needs the custom provider.
     *
     * @author Kimi Liu
     */
    private static final class Custom {

        /**
         * The shared provider, or {@code null} when no provider is available.
         */
        private static final Provider INSTANCE = _createProvider();

    }

}
