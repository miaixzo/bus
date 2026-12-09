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
package org.miaixz.bus.fabric.network.tls;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.channels.AsynchronousCloseException;
import java.nio.channels.ClosedChannelException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

import javax.net.ssl.SSLEngineResult;
import javax.net.ssl.SSLEngineResult.HandshakeStatus;

import org.miaixz.bus.core.Lifecycle;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.io.buffer.Buffer;
import org.miaixz.bus.core.io.buffer.NioBuffer;
import org.miaixz.bus.core.io.buffer.NioBufferAllocator;
import org.miaixz.bus.core.io.sink.Sink;
import org.miaixz.bus.core.io.source.Source;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.exception.*;
import org.miaixz.bus.core.net.Protocol;
import org.miaixz.bus.crypto.builtin.TlsHandshake;
import org.miaixz.bus.fabric.Listener;
import org.miaixz.bus.fabric.Timeout;
import org.miaixz.bus.fabric.network.Conduit;
import org.miaixz.bus.fabric.observe.metrics.FabricMeter;
import org.miaixz.bus.fabric.observe.metrics.FabricMeter.Counter;
import org.miaixz.bus.fabric.runtime.Activity;
import org.miaixz.bus.fabric.runtime.dispatch.DispatchHandle;
import org.miaixz.bus.fabric.runtime.dispatch.Dispatcher;
import org.miaixz.bus.logger.Logger;

/**
 * Concurrent TLS state machine exposing one plaintext {@link Conduit} boundary.
 *
 * @author Kimi Liu
 */
public class TlsChannel implements Conduit, Lifecycle {

    /**
     * Empty plaintext used for handshake and close records.
     */
    private static final ByteBuffer EMPTY = ByteBuffer.wrap(new byte[Normal._0]).asReadOnlyBuffer();

    /**
     * Underlying encrypted conduit.
     */
    private final Conduit conduit;

    /**
     * TLS engine adapter.
     */
    private final TlsEngine engine;

    /**
     * Borrowed runtime dispatcher.
     */
    private final Dispatcher dispatcher;

    /**
     * Operation timeout policy.
     */
    private final Timeout timeout;

    /**
     * Protocol-configurable plaintext read timeout. HTTP, WebSocket and Socket owners mutate this policy without
     * reaching through TLS to the encrypted transport.
     */
    private final org.miaixz.bus.core.io.timout.Timeout readTimeout;

    /**
     * Protocol-configurable plaintext write timeout kept separate from reads for full-duplex TLS traffic.
     */
    private final org.miaixz.bus.core.io.timout.Timeout writeTimeout;

    /**
     * Borrowed runtime meter, or null when metrics are disabled.
     */
    private final FabricMeter meter;

    /**
     * Optional lifecycle listener.
     */
    private final Listener<Object> listener;

    /**
     * Serializes handshake ownership.
     */
    private final ReentrantLock handshakeLock;

    /**
     * Serializes unwrap and encrypted reads.
     */
    private final ReentrantLock readLock;

    /**
     * Serializes wrap, encrypted writes, and close_notify.
     */
    private final ReentrantLock writeLock;

    /**
     * H2-only provider boundary; HTTP/1.1 retains the lower-tail native duplex path.
     */
    private final ReentrantLock http2EngineLock;

    /**
     * Protects state, failure, and staging-buffer references.
     */
    private final ReentrantLock stateLock;

    /**
     * Allocator for persistent encrypted staging buffers.
     */
    private final NioBufferAllocator packetBuffers;

    /**
     * Allocator for the persistent plaintext staging buffer.
     */
    private final NioBufferAllocator applicationBuffers;

    /**
     * Ensures persistent leases and allocators close once.
     */
    private final AtomicBoolean buffersClosed;

    /**
     * Ensures close_notify is emitted once.
     */
    private final AtomicBoolean closeNotifySent;

    /**
     * Ensures the open listener fires once.
     */
    private final AtomicBoolean openNotified;

    /**
     * Ensures the close listener fires once.
     */
    private final AtomicBoolean closeNotified;

    /**
     * Plaintext source view.
     */
    private final Source source;

    /**
     * Plaintext sink view.
     */
    private final Sink sink;

    /**
     * Current encrypted-input lease.
     */
    private NioBuffer encryptedInputLease;

    /**
     * Current pending-plaintext lease.
     */
    private NioBuffer pendingPlaintextLease;

    /**
     * Current encrypted-output lease.
     */
    private NioBuffer encryptedOutputLease;

    /**
     * Persistent encrypted input in read mode.
     */
    private ByteBuffer encryptedInput;

    /**
     * Persistent pending plaintext in read mode.
     */
    private ByteBuffer pendingPlaintext;

    /**
     * Persistent encrypted output in read mode while idle.
     */
    private ByteBuffer encryptedOutput;

    /**
     * Current TLS state.
     */
    private volatile TlsState tlsState;

    /**
     * Immutable handshake metadata materialized once when the handshake completes.
     */
    private volatile TlsHandshake completedHandshake;

    /**
     * Shared in-flight handshake submitted to the owning Dispatcher, or {@code null} while idle.
     */
    private volatile CompletableFuture<TlsHandshake> handshakeFuture;

    /**
     * First terminal failure.
     */
    private volatile Throwable failure;

    /**
     * Creates a TLS state machine borrowing all runtime resources.
     *
     * @param conduit    encrypted conduit
     * @param engine     TLS engine
     * @param listener   lifecycle listener
     * @param dispatcher borrowed dispatcher
     * @param timeout    operation timeouts
     * @param meter      borrowed TLS metrics registry, or {@code null}
     */
    public TlsChannel(final Conduit conduit, final TlsEngine engine, final Listener<Object> listener,
            final Dispatcher dispatcher, final Timeout timeout, final FabricMeter meter) {
        if (conduit == null) {
            throw new ValidateException("Network conduit must not be null");
        }
        if (engine == null) {
            throw new ValidateException("TLS engine must not be null");
        }
        if (dispatcher == null) {
            throw new ValidateException("TLS dispatcher must not be null");
        }
        if (timeout == null) {
            throw new ValidateException("TLS timeout must not be null");
        }
        this.conduit = conduit;
        this.engine = engine;
        this.listener = listener;
        this.dispatcher = dispatcher;
        this.timeout = timeout;
        this.readTimeout = new org.miaixz.bus.core.io.timout.Timeout();
        this.writeTimeout = new org.miaixz.bus.core.io.timout.Timeout();
        this.readTimeout.timeout(timeout.read());
        this.writeTimeout.timeout(timeout.write());
        this.meter = meter;
        this.handshakeLock = new ReentrantLock();
        this.readLock = new ReentrantLock();
        this.writeLock = new ReentrantLock();
        this.http2EngineLock = new ReentrantLock(true);
        this.stateLock = new ReentrantLock();
        final int packetSize = checkedInitialSize(engine.packetBufferSize());
        final int applicationSize = checkedInitialSize(engine.applicationBufferSize());
        this.packetBuffers = NioBufferAllocator.heap(packetSize, Normal._4);
        this.applicationBuffers = NioBufferAllocator.heap(applicationSize, Normal._2);
        this.encryptedInputLease = packetBuffers.allocate();
        this.pendingPlaintextLease = applicationBuffers.allocate();
        this.encryptedOutputLease = packetBuffers.allocate();
        this.encryptedInput = emptyReadBuffer(encryptedInputLease.buffer());
        this.pendingPlaintext = emptyReadBuffer(pendingPlaintextLease.buffer());
        this.encryptedOutput = emptyReadBuffer(encryptedOutputLease.buffer());
        this.tlsState = TlsState.NEW;
        this.buffersClosed = new AtomicBoolean();
        this.closeNotifySent = new AtomicBoolean();
        this.openNotified = new AtomicBoolean();
        this.closeNotified = new AtomicBoolean();
        this.source = new TlsSource();
        this.sink = new TlsSink();
    }

    /**
     * Wraps a conduit with default TLS timeouts.
     *
     * @param conduit    encrypted conduit
     * @param engine     TLS engine
     * @param listener   lifecycle listener
     * @param dispatcher borrowed dispatcher
     * @return TLS channel
     */
    public static TlsChannel wrap(
            final Conduit conduit,
            final TlsEngine engine,
            final Listener<Object> listener,
            final Dispatcher dispatcher) {
        return wrap(conduit, engine, listener, dispatcher, Timeout.defaults(), null);
    }

    /**
     * Wraps a conduit with explicit TLS timeouts.
     *
     * @param conduit    encrypted conduit
     * @param engine     TLS engine
     * @param listener   lifecycle listener
     * @param dispatcher borrowed dispatcher
     * @param timeout    operation timeouts
     * @return TLS channel
     */
    public static TlsChannel wrap(
            final Conduit conduit,
            final TlsEngine engine,
            final Listener<Object> listener,
            final Dispatcher dispatcher,
            final Timeout timeout) {
        return wrap(conduit, engine, listener, dispatcher, timeout, null);
    }

    /**
     * Wraps a conduit while borrowing the owning Reactor meter.
     *
     * @param conduit    encrypted conduit
     * @param engine     TLS engine
     * @param listener   lifecycle listener
     * @param dispatcher borrowed dispatcher
     * @param timeout    operation timeouts
     * @param meter      borrowed runtime meter, or null
     * @return TLS channel
     */
    public static TlsChannel wrap(
            final Conduit conduit,
            final TlsEngine engine,
            final Listener<Object> listener,
            final Dispatcher dispatcher,
            final Timeout timeout,
            final FabricMeter meter) {
        return new TlsChannel(conduit, engine, listener, dispatcher, timeout, meter);
    }

    /**
     * Returns a bounded doubled staging capacity.
     *
     * @param current current capacity
     * @param session current SSL session recommendation
     * @param name    buffer name
     * @return expanded capacity
     */
    private static int grownCapacity(final int current, final int session, final String name) {
        final long requested = Math.max((long) current * Normal._2, session);
        if (requested > Normal.MEBI || requested <= current) {
            throw new ProtocolException("TLS " + name + " exceeded the 1 MiB staging limit");
        }
        return (int) requested;
    }

    /**
     * Completes an interruptible blocking TLS operation on its request owner.
     *
     * @param operation blocking TLS operation executed by the calling request owner
     * @param <T>       operation result type
     * @return already completed or failed future containing the operation outcome
     */
    private static <T> CompletableFuture<T> directFuture(final SupplierX<T> operation) {
        try {
            return CompletableFuture.completedFuture(operation.get());
        } catch (final Throwable failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    /**
     * Validates an initial SSL session buffer size.
     *
     * @param size session buffer size
     * @return validated size
     */
    private static int checkedInitialSize(final int size) {
        if (size <= Normal._0 || size > Normal.MEBI) {
            throw new ProtocolException("TLS session buffer size exceeds the 1 MiB staging limit: " + size);
        }
        return size;
    }

    /**
     * Initializes a newly allocated buffer as an empty read-mode buffer.
     *
     * @param buffer allocated buffer
     * @return empty read-mode buffer
     */
    private static ByteBuffer emptyReadBuffer(final ByteBuffer buffer) {
        buffer.clear();
        buffer.flip();
        return buffer;
    }

    /**
     * Transfers a core buffer into a NIO target.
     *
     * @param source core source
     * @param target NIO target
     * @param count  exact byte count
     */
    private static void transfer(final Buffer source, final ByteBuffer target, final long count) {
        final int before = target.position();
        try {
            source.read(target);
        } catch (final IOException e) {
            throw new SocketException("Unable to transfer TLS input", e);
        }
        if (target.position() - before != count) {
            throw new InternalException("TLS input transfer count mismatch");
        }
    }

    /**
     * Transfers a NIO source into a core target.
     *
     * @param source NIO source
     * @param target core target
     */
    private static void transfer(final ByteBuffer source, final Buffer target) {
        try {
            target.write(source);
        } catch (final IOException e) {
            throw new SocketException("Unable to transfer TLS output", e);
        }
    }

    /**
     * Consumes plaintext only after its complete TLS record was written.
     *
     * @param source plaintext source
     * @param count  consumed byte count
     */
    private static void consume(final Buffer source, final int count) {
        if (count <= Normal._0) {
            return;
        }
        try {
            source.skip(count);
        } catch (final IOException e) {
            throw new SocketException("Unable to consume TLS plaintext", e);
        }
    }

    /**
     * Converts a non-negative byte count to a bounded NIO size.
     *
     * @param count byte count
     * @return NIO size
     */
    private static int toIntSize(final long count) {
        return (int) Math.min(count, Integer.MAX_VALUE);
    }

    /**
     * Starts or joins the TLS handshake.
     *
     * @return handshake future
     */
    public CompletableFuture<TlsHandshake> handshake() {
        if (!availableForHandshake()) {
            return CompletableFuture.failedFuture(closedFailure("TLS channel cannot handshake"));
        }
        synchronized (this) {
            final CompletableFuture<TlsHandshake> current = handshakeFuture;
            if (current != null) {
                return current;
            }
            final CompletableFuture<TlsHandshake> created = background("tls:handshake", () -> {
                if (Logger.isDebugEnabled()) {
                    Logger.debug(true, "Fabric", "TLS handshake started");
                }
                try {
                    return ensureHandshake();
                } catch (final TimeoutException e) {
                    if (Logger.isWarnEnabled()) {
                        Logger.warn(false, "Fabric", e, "TLS handshake timed out");
                    }
                    fail(e);
                    throw e;
                } catch (final RuntimeException e) {
                    final ProtocolException mapped = e instanceof ProtocolException protocol ? protocol
                            : new ProtocolException("TLS handshake failed", e);
                    if (Logger.isErrorEnabled()) {
                        Logger.error(
                                false,
                                "Fabric",
                                mapped,
                                "TLS handshake failed: exception={}",
                                mapped.getClass().getSimpleName());
                    }
                    fail(mapped);
                    throw mapped;
                }
            });
            handshakeFuture = created;
            created.whenComplete((ignored, cause) -> clearHandshake(created));
            return created;
        }
    }

    /**
     * Reads plaintext while preserving unused TLS records and plaintext.
     *
     * @param target    plaintext target
     * @param byteCount maximum byte count
     * @return read future
     */
    @Override
    public CompletableFuture<Long> read(final Buffer target, final long byteCount) {
        if (target == null) {
            return CompletableFuture.failedFuture(new ValidateException("TLS read target must not be null"));
        }
        if (byteCount < Normal._0) {
            return CompletableFuture.failedFuture(new ValidateException("TLS read byte count must not be negative"));
        }
        if (byteCount == Normal._0) {
            return CompletableFuture.completedFuture(0L);
        }
        if (!availableForIo()) {
            return CompletableFuture.failedFuture(closedFailure("TLS channel cannot read"));
        }
        return directFuture(() -> readDirect(target, byteCount));
    }

    /**
     * Wraps and completely consumes the requested plaintext bytes.
     *
     * @param source    plaintext source
     * @param byteCount exact byte count
     * @return write future
     */
    @Override
    public CompletableFuture<Long> write(final Buffer source, final long byteCount) {
        if (source == null) {
            return CompletableFuture.failedFuture(new ValidateException("TLS write source must not be null"));
        }
        if (byteCount < Normal._0 || byteCount > source.size()) {
            return CompletableFuture
                    .failedFuture(new ValidateException("TLS write byte count must be between zero and source size"));
        }
        if (byteCount == Normal._0) {
            return CompletableFuture.completedFuture(0L);
        }
        if (!availableForIo()) {
            return CompletableFuture.failedFuture(closedFailure("TLS channel cannot write"));
        }
        return directFuture(() -> writeDirect(source, byteCount));
    }

    /**
     * Reads plaintext on the current synchronous owner without dispatcher round-trips.
     *
     * @param target    plaintext target
     * @param byteCount maximum byte count
     * @return read byte count or EOF
     */
    private long readDirect(final Buffer target, final long byteCount) {
        if (target == null) {
            throw new ValidateException("TLS read target must not be null");
        }
        if (byteCount < Normal._0) {
            throw new ValidateException("TLS read byte count must not be negative");
        }
        if (byteCount == Normal._0) {
            return Normal._0;
        }
        if (!availableForIo()) {
            throw closedFailure("TLS channel cannot read");
        }
        try {
            ensureHandshake();
            readLock.lock();
            try {
                requireOpenIo("TLS channel cannot read");
                return readPlaintext(target, byteCount);
            } finally {
                readLock.unlock();
            }
        } catch (final TimeoutException e) {
            fail(e);
            throw e;
        } catch (final RuntimeException e) {
            if (e instanceof ProtocolException protocol) {
                fail(protocol);
                throw protocol;
            }
            final SocketException mapped = e instanceof SocketException socket ? socket
                    : new SocketException("TLS read failed", e);
            fail(mapped);
            throw mapped;
        }
    }

    /**
     * Exposes the synchronous TLS read path to core Source adapters without allocating a future.
     *
     * @param target    plaintext destination
     * @param byteCount maximum plaintext bytes
     * @return bytes read, or EOF
     */
    @Override
    public long readSynchronously(final Buffer target, final long byteCount) {
        return readDirect(target, byteCount);
    }

    /**
     * Reads plaintext directly into a caller-owned NIO buffer on the synchronous TLS owner.
     *
     * @param target writable plaintext destination
     * @return bytes read, or EOF
     */
    @Override
    public int readSynchronously(final ByteBuffer target) {
        if (target == null || target.isReadOnly()) {
            throw new ValidateException("TLS NIO read target must be writable");
        }
        if (!target.hasRemaining()) {
            return Normal._0;
        }
        if (!availableForIo()) {
            throw closedFailure("TLS channel cannot read");
        }
        try {
            ensureHandshake();
            readLock.lock();
            try {
                requireOpenIo("TLS channel cannot read");
                return readPlaintext(target);
            } finally {
                readLock.unlock();
            }
        } catch (final RuntimeException e) {
            final SocketException mapped = e instanceof SocketException socket ? socket
                    : new SocketException("TLS NIO read failed", e);
            fail(mapped);
            throw mapped;
        }
    }

    /**
     * Writes plaintext on the current synchronous owner without dispatcher round-trips.
     *
     * @param source    plaintext source
     * @param byteCount exact byte count
     * @return written byte count
     */
    private long writeDirect(final Buffer source, final long byteCount) {
        if (source == null) {
            throw new ValidateException("TLS write source must not be null");
        }
        if (byteCount < Normal._0 || byteCount > source.size()) {
            throw new ValidateException("TLS write byte count must be between zero and source size");
        }
        if (byteCount == Normal._0) {
            return Normal._0;
        }
        if (!availableForIo()) {
            throw closedFailure("TLS channel cannot write");
        }
        try {
            ensureHandshake();
            writeLock.lock();
            try {
                requireOpenIo("TLS channel cannot write");
                writePlaintext(source, byteCount);
                return byteCount;
            } finally {
                writeLock.unlock();
            }
        } catch (final TimeoutException e) {
            fail(e);
            throw e;
        } catch (final RuntimeException e) {
            if (e instanceof ProtocolException protocol) {
                fail(protocol);
                throw protocol;
            }
            final SocketException mapped = e instanceof SocketException socket ? socket
                    : new SocketException("TLS write failed", e);
            fail(mapped);
            throw mapped;
        }
    }

    /**
     * Exposes the synchronous TLS write path to core Sink adapters without allocating a future.
     *
     * @param source    plaintext source
     * @param byteCount exact plaintext bytes
     * @return consumed plaintext bytes
     */
    @Override
    public long writeSynchronously(final Buffer source, final long byteCount) {
        return writeDirect(source, byteCount);
    }

    /**
     * Returns the shared plaintext source view.
     *
     * @return source view
     */
    @Override
    public Source source() {
        return source;
    }

    /**
     * Returns the shared plaintext sink view.
     *
     * @return sink view
     */
    @Override
    public Sink sink() {
        return sink;
    }

    /**
     * Returns whether the TLS state machine and conduit can accept work.
     *
     * @return true when available
     */
    @Override
    public boolean opened() {
        final TlsState current = tlsState;
        return (current == TlsState.NEW || current == TlsState.HANDSHAKING || current == TlsState.OPEN)
                && conduit.opened();
    }

    /**
     * Returns the public lifecycle state mapped from the TLS state machine.
     *
     * @return lifecycle state
     */
    @Override
    public State state() {
        return switch (tlsState) {
            case NEW -> State.NEW;
            case HANDSHAKING -> State.STARTING;
            case OPEN -> State.RUNNING;
            case CLOSING -> State.CLOSING;
            case CLOSED -> State.CLOSED;
            case FAILED -> State.FAILED;
        };
    }

    /**
     * Sends close_notify once and releases owned TLS buffers without owning the dispatcher.
     */
    @Override
    public void close() {
        cancelHandshake();
        if (!beginClosing()) {
            return;
        }
        RuntimeException closeFailure = null;
        handshakeLock.lock();
        try {
            writeLock.lock();
            try {
                sendCloseNotify();
            } catch (final RuntimeException e) {
                closeFailure = e instanceof TimeoutException ? e : new TimeoutException("TLS close failed", e);
            } finally {
                writeLock.unlock();
            }
        } finally {
            handshakeLock.unlock();
        }
        try {
            engine.close();
        } catch (final RuntimeException e) {
            if (closeFailure == null) {
                closeFailure = new TimeoutException("TLS engine close failed", e);
            } else {
                closeFailure.addSuppressed(e);
            }
        }
        try {
            conduit.close();
        } catch (final RuntimeException e) {
            if (closeFailure == null) {
                closeFailure = new TimeoutException("TLS conduit close failed", e);
            } else {
                closeFailure.addSuppressed(e);
            }
        } finally {
            releaseBuffers();
            finishClosed();
        }
        if (closeFailure != null) {
            if (Logger.isWarnEnabled()) {
                Logger.warn(false, "Fabric", closeFailure, "TLS channel closed with cleanup failure");
            }
            throw closeFailure;
        }
        if (Logger.isInfoEnabled()) {
            Logger.info(false, "Fabric", "TLS channel closed");
        }
    }

    /**
     * Terminates an already non-reusable TLS transport without emitting {@code close_notify}.
     *
     * <p>
     * This path is reserved for protocol-directed connection closure, cancellation, and broken exchanges. It still
     * closes the engine and conduit and releases every owned buffer exactly once.
     * </p>
     */
    public void abort() {
        cancelHandshake();
        if (!beginClosing()) {
            // A concurrent graceful close may already be waiting for the physical writer's lock. It must not prevent
            // protocol-directed abort from closing the socket that unblocks that writer. The original close owner
            // remains responsible for engine and buffer finalization.
            final TlsState current = currentState();
            if (current == TlsState.CLOSING) {
                conduit.close();
            } else if (current == TlsState.FAILED) {
                finishFailedAbort();
            }
            return;
        }
        RuntimeException closeFailure = null;
        try {
            conduit.close();
        } catch (final RuntimeException e) {
            closeFailure = new TimeoutException("TLS conduit abort failed", e);
        }
        readLock.lock();
        try {
            writeLock.lock();
            try {
                engine.abort();
            } finally {
                writeLock.unlock();
            }
        } catch (final RuntimeException e) {
            if (closeFailure == null)
                closeFailure = new TimeoutException("TLS engine abort failed", e);
            else
                closeFailure.addSuppressed(e);
        } finally {
            readLock.unlock();
            releaseBuffers();
            finishClosed();
        }
        if (closeFailure != null) {
            if (Logger.isWarnEnabled()) {
                Logger.warn(false, "Fabric", closeFailure, "TLS channel abort completed with cleanup failure");
            }
            throw closeFailure;
        }
        if (Logger.isInfoEnabled()) {
            Logger.info(false, "Fabric", "TLS channel aborted");
        }
    }

    /**
     * Finalizes a previously published failure after its reader callback has been allowed to unwind.
     */
    private void finishFailedAbort() {
        conduit.close();
        readLock.lock();
        try {
            writeLock.lock();
            try {
                engine.abort();
            } finally {
                writeLock.unlock();
            }
        } finally {
            readLock.unlock();
            releaseBuffers();
            finishClosed();
        }
    }

    /**
     * Performs or joins the serialized handshake.
     *
     * @return handshake metadata
     */
    private TlsHandshake ensureHandshake() {
        final TlsHandshake completed = completedHandshake;
        if (completed != null) {
            return completed;
        }
        handshakeLock.lock();
        try {
            final TlsState current = currentState();
            if (current == TlsState.OPEN) {
                return completedHandshake;
            }
            if (current != TlsState.NEW) {
                throw closedFailure("TLS handshake is unavailable");
            }
            transition(TlsState.HANDSHAKING);
            engine.engine().beginHandshake();
            HandshakeStatus status = engine.engine().getHandshakeStatus();
            while (status != HandshakeStatus.FINISHED && status != HandshakeStatus.NOT_HANDSHAKING) {
                status = switch (status) {
                    case NEED_TASK -> runTasks();
                    case NEED_WRAP -> handshakeWrap();
                    case NEED_UNWRAP, NEED_UNWRAP_AGAIN -> handshakeUnwrap(status);
                    default -> throw new ProtocolException("Unexpected TLS handshake status: " + status);
                };
            }
            final TlsHandshake handshake = engine.handshake();
            completedHandshake = handshake;
            transition(TlsState.OPEN);
            recordHandshake(engine.sessionReuse());
            notifyOpen();
            if (Logger.isInfoEnabled()) {
                Logger.info(
                        false,
                        "Fabric",
                        "TLS handshake completed: protocol={}, cipher={}, applicationProtocol={}, sessionReused={}",
                        handshake.protocol(),
                        handshake.cipher(),
                        engine.applicationProtocol(),
                        engine.sessionReuse());
            }
            if (Logger.isDebugEnabled()) {
                Logger.debug(false, "Fabric", "TLS channel state changed: state={}", TlsState.OPEN);
            }
            return handshake;
        } catch (final IOException e) {
            throw new ProtocolException("TLS handshake failed", e);
        } finally {
            handshakeLock.unlock();
        }
    }

    /**
     * Produces and writes one handshake record.
     *
     * @return next handshake status
     */
    private HandshakeStatus handshakeWrap() {
        writeLock.lock();
        try {
            while (true) {
                prepareEncryptedOutput();
                final SSLEngineResult result = wrapProvider(EMPTY.duplicate(), encryptedOutput);
                if (result.getStatus() == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                    growEncryptedOutput();
                    continue;
                }
                encryptedOutput.flip();
                writeEncryptedOutput(timeout.connect(), "TLS handshake write timed out");
                if (result.getStatus() == SSLEngineResult.Status.CLOSED) {
                    throw new ProtocolException("TLS engine closed during handshake write");
                }
                return result.getHandshakeStatus();
            }
        } finally {
            writeLock.unlock();
        }
    }

    /**
     * Reads and consumes handshake records while retaining early plaintext.
     *
     * @param requested current handshake status
     * @return next handshake status
     */
    private HandshakeStatus handshakeUnwrap(final HandshakeStatus requested) {
        readLock.lock();
        try {
            if (requested != HandshakeStatus.NEED_UNWRAP_AGAIN && !encryptedInput.hasRemaining()) {
                if (readEncryptedInput(timeout.connect(), "TLS handshake read timed out") == Normal.__1) {
                    throw new ProtocolException("TLS peer closed during handshake");
                }
            }
            while (true) {
                preparePendingPlaintextForAppend();
                final SSLEngineResult result = unwrapProvider(encryptedInput, pendingPlaintext);
                pendingPlaintext.flip();
                if (result.getStatus() == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                    growPendingPlaintext();
                    continue;
                }
                if (result.getStatus() == SSLEngineResult.Status.BUFFER_UNDERFLOW) {
                    ensureEncryptedInputCapacity();
                    if (readEncryptedInput(timeout.connect(), "TLS handshake read timed out") == Normal.__1) {
                        throw new ProtocolException("TLS peer closed during handshake");
                    }
                    continue;
                }
                if (result.getStatus() == SSLEngineResult.Status.CLOSED) {
                    throw new ProtocolException("TLS peer closed during handshake");
                }
                return result.getHandshakeStatus();
            }
        } finally {
            readLock.unlock();
        }
    }

    /**
     * Reads plaintext under the read lock.
     *
     * @param target    plaintext target
     * @param byteCount maximum byte count
     * @return produced byte count or EOF
     */
    private long readPlaintext(final Buffer target, final long byteCount) {
        final long pending = drainPlaintext(target, byteCount);
        if (pending > Normal._0) {
            return pending;
        }
        while (true) {
            if (!encryptedInput.hasRemaining()) {
                final long read = readEncryptedInput(null, "TLS read timed out");
                if (read == Normal.__1) {
                    return Normal.__1;
                }
                if (read == Normal._0) {
                    return Normal._0;
                }
            }
            preparePendingPlaintextForAppend();
            final SSLEngineResult result = unwrapProvider(encryptedInput, pendingPlaintext);
            pendingPlaintext.flip();
            if (result.getStatus() == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                growPendingPlaintext();
                continue;
            }
            if (result.getStatus() == SSLEngineResult.Status.BUFFER_UNDERFLOW) {
                ensureEncryptedInputCapacity();
                final long read = readEncryptedInput(null, "TLS read timed out");
                if (read == Normal.__1) {
                    return Normal.__1;
                }
                continue;
            }
            if (result.getHandshakeStatus() == HandshakeStatus.NEED_TASK) {
                runTasks();
            }
            final long produced = drainPlaintext(target, byteCount);
            if (produced > Normal._0) {
                return produced;
            }
            if (result.getStatus() == SSLEngineResult.Status.CLOSED) {
                return Normal.__1;
            }
            if (result.bytesConsumed() == Normal._0 && result.bytesProduced() == Normal._0) {
                throw new SocketException("TLS read made no engine progress");
            }
        }
    }

    /**
     * Reads decrypted bytes into a caller NIO buffer while retaining overflow in the connection-owned plaintext buffer.
     *
     * @param target writable plaintext destination
     * @return bytes read, or EOF
     */
    private int readPlaintext(final ByteBuffer target) {
        final int pending = drainPlaintext(target);
        if (pending > Normal._0) {
            return pending;
        }
        while (true) {
            if (!encryptedInput.hasRemaining()) {
                final long read = readEncryptedInput(null, "TLS read timed out");
                if (read <= Normal._0) {
                    return (int) read;
                }
            }
            final int directStart = target.position();
            final SSLEngineResult direct = unwrapProvider(encryptedInput, target);
            if (direct.getHandshakeStatus() == HandshakeStatus.NEED_TASK) {
                runTasks();
            }
            final int directCount = target.position() - directStart;
            if (directCount > Normal._0) {
                return directCount;
            }
            if (direct.getStatus() == SSLEngineResult.Status.BUFFER_UNDERFLOW) {
                ensureEncryptedInputCapacity();
                if (readEncryptedInput(null, "TLS read timed out") == Normal.__1) {
                    return Normal.__1;
                }
                continue;
            }
            if (direct.getStatus() == SSLEngineResult.Status.CLOSED) {
                return Normal.__1;
            }
            if (direct.getStatus() != SSLEngineResult.Status.BUFFER_OVERFLOW) {
                if (direct.bytesConsumed() == Normal._0) {
                    throw new SocketException("TLS direct read made no engine progress");
                }
                continue;
            }
            preparePendingPlaintextForAppend();
            final SSLEngineResult result = unwrapProvider(encryptedInput, pendingPlaintext);
            pendingPlaintext.flip();
            if (result.getStatus() == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                growPendingPlaintext();
                continue;
            }
            if (result.getStatus() == SSLEngineResult.Status.BUFFER_UNDERFLOW) {
                ensureEncryptedInputCapacity();
                if (readEncryptedInput(null, "TLS read timed out") == Normal.__1) {
                    return Normal.__1;
                }
                continue;
            }
            if (result.getHandshakeStatus() == HandshakeStatus.NEED_TASK) {
                runTasks();
            }
            final int produced = drainPlaintext(target);
            if (produced > Normal._0) {
                return produced;
            }
            if (result.getStatus() == SSLEngineResult.Status.CLOSED) {
                return Normal.__1;
            }
            if (result.bytesConsumed() == Normal._0 && result.bytesProduced() == Normal._0) {
                throw new SocketException("TLS read made no engine progress");
            }
        }
    }

    /**
     * Drains pending plaintext directly into a caller-owned NIO buffer.
     *
     * @param target writable destination
     * @return transferred byte count
     */
    private int drainPlaintext(final ByteBuffer target) {
        if (!pendingPlaintext.hasRemaining()) {
            return Normal._0;
        }
        final int count = Math.min(target.remaining(), pendingPlaintext.remaining());
        final int originalLimit = pendingPlaintext.limit();
        pendingPlaintext.limit(pendingPlaintext.position() + count);
        try {
            target.put(pendingPlaintext);
        } finally {
            pendingPlaintext.limit(originalLimit);
        }
        return count;
    }

    /**
     * Completely wraps and writes plaintext under the write lock.
     *
     * @param source    plaintext source
     * @param byteCount exact byte count
     */
    private void writePlaintext(final Buffer source, final long byteCount) {
        long remaining = byteCount;
        while (remaining > Normal._0) {
            final ByteBuffer plaintext = source.nioBuffer(toIntSize(remaining));
            prepareEncryptedOutput();
            final SSLEngineResult result = wrapProvider(plaintext, encryptedOutput);
            if (result.getStatus() == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                growEncryptedOutput();
                continue;
            }
            encryptedOutput.flip();
            writeEncryptedOutput(null, "TLS write timed out");
            consume(source, result.bytesConsumed());
            remaining -= result.bytesConsumed();
            if (result.getHandshakeStatus() == HandshakeStatus.NEED_TASK) {
                runTasks();
            }
            if (result.getStatus() == SSLEngineResult.Status.CLOSED) {
                throw new SocketException("TLS engine closed during write");
            }
            if (result.bytesConsumed() == Normal._0 && result.bytesProduced() == Normal._0) {
                throw new SocketException("TLS write made no engine progress");
            }
        }
    }

    /**
     * Sends one close_notify sequence.
     */
    private void sendCloseNotify() {
        if (!closeNotifySent.compareAndSet(false, true) || !conduit.opened()) {
            return;
        }
        engine.engine().closeOutbound();
        while (!engine.engine().isOutboundDone()) {
            prepareEncryptedOutput();
            final SSLEngineResult result = wrapProvider(EMPTY.duplicate(), encryptedOutput);
            if (result.getStatus() == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                growEncryptedOutput();
                continue;
            }
            encryptedOutput.flip();
            writeEncryptedOutput(timeout.close(), "TLS close_notify timed out");
            if (result.getHandshakeStatus() == HandshakeStatus.NEED_TASK) {
                runTasks();
            }
            if (result.bytesProduced() == Normal._0 && result.getHandshakeStatus() != HandshakeStatus.NEED_WRAP) {
                break;
            }
        }
    }

    /**
     * Wraps plaintext while serializing HTTP/2 access to the TLS provider.
     *
     * @param source plaintext source buffer
     * @param target encrypted destination buffer
     * @return provider wrap result
     */
    private SSLEngineResult wrapProvider(final ByteBuffer source, final ByteBuffer target) {
        if (!Protocol.HTTP_2.getAlpn().equals(engine.applicationProtocol()))
            return engine.wrap(source, target);
        lockHttp2Engine();
        try {
            return engine.wrap(source, target);
        } finally {
            http2EngineLock.unlock();
        }
    }

    /**
     * Unwraps ciphertext while serializing HTTP/2 access to the TLS provider.
     *
     * @param source encrypted source buffer
     * @param target plaintext destination buffer
     * @return provider unwrap result
     */
    private SSLEngineResult unwrapProvider(final ByteBuffer source, final ByteBuffer target) {
        if (!Protocol.HTTP_2.getAlpn().equals(engine.applicationProtocol()))
            return engine.unwrap(source, target);
        lockHttp2Engine();
        try {
            return engine.unwrap(source, target);
        } finally {
            http2EngineLock.unlock();
        }
    }

    /**
     * Acquires the bounded HTTP/2 TLS-engine lock.
     *
     * @throws SocketException if the lock times out or the thread is interrupted
     */
    private void lockHttp2Engine() {
        try {
            if (!http2EngineLock.tryLock(1L, TimeUnit.SECONDS)) {
                throw new SocketException("HTTP/2 TLS provider remained busy for one second");
            }
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SocketException("HTTP/2 TLS provider operation interrupted", e);
        }
    }

    /**
     * Runs all currently delegated engine tasks in order.
     *
     * @return resulting handshake status
     */
    private HandshakeStatus runTasks() {
        engine.task().run();
        return engine.engine().getHandshakeStatus();
    }

    /**
     * Classifies a plaintext read failure.
     * <p>
     * A closed or aborted connection is not a read timeout. Distinguishing the two keeps shutdown paths from surfacing
     * misleading {@code TLS read timed out} errors while preserving the timeout message for real socket timeouts.
     * </p>
     *
     * @param timeoutMessage message to retain for a genuine read timeout
     * @param failure        read failure
     * @return failure message
     */
    private static String readFailure(final String timeoutMessage, final Throwable failure) {
        boolean timeout = false;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof AsynchronousCloseException || cause instanceof ClosedChannelException) {
                return "TLS read failed: connection closed";
            }
            if (cause instanceof SocketTimeoutException) {
                timeout = true;
            }
        }
        return timeout ? timeoutMessage : "TLS read failed";
    }

    /**
     * Reads encrypted bytes while retaining any unconsumed prefix.
     * <p>
     * The selected timeout is copied to the encrypted conduit immediately before the physical read. A non-null duration
     * is reserved for TLS-owned phases such as handshake; {@code null} uses the active protocol-configured plaintext
     * policy.
     *
     * @param duration TLS-owned phase timeout, or {@code null} to use the protocol read policy
     * @param message  failure message retained by the TLS wrapper
     * @return network read count
     */
    private long readEncryptedInput(final Duration duration, final String message) {
        encryptedInput.compact();
        if (!encryptedInput.hasRemaining()) {
            encryptedInput.flip();
            growEncryptedInput();
            encryptedInput.compact();
        }
        final int writable = encryptedInput.remaining();
        final int read;
        try {
            if (duration == null) {
                conduit.source().timeout().copyFrom(readTimeout);
            } else {
                conduit.source().timeout().timeout(duration);
            }
            read = conduit.readSynchronously(encryptedInput);
        } catch (final IOException e) {
            throw new SocketException(readFailure(message, e), e);
        }
        if (read > Normal._0) {
            if (read > writable) {
                throw new InternalException("Encrypted conduit returned an invalid read count");
            }
            addBytes(Counter.BYTES_READ, read);
        }
        encryptedInput.flip();
        return read;
    }

    /**
     * Writes all bytes currently staged in encrypted output.
     * <p>
     * The selected timeout is copied to the encrypted conduit immediately before the physical write. Each native
     * progress step is timed independently by the underlying conduit.
     *
     * @param duration TLS-owned phase timeout, or {@code null} to use the protocol write policy
     * @param message  failure message retained by the TLS wrapper
     */
    private void writeEncryptedOutput(final Duration duration, final String message) {
        if (!encryptedOutput.hasRemaining()) {
            return;
        }
        final int bytes = encryptedOutput.remaining();
        final int written;
        try {
            if (duration == null) {
                conduit.sink().timeout().copyFrom(writeTimeout);
            } else {
                conduit.sink().timeout().timeout(duration);
            }
            written = conduit.writeSynchronously(encryptedOutput);
        } catch (final IOException e) {
            throw new SocketException(message, e);
        }
        if (written != bytes) {
            throw new InternalException("Encrypted conduit did not completely consume TLS output");
        }
        addBytes(Counter.BYTES_WRITTEN, written);
        encryptedOutput.clear();
        encryptedOutput.flip();
    }

    /**
     * Drains retained plaintext into a core buffer.
     *
     * @param target    target buffer
     * @param byteCount maximum byte count
     * @return drained byte count
     */
    private long drainPlaintext(final Buffer target, final long byteCount) {
        if (!pendingPlaintext.hasRemaining()) {
            return Normal._0;
        }
        final int count = toIntSize(Math.min(byteCount, pendingPlaintext.remaining()));
        final int originalLimit = pendingPlaintext.limit();
        pendingPlaintext.limit(pendingPlaintext.position() + count);
        try {
            transfer(pendingPlaintext, target);
        } finally {
            pendingPlaintext.limit(originalLimit);
        }
        return count;
    }

    /**
     * Changes pending plaintext from read mode to append mode.
     */
    private void preparePendingPlaintextForAppend() {
        pendingPlaintext.compact();
    }

    /**
     * Changes encrypted output from idle read mode to write mode.
     */
    private void prepareEncryptedOutput() {
        encryptedOutput.compact();
    }

    /**
     * Ensures encrypted input can accept at least one more packet fragment.
     */
    private void ensureEncryptedInputCapacity() {
        // In read mode a full limit does not mean that the buffer has no append
        // capacity: bytes before position have already been consumed and compact()
        // will reclaim them. Grow only when every byte is still unconsumed.
        if (encryptedInput.remaining() == encryptedInput.capacity()
                || encryptedInput.capacity() < engine.packetBufferSize()) {
            growEncryptedInput();
        }
    }

    /**
     * Expands encrypted input while preserving its read-mode contents.
     */
    private void growEncryptedInput() {
        final int capacity = grownCapacity(encryptedInput.capacity(), engine.packetBufferSize(), "encrypted input");
        final NioBuffer replacementLease = packetBuffers.allocate(capacity);
        final ByteBuffer replacement = replacementLease.buffer();
        replacement.put(encryptedInput);
        replacement.flip();
        final NioBuffer retired;
        stateLock.lock();
        try {
            retired = encryptedInputLease;
            encryptedInputLease = replacementLease;
            encryptedInput = replacement;
        } finally {
            stateLock.unlock();
        }
        retired.close();
    }

    /**
     * Expands pending plaintext while preserving its read-mode contents.
     */
    private void growPendingPlaintext() {
        final int capacity = grownCapacity(
                pendingPlaintext.capacity(),
                engine.applicationBufferSize(),
                "pending plaintext");
        final NioBuffer replacementLease = applicationBuffers.allocate(capacity);
        final ByteBuffer replacement = replacementLease.buffer();
        replacement.put(pendingPlaintext);
        replacement.flip();
        final NioBuffer retired;
        stateLock.lock();
        try {
            retired = pendingPlaintextLease;
            pendingPlaintextLease = replacementLease;
            pendingPlaintext = replacement;
        } finally {
            stateLock.unlock();
        }
        retired.close();
    }

    /**
     * Expands encrypted output after engine overflow.
     */
    private void growEncryptedOutput() {
        encryptedOutput.flip();
        final int capacity = grownCapacity(encryptedOutput.capacity(), engine.packetBufferSize(), "encrypted output");
        final NioBuffer replacementLease = packetBuffers.allocate(capacity);
        final ByteBuffer replacement = replacementLease.buffer();
        replacement.put(encryptedOutput);
        replacement.flip();
        final NioBuffer retired;
        stateLock.lock();
        try {
            retired = encryptedOutputLease;
            encryptedOutputLease = replacementLease;
            encryptedOutput = replacement;
        } finally {
            stateLock.unlock();
        }
        retired.close();
    }

    /**
     * Waits for one conduit operation with its configured deadline.
     *
     * @param future   operation future
     * @param duration timeout duration
     * @param message  timeout message
     * @return operation byte count
     */
    private long await(
            final CompletableFuture<? extends Number> future,
            final Duration duration,
            final String message) {
        if (future == null) {
            throw new InternalException("TLS conduit returned a null future");
        }
        DispatchHandle deadline = null;
        try {
            if (!duration.isZero()) {
                deadline = dispatcher.schedule("tls:timeout", duration, Activity.of("tls:timeout", () -> {
                    final TimeoutException timedOut = new TimeoutException(message,
                            new java.util.concurrent.TimeoutException(message));
                    if (future.completeExceptionally(timedOut)) {
                        closeConduit(timedOut);
                    }
                }));
            }
            final Number value = future.get();
            if (value == null) {
                throw new InternalException("TLS conduit returned a null byte count");
            }
            return value.longValue();
        } catch (final InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            final SocketException interrupted = new SocketException("TLS operation was interrupted", e);
            closeConduit(interrupted);
            throw interrupted;
        } catch (final ExecutionException e) {
            final Throwable cause = e.getCause();
            if (cause instanceof TimeoutException timedOut) {
                throw timedOut;
            }
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new SocketException("TLS conduit operation failed", cause);
        } catch (final CancellationException e) {
            final SocketException cancelled = new SocketException("TLS conduit operation was cancelled", e);
            closeConduit(cancelled);
            throw cancelled;
        } finally {
            if (deadline != null) {
                dispatcher.cancel(deadline);
            }
        }
    }

    /**
     * Submits a blocking TLS operation to the dispatcher's background channel.
     *
     * @param name      activity name
     * @param operation operation supplier
     * @param <T>       result type
     * @return operation future
     */
    private <T> CompletableFuture<T> background(final String name, final SupplierX<T> operation) {
        final CompletableFuture<T> result = new CompletableFuture<>();
        final Activity activity = Activity.of(name, () -> {
            if (result.isCancelled()) {
                return;
            }
            try {
                result.complete(operation.get());
            } catch (final Throwable e) {
                result.completeExceptionally(e);
            }
        });
        final DispatchHandle handle;
        try {
            handle = dispatcher.background(name, this, activity);
        } catch (final RuntimeException e) {
            result.completeExceptionally(e);
            return result;
        }
        result.whenComplete((value, cause) -> {
            if (result.isCancelled()) {
                dispatcher.cancel(handle);
                final SocketException cancelled = new SocketException("TLS operation was cancelled",
                        new CancellationException(name));
                fail(cancelled);
            }
        });
        return result;
    }

    /**
     * Clears the shared handshake reference after its Dispatcher task terminates.
     *
     * @param completed completed handshake future
     */
    private synchronized void clearHandshake(final CompletableFuture<TlsHandshake> completed) {
        if (handshakeFuture == completed) {
            handshakeFuture = null;
        }
    }

    /**
     * Cancels the shared in-flight handshake without owning or closing the Dispatcher.
     */
    private void cancelHandshake() {
        final CompletableFuture<TlsHandshake> current = handshakeFuture;
        if (current != null) {
            current.cancel(true);
        }
        dispatcher.cancel(this);
    }

    /**
     * Marks a nonterminal state machine failed and releases transport resources.
     *
     * @param cause failure cause
     */
    private void fail(final RuntimeException cause) {
        boolean changed = false;
        boolean handshakeFailure = false;
        stateLock.lock();
        try {
            if (tlsState != TlsState.CLOSED && tlsState != TlsState.FAILED) {
                handshakeFailure = tlsState == TlsState.HANDSHAKING;
                tlsState = TlsState.FAILED;
                failure = cause;
                changed = true;
            }
        } finally {
            stateLock.unlock();
        }
        if (!changed) {
            return;
        }
        if (handshakeFailure && meter != null) {
            meter.incrementCounter(Counter.TLS_HANDSHAKE_FAILURES);
        }
        closeConduit(cause);
        // Do not join the opposite TLS direction here. A reader failure may be the owner of the provider lock that
        // an HTTP/2 writer is awaiting while holding writeLock. Directory shutdown calls abort after this callback
        // unwinds and performs the final engine/buffer cleanup without creating that lock cycle.
        notifyFailure(cause);
    }

    /**
     * Closes the underlying conduit and preserves cleanup failure.
     *
     * @param cause primary failure
     */
    private void closeConduit(final RuntimeException cause) {
        try {
            conduit.close();
        } catch (final RuntimeException e) {
            cause.addSuppressed(e);
        }
    }

    /**
     * Releases every current persistent lease and allocator once.
     */
    private void releaseBuffers() {
        if (!buffersClosed.compareAndSet(false, true)) {
            return;
        }
        final NioBuffer input;
        final NioBuffer plaintext;
        final NioBuffer output;
        stateLock.lock();
        try {
            input = encryptedInputLease;
            plaintext = pendingPlaintextLease;
            output = encryptedOutputLease;
        } finally {
            stateLock.unlock();
        }
        input.close();
        plaintext.close();
        output.close();
        packetBuffers.close();
        applicationBuffers.close();
    }

    /**
     * Starts the single close transition.
     *
     * @return true for the close owner
     */
    private boolean beginClosing() {
        stateLock.lock();
        try {
            if (tlsState == TlsState.CLOSED || tlsState == TlsState.CLOSING || tlsState == TlsState.FAILED) {
                return false;
            }
            tlsState = TlsState.CLOSING;
            return true;
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Completes the close transition and notification.
     */
    private void finishClosed() {
        stateLock.lock();
        try {
            tlsState = TlsState.CLOSED;
        } finally {
            stateLock.unlock();
        }
        if (listener != null && closeNotified.compareAndSet(false, true)) {
            try {
                listener.close(this);
            } catch (final RuntimeException ignored) {
                // Listener failures do not reopen a closed transport.
            }
        }
    }

    /**
     * Changes the TLS state under the state lock.
     *
     * @param next next state
     */
    private void transition(final TlsState next) {
        stateLock.lock();
        try {
            tlsState = next;
        } finally {
            stateLock.unlock();
        }
    }

    /**
     * Returns the safely published TLS state without joining transport or provider locks.
     *
     * @return current TLS state
     */
    private TlsState currentState() {
        return tlsState;
    }

    /**
     * Returns whether handshake submission is allowed.
     *
     * @return true when allowed
     */
    private boolean availableForHandshake() {
        final TlsState current = currentState();
        return (current == TlsState.NEW || current == TlsState.HANDSHAKING || current == TlsState.OPEN)
                && conduit.opened();
    }

    /**
     * Returns whether plaintext IO submission is allowed.
     *
     * @return true when allowed
     */
    private boolean availableForIo() {
        final TlsState current = currentState();
        return (current == TlsState.NEW || current == TlsState.HANDSHAKING || current == TlsState.OPEN)
                && conduit.opened();
    }

    /**
     * Rejects an operation that lost a race with close or failure after submission.
     *
     * @param message failure message
     */
    private void requireOpenIo(final String message) {
        if (currentState() != TlsState.OPEN || !conduit.opened()) {
            throw closedFailure(message);
        }
    }

    /**
     * Creates a state failure retaining the first terminal cause.
     *
     * @param message failure message
     * @return state failure
     */
    private StatefulException closedFailure(final String message) {
        final Throwable cause = failure;
        return cause == null ? new StatefulException(message) : new StatefulException(message, cause);
    }

    /**
     * Records the single successful handshake classification.
     *
     * @param reuse TLS session reuse classification
     */
    private void recordHandshake(final TlsEngine.SessionReuse reuse) {
        if (meter == null) {
            return;
        }
        meter.incrementCounter(switch (reuse) {
            case FULL -> Counter.TLS_FULL_HANDSHAKES;
            case RESUMED -> Counter.TLS_RESUMED_HANDSHAKES;
            case UNKNOWN -> Counter.TLS_UNKNOWN_HANDSHAKES;
        });
    }

    /**
     * Adds encrypted transport bytes to the borrowed meter.
     *
     * @param counter encrypted read or write counter
     * @param bytes   positive byte count to add
     */
    private void addBytes(final Counter counter, final long bytes) {
        if (meter != null && bytes > 0L) {
            meter.addCounter(counter, bytes);
        }
    }

    /**
     * Notifies the listener of the open transition once.
     */
    private void notifyOpen() {
        if (listener != null && openNotified.compareAndSet(false, true)) {
            try {
                listener.open(this);
            } catch (final RuntimeException ignored) {
                // Listener failures do not invalidate a completed TLS handshake.
            }
        }
    }

    /**
     * Notifies the listener of a failure without replacing the primary cause.
     *
     * @param cause primary failure
     */
    private void notifyFailure(final RuntimeException cause) {
        if (listener == null) {
            return;
        }
        try {
            listener.failure(this, cause);
        } catch (final RuntimeException e) {
            cause.addSuppressed(e);
        }
    }

    /**
     * Internal TLS state sequence.
     */
    private enum TlsState {

        /**
         * New state.
         */
        NEW,

        /**
         * Handshake in progress.
         */
        HANDSHAKING,

        /**
         * Plaintext IO open.
         */
        OPEN,

        /**
         * Graceful close in progress.
         */
        CLOSING,

        /**
         * Fully closed.
         */
        CLOSED,

        /**
         * Terminal failure.
         */
        FAILED

    }

    /**
     * Plaintext source backed by the enclosing TLS state machine.
     */
    private final class TlsSource implements Source {

        /**
         * Reads plaintext synchronously through the shared channel lifecycle.
         *
         * @param sink      plaintext target
         * @param byteCount maximum byte count
         * @return read byte count or EOF
         * @throws IOException when reading fails
         */
        @Override
        public long read(final Buffer sink, final long byteCount) throws IOException {
            return readDirect(sink, byteCount);
        }

        /**
         * Returns the no-op core timeout because Fabric timeouts are applied internally.
         *
         * @return no-op timeout
         */
        @Override
        public org.miaixz.bus.core.io.timout.Timeout timeout() {
            return readTimeout;
        }

        /**
         * Closes the shared TLS lifecycle.
         */
        @Override
        public void close() {
            TlsChannel.this.close();
        }

    }

    /**
     * Plaintext sink backed by the enclosing TLS state machine.
     */
    private final class TlsSink implements Sink {

        /**
         * Writes and completely consumes plaintext through the shared channel lifecycle.
         *
         * @param source    plaintext source
         * @param byteCount exact byte count
         * @throws IOException when writing fails
         */
        @Override
        public void write(final Buffer source, final long byteCount) throws IOException {
            final long before = source == null ? Normal._0 : source.size();
            final long written = writeDirect(source, byteCount);
            if (written != byteCount || before - source.size() != byteCount) {
                throw new IOException("TLS sink did not completely consume requested plaintext");
            }
        }

        /**
         * Flushes a sink whose records are already written eagerly.
         */
        @Override
        public void flush() {
            // TLS records are written eagerly.
        }

        /**
         * Returns the no-op core timeout because Fabric timeouts are applied internally.
         *
         * @return no-op timeout
         */
        @Override
        public org.miaixz.bus.core.io.timout.Timeout timeout() {
            return writeTimeout;
        }

        /**
         * Closes the shared TLS lifecycle.
         */
        @Override
        public void close() {
            TlsChannel.this.close();
        }

    }

}
