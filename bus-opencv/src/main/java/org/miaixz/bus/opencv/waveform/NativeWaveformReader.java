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
package org.miaixz.bus.opencv.waveform;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.channels.FileChannel.MapMode;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

import org.miaixz.bus.opencv.core.Mat;

/**
 * Reads uncompressed waveform windows from memory or a file region.
 * <p>
 * Input values are interleaved by sampling instant and then by channel. Reads copy complete sample frames into new
 * native matrices, decoding byte order without scaling the values. Trailing bytes that do not form a complete frame are
 * ignored. A memory source shares its caller's buffer storage; a file source owns a read-only file channel. Instances
 * are not synchronized, so reads and closing must be coordinated by the caller.
 *
 * @author Kimi Liu
 */
public final class NativeWaveformReader implements WaveformReader {

    /**
     * Memory view or owned file channel supplying interleaved sample bytes.
     */
    private final ByteSource source;
    /**
     * Number of scalar sample values stored at each sampling instant.
     */
    private final int channels;
    /**
     * Integer representation used to decode each channel's sample value.
     */
    private final WaveformSampleInterpretation interpretation;
    /**
     * Byte order of multibyte integer sample values in the source.
     */
    private final ByteOrder byteOrder;
    /**
     * Sampling instants per second; negative constructor inputs are clamped to zero.
     */
    private final double samplingFrequency;
    /**
     * Number of complete multichannel sample frames in the source region.
     */
    private final long length;
    /**
     * Number of bytes occupied by all channels at one sampling instant.
     */
    private final int frameBytes;
    /**
     * Whether source cleanup has been requested and subsequent reads must be rejected.
     */
    private boolean closed;

    /**
     * Creates a reader over a byte source and computes its complete sample-frame count.
     *
     * @param source            source whose resources are owned by this reader
     * @param channels          positive number of interleaved channels
     * @param interpretation    integer sample representation
     * @param bigEndian         true for big-endian multibyte samples; false for little-endian samples
     * @param samplingFrequency sampling instants per second; negative values are stored as zero
     * @throws IllegalArgumentException if the channel count is not positive
     * @throws NullPointerException     if the source or interpretation is null
     * @throws ArithmeticException      if the byte count for one sample frame exceeds the integer range
     */
    private NativeWaveformReader(ByteSource source, int channels, WaveformSampleInterpretation interpretation,
            boolean bigEndian, double samplingFrequency) {
        if (channels <= 0) {
            throw new IllegalArgumentException("The number of channels must be positive");
        }
        this.source = Objects.requireNonNull(source);
        this.channels = channels;
        this.interpretation = Objects.requireNonNull(interpretation);
        this.byteOrder = bigEndian ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        this.samplingFrequency = Math.max(0.0, samplingFrequency);
        this.frameBytes = Math.multiplyExact(channels, interpretation.bytesPerSample());
        this.length = source.size() / frameBytes;
    }

    /**
     * Creates a reader sharing the buffer's remaining region without changing its position or limit. The region is
     * fixed when the reader is created; later changes to the underlying bytes are visible to reads. Closing this reader
     * does not close or free the caller's buffer.
     *
     * @param data              buffer whose remaining bytes contain interleaved channel samples
     * @param channels          positive number of interleaved channels
     * @param interpretation    integer sample representation
     * @param bigEndian         true for big-endian multibyte samples; false for little-endian samples
     * @param samplingFrequency sampling instants per second; negative values are stored as zero
     * @return a reader over complete sample frames in the shared memory region
     * @throws NullPointerException     if the buffer or interpretation is null
     * @throws IllegalArgumentException if the channel count is not positive
     * @throws ArithmeticException      if the byte count for one sample frame exceeds the integer range
     */
    public static NativeWaveformReader ofMemory(
            ByteBuffer data,
            int channels,
            WaveformSampleInterpretation interpretation,
            boolean bigEndian,
            double samplingFrequency) {
        ByteBuffer view = Objects.requireNonNull(data).slice();
        ByteSource source = new ByteSource() {

            /**
             * Creates an independent buffer view over the shared memory region.
             *
             * @param offset byte offset relative to the captured buffer slice
             * @param length number of bytes to expose
             * @return a slice sharing the original buffer storage
             */
            @Override
            public ByteBuffer slice(long offset, int length) {
                return view.duplicate().position((int) offset).limit((int) offset + length).slice();
            }

            /**
             * Returns the length of the buffer region captured when the reader was created.
             *
             * @return the number of bytes in the shared memory region
             */
            @Override
            public long size() {
                return view.remaining();
            }

            /**
             * Leaves the caller-owned buffer and its storage unchanged.
             */
            @Override
            public void close() {

            }

        };
        return new NativeWaveformReader(source, channels, interpretation, bigEndian, samplingFrequency);
    }

    /**
     * Opens a read-only file region and takes ownership of its file channel. Each window is mapped on demand and copied
     * into a native matrix. If reader initialization fails, the newly opened channel is closed.
     *
     * @param file              file containing interleaved channel samples
     * @param offset            nonnegative byte offset of the waveform region
     * @param length            nonnegative size of the waveform region in bytes
     * @param channels          positive number of interleaved channels
     * @param interpretation    integer sample representation
     * @param bigEndian         true for big-endian multibyte samples; false for little-endian samples
     * @param samplingFrequency sampling instants per second; negative values are stored as zero
     * @return a reader owning the opened file channel
     * @throws IllegalArgumentException if the region is negative, extends beyond the file, or has an invalid channel
     *                                  count
     * @throws NullPointerException     if the file or interpretation is null
     * @throws UncheckedIOException     if opening, inspecting or cleaning up the file channel fails
     * @throws ArithmeticException      if the byte count for one sample frame exceeds the integer range
     */
    public static NativeWaveformReader ofFile(
            Path file,
            long offset,
            long length,
            int channels,
            WaveformSampleInterpretation interpretation,
            boolean bigEndian,
            double samplingFrequency) {
        if (offset < 0 || length < 0) {
            throw new IllegalArgumentException("Negative file region");
        }

        FileByteSource source = new FileByteSource(file, offset, length);
        try {
            return new NativeWaveformReader(source, channels, interpretation, bigEndian, samplingFrequency);
        } catch (RuntimeException e) {
            source.close();
            throw e;
        }
    }

    /**
     * Byte-addressable storage backing an uncompressed waveform recording.
     *
     * @author Kimi Liu
     */
    private interface ByteSource extends AutoCloseable {

        /**
         * Returns a view of the requested region relative to this source.
         *
         * @param offset zero-based byte offset within the source
         * @param length number of bytes in the view
         * @return a buffer positioned at the start of the requested region
         * @throws UncheckedIOException if a file-backed region cannot be mapped
         */
        ByteBuffer slice(long offset, int length);

        /**
         * Returns the size of the region exposed by this source.
         *
         * @return the number of available bytes
         */
        long size();

        /**
         * Releases any resources owned by this byte source.
         */
        @Override
        void close();

    }

    /**
     * Read-only file channel restricted to a validated waveform region.
     *
     * @author Kimi Liu
     */
    private static final class FileByteSource implements ByteSource {

        /**
         * Source path included in file-access error messages.
         */
        private final Path file;
        /**
         * Absolute file offset at which the exposed waveform region begins.
         */
        private final long offset;
        /**
         * Number of bytes in the validated waveform region.
         */
        private final long length;
        /**
         * Read-only channel owned and closed by this source.
         */
        private final FileChannel channel;

        /**
         * Opens a channel and validates that the selected region is contained in the file.
         *
         * @param file   source file to open for reading
         * @param offset nonnegative absolute byte offset of the region
         * @param length nonnegative region size in bytes
         * @throws IllegalArgumentException if the selected region extends beyond the file
         * @throws NullPointerException     if the file is null
         * @throws UncheckedIOException     if opening or inspecting the channel fails
         */
        FileByteSource(Path file, long offset, long length) {
            this.file = file;
            this.offset = offset;
            this.length = length;
            FileChannel opened = null;
            try {
                opened = FileChannel.open(file, StandardOpenOption.READ);
                long size = opened.size();
                if (offset > size || length > size - offset)
                    throw new IllegalArgumentException("Waveform region exceeds the file size");
                this.channel = opened;
            } catch (IOException | RuntimeException failure) {
                if (opened != null) {
                    try {
                        opened.close();
                    } catch (IOException closeFailure) {
                        failure.addSuppressed(closeFailure);
                    }
                }
                if (failure instanceof IOException io)
                    throw new UncheckedIOException("Cannot open " + file, io);
                throw (RuntimeException) failure;
            }
        }

        /**
         * Maps a read-only window relative to the validated file region.
         *
         * @param regionOffset byte offset relative to the waveform region
         * @param sliceLength  number of bytes to map
         * @return a read-only mapped byte buffer
         * @throws UncheckedIOException if the channel cannot map the requested region
         */
        @Override
        public ByteBuffer slice(long regionOffset, int sliceLength) {
            try {
                return channel.map(MapMode.READ_ONLY, offset + regionOffset, sliceLength);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot map " + file, e);
            }
        }

        /**
         * Returns the validated region size, independently of the rest of the file.
         *
         * @return the waveform region length in bytes
         */
        @Override
        public long size() {
            return length;
        }

        /**
         * Closes the owned read-only channel.
         *
         * @throws UncheckedIOException if closing the channel fails
         */
        @Override
        public void close() {
            try {
                channel.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

    }

    /**
     * Returns the configured number of interleaved channels.
     *
     * @return the column count of each sample matrix
     */
    @Override
    public int channels() {
        return channels;
    }

    /**
     * Returns the configured sampling frequency with negative inputs clamped to zero.
     *
     * @return sampling instants per second
     */
    @Override
    public double samplingFrequency() {
        return samplingFrequency;
    }

    /**
     * Returns the number of complete sample frames, excluding trailing partial-frame bytes.
     *
     * @return the number of sampling instants per channel
     */
    @Override
    public long length() {
        return length;
    }

    /**
     * Returns the single-channel matrix type associated with the integer sample representation.
     *
     * @return the OpenCV element type used by returned windows
     */
    @Override
    public int type() {
        return interpretation.cvType();
    }

    /**
     * Returns the configured integer sample representation, including its original signedness.
     *
     * @return the representation used to decode channel sample bytes
     */
    public WaveformSampleInterpretation interpretation() {
        return interpretation;
    }

    /**
     * Returns the default processing window size for uncompressed samples.
     *
     * @return 4096 sample frames
     */
    @Override
    public int preferredWindow() {
        return 4096;
    }

    /**
     * Copies an interleaved sample window into a matrix, clipping the requested row count at the recording end. Integer
     * bits are retained without amplitude scaling or unsigned 32-bit numerical conversion.
     *
     * @param start zero-based first sample-frame index, strictly less than {@link #length()}
     * @param count positive number of sample frames requested
     * @return a newly allocated matrix with sample rows and channel columns; the caller must release it
     * @throws IllegalStateException    if the reader has been closed
     * @throws IllegalArgumentException if the start index is invalid or the count is not positive
     * @throws ArithmeticException      if a requested byte offset or window size overflows its integer representation
     * @throws UncheckedIOException     if a file-backed window cannot be mapped
     */
    @Override
    public Mat read(long start, int count) {
        if (closed) {
            throw new IllegalStateException("Reader is closed");
        }
        if (start < 0 || start >= length || count <= 0) {
            throw new IllegalArgumentException(
                    "Window [" + start + ", +" + count + ") outside the recording of " + length + " samples");
        }
        int rows = (int) Math.min(count, length - start);
        ByteBuffer bytes = source.slice(Math.multiplyExact(start, frameBytes), Math.multiplyExact(rows, frameBytes))
                .order(byteOrder);
        Mat window = new Mat(rows, channels, interpretation.cvType());
        int values = rows * channels;
        switch (interpretation.bytesPerSample()) {
            case 1 -> {
                byte[] data = new byte[values];
                bytes.get(data);
                window.put(0, 0, data);
            }
            case 2 -> {
                short[] data = new short[values];
                bytes.asShortBuffer().get(data);
                window.put(0, 0, data);
            }
            default -> {
                int[] data = new int[values];
                bytes.asIntBuffer().get(data);
                window.put(0, 0, data);
            }
        }
        return window;
    }

    /**
     * Marks the reader closed and closes an owned file channel once. Memory-backed readers leave caller-owned storage
     * untouched, and matrices returned by earlier reads are not released.
     *
     * @throws UncheckedIOException if closing the underlying file channel fails
     */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            source.close();
        }
    }

}
