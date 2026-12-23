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
package org.miaixz.bus.image.nimble.stream;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.SeekableByteChannel;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import org.miaixz.bus.core.lang.Normal;

/**
 * A {@link SeekableByteChannel} implementation that wraps a byte[]. When this channel is used for writing an internal
 * buffer grows to accommodate incoming data. The natural size limit is the value of {@link Integer#MAX_VALUE} and it is
 * not possible to {@link #position(long) set the position} or {@link #truncate truncate} to a value bigger than that.
 * Internal buffer can be accessed via SeekableInMemoryByteChannel.array().
 *
 * @author Kimi Liu
 */
public class SeekableInMemoryByteChannel implements SeekableByteChannel {

    /**
     * The naive resize limit value.
     */
    private static final int NAIVE_RESIZE_LIMIT = Integer.MAX_VALUE >> 1;

    /**
     * The closed value.
     */
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * The data value.
     */
    private byte[] data;

    /**
     * Current channel position and logical size, both in bytes.
     */
    private int position, size;

    /**
     * Constructor taking a byte array.
     * <p>
     * This constructor is intended to be used with pre-allocated buffer or when reading from a given byte array.
     *
     * @param data input data or pre-allocated array.
     */
    public SeekableInMemoryByteChannel(byte[] data) {
        this.data = data;
        size = data.length;
    }

    /**
     * Parameterless constructor - allocates internal buffer by itself.
     */
    public SeekableInMemoryByteChannel() {
        this(Normal.EMPTY_BYTE_ARRAY);
    }

    /**
     * Constructor taking a size of storage to be allocated. Creates a channel and allocates internal storage of a given
     * size.
     *
     * @param size size of internal buffer to allocate, in bytes.
     */
    public SeekableInMemoryByteChannel(int size) {
        this(new byte[size]);
    }

    /**
     * Returns this channel's position. This method violates the contract of {@link SeekableByteChannel#position()} as
     * it will not throw any exception when invoked on a closed channel. Instead it will return the position the channel
     * had when close has been called.
     *
     * @return current byte position, including after the channel has been closed
     */
    @Override
    public long position() {
        return position;
    }

    /**
     * Executes the position operation.
     *
     * @param newPosition the new position.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    @Override
    public SeekableByteChannel position(long newPosition) throws IOException {
        ensureOpen();
        if (newPosition < 0L || newPosition > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Position has to be in range 0.. " + Integer.MAX_VALUE);
        }
        position = (int) newPosition;
        return this;
    }

    /**
     * Returns the current size of entity to which this channel is connected. This method violates the contract of
     * {@link SeekableByteChannel#size} as it will not throw any exception when invoked on a closed channel. Instead it
     * will return the size the channel had when close has been called.
     *
     * @return current size of the backing data, including after closure
     */
    @Override
    public long size() {
        return size;
    }

    /**
     * Truncates the entity, to which this channel is connected, to the given size. This method violates the contract of
     * {@link SeekableByteChannel#truncate} as it will not throw any exception when invoked on a closed channel.
     *
     * @param newSize new maximum channel size
     * @return this channel after truncation
     */
    @Override
    public SeekableByteChannel truncate(long newSize) {
        if (newSize < 0L || newSize > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Size has to be in range 0.. " + Integer.MAX_VALUE);
        }
        if (size > newSize) {
            size = (int) newSize;
        }
        if (position > newSize) {
            position = (int) newSize;
        }
        return this;
    }

    /**
     * Executes the read operation.
     *
     * @param buf the buf.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    @Override
    public int read(ByteBuffer buf) throws IOException {
        ensureOpen();
        int wanted = buf.remaining();
        int possible = size - position;
        if (possible <= 0) {
            return -1;
        }
        if (wanted > possible) {
            wanted = possible;
        }
        buf.put(data, position, wanted);
        position += wanted;
        return wanted;
    }

    /**
     * Executes the close operation.
     */
    @Override
    public void close() {
        closed.set(true);
    }

    /**
     * Determines whether open.
     *
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean isOpen() {
        return !closed.get();
    }

    /**
     * Executes the write operation.
     *
     * @param b the b.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    @Override
    public int write(ByteBuffer b) throws IOException {
        ensureOpen();
        int wanted = b.remaining();
        int possibleWithoutResize = size - position;
        if (wanted > possibleWithoutResize) {
            int newSize = position + wanted;
            if (newSize < 0) { // overflow
                resize(Integer.MAX_VALUE);
                wanted = Integer.MAX_VALUE - position;
            } else {
                resize(newSize);
            }
        }
        b.get(data, position, wanted);
        position += wanted;
        if (size < position) {
            size = position;
        }
        return wanted;
    }

    /**
     * Executes the resize operation.
     *
     * @param newLength the new length.
     */
    private void resize(int newLength) {
        int len = data.length;
        if (len <= 0) {
            len = 1;
        }
        if (newLength < NAIVE_RESIZE_LIMIT) {
            while (len < newLength) {
                len <<= 1;
            }
        } else { // avoid overflow
            len = newLength;
        }
        data = Arrays.copyOf(data, len);
    }

    /**
     * Executes the ensure open operation.
     *
     * @throws ClosedChannelException if the operation cannot be completed.
     */
    private void ensureOpen() throws ClosedChannelException {
        if (!isOpen()) {
            throw new ClosedChannelException();
        }
    }

}
