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
package org.miaixz.bus.image.nimble.opencv.waveform;

import java.util.Objects;

import org.miaixz.bus.core.center.function.ConsumerX;
import org.miaixz.bus.opencv.core.Mat;
import org.miaixz.bus.opencv.core.MatOfInt;
import org.miaixz.bus.opencv.waveform.WaveformReader;

/**
 * Encodes waveform samples as bounded-memory T.261 stream items.
 *
 * @author Kimi Liu
 */
public final class T261WaveformWriter implements AutoCloseable {

    /**
     * Native encoder owned by this streaming writer.
     */
    private final DicomWaveformWriter writer;
    /**
     * Validated settings used to configure the native encoder.
     */
    private final T261Parameters parameters;
    /**
     * Whether final stream bytes have already been requested.
     */
    private boolean finished;

    /**
     * Opens a native encoder with the supplied settings and releases the temporary parameter matrix.
     *
     * @param parameters validated waveform codec parameters
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public T261WaveformWriter(T261Parameters parameters) {
        this.parameters = Objects.requireNonNull(parameters);
        this.writer = new DicomWaveformWriter();
        MatOfInt params = parameters.toMatOfInt();
        try {
            if (!writer.open(params)) {
                throw new IllegalArgumentException("Cannot open the T.261 encoder with " + parameters);
            }
        } finally {
            params.release();
        }
    }

    /**
     * Returns the immutable settings used to open the encoder.
     *
     * @return validated encoder parameters
     */
    public T261Parameters parameters() {
        return parameters;
    }

    /**
     * Returns the number of sample rows in a frame sequence.
     *
     * @return sample rows in the frame sequence
     */
    public int frameSequenceLength() {
        return writer.frameSequenceLength();
    }

    /**
     * Returns the total number of sample rows accepted by the encoder.
     *
     * @return sample rows accepted per channel
     */
    public long samplesWritten() {
        return writer.samplesWritten();
    }

    /**
     * Returns the number of sample rows still buffered by the encoder.
     *
     * @return buffered sample rows per channel
     */
    public long samplesPending() {
        return writer.samplesPending();
    }

    /**
     * Supplies interleaved signed sample rows to the waveform encoder.
     *
     * @param samples interleaved signed sample rows to encode
     * @throws IllegalStateException if the codec state cannot perform the requested operation
     */
    public void write(Mat samples) {
        checkNotFinished();
        if (!writer.write(samples)) {
            throw new IllegalStateException("The T.261 encoder refused the samples");
        }
    }

    /**
     * Retrieves the next complete encoded item, if one is available.
     *
     * @return encoded item bytes, or null until another item is ready
     */
    public byte[] nextItem() {
        checkNotFinished();
        Mat packets = new Mat();
        try {
            return writer.nextItem(packets) ? toBytes(packets) : null;
        } finally {
            packets.release();
        }
    }

    /**
     * Finalizes the waveform stream and retrieves its trailing encoded bytes.
     *
     * @return final encoded item bytes
     * @throws IllegalStateException if the codec state cannot perform the requested operation
     */
    public byte[] finish() {
        checkNotFinished();
        finished = true;
        Mat packets = new Mat();
        try {
            if (!writer.finish(packets)) {
                throw new IllegalStateException("Nothing to finish: no sample was written");
            }
            return toBytes(packets);
        } finally {
            packets.release();
        }
    }

    /**
     * Closes the waveform codec or transcoder and releases resources according to its ownership policy.
     */
    @Override
    public void close() {
        writer.close();
    }

    /**
     * Streams sample windows through the encoder and forwards each item to the supplied consumer without closing the
     * source.
     *
     * @param source     windowed waveform sample source owned by the caller
     * @param parameters validated waveform codec parameters
     * @param itemSink   consumer of each encoded item payload in stream order
     * @return number of encoded item payloads delivered
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public static int encode(WaveformReader source, T261Parameters parameters, ConsumerX<byte[]> itemSink) {
        if (source.channels() != parameters.channels()) {
            throw new IllegalArgumentException(
                    "Source has " + source.channels() + " channels, parameters say " + parameters.channels());
        }
        int items = 0;
        try (T261WaveformWriter writer = new T261WaveformWriter(parameters)) {
            int window = Math.max(1, source.preferredWindow());
            long length = source.length();
            for (long start = 0; start < length; start += window) {
                Mat chunk = source.read(start, (int) Math.min(window, length - start));
                try {
                    writer.write(chunk);
                } finally {
                    chunk.release();
                }
                byte[] item;
                while ((item = writer.nextItem()) != null) {
                    itemSink.accept(item);
                    items++;
                }
            }
            itemSink.accept(writer.finish());
            items++;
        }
        return items;
    }

    /**
     * Rejects operations after final stream bytes have already been requested.
     *
     * @throws IllegalStateException if the codec state cannot perform the requested operation
     */
    private void checkNotFinished() {
        if (finished) {
            throw new IllegalStateException("The stream is finished");
        }
    }

    /**
     * Copies encoded packet bytes out of a native matrix without releasing that matrix.
     *
     * @param packets destination matrix that receives encoded item bytes
     * @return encoded packet bytes owned by the caller
     */
    private static byte[] toBytes(Mat packets) {
        byte[] bytes = new byte[(int) packets.total()];
        packets.get(0, 0, bytes);
        return bytes;
    }

}
