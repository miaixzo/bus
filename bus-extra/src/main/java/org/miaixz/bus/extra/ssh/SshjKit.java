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
package org.miaixz.bus.extra.ssh;

import java.io.File;
import java.io.IOException;

import net.schmizz.sshj.DefaultSecurityProviderConfig;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.transport.verification.PromiscuousVerifier;

import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.crypto.Keeper;
import org.miaixz.bus.logger.Logger;

/**
 * Creates and configures SSH connections through SSHJ. This class provides a simplified way to create and configure an
 * {@link SSHClient}. Project homepage:
 * <a href="https://github.com/hierynomus/sshj">https://github.com/hierynomus/sshj</a>
 *
 * @author Kimi Liu
 */
public class SshjKit {

    /**
     * Constructs a new SshjKit instance.
     */
    public SshjKit() {
        // No initialization required.
    }

    /**
     * Opens and authenticates an SSH client connection using the provided connection details. This method configures
     * the client without automatic provider registration and applies the connector’s host key policy.
     *
     * @param connector The {@link Connector} object containing connection information (host, port, user, password,
     *                  timeout).
     * @return An initialized and authenticated {@link SSHClient} instance.
     * @throws InternalException if an {@link IOException} occurs during connection or authentication.
     */
    public static SSHClient openClient(final Connector connector) {
        SSHClient ssh = null;
        try {
            ssh = client(connector.getKnownHosts());
            ssh.setConnectTimeout((int) connector.getTimeout());
            ssh.setTimeout((int) connector.getTimeout());
            ssh.connect(connector.getHost(), connector.getPort());
            ssh.authPassword(connector.getUser(), connector.getPassword());
        } catch (final IOException e) {
            try {
                if (ssh != null) {
                    ssh.close();
                }
            } catch (final IOException closeFailure) {
                e.addSuppressed(closeFailure);
            }
            Logger.warn(
                    false,
                    "Extra",
                    e,
                    "SSHJ client open failed: hostPresent={}, port={}, timeoutMs={}, exception={}",
                    connector.getHost() != null,
                    connector.getPort(),
                    connector.getTimeout(),
                    e.getClass().getSimpleName());
            throw new InternalException(e);
        }

        return ssh;
    }

    /**
     * Creates a disconnected SSHJ client using the platform security providers and the configured host key policy.
     *
     * @param path optional known hosts file
     * @return configured client owned by the caller
     * @throws IOException if the trust store cannot be loaded
     * @throws IllegalArgumentException if the specified known hosts file is missing, unreadable or empty
     */
    static SSHClient client(final String path) throws IOException {
        final File hosts = Keeper.knownHosts(path);
        final SSHClient client = new SSHClient(new DefaultSecurityProviderConfig());
        try {
            if (hosts == null) {
                client.addHostKeyVerifier(new PromiscuousVerifier());
            } else {
                client.loadKnownHosts(hosts);
            }
            return client;
        } catch (final IOException | RuntimeException failure) {
            try {
                client.close();
            } catch (final IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

}
