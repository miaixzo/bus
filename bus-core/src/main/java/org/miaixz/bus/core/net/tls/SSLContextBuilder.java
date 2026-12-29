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
package org.miaixz.bus.core.net.tls;

import java.io.Serial;
import java.security.*;
import java.util.Arrays;

import javax.net.ssl.*;

import org.miaixz.bus.core.Builder;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.core.xyz.ArrayKit;
import org.miaixz.bus.core.xyz.StringKit;

/**
 * A builder for {@link SSLContext} objects.
 * <p>
 * This builder allows for the customization of:
 * <ul>
 * <li>The protocol (default: TLS)</li>
 * <li>{@link KeyManager} (default: none)</li>
 * <li>{@link TrustManager} (default: none)</li>
 * <li>{@link SecureRandom} (default: none)</li>
 * </ul>
 * After configuration, an {@link SSLContext} can be built. The {@link SSLSocketFactory} can be obtained by calling
 * {@link SSLContext#getSocketFactory()}.
 *
 * @author Kimi Liu
 */
public class SSLContextBuilder implements Builder<SSLContext> {

    @Serial
    private static final long serialVersionUID = 2538128612266L;

    /**
     * The SSL protocol to use.
     */
    private String protocol = Protocol.TLS.name;

    /**
     * The key managers.
     */
    private KeyManager[] keyManagers;

    /**
     * The trust managers.
     */
    private TrustManager[] trustManagers;

    /**
     * The secure random number generator.
     */
    private SecureRandom secureRandom;

    /**
     * The security provider.
     */
    private Provider provider;

    /**
     * Constructs a new {@code SSLContextBuilder}.
     */
    public SSLContextBuilder() {
        // No initialization required.
    }

    /**
     * Builds the {@link SSLContext}.
     *
     * @return The {@link SSLContext}.
     */
    @Override
    public SSLContext build() {
        return buildQuietly();
    }

    /**
     * Builds the {@link SSLContext}, throwing checked exceptions on failure.
     *
     * @return The {@link SSLContext}.
     * @throws NoSuchAlgorithmException if the specified protocol is not available.
     * @throws KeyManagementException   if initializing the context fails.
     */
    public SSLContext buildChecked() throws NoSuchAlgorithmException, KeyManagementException {
        return buildChecked(protocol, provider, keyManagers, trustManagers, secureRandom);
    }

    /**
     * Initializes a context with the supplied JSSE arguments, preserving explicit empty manager arrays.
     *
     * @param protocol requested protocol
     * @param provider explicit provider or {@code null} for platform lookup
     * @param keys     key managers or {@code null} for platform defaults
     * @param trust    trust managers or {@code null} for platform defaults
     * @param random   random source or {@code null} for platform selection
     * @return the initialized context
     * @throws NoSuchAlgorithmException if the protocol is unavailable
     * @throws KeyManagementException   if the managers cannot initialize the context
     */
    public static SSLContext buildChecked(
            final String protocol,
            final Provider provider,
            final KeyManager[] keys,
            final TrustManager[] trust,
            final SecureRandom random) throws NoSuchAlgorithmException, KeyManagementException {
        final SSLContext context = getSSLContext(protocol, provider);
        context.init(keys, trust, random);
        return context;
    }

    /**
     * Builds the {@link SSLContext}, wrapping any {@link GeneralSecurityException} in an {@link InternalException}.
     *
     * @return The {@link SSLContext}.
     * @throws InternalException wrapping a {@link GeneralSecurityException}.
     */
    public SSLContext buildQuietly() throws InternalException {
        try {
            return buildChecked();
        } catch (final GeneralSecurityException e) {
            throw new InternalException(e);
        }
    }

    /**
     * Creates an {@link SSLContext}.
     *
     * @param protocol     The SSL protocol (e.g., TLS).
     * @param keyManager   The key manager, or {@code null} for the default.
     * @param trustManager The trust manager, or {@code null} for the default.
     * @return The created {@link SSLContext}.
     * @throws InternalException if a {@link GeneralSecurityException} occurs.
     */
    public static SSLContext createSSLContext(
            final String protocol,
            final KeyManager keyManager,
            final TrustManager trustManager) throws InternalException {
        return createSSLContext(
                protocol,
                keyManager == null ? null : new KeyManager[] { keyManager },
                trustManager == null ? null : new TrustManager[] { trustManager });
    }

    /**
     * Creates and initializes an {@link SSLContext}.
     *
     * @param keyStore The {@link KeyStore}.
     * @param password The password.
     * @return The created {@link SSLContext}.
     * @throws InternalException if a {@link GeneralSecurityException} occurs.
     */
    public static SSLContext createSSLContext(final KeyStore keyStore, final char[] password) throws InternalException {
        return createSSLContext(
                AnyKeyManager.getKeyManagers(keyStore, password),
                AnyTrustManager.getTrustManagers(keyStore));
    }

    /**
     * Creates and initializes an {@link SSLContext}.
     *
     * @param keyManagers   The key managers, or {@code null} for the default.
     * @param trustManagers The trust managers, or {@code null} for the default.
     * @return The created {@link SSLContext}.
     * @throws InternalException if a {@link GeneralSecurityException} occurs.
     */
    public static SSLContext createSSLContext(final KeyManager[] keyManagers, final TrustManager[] trustManagers)
            throws InternalException {
        return createSSLContext(null, keyManagers, trustManagers);
    }

    /**
     * Creates and initializes an {@link SSLContext}.
     *
     * @param protocol      The SSL protocol (e.g., TLS).
     * @param keyManagers   The key managers, or {@code null} for the default.
     * @param trustManagers The trust managers, or {@code null} for the default.
     * @return The created {@link SSLContext}.
     * @throws InternalException if a {@link GeneralSecurityException} occurs.
     */
    public static SSLContext createSSLContext(
            final String protocol,
            final KeyManager[] keyManagers,
            final TrustManager[] trustManagers) throws InternalException {
        return of().setProtocol(protocol).setKeyManagers(keyManagers).setTrustManagers(trustManagers).build();
    }

    /**
     * Creates an {@link SSLContext} that trusts all certificates, using the TLS protocol.
     *
     * @return The created {@link SSLContext}.
     * @throws InternalException if a {@link GeneralSecurityException} occurs.
     */
    public static SSLContext createTrustAnySSLContext() throws InternalException {
        return createTrustAnySSLContext(null);
    }

    /**
     * Creates an {@link SSLContext} that trusts all certificates.
     *
     * @param protocol The SSL protocol (e.g., TLS). If {@code null}, TLS will be used as the default.
     * @return The created {@link SSLContext}.
     * @throws InternalException if a {@link GeneralSecurityException} occurs.
     */
    public static SSLContext createTrustAnySSLContext(final String protocol) throws InternalException {
        return of().setProtocol(protocol)
                // Trust all servers
                .setTrustManagers(AnyTrustManager.TRUST_ANYS).build();
    }

    /**
     * Gets the default {@link SSLContext}.
     *
     * @return The default {@link SSLContext}.
     * @throws InternalException if the default SSLContext cannot be retrieved.
     */
    public static SSLContext getDefault() {
        try {
            return SSLContext.getDefault();
        } catch (final NoSuchAlgorithmException e) {
            throw new InternalException(e);
        }
    }

    /**
     * Gets an {@link SSLContext} instance for the most recent version of TLS, falling back to older versions if
     * necessary.
     *
     * @return The {@link SSLContext} instance.
     */
    public static SSLContext getSSLContext() {
        try {
            return getSSLContext(Protocol.TLSv1_3.name, null);
        } catch (NoSuchAlgorithmException e) {
            try {
                return getSSLContext(Protocol.TLS.name, null);
            } catch (NoSuchAlgorithmException e2) {
                throw new IllegalStateException("No TLS provider", e);
            }
        }
    }

    /**
     * Obtains an uninitialized context without overriding the requested protocol.
     *
     * @param protocol exact JSSE protocol name
     * @param provider explicit provider or {@code null} for platform lookup
     * @return a fresh context
     * @throws NoSuchAlgorithmException if the protocol is unavailable
     */
    public static SSLContext getSSLContext(final String protocol, final Provider provider)
            throws NoSuchAlgorithmException {
        return provider == null ? SSLContext.getInstance(protocol) : SSLContext.getInstance(protocol, provider);
    }

    /**
     * Creates a new {@link SSLSocketFactory} with the given trust manager.
     *
     * @param x509TrustManager The trust manager.
     * @return The new {@link SSLSocketFactory}.
     */
    public static SSLSocketFactory newSslSocketFactory(X509TrustManager x509TrustManager) {
        try {
            SSLContext sslContext = getSSLContext();
            sslContext.init(null, new TrustManager[] { x509TrustManager }, null);
            return sslContext.getSocketFactory();
        } catch (GeneralSecurityException e) {
            throw new AssertionError("No System TLS", e); // The system has no TLS. Just give up.
        }
    }

    /**
     * Creates a new default {@link X509TrustManager}.
     *
     * @return The new {@link X509TrustManager}.
     */
    public static X509TrustManager newTrustManager() {
        try {
            TrustManagerFactory trustManagerFactory = TrustManagerFactory
                    .getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustManagerFactory.init((KeyStore) null);
            TrustManager[] trustManagers = trustManagerFactory.getTrustManagers();
            if (trustManagers.length != 1 || !(trustManagers[0] instanceof X509TrustManager)) {
                throw new IllegalStateException("Unexpected default trust managers:" + Arrays.toString(trustManagers));
            }
            return (X509TrustManager) trustManagers[0];
        } catch (GeneralSecurityException e) {
            throw new AssertionError("No System TLS", e); // The system has no TLS. Just give up.
        }
    }

    /**
     * Creates a new {@code SSLContextBuilder}.
     *
     * @return A new {@code SSLContextBuilder}.
     */
    public static SSLContextBuilder of() {
        return new SSLContextBuilder();
    }

    /**
     * Sets the JSSE key managers.
     *
     * @param keyManagers The JSSE key managers, or {@code null} to use the platform defaults.
     * @return This builder.
     */
    public SSLContextBuilder setKeyManagers(final KeyManager... keyManagers) {
        this.keyManagers = ArrayKit.isNotEmpty(keyManagers) ? keyManagers : null;
        return this;
    }

    /**
     * Sets the SSL protocol (e.g., TLS).
     *
     * @param protocol The protocol.
     * @return This builder.
     */
    public SSLContextBuilder setProtocol(final String protocol) {
        if (StringKit.isNotBlank(protocol)) {
            this.protocol = protocol;
        }
        return this;
    }

    /**
     * Sets the security provider.
     *
     * @param provider The provider, or {@code null} to use the default or global provider.
     * @return This builder.
     */
    public SSLContextBuilder setProvider(final Provider provider) {
        this.provider = provider;
        return this;
    }

    /**
     * Sets the {@link SecureRandom}.
     *
     * @param secureRandom The {@link SecureRandom}.
     * @return This builder.
     */
    public SSLContextBuilder setSecureRandom(final SecureRandom secureRandom) {
        if (null != secureRandom) {
            this.secureRandom = secureRandom;
        }
        return this;
    }

    /**
     * Sets the trust managers.
     *
     * @param trustManagers The list of trust managers, or {@code null} to use the platform defaults.
     * @return This builder.
     */
    public SSLContextBuilder setTrustManagers(final TrustManager... trustManagers) {
        this.trustManagers = ArrayKit.isNotEmpty(trustManagers) ? trustManagers : null;
        return this;
    }

}
