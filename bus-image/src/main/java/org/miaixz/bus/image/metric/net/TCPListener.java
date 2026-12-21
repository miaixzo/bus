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
package org.miaixz.bus.image.metric.net;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.security.GeneralSecurityException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.image.metric.Connection;
import org.miaixz.bus.logger.Logger;

/**
 * Accepts incoming TCP connections, optionally using TLS, and delegates sockets to a protocol handler.
 *
 * @author Kimi Liu
 */
public class TCPListener implements Listener {

    /**
     * Maximum time in milliseconds to wait for the accepting thread after closing the server socket.
     */
    private static final long ACCEPT_EXIT_TIMEOUT_MS = 5000;

    /**
     * The conn value.
     */
    private final Connection conn;

    /**
     * The handler value.
     */
    private final TCPProtocolHandler handler;

    /**
     * The ss value.
     */
    private final ServerSocket ss;

    /**
     * Held while accepting a connection. Closing waits for this lock because Linux may retain the listening port until
     * the accepting thread has left the blocking socket call, even after the server socket has been closed.
     */
    private final ReentrantLock acceptLock = new ReentrantLock();

    /**
     * Creates a new instance.
     *
     * @param conn    the conn.
     * @param handler the handler.
     * @throws IOException              if the operation cannot be completed.
     * @throws GeneralSecurityException if the operation cannot be completed.
     */
    public TCPListener(Connection conn, TCPProtocolHandler handler) throws IOException, GeneralSecurityException {
        try {

            this.conn = conn;
            this.handler = handler;
            ss = conn.isTls() ? createTLSServerSocket(conn) : new ServerSocket();
            conn.setReceiveBufferSize(ss);
            ss.bind(conn.getBindPoint(), conn.getBacklog());
            conn.getDevice().execute(() -> listen());

        } catch (IOException e) {
            Logger.error(
                    false,
                    "Image",
                    e,
                    "TCP listener start failed: host={}, port={}, tls={}, backlog={}, exception={}",
                    conn.getHostname(),
                    conn.getPort(),
                    conn.isTls(),
                    conn.getBacklog(),
                    e.getClass().getSimpleName());
            throw new IOException(
                    "Unable to start TCPListener on " + conn.getHostname() + Symbol.COLON + conn.getPort(), e);
        }
    }

    /**
     * Creates the tls server socket.
     *
     * @param conn the conn.
     * @return the operation result.
     * @throws IOException              if the operation cannot be completed.
     * @throws GeneralSecurityException if the operation cannot be completed.
     */
    public ServerSocket createTLSServerSocket(Connection conn) throws IOException, GeneralSecurityException {
        SSLContext sslContext = conn.getDevice().sslContext();
        SSLServerSocketFactory ssf = sslContext.getServerSocketFactory();
        SSLServerSocket ss = (SSLServerSocket) ssf.createServerSocket();
        ss.setEnabledProtocols(conn.getTlsProtocols());
        ss.setEnabledCipherSuites(conn.getTlsCipherSuites());
        ss.setNeedClientAuth(conn.isTlsNeedClientAuth());
        return ss;
    }

    /**
     * Executes the listen operation.
     */
    public void listen() {
        SocketAddress sockAddr = ss.getLocalSocketAddress();
        Logger.info(true, "Image", "Start TCP Listener on {}", sockAddr);
        try {
            while (!ss.isClosed()) {
                Logger.debug(true, "Image", "Wait for connection on {}", sockAddr);
                Socket s = accept();
                ConnectionMonitor monitor = conn.getDevice() != null ? conn.getDevice().getConnectionMonitor() : null;
                if (conn.isBlackListed(s.getInetAddress())) {
                    if (monitor != null)
                        monitor.onConnectionRejectedBlacklisted(conn, s);
                    Logger.info(true, "Image", "Reject blacklisted connection {}", s);
                    conn.close(s);
                } else {
                    try {
                        conn.setSocketSendOptions(s);
                    } catch (Throwable e) {
                        if (monitor != null)
                            monitor.onConnectionRejected(conn, s, e);
                        Logger.warn(
                                false,
                                "Image",
                                e,
                                "Connection rejected during socket option setup: socketPresent={}, exception={}",
                                s != null,
                                e.getClass().getSimpleName());
                        conn.close(s);
                        continue;
                    }

                    if (monitor != null)
                        monitor.onConnectionAccepted(conn, s);
                    Logger.info(true, "Image", "Accept connection {}", s);
                    try {
                        handler.onAccept(conn, s);
                    } catch (Throwable e) {
                        Logger.warn(
                                false,
                                "Image",
                                e,
                                "Accepted connection handling failed: socketPresent={}, exception={}",
                                s != null,
                                e.getClass().getSimpleName());
                        conn.close(s);
                    }
                }
            }
        } catch (Throwable e) {
            if (!ss.isClosed())
                Logger.error(false, "Image", "Exception on listing on {}:", sockAddr, e);
        }
        Logger.info(false, "Image", "Stop TCP Listener on {}", sockAddr);
    }

    /**
     * Accepts a connection while tracking whether the server socket is inside its blocking accept call.
     *
     * @return the accepted socket
     * @throws IOException if the socket is closed or accepting a connection fails
     */
    private Socket accept() throws IOException {
        acceptLock.lock();
        try {
            return ss.accept();
        } finally {
            acceptLock.unlock();
        }
    }

    /**
     * Gets the end point.
     *
     * @return the end point.
     */
    @Override
    public SocketAddress getEndPoint() {
        return ss.getLocalSocketAddress();
    }

    /**
     * Closes the server socket and waits up to five seconds for the accepting thread to leave the blocking socket call,
     * allowing the listening port to be rebound. An interruption or timeout ends the wait; the caller's interrupt
     * status is preserved.
     *
     * @throws IOException if the operation cannot be completed.
     */
    @Override
    public void close() throws IOException {
        try {
            ss.close();
        } catch (Throwable e) {
            Logger.error(
                    false,
                    "Image",
                    e,
                    "TCP listener close failed: endpoint={}, exception={}",
                    ss.getLocalSocketAddress(),
                    e.getClass().getSimpleName());
            // Ignore errors when closing server socket
        }
        awaitAcceptExited();
    }

    /**
     * Waits for any in-flight accept call to finish without allowing a pre-existing interrupt to skip the wait.
     * Restores the interrupt flag if it was already set or the wait is interrupted.
     */
    private void awaitAcceptExited() {
        boolean interrupted = Thread.interrupted();
        try {
            if (acceptLock.tryLock(ACCEPT_EXIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                acceptLock.unlock();
            } else {
                Logger.warn(
                        false,
                        "Image",
                        "TCP Listener on {} did not leave accept() within {} ms after close",
                        ss.getLocalSocketAddress(),
                        ACCEPT_EXIT_TIMEOUT_MS);
            }
        } catch (InterruptedException e) {
            interrupted = true;
            Logger.warn(
                    false,
                    "Image",
                    "Interrupted while waiting for TCP Listener on {} to leave accept()",
                    ss.getLocalSocketAddress());
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

}
