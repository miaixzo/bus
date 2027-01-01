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

import java.nio.file.Path;
import java.util.Objects;

import org.miaixz.bus.image.nimble.opencv.ImageIOHandler;
import org.miaixz.bus.opencv.core.CvType;
import org.miaixz.bus.opencv.core.Mat;
import org.miaixz.bus.opencv.core.MatOfDouble;
import org.miaixz.bus.opencv.waveform.WaveformReader;

/**
 * Reads indexed sample windows from a T.261 waveform stream.
 *
 * @author Kimi Liu
 */
public final class T261WaveformReader implements WaveformReader {

    /**
     * Native decoder owned by this windowed reader.
     */
    private final DicomWaveformReader reader;
    /**
     * Sampling frequency in hertz, with the dataset value used when the stream omits it.
     */
    private final double samplingFrequency;
    /**
     * Preferred number of sample rows to read per bounded-memory operation.
     */
    private final int preferredWindow;
    /**
     * Whether the native waveform reader has been closed.
     */
    private boolean closed;

    /**
     * Owns an open native decoder and derives its frequency and preferred sample window.
     *
     * @param reader                    open native waveform decoder owned by this wrapper
     * @param samplingFrequencyFallback sampling frequency to use when the stream does not provide one
     */
    private T261WaveformReader(DicomWaveformReader reader, double samplingFrequencyFallback) {
        this.reader = reader;
        double fs = reader.samplingFrequency();
        this.samplingFrequency = fs > 0 ? fs : Math.max(0.0, samplingFrequencyFallback);
        int window = 0;
        for (int i = 0; i < reader.numFrameSequences(); i++) {
            window = Math.max(window, reader.frameSequenceLength(i));
        }
        this.preferredWindow = window > 0 ? window : 4096;
    }

    /**
     * Returns the number of interleaved channels in each sample row.
     *
     * @return channel count
     */
    @Override
    public int channels() {
        return reader.channels();
    }

    /**
     * Closes the waveform codec or transcoder and releases resources according to its ownership policy.
     */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            reader.close();
        }
    }

    /**
     * Returns the recording length in sample rows per channel.
     *
     * @return sample rows per channel
     */
    @Override
    public long length() {
        return reader.numSamples();
    }

    /**
     * Returns the suggested number of sample rows per read operation.
     *
     * @return preferred window length in sample rows
     */
    @Override
    public int preferredWindow() {
        return preferredWindow;
    }

    /**
     * Decodes a bounded window of sample rows without transferring ownership of the recording.
     *
     * @param start zero-based first sample row to decode
     * @param count maximum number of sample rows to decode
     * @return the decoded sample window owned by the caller
     * @throws IllegalStateException    if the codec state cannot perform the requested operation
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    @Override
    public Mat read(long start, int count) {
        if (closed) {
            throw new IllegalStateException("Reader is closed");
        }
        long length = reader.numSamples();
        if (start < 0 || start >= length || count <= 0) {
            throw new IllegalArgumentException(
                    "Window [" + start + ", +" + count + ") outside the recording of " + length + " samples");
        }
        Mat window = new Mat();
        if (!reader.read(start, count, window)) {
            window.release();
            throw new IllegalStateException("T.261 decoding failed at sample " + start);
        }
        return window;
    }

    /**
     * Returns the waveform sampling frequency in hertz.
     *
     * @return samples per second, or zero when unavailable
     */
    @Override
    public double samplingFrequency() {
        return samplingFrequency;
    }

    /**
     * Returns the OpenCV matrix type used for decoded sample windows.
     *
     * @return single-channel signed integer OpenCV type
     */
    @Override
    public int type() {
        return reader.bitDepth() <= 16 ? CvType.CV_16S : CvType.CV_32S;
    }

    /**
     * Returns the significant width of decoded waveform samples.
     *
     * @return stored sample width in bits
     */
    public int bitDepth() {
        return reader.bitDepth();
    }

    /**
     * Returns the number of sample rows in a frame sequence.
     *
     * @param index zero-based frame sequence index
     * @return sample rows in the frame sequence
     */
    public int frameSequenceLength(int index) {
        return reader.frameSequenceLength(index);
    }

    /**
     * Returns the number of indexed frame sequences available for random access.
     *
     * @return frame sequence count
     */
    public int frameSequences() {
        return reader.numFrameSequences();
    }

    /**
     * Returns the first sample row of an indexed frame sequence.
     *
     * @param index zero-based frame sequence index
     * @return zero-based first sample row
     */
    public long frameSequenceStart(int index) {
        return reader.frameSequenceStart(index);
    }

    /**
     * Opens encoded file payloads by offset and length, releasing temporary native index matrices.
     *
     * @param file              local file containing encoded waveform payloads
     * @param itemPositions     absolute byte offsets of encoded payloads, excluding item headers
     * @param itemLengths       payload byte lengths in the same order as their offsets
     * @param samplingFrequency sampling frequency in hertz, or zero when unspecified
     * @return a windowed reader that the caller must close
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public static T261WaveformReader ofFile(
            Path file,
            long[] itemPositions,
            long[] itemLengths,
            double samplingFrequency) {
        if (itemPositions.length != itemLengths.length || itemPositions.length == 0) {
            throw new IllegalArgumentException("Item positions and lengths must be non-empty and equal in size");
        }
        double[] positions = new double[itemPositions.length];
        double[] lengths = new double[itemLengths.length];
        for (int i = 0; i < positions.length; i++) {
            positions[i] = itemPositions[i];
            lengths[i] = itemLengths[i];
        }
        MatOfDouble positionsMat = new MatOfDouble(positions);
        MatOfDouble lengthsMat = new MatOfDouble(lengths);
        try {
            DicomWaveformReader reader = new DicomWaveformReader();
            if (!reader.openFile(ImageIOHandler.toNativePath(file), positionsMat, lengthsMat)) {
                throw new IllegalArgumentException("Not a decodable T.261 waveform stream: " + file);
            }
            return new T261WaveformReader(reader, samplingFrequency);
        } finally {
            positionsMat.release();
            lengthsMat.release();
        }
    }

    /**
     * Opens a T.261 stream from memory and releases the temporary native byte matrix.
     *
     * @param stream            complete encoded T.261 stream bytes
     * @param samplingFrequency sampling frequency in hertz, or zero when unspecified
     * @return a windowed reader that the caller must close
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public static T261WaveformReader ofMemory(byte[] stream, double samplingFrequency) {
        Objects.requireNonNull(stream);
        Mat buf = new Mat(1, stream.length, CvType.CV_8U);
        try {
            buf.put(0, 0, stream);
            DicomWaveformReader reader = new DicomWaveformReader();
            if (!reader.open(buf)) {
                throw new IllegalArgumentException("Not a decodable T.261 waveform stream");
            }
            return new T261WaveformReader(reader, samplingFrequency);
        } finally {
            buf.release();
        }
    }

}
