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
 *
 * @author Kimi Liu
 */
public final class NativeWaveformReader implements WaveformReader {

    private interface ByteSource extends AutoCloseable {

        ByteBuffer slice(long offset, int length);

        long size();

        @Override
        void close();

    }

    private final ByteSource source;
    private final int channels;
    private final WaveformSampleInterpretation interpretation;
    private final ByteOrder byteOrder;
    private final double samplingFrequency;
    private final long length;
    private final int frameBytes;
    private boolean closed;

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

    public static NativeWaveformReader ofMemory(
            ByteBuffer data,
            int channels,
            WaveformSampleInterpretation interpretation,
            boolean bigEndian,
            double samplingFrequency) {
        ByteBuffer view = Objects.requireNonNull(data).slice();
        ByteSource source = new ByteSource() {

            @Override
            public ByteBuffer slice(long offset, int length) {
                return view.duplicate().position((int) offset).limit((int) offset + length).slice();
            }

            @Override
            public long size() {
                return view.remaining();
            }

            @Override
            public void close() {

            }

        };
        return new NativeWaveformReader(source, channels, interpretation, bigEndian, samplingFrequency);
    }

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

    private static final class FileByteSource implements ByteSource {

        private final Path file;
        private final long offset;
        private final long length;
        private final FileChannel channel;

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

        @Override
        public ByteBuffer slice(long regionOffset, int sliceLength) {
            try {
                return channel.map(MapMode.READ_ONLY, offset + regionOffset, sliceLength);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot map " + file, e);
            }
        }

        @Override
        public long size() {
            return length;
        }

        @Override
        public void close() {
            try {
                channel.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

    }

    @Override
    public int channels() {
        return channels;
    }

    @Override
    public double samplingFrequency() {
        return samplingFrequency;
    }

    @Override
    public long length() {
        return length;
    }

    @Override
    public int type() {
        return interpretation.cvType();
    }

    public WaveformSampleInterpretation interpretation() {
        return interpretation;
    }

    @Override
    public int preferredWindow() {
        return 4096;
    }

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

    @Override
    public void close() {
        if (!closed) {
            closed = true;
            source.close();
        }
    }

}
