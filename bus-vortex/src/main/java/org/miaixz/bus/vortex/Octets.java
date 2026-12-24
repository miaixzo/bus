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
package org.miaixz.bus.vortex;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeoutException;

import lombok.experimental.Delegate;

import org.springframework.core.io.buffer.*;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;

import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.vortex.guard.AsyncByteBudget;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Provides the single ownership boundary for reactive request and response body octets.
 * <p>
 * A body is aggregated only after its bytes have been charged to a shared {@link AsyncByteBudget}. Successfully
 * materialized bytes remain charged through the returned {@link BufferedBody} until it is closed.
 * </p>
 * <p>
 * The budget and lease implementations are thread-safe. This class does not retain source buffers, create a second
 * allocator or silently switch an atomic body to streaming when a limit is reached.
 * </p>
 *
 * @author Kimi Liu
 */
public class Octets {

    /**
     * Maximum heap-backed chunk exposed to one downstream write operation.
     */
    private static final int WRITE_CHUNK_SIZE = 64 * 1024;

    /**
     * Direct write buffers share the single allocator used by all Vortex network channels.
     */
    private static final NettyDataBufferFactory WRITE_BUFFER_FACTORY = new NettyDataBufferFactory(Holder.allocator());

    /**
     * Creates a stateless byte-budget lifecycle entry point.
     */
    public Octets() {
        throw new UnsupportedOperationException("Octets class cannot be instantiated");
    }

    /**
     * Reads a bounded response into exact-sized heap segments for later atomic relay.
     * <p>
     * A known Content-Length acquires its exact logical size before source subscription. A response without
     * Content-Length grows its reservation one bounded segment at a time before allocating the corresponding heap
     * storage. This prevents a small chunked response from monopolizing its complete {@code maxBytes} allowance while
     * ensuring that no copied byte is ever uncharged. When the global budget is genuinely saturated, the existing
     * bounded acquisition timeout cancels the current body and returns all of its partial reservation. In both cases
     * the retained logical size remains owned by the returned body until that body is closed.
     *
     * @param body           source response buffers
     * @param maxBytes       per-body materialization limit
     * @param budget         process-wide response-byte budget
     * @param expectedLength declared Content-Length
     * @return buffered response with an attached logical-byte lease
     */
    public static Mono<BufferedBody> readForRelay(
            Flux<? extends DataBuffer> body,
            int maxBytes,
            AsyncByteBudget budget,
            long expectedLength) {
        Mono<Void> validation = validateLength(body, maxBytes, budget, expectedLength);
        if (validation != null) {
            return validation.then(Mono.empty());
        }
        if (expectedLength < 0) {
            return awaitBufferingCapacity().then(readIncrementalSegmented(body, maxBytes, budget));
        }
        return awaitBufferingCapacity().then(acquire(budget, expectedLength))
                .flatMap(lease -> readReservedSegmented(body, maxBytes, expectedLength, lease));
    }

    /**
     * Reads a bounded body directly into one exact-sized array for parsing or transformation.
     * <p>
     * A known Content-Length acquires its exact logical size before source subscription. When Content-Length is absent,
     * the complete {@code maxBytes} allowance is retained until parsing finishes so materializing a contiguous parser
     * array cannot escape the process-wide budget. Every source buffer is released immediately after its bytes have
     * been copied.
     *
     * @param body           source body buffers
     * @param maxBytes       per-body materialization limit
     * @param budget         process-wide byte budget for this body category
     * @param expectedLength declared Content-Length
     * @return contiguous buffered body with an attached logical-byte lease
     */
    public static Mono<BufferedBody> readForParsing(
            Flux<? extends DataBuffer> body,
            int maxBytes,
            AsyncByteBudget budget,
            long expectedLength) {
        Mono<Void> validation = validateLength(body, maxBytes, budget, expectedLength);
        if (validation != null) {
            return validation.then(Mono.empty());
        }
        long reservationBytes = expectedLength >= 0 ? expectedLength : maxBytes;
        return awaitBufferingCapacity().then(budget.acquire(reservationBytes))
                .timeout(Duration.ofSeconds(Holder.get().getBufferAcquireTimeoutSeconds()))
                .onErrorMap(TimeoutException.class, Octets::capacityTimeout).flatMap(
                        lease -> expectedLength < 0 ? readReservedSegmented(body, maxBytes, expectedLength, lease)
                                : Mono.defer(() -> {
                                    byte[] bytes = new byte[Math.toIntExact(expectedLength)];
                                    int[] offset = new int[1];
                                    return body.<Integer>handle((buffer, sink) -> {
                                        try {
                                            int readable = buffer.readableByteCount();
                                            if (readable > bytes.length - offset[0]) {
                                                sink.error(
                                                        new DataBufferLimitException(
                                                                "Body exceeds declared Content-Length"));
                                                return;
                                            }
                                            buffer.read(bytes, offset[0], readable);
                                            offset[0] += readable;
                                            sink.next(readable);
                                        } finally {
                                            release(buffer);
                                        }
                                    }).then(Mono.defer(() -> {
                                        if (offset[0] != bytes.length) {
                                            return Mono.error(
                                                    new DataBufferLimitException(
                                                            "Body length does not match Content-Length"));
                                        }
                                        return Mono.just(new BufferedBody(bytes, lease));
                                    })).doOnError(error -> lease.close()).doOnCancel(lease::close)
                                            .doOnDiscard(BufferedBody.class, BufferedBody::close)
                                            .doOnDiscard(DataBuffer.class, Octets::release);
                                }));
    }

    /**
     * Validates prerequisites before a budget is acquired or the source is subscribed.
     *
     * @param body           source body
     * @param maxBytes       positive per-body limit
     * @param budget         category-specific process-wide budget
     * @param expectedLength declared Content-Length
     * @return an error publisher when validation fails, or {@code null} when validation succeeds
     */
    private static Mono<Void> validateLength(
            Flux<? extends DataBuffer> body,
            int maxBytes,
            AsyncByteBudget budget,
            long expectedLength) {
        if (body == null || budget == null || maxBytes <= 0) {
            return Mono.error(new IllegalArgumentException("body, positive maxBytes and budget are required"));
        }
        if (expectedLength < -1) {
            return Mono.error(new IllegalArgumentException("expectedLength must be -1 or non-negative"));
        }
        if (expectedLength > maxBytes) {
            return Mono.error(new DataBufferLimitException("Exceeded buffered body limit of " + maxBytes + " bytes"));
        }
        return null;
    }

    /**
     * Waits asynchronously until sampled heap pressure permits new materialization.
     *
     * @return completion when buffering is currently allowed
     */
    private static Mono<Void> awaitBufferingCapacity() {
        if (!Holder.memoryPressure().rejectBuffering()) {
            return Mono.empty();
        }
        return Flux.interval(Duration.ofMillis(Holder.get().getMemorySampleIntervalMillis()))
                .filter(tick -> !Holder.memoryPressure().rejectBuffering()).next().then();
    }

    /**
     * Consumes a response into segments after its exact capacity has already been acquired.
     *
     * @param body           source response buffers
     * @param maxBytes       per-body materialization limit
     * @param expectedLength declared Content-Length, or {@code -1} when it is unknown
     * @param lease          exact response-byte lease
     * @return segmented buffered body that assumes ownership of the lease
     */
    private static Mono<BufferedBody> readReservedSegmented(
            Flux<? extends DataBuffer> body,
            int maxBytes,
            long expectedLength,
            AsyncByteBudget.Lease lease) {
        boolean lengthKnown = expectedLength >= 0;
        int accumulationLimit = lengthKnown ? Math.toIntExact(expectedLength) : maxBytes;
        SegmentAccumulator accumulator = new SegmentAccumulator(accumulationLimit);
        return body.<Integer>handle((buffer, sink) -> {
            try {
                int bytes = buffer.readableByteCount();
                long nextLength = (long) accumulator.length() + bytes;
                if (nextLength > accumulationLimit || nextLength > maxBytes) {
                    String message = lengthKnown ? "Body exceeds declared Content-Length"
                            : "Exceeded buffered body limit of " + maxBytes + " bytes";
                    sink.error(new DataBufferLimitException(message));
                    return;
                }
                accumulator.append(buffer);
                sink.next(bytes);
            } finally {
                release(buffer);
            }
        }).then(Mono.defer(() -> {
            if (lengthKnown && accumulator.length() != expectedLength) {
                return Mono.error(new DataBufferLimitException("Body length does not match Content-Length"));
            }
            return Mono.just(accumulator.body(lease));
        })).doOnError(error -> lease.close()).doOnCancel(lease::close)
                .doOnDiscard(BufferedBody.class, BufferedBody::close).doOnDiscard(DataBuffer.class, Octets::release);
    }

    /**
     * Consumes an unknown-length relay body while acquiring capacity only as heap segments are needed.
     *
     * @param body     source response buffers
     * @param maxBytes per-body materialization limit
     * @param budget   process-wide response-byte budget
     * @return segmented buffered body owning all incremental leases
     */
    private static Mono<BufferedBody> readIncrementalSegmented(
            Flux<? extends DataBuffer> body,
            int maxBytes,
            AsyncByteBudget budget) {
        SegmentAccumulator accumulator = new SegmentAccumulator(maxBytes);
        SegmentedReservation reservation = new SegmentedReservation();
        FunctionX<DataBuffer, Mono<Void>> append = buffer -> Mono.<Void>defer(() -> {
            int readable = buffer.readableByteCount();
            long nextLength = (long) accumulator.length() + readable;
            if (nextLength > maxBytes) {
                return Mono
                        .error(new DataBufferLimitException("Exceeded buffered body limit of " + maxBytes + " bytes"));
            }
            long reservedBytes = reservation.bytes();
            long requiredCapacity = Math
                    .min(maxBytes, ((nextLength + WRITE_CHUNK_SIZE - 1) / WRITE_CHUNK_SIZE) * WRITE_CHUNK_SIZE);
            long additional = requiredCapacity - reservedBytes;
            Mono<Void> capacity = additional == 0 ? Mono.empty()
                    : acquire(budget, additional).doOnNext(reservation::add).then();
            return capacity.then(Mono.<Void>fromRunnable(() -> accumulator.append(buffer)));
        }).doFinally(signal -> release(buffer));
        return body.concatMap(append, 1).then(Mono.fromCallable(() -> {
            reservation.shrinkTo(accumulator.length());
            return accumulator.body(reservation);
        })).doOnError(error -> reservation.close()).doOnCancel(reservation::close)
                .doOnDiscard(BufferedBody.class, BufferedBody::close).doOnDiscard(DataBuffer.class, Octets::release);
    }

    /**
     * Maps a buffering capacity timeout to the gateway's service unavailable response.
     *
     * @param cause timeout while waiting for capacity
     * @return HTTP failure retaining the original cause
     */
    private static ResponseStatusException capacityTimeout(TimeoutException cause) {
        return new ResponseStatusException(HttpStatusCode.valueOf(Http.Status.SERVICE_UNAVAILABLE),
                "Buffered-byte capacity wait timed out", cause);
    }

    /**
     * Acquires logical buffering capacity using the configured bounded wait.
     *
     * @param budget byte budget
     * @param bytes  exact bytes to acquire
     * @return acquired lease
     */
    private static Mono<AsyncByteBudget.Lease> acquire(AsyncByteBudget budget, long bytes) {
        return budget.acquire(bytes).timeout(Duration.ofSeconds(Holder.get().getBufferAcquireTimeoutSeconds()))
                .onErrorMap(TimeoutException.class, Octets::capacityTimeout);
    }

    /**
     * Releases one pooled buffer reference or closes a closeable buffer. Other buffers need no cleanup.
     *
     * @param buffer buffer to release
     */
    public static void release(DataBuffer buffer) {
        DataBuffers.release(buffer);
    }

    /**
     * Drains a body that cannot be forwarded and releases each received buffer.
     *
     * @param body source body
     * @return completion after the source has been consumed
     */
    public static Mono<Void> discard(Flux<? extends DataBuffer> body) {
        if (body == null) {
            return Mono.empty();
        }
        return body.doOnNext(Octets::release).doOnDiscard(DataBuffer.class, Octets::release).then();
    }

    /**
     * Exposes a buffered body as bounded direct chunks for a backpressure-aware network write.
     * <p>
     * Each heap segment is copied into a bounded direct buffer from the unified Vortex allocator. This avoids the JDK
     * NIO heap-to-direct temporary-buffer cache; the network write owns and reference-count releases each direct
     * buffer. This publisher does not close the body; use {@link #chunksAndClose(BufferedBody)} when transferring body
     * ownership to the network response.
     * </p>
     *
     * @param body buffered body
     * @return lazily generated direct write chunks
     */
    public static Flux<DataBuffer> chunks(BufferedBody body) {
        if (body == null) {
            return Flux.error(new IllegalArgumentException("body must not be null"));
        }
        byte[][] segments = body.segments();
        return Flux.<DataBuffer, int[]>generate(() -> new int[2], (cursor, sink) -> {
            if (cursor[0] >= segments.length) {
                sink.complete();
                return cursor;
            }
            byte[] segment = segments[cursor[0]];
            int length = Math.min(WRITE_CHUNK_SIZE, segment.length - cursor[1]);
            DataBuffer writeBuffer = WRITE_BUFFER_FACTORY.allocateBuffer(length);
            writeBuffer.write(segment, cursor[1], length);
            sink.next(writeBuffer);
            cursor[1] += length;
            if (cursor[1] >= segment.length) {
                cursor[0]++;
                cursor[1] = 0;
            }
            return cursor;
        }).doOnDiscard(DataBuffer.class, Octets::release);
    }

    /**
     * Transfers a buffered body to a network write and closes its logical-byte lease on every terminal signal.
     *
     * @param body buffered body whose ownership is transferred to the returned publisher
     * @return bounded direct-buffer chunks tied to the body lifecycle
     */
    public static Flux<DataBuffer> chunksAndClose(BufferedBody body) {
        return chunks(body).doFinally(signal -> body.close());
    }

    /**
     * Attaches a buffered body's ownership to the complete server-response write lifecycle.
     * <p>
     * The wrapper also supports explicit cleanup when a response is abandoned before its body publisher is subscribed.
     *
     * @param response built server response
     * @param body     buffered body retained by that response
     * @return response that closes the body after writing or explicit abandonment
     */
    public static ServerResponse own(ServerResponse response, BufferedBody body) {
        if (response == null || body == null) {
            throw new IllegalArgumentException("response and body are required");
        }
        return new OwnedServerResponse(response, body, null);
    }

    /**
     * Decorates a deferred response write while retaining ownership of any underlying buffered response.
     *
     * @param response  original response
     * @param lifecycle operator around the response write
     * @return a response preserving status, headers, cookies and body
     */
    public static ServerResponse onWrite(ServerResponse response, FunctionX<Mono<Void>, Mono<Void>> lifecycle) {
        return new OwnedServerResponse(response, null, lifecycle);
    }

    /**
     * Builds an owned response while closing the body if response construction fails or is cancelled.
     *
     * @param response response construction publisher
     * @param body     buffered body retained by the response
     * @return safely owned response publisher
     */
    public static Mono<ServerResponse> own(Mono<ServerResponse> response, BufferedBody body) {
        if (response == null || body == null) {
            return Mono.error(new IllegalArgumentException("response and body are required"));
        }
        return response.map(value -> own(value, body)).doOnError(error -> body.close()).doOnCancel(body::close)
                .doOnDiscard(ServerResponse.class, Octets::closeOwnedResponse);
    }

    /**
     * Releases a response-owned buffered body when the response will never be written.
     *
     * @param response potentially owned response
     */
    public static void closeOwnedResponse(ServerResponse response) {
        if (response instanceof OwnedServerResponse owned) {
            owned.close();
        }
    }

    /**
     * Owns the leases acquired while an unknown-length response grows across heap segments.
     */
    private static final class SegmentedReservation implements AutoCloseable {

        /**
         * Byte-budget leases owned by this reservation.
         */
        private final List<AsyncByteBudget.Lease> leases = new ArrayList<>();

        /**
         * Total number of reserved bytes.
         */
        private long bytes;

        /**
         * Whether the reservation has released its leases.
         */
        private boolean closed;

        /**
         * Creates an empty reservation that acquires leases as body segments arrive.
         */
        private SegmentedReservation() {
            // No initialization required.
        }

        /**
         * Returns the current reserved-byte count.
         *
         * @return reserved bytes
         */
        private synchronized long bytes() {
            return this.bytes;
        }

        /**
         * Adds a lease to this reservation, or releases it immediately after closure.
         *
         * @param lease byte-budget lease to own
         */
        private synchronized void add(AsyncByteBudget.Lease lease) {
            if (this.closed) {
                lease.close();
                return;
            }
            this.leases.add(lease);
            this.bytes += lease.bytes();
        }

        /**
         * Shrinks the latest lease so the reservation retains the requested byte count.
         *
         * @param retainedBytes number of bytes to retain
         * @throws IllegalStateException if the reservation is closed or the requested size is invalid
         */
        private synchronized void shrinkTo(long retainedBytes) {
            if (this.closed || retainedBytes < 0 || retainedBytes > this.bytes) {
                throw new IllegalStateException("incremental byte reservation cannot be resized");
            }
            long unused = this.bytes - retainedBytes;
            if (unused > 0) {
                AsyncByteBudget.Lease last = this.leases.get(this.leases.size() - 1);
                last.shrinkTo(last.bytes() - unused);
                this.bytes = retainedBytes;
            }
        }

        /**
         * Releases all owned byte-budget leases exactly once.
         */
        @Override
        public void close() {
            List<AsyncByteBudget.Lease> owned;
            synchronized (this) {
                if (this.closed) {
                    return;
                }
                this.closed = true;
                this.bytes = 0;
                owned = List.copyOf(this.leases);
                this.leases.clear();
            }
            owned.forEach(AsyncByteBudget.Lease::close);
        }

    }

    /**
     * Collects a body into non-humongous heap segments while releasing every source buffer immediately.
     */
    private static final class SegmentAccumulator {

        /**
         * Exact-sized heap segments populated in source order.
         */
        private final List<byte[]> segments;

        /**
         * Maximum body length used to bound segment allocation.
         */
        private final int capacityLimit;

        /**
         * Number of source bytes copied so far.
         */
        private int length;

        /**
         * Creates an empty accumulator sized from a previously validated Content-Length.
         *
         * @param capacityLimit maximum number of bytes accepted from the source
         */
        private SegmentAccumulator(long capacityLimit) {
            this.capacityLimit = Math.toIntExact(capacityLimit);
            int capacity = capacityLimit <= 0 ? 0
                    : Math.toIntExact((capacityLimit + WRITE_CHUNK_SIZE - 1) / WRITE_CHUNK_SIZE);
            this.segments = new ArrayList<>(capacity);
        }

        /**
         * Copies one source buffer into exact-sized heap segments.
         *
         * @param buffer source buffer whose readable bytes are consumed
         */
        private void append(DataBuffer buffer) {
            int remaining = buffer.readableByteCount();
            while (remaining > 0) {
                int offset = this.length % WRITE_CHUNK_SIZE;
                if (offset == 0) {
                    this.segments.add(new byte[Math.min(WRITE_CHUNK_SIZE, this.capacityLimit - this.length)]);
                }
                byte[] segment = this.segments.get(this.segments.size() - 1);
                int count = Math.min(remaining, segment.length - offset);
                buffer.read(segment, offset, count);
                this.length += count;
                remaining -= count;
            }
        }

        /**
         * Returns the number of source bytes copied into this accumulator.
         *
         * @return copied source bytes
         */
        private int length() {
            return this.length;
        }

        /**
         * Transfers the accumulated segments into a leased buffered body.
         *
         * @param reservation logical-byte lease acquired before source subscription
         * @return buffered body owning both segments and lease
         */
        private BufferedBody body(AutoCloseable reservation) {
            if (!this.segments.isEmpty()) {
                int lastIndex = this.segments.size() - 1;
                byte[] last = this.segments.get(lastIndex);
                int used = this.length - lastIndex * WRITE_CHUNK_SIZE;
                if (used < last.length) {
                    this.segments.set(lastIndex, Arrays.copyOf(last, used));
                }
            }
            return new BufferedBody(this.segments.toArray(byte[][]::new), this.length, reservation);
        }

    }

    /**
     * Delegating response that makes buffered-body ownership span the actual network write.
     */
    private static final class OwnedServerResponse implements ServerResponse, AutoCloseable {

        /**
         * Supplies the original status, headers and cookies while this wrapper owns the write lifecycle.
         */
        @Delegate
        private final ServerResponse delegate;

        /**
         * Buffered body whose lifetime follows the response write.
         */
        private final BufferedBody body;

        /**
         * Optional interceptor lifecycle around the delegated write.
         */
        private final FunctionX<Mono<Void>, Mono<Void>> lifecycle;

        /**
         * Creates a response that owns the supplied buffered body.
         *
         * @param delegate  response to delegate
         * @param body      optional buffered body to release with the response
         * @param lifecycle optional response write operator
         */
        private OwnedServerResponse(ServerResponse delegate, BufferedBody body,
                FunctionX<Mono<Void>, Mono<Void>> lifecycle) {
            this.lifecycle = lifecycle;
            this.delegate = delegate;
            this.body = body;
        }

        /**
         * Writes the delegated response and releases its owned body when the write terminates.
         *
         * @param exchange client exchange that receives the response
         * @param context  response writers and view resolution context
         * @return completion of the response write
         */
        @Override
        public Mono<Void> writeTo(ServerWebExchange exchange, ServerResponse.Context context) {
            Mono<Void> write = Mono.defer(() -> this.delegate.writeTo(exchange, context));
            return lifecycle == null ? write.doFinally(signal -> close()) : lifecycle.apply(write);
        }

        /**
         * Releases the buffered response body and returns its byte-budget lease.
         */
        @Override
        public void close() {
            if (body != null) {
                body.close();
            } else {
                closeOwnedResponse(delegate);
            }
        }

    }

    /**
     * Owns buffered bytes and their process-wide logical-byte lease until {@link #close()}.
     */
    public static class BufferedBody implements AutoCloseable {

        /**
         * Declared and verified logical body length.
         */
        private final int length;

        /**
         * Logical-byte lease retained while an equivalent representation remains live.
         */
        private final AutoCloseable reservation;

        /**
         * Current segmented representation; cleared after discard or close.
         */
        private volatile byte[][] segments;

        /**
         * Lazily created contiguous representation for parsers; cleared after discard or close.
         */
        private volatile byte[] materialized;

        /**
         * Creates a body from already materialized bytes.
         *
         * @param bytes       materialized bytes
         * @param reservation process-wide logical-byte lease
         */
        public BufferedBody(byte[] bytes, AutoCloseable reservation) {
            if (bytes == null || reservation == null) {
                throw new IllegalArgumentException("buffered body fields must not be null");
            }
            this.segments = bytes.length == 0 ? new byte[0][] : new byte[][] { bytes };
            this.length = bytes.length;
            this.reservation = reservation;
            this.materialized = bytes;
        }

        /**
         * Creates a body from exact-sized relay segments.
         *
         * @param segments    ordered heap segments
         * @param length      declared and verified body length
         * @param reservation process-wide logical-byte lease
         */
        private BufferedBody(byte[][] segments, int length, AutoCloseable reservation) {
            if (segments == null || length < 0 || reservation == null) {
                throw new IllegalArgumentException("buffered body fields must not be null or negative");
            }
            this.segments = segments;
            this.length = length;
            this.reservation = reservation;
        }

        /**
         * Returns contiguous bytes, materializing them only for parsers that require an array.
         *
         * @return contiguous body bytes
         */
        public byte[] bytes() {
            byte[] result = this.materialized;
            if (result != null) {
                return result;
            }
            synchronized (this) {
                result = this.materialized;
                if (result == null) {
                    result = new byte[this.length];
                    int offset = 0;
                    for (byte[] segment : this.segments) {
                        int count = Math.min(segment.length, this.length - offset);
                        System.arraycopy(segment, 0, result, offset, count);
                        offset += count;
                    }
                    this.segments = this.length == 0 ? new byte[0][] : new byte[][] { result };
                    this.materialized = result;
                }
                return result;
            }
        }

        /**
         * Restores the request body after the original stream has been consumed. Each subscription receives a fresh
         * buffer backed by the cached bytes. The caller retains the byte-budget lease until {@link #close()}.
         *
         * @param exchange         exchange supplying the request metadata and response buffer factory
         * @param discardAfterRead whether to discard cached bytes when the first body subscription terminates
         * @return decorated request that retains the original headers and URI
         */
        public ServerHttpRequest replay(ServerWebExchange exchange, boolean discardAfterRead) {
            return new ServerHttpRequestDecorator(exchange.getRequest()) {

                /**
                 * Wraps the body on subscription so form readers and signed requests can read it independently.
                 *
                 * @return one buffer per subscription while the bytes are retained
                 */
                @Override
                public Flux<DataBuffer> getBody() {
                    var content = Mono.fromSupplier(() -> exchange.getResponse().bufferFactory().wrap(bytes())).flux();
                    return discardAfterRead ? content.doFinally(signal -> discardBytes()) : content;
                }

            };
        }

        /**
         * Returns the declared and verified body length.
         *
         * @return exact body length
         */
        public int length() {
            return this.length;
        }

        /**
         * Returns the current relay segments.
         *
         * @return relay segments, valid only before discard or close
         */
        private byte[][] segments() {
            return this.segments;
        }

        /**
         * Drops this container's byte-array references while retaining the lease for an equivalent live representation.
         * <p>
         * This method is terminal for byte access: callers must not invoke {@link #bytes()} or relay chunks afterward.
         */
        public synchronized void discardBytes() {
            this.segments = null;
            this.materialized = null;
        }

        /**
         * Drops byte-array references and releases this body's process-wide budget ownership. Repeated calls are safe.
         */
        @Override
        public void close() {
            discardBytes();
            try {
                this.reservation.close();
            } catch (Exception ignored) {
                // Terminal cleanup must not mask the original reactive signal.
            }
        }

    }

}
