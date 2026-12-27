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
import java.net.*;
import java.nio.channels.UnresolvedAddressException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.TrustManager;

import org.miaixz.bus.core.lang.exception.TimeoutException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.cortex.registry.RegistryManifest;
import org.miaixz.bus.crypto.Holder;
import org.miaixz.bus.crypto.Keeper;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.fabric.Context;
import org.miaixz.bus.fabric.Fabric;
import org.miaixz.bus.fabric.Options;
import org.miaixz.bus.fabric.Timeout;
import org.miaixz.bus.fabric.network.tls.TlsPolicy;
import org.miaixz.bus.fabric.network.tls.cert.CertificatePolicy;
import org.miaixz.bus.fabric.network.tls.context.TlsContext;
import org.miaixz.bus.fabric.protocol.http.retry.HttpRetryPolicy;

/**
 * Retrieves and authenticates a published configuration before the Spring application context starts.
 * <p>
 * A fetch owns its Fabric context and applies a shared deadline across all attempts. The result distinguishes temporary
 * unavailability from authentication, transport security, and invalid snapshot failures.
 *
 * @author Kimi Liu
 */
public class CortexFetcher {

    /**
     * Maximum number of HTTP requests per fetch.
     */
    private static final int ATTEMPTS = 3;

    /**
     * Shared request and backoff budget in nanoseconds.
     */
    private static final long BUDGET = Duration.ofSeconds(10).toNanos();

    /**
     * Fabric policy that leaves retries to the fetcher and disables redirects.
     */
    private static final HttpRetryPolicy RETRY = HttpRetryPolicy.builder().maxAttempts(0).maxStaleRetries(0)
            .maxRedirects(0).retryOnConnectionFailure(false).build();

    /**
     * Configured startup configuration endpoint.
     */
    private final URI endpoint;

    /**
     * Application code used for authorization and response validation.
     */
    private final String app;

    /**
     * Bearer credential scoped to the application.
     */
    private final String credential;

    /**
     * Optional PEM trust file for the gateway connection.
     */
    private final Path caFile;

    /**
     * Declared wire fields used for this application's startup configuration protocol.
     */
    private final Wire wire;

    /**
     * Supplies the query and response field names for a deployment's configuration endpoint.
     *
     * @param application    application identity field shared by request and response
     * @param selector       optional configuration query selector
     * @param selection      value for the optional selector
     * @param configurations response field containing configuration nodes
     * @param status         response status field
     * @param success        expected successful status
     * @param data           response payload field
     * @param nodes          configuration node field declarations
     */
    record Wire(String application, String selector, String selection, String configurations, String status,
            String success, String data, RegistryManifest.NodeFields nodes) {
    }

    /**
     * Creates a fetcher for one registered application.
     *
     * @param endpoint   validated discovery endpoint
     * @param app        application code
     * @param credential application reader credential
     * @param caFile     PEM trust file, or {@code null} to use the default trust roots
     * @param wire       deployment wire fields
     */
    CortexFetcher(URI endpoint, String app, String credential, Path caFile, Wire wire) {
        this.endpoint = endpoint;
        this.app = app;
        this.credential = credential;
        this.caFile = caFile;
        this.wire = wire;
    }

    /**
     * Represents the validated published configuration or the reason it could not be obtained.
     *
     * @param configs     decoded JSON objects by configuration code, empty when unavailable
     * @param unavailable unavailability reason, or {@code null} when the published configuration was read
     */
    record Snapshot(Map<String, Map<String, Object>> configs, String unavailable) {

        /**
         * Creates a result with no available publication.
         *
         * @param reason stable reason code for startup diagnostics
         * @return unavailable snapshot result
         */
        static Snapshot unavailable(String reason) {
            return new Snapshot(Map.of(), reason);
        }

    }

    /**
     * Fetches the published configuration and retries eligible transport failures within the retry budget.
     *
     * @return the published snapshot or the reason it is temporarily unavailable
     * @throws IOException           if the gateway trust configuration cannot be loaded
     * @throws IllegalStateException if the response is rejected, the snapshot is invalid, or startup is interrupted
     */
    Snapshot fetch() throws IOException {
        final long deadline = System.nanoTime() + BUDGET;
        try (Context context = Context.builder().options(Options.of(TlsPolicy.OPTION, tls())).build()) {
            for (int attempt = 0; attempt < ATTEMPTS && deadline - System.nanoTime() > 0; attempt++) {
                try {
                    Snapshot snapshot = request(context, deadline);
                    if (snapshot != null) {
                        return snapshot;
                    }
                } catch (RuntimeException failure) {
                    if (!transientFailure(failure)) {
                        throw failure;
                    }
                }
                if (attempt + 1 < ATTEMPTS) {
                    try {
                        long pause = Duration.ofMillis(ThreadLocalRandom.current().nextLong(100, 300)).toNanos();
                        long remaining = deadline - System.nanoTime();
                        if (remaining > 0) {
                            Thread.sleep(Duration.ofNanos(Math.min(pause, remaining)));
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("SDC startup read interrupted");
                    }
                }
            }
        }
        return Snapshot.unavailable("SDC_UNAVAILABLE");
    }

    /**
     * Requests the latest published configuration within the remaining time budget.
     *
     * @param context  Fabric context for the fetch
     * @param deadline monotonic deadline in nanoseconds
     * @return the configuration or an unavailable result, or {@code null} when the request budget is exhausted
     * @throws IllegalStateException if the gateway rejects the request or returns an invalid response
     */
    private Snapshot request(Context context, long deadline) {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
            return null;
        }
        Duration call = Duration.ofNanos(Math.min(remaining, Duration.ofSeconds(4).toNanos()));
        Timeout timeout = Timeout.builder().call(call).connect(shorter(call, Duration.ofSeconds(1)))
                .read(shorter(call, Duration.ofSeconds(3))).build();
        var request = Fabric.http(context).get(endpoint.toASCIIString()).query(wire.application(), app)
                .header(Http.Header.ACCEPT, MediaType.APPLICATION_JSON).header("Authorization", "Bearer " + credential);
        if (!wire.selector().isBlank()) {
            request.query(wire.selector(), wire.selection());
        }
        try (var response = request.retryPolicy(RETRY).timeout(timeout).execute()) {
            int status = response.code();
            if (status == 502 || status == 503 || status == 504 || status == 404) {
                return Snapshot.unavailable("HTTP_" + status);
            }
            if (status != 200) {
                throw new IllegalStateException("Registry configuration request failed with HTTP " + status);
            }
            Map<?, ?> envelope = object(response.bytes(RegistryManifest.MAXIMUM_BYTES));
            if (!wire.success().equals(String.valueOf(envelope.get(wire.status())))
                    || !(envelope.get(wire.data()) instanceof Map<?, ?> data)) {
                throw new IllegalStateException("Invalid registry configuration response");
            }
            var nodes = RegistryManifest
                    .configuration(data, app, wire.application(), wire.configurations(), wire.nodes());
            return nodes.isEmpty() ? Snapshot.unavailable("EMPTY_CONFIGURATION") : new Snapshot(nodes, null);
        }
    }

    /**
     * Builds a hostname-verifying TLS policy with the selected gateway trust roots.
     *
     * @return Fabric transport policy
     * @throws IOException if the configured PEM trust file cannot be read or parsed
     */
    private TlsPolicy tls() throws IOException {
        var settings = TlsPolicy.defaults().settings().toBuilder().versions(List.of("TLSv1.3", "TLSv1.2"))
                .allEnabledCipherSuites().verifyHostname(true);
        if (caFile == null) {
            return TlsPolicy.of(TlsContext.defaults(), settings.build());
        }
        if (!Files.isRegularFile(caFile) || Files.size(caFile) > RegistryManifest.MAXIMUM_BYTES) {
            throw new IOException("Invalid SDC trust file");
        }
        try (var input = Files.newInputStream(caFile)) {
            var roots = Keeper.getCertificateFactory("X.509", null).generateCertificates(input).stream()
                    .map(X509Certificate.class::cast).toArray(X509Certificate[]::new);
            if (roots.length == 0) {
                throw new GeneralSecurityException("Missing SDC trust roots");
            }
            var certificate = CertificatePolicy.builder().trustRoots(roots).build();
            SSLContext ssl = Holder.getSSLContext("TLS");
            ssl.init(null, new TrustManager[] { certificate.trustManager() }, null);
            return TlsPolicy.of(TlsContext.of(ssl), settings.certificate(certificate).build());
        } catch (GeneralSecurityException failure) {
            throw new IOException("Invalid SDC trust configuration");
        }
    }

    /**
     * Chooses the smaller duration so an individual timeout stays within the remaining budget.
     *
     * @param first  first duration
     * @param second second duration
     * @return the shorter duration
     */
    private static Duration shorter(Duration first, Duration second) {
        return first.compareTo(second) < 0 ? first : second;
    }

    /**
     * Classifies transport availability failures across the cause chain.
     *
     * @param error transport failure
     * @return {@code true} when the cause chain contains a retryable availability failure and no TLS or certificate
     *         error
     */
    private static boolean transientFailure(Throwable error) {
        boolean availability = false;
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SSLException || cause instanceof java.security.cert.CertificateException) {
                return false;
            }
            availability |= cause instanceof ConnectException || cause instanceof NoRouteToHostException
                    || cause instanceof SocketTimeoutException || cause instanceof TimeoutException
                    || cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException
                    || cause instanceof java.util.concurrent.TimeoutException;
        }
        return availability;
    }

    /**
     * Parses one JSON object using the startup protocol's depth and duplicate-key checks.
     *
     * @param bytes UTF-8 JSON
     * @return object members represented as Java values
     * @throws IllegalStateException if valid JSON has a top-level value other than an object
     */
    private static Map<?, ?> object(byte[] bytes) {
        if (JsonKit.toJavaValue(JsonKit.readValue(bytes, 16, true)) instanceof Map<?, ?> values) {
            return values;
        }
        throw new IllegalStateException("Expected an SDC configuration object");
    }

}
