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

import org.miaixz.bus.opencv.core.Mat;
import org.miaixz.bus.opencv.core.MatOfDouble;

/**
 * Native T.261 waveform binding using the shared OpenCV matrix runtime.
 *
 * @author Kimi Liu
 */
public class DicomWaveformReader {

    /**
     * Native codec handle whose cleanup is registered with the shared matrix cleaner.
     */
    protected final long nativeObj;

    /**
     * Wraps a native decoder handle and registers its eventual cleanup.
     *
     * @param addr nonzero native codec instance handle to wrap and clean up
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    protected DicomWaveformReader(long addr) {
        if (addr == 0)
            throw new IllegalArgumentException("Null native waveform reader handle");
        nativeObj = addr;
        long nativeObjCopy = nativeObj;
        org.miaixz.bus.opencv.core.CleanableMat.cleaner.register(this, () -> delete(nativeObjCopy));
    }

    /**
     * Returns the native codec handle without transferring ownership.
     *
     * @return the wrapped native codec handle
     */
    public long getNativeObjAddr() {
        return nativeObj;
    }

    /**
     * Wraps an existing nonzero native codec handle and arranges its cleanup.
     *
     * @param addr nonzero native codec instance handle to wrap and clean up
     * @return a wrapper owning the native handle
     */
    public static DicomWaveformReader __fromPtr__(long addr) {
        return new DicomWaveformReader(addr);
    }

    /**
     * Allocates a native T.261 waveform decoder.
     */
    public DicomWaveformReader() {
        this(DicomWaveformReader_0());
    }

    /**
     * Opens a T.261 waveform stream stored in a native byte matrix.
     *
     * @param buf encoded T.261 stream bytes stored in a matrix
     * @return true when the stream can be decoded
     */
    public boolean open(Mat buf) {
        return open_0(nativeObj, Objects.requireNonNull(buf).nativeObj);
    }

    /**
     * Opens T.261 payloads from indexed regions of a local file.
     *
     * @param filename    local file containing the encoded waveform item payloads
     * @param segposition matrix of absolute byte offsets of encoded payloads in the file
     * @param seglength   matrix of payload lengths in bytes
     * @return true when the indexed stream can be decoded
     */
    public boolean openFile(String filename, MatOfDouble segposition, MatOfDouble seglength) {
        Mat segposition_mat = Objects.requireNonNull(segposition);
        Mat seglength_mat = Objects.requireNonNull(seglength);
        return openFile_0(
                nativeObj,
                Objects.requireNonNull(filename),
                segposition_mat.nativeObj,
                seglength_mat.nativeObj);
    }

    /**
     * Reports whether the native waveform codec is open.
     *
     * @return true when the native codec has an open stream
     */
    public boolean isOpened() {
        return isOpened_0(nativeObj);
    }

    /**
     * Closes the waveform codec or transcoder and releases resources according to its ownership policy.
     */
    public void close() {
        close_0(nativeObj);
    }

    /**
     * Returns the number of interleaved channels in each sample row.
     *
     * @return channel count
     */
    public int channels() {
        return channels_0(nativeObj);
    }

    /**
     * Returns the significant width of decoded waveform samples.
     *
     * @return stored sample width in bits
     */
    public int bitDepth() {
        return bitDepth_0(nativeObj);
    }

    /**
     * Returns the waveform sampling frequency in hertz.
     *
     * @return samples per second, or zero when unavailable
     */
    public double samplingFrequency() {
        return samplingFrequency_0(nativeObj);
    }

    /**
     * Returns the number of sample rows in the encoded recording.
     *
     * @return sample rows per channel
     */
    public long numSamples() {
        return numSamples_0(nativeObj);
    }

    /**
     * Returns the number of independently indexed frame sequences.
     *
     * @return frame sequence count
     */
    public int numFrameSequences() {
        return numFrameSequences_0(nativeObj);
    }

    /**
     * Returns the first sample row of an indexed frame sequence.
     *
     * @param index zero-based frame sequence index
     * @return zero-based first sample row
     */
    public long frameSequenceStart(int index) {
        return frameSequenceStart_0(nativeObj, index);
    }

    /**
     * Returns the number of sample rows in a frame sequence.
     *
     * @param index zero-based frame sequence index
     * @return sample rows in the frame sequence
     */
    public int frameSequenceLength(int index) {
        return frameSequenceLength_0(nativeObj, index);
    }

    /**
     * Decodes sample rows into a caller-owned output matrix.
     *
     * @param startSample zero-based first sample row to decode
     * @param count       maximum number of sample rows to decode
     * @param samples     caller-owned destination matrix receiving decoded sample rows
     * @return true when the sample window is decoded successfully
     */
    public boolean read(long startSample, int count, Mat samples) {
        return read_0(nativeObj, startSample, count, Objects.requireNonNull(samples).nativeObj);
    }

    /**
     * Allocates a native waveform codec instance.
     *
     * @return nonzero native codec handle
     */
    private static native long DicomWaveformReader_0();

    /**
     * Opens a T.261 waveform stream stored in a native byte matrix.
     *
     * @param nativeObj     native codec instance handle
     * @param buf_nativeObj native matrix handle containing encoded stream bytes
     * @return true when the stream can be decoded
     */
    private static native boolean open_0(long nativeObj, long buf_nativeObj);

    /**
     * Opens T.261 payloads from indexed regions of a local file.
     *
     * @param nativeObj                 native codec instance handle
     * @param filename                  local file containing the encoded waveform item payloads
     * @param segposition_mat_nativeObj native matrix handle containing absolute payload byte offsets
     * @param seglength_mat_nativeObj   native matrix handle containing payload byte lengths
     * @return true when the indexed stream can be decoded
     */
    private static native boolean openFile_0(
            long nativeObj,
            String filename,
            long segposition_mat_nativeObj,
            long seglength_mat_nativeObj);

    /**
     * Reports whether the native waveform codec is open.
     *
     * @param nativeObj native codec instance handle
     * @return true when the native codec has an open stream
     */
    private static native boolean isOpened_0(long nativeObj);

    /**
     * Closes the waveform codec or transcoder and releases resources according to its ownership policy.
     *
     * @param nativeObj native codec instance handle
     */
    private static native void close_0(long nativeObj);

    /**
     * Returns the number of interleaved channels in each sample row.
     *
     * @param nativeObj native codec instance handle
     * @return channel count
     */
    private static native int channels_0(long nativeObj);

    /**
     * Returns the significant width of decoded waveform samples.
     *
     * @param nativeObj native codec instance handle
     * @return stored sample width in bits
     */
    private static native int bitDepth_0(long nativeObj);

    /**
     * Returns the waveform sampling frequency in hertz.
     *
     * @param nativeObj native codec instance handle
     * @return samples per second, or zero when unavailable
     */
    private static native double samplingFrequency_0(long nativeObj);

    /**
     * Returns the number of sample rows in the encoded recording.
     *
     * @param nativeObj native codec instance handle
     * @return sample rows per channel
     */
    private static native long numSamples_0(long nativeObj);

    /**
     * Returns the number of independently indexed frame sequences.
     *
     * @param nativeObj native codec instance handle
     * @return frame sequence count
     */
    private static native int numFrameSequences_0(long nativeObj);

    /**
     * Returns the first sample row of an indexed frame sequence.
     *
     * @param nativeObj native codec instance handle
     * @param index     zero-based frame sequence index
     * @return zero-based first sample row
     */
    private static native long frameSequenceStart_0(long nativeObj, int index);

    /**
     * Returns the number of sample rows in a frame sequence.
     *
     * @param nativeObj native codec instance handle
     * @param index     zero-based frame sequence index
     * @return sample rows in the frame sequence
     */
    private static native int frameSequenceLength_0(long nativeObj, int index);

    /**
     * Decodes sample rows into a caller-owned output matrix.
     *
     * @param nativeObj         native codec instance handle
     * @param startSample       zero-based first sample row to decode
     * @param count             maximum number of sample rows to decode
     * @param samples_nativeObj native matrix handle for interleaved sample rows
     * @return true when the sample window is decoded successfully
     */
    private static native boolean read_0(long nativeObj, long startSample, int count, long samples_nativeObj);

    /**
     * Deletes the native waveform codec instance retained by the cleanup action.
     *
     * @param nativeObj native codec instance handle
     */
    private static native void delete(long nativeObj);

}
