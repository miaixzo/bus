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

import com.jcraft.jsch.Channel;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;

import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.xyz.ByteKit;
import org.miaixz.bus.extra.ssh.provider.jsch.ChannelType;
import org.miaixz.bus.crypto.Keeper;
import org.miaixz.bus.logger.Logger;

/**
 * Jsch (Java Secure Channel) class. JSch is a pure Java implementation of the SSH2 protocol, enabling connections to
 * SSH servers for operations like port forwarding, X11 forwarding, file transfers, and remote command execution.
 *
 * @author Kimi Liu
 */
public class JschKit {

    /**
     * Constructs a new JschKit instance.
     */
    public JschKit() {
        // No initialization required.
    }

    /**
     * Opens an SSH session with the specified connection details. This method configures the session with the host,
     * port, user, password, and timeout from the provided {@link Connector}. It also sets default configurations for
     * host key checking and authentication methods.
     *
     * @param connector The {@link Connector} object containing connection information (host, port, user, password,
     *                  timeout).
     * @return An initialized JSch {@link Session} object, not yet connected.
     * @throws InternalException if a {@link JSchException} occurs during session creation.
     */
    public static Session openSession(final Connector connector) {
        final var hosts = Keeper.knownHosts(connector.getKnownHosts());
        final JSch jsch = new JSch();
        final Session session;
        try {
            if (hosts != null) {
                jsch.setKnownHosts(hosts.getPath());
            }
            session = jsch.getSession(connector.getUser(), connector.getHost(), connector.getPort());
            session.setTimeout((int) connector.getTimeout());
        } catch (final JSchException e) {
            Logger.warn(
                    false,
                    "Extra",
                    e,
                    "JSch session creation failed: hostPresent={}, port={}, timeoutMs={}, exception={}",
                    connector.getHost() != null,
                    connector.getPort(),
                    connector.getTimeout(),
                    e.getClass().getSimpleName());
            throw new InternalException(e);
        }

        session.setPassword(ByteKit.toBytes(connector.getPassword(), Charset.UTF_8));
        session.setConfig("StrictHostKeyChecking", hosts == null ? "no" : "yes");

        // Set preferred authentication methods, skipping Kerberos authentication for broader compatibility
        session.setConfig("PreferredAuthentications", "publickey,keyboard-interactive,password");

        return session;
    }

    /**
     * Opens and connects an SSH channel of a specified type. This method first creates the channel and then connects it
     * with the given timeout.
     *
     * @param session     The active SSH {@link Session}.
     * @param channelType The type of channel to open (e.g., shell, sftp), as defined in {@link ChannelType}.
     * @param timeout     The connection timeout duration in milliseconds.
     * @return A connected JSch {@link Channel} object.
     * @throws InternalException if a {@link JSchException} occurs during channel connection.
     */
    public static Channel openChannel(final Session session, final ChannelType channelType, final long timeout) {
        final Channel channel = createChannel(session, channelType, timeout);
        try {
            channel.connect((int) Math.max(timeout, 0));
        } catch (final JSchException e) {
            Logger.warn(
                    false,
                    "Extra",
                    e,
                    "JSch channel connect failed: channelType={}, timeoutMs={}, exception={}",
                    channelType,
                    timeout,
                    e.getClass().getSimpleName());
            throw new InternalException(e);
        }
        return channel;
    }

    /**
     * Creates an SSH channel but does not connect it. If the session is not already connected, this method will connect
     * it first.
     *
     * @param session     The SSH {@link Session}.
     * @param channelType The type of channel to create (e.g., shell, sftp), as defined in {@link ChannelType}.
     * @param timeout     The session connection timeout duration in milliseconds, used if the session is not yet
     *                    connected.
     * @return An unconnected JSch {@link Channel} object.
     * @throws InternalException if a {@link JSchException} occurs during session connection or channel creation.
     */
    public static Channel createChannel(final Session session, final ChannelType channelType, final long timeout) {
        final Channel channel;
        try {
            if (!session.isConnected()) {
                session.connect((int) timeout);
            }
            channel = session.openChannel(channelType.getValue());
        } catch (final JSchException e) {
            Logger.warn(
                    false,
                    "Extra",
                    e,
                    "JSch channel creation failed: channelType={}, timeoutMs={}, sessionConnected={}, exception={}",
                    channelType,
                    timeout,
                    session.isConnected(),
                    e.getClass().getSimpleName());
            throw new InternalException(e);
        }
        return channel;
    }

    /**
     * Closes the specified SSH session if it is not null and is currently connected.
     *
     * @param session The SSH {@link Session} to close.
     */
    public static void close(final Session session) {
        if (session != null && session.isConnected()) {
            session.disconnect();
        }
    }

    /**
     * Closes the specified SSH channel if it is not null and is currently connected.
     *
     * @param channel The SSH {@link Channel} to close.
     */
    public static void close(final Channel channel) {
        if (channel != null && channel.isConnected()) {
            channel.disconnect();
        }
    }

}
