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
import org.miaixz.bus.opencv.core.MatOfInt;

/**
 * Native T.261 waveform binding using the shared OpenCV matrix runtime.
 *
 * @author Kimi Liu
 */
public class DicomWaveformWriter {

    /**
     * Native codec handle whose cleanup is registered with the shared matrix cleaner.
     */
    protected final long nativeObj;

    /**
     * Wraps a native encoder handle and registers its eventual cleanup.
     *
     * @param addr nonzero native codec instance handle to wrap and clean up
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    protected DicomWaveformWriter(long addr) {
        if (addr == 0)
            throw new IllegalArgumentException("Null native waveform writer handle");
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
    public static DicomWaveformWriter __fromPtr__(long addr) {
        return new DicomWaveformWriter(addr);
    }

    /**
     * Allocates a native T.261 waveform encoder.
     */
    public DicomWaveformWriter() {
        this(DicomWaveformWriter_0());
    }

    /**
     * Configures the native encoder from an integer parameter matrix.
     *
     * @param waveformParams integer matrix of waveform encoder settings
     * @return true when the encoder accepts the supplied parameters
     */
    public boolean open(MatOfInt waveformParams) {
        Mat waveformParams_mat = Objects.requireNonNull(waveformParams);
        return open_0(nativeObj, waveformParams_mat.nativeObj);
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
     * Returns the number of sample rows in a frame sequence.
     *
     * @return sample rows in the frame sequence
     */
    public int frameSequenceLength() {
        return frameSequenceLength_0(nativeObj);
    }

    /**
     * Returns the total number of sample rows accepted by the encoder.
     *
     * @return sample rows accepted per channel
     */
    public long samplesWritten() {
        return samplesWritten_0(nativeObj);
    }

    /**
     * Returns the number of sample rows still buffered by the encoder.
     *
     * @return buffered sample rows per channel
     */
    public long samplesPending() {
        return samplesPending_0(nativeObj);
    }

    /**
     * Submits interleaved sample rows to the native encoder.
     *
     * @param samples interleaved signed sample rows to encode
     * @return true when the native encoder accepts the samples
     */
    public boolean write(Mat samples) {
        return write_0(nativeObj, Objects.requireNonNull(samples).nativeObj);
    }

    /**
     * Copies the next complete encoded item into the supplied packet matrix.
     *
     * @param packets destination matrix that receives encoded item bytes
     * @return true when a complete encoded item is available
     */
    public boolean nextItem(Mat packets) {
        return nextItem_0(nativeObj, Objects.requireNonNull(packets).nativeObj);
    }

    /**
     * Flushes the encoder's remaining sample rows into a final packet matrix.
     *
     * @param packets destination matrix that receives encoded item bytes
     * @return true when final encoded bytes are available
     */
    public boolean finish(Mat packets) {
        return finish_0(nativeObj, Objects.requireNonNull(packets).nativeObj);
    }

    /**
     * Allocates a native waveform codec instance.
     *
     * @return nonzero native codec handle
     */
    private static native long DicomWaveformWriter_0();

    /**
     * Configures the native encoder from an integer parameter matrix.
     *
     * @param nativeObj                    native codec instance handle
     * @param waveformParams_mat_nativeObj native integer matrix handle containing encoder settings
     * @return true when the encoder accepts the supplied parameters
     */
    private static native boolean open_0(long nativeObj, long waveformParams_mat_nativeObj);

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
     * Returns the number of sample rows in a frame sequence.
     *
     * @param nativeObj native codec instance handle
     * @return sample rows in the frame sequence
     */
    private static native int frameSequenceLength_0(long nativeObj);

    /**
     * Returns the total number of sample rows accepted by the encoder.
     *
     * @param nativeObj native codec instance handle
     * @return sample rows accepted per channel
     */
    private static native long samplesWritten_0(long nativeObj);

    /**
     * Returns the number of sample rows still buffered by the encoder.
     *
     * @param nativeObj native codec instance handle
     * @return buffered sample rows per channel
     */
    private static native long samplesPending_0(long nativeObj);

    /**
     * Submits interleaved sample rows to the native encoder.
     *
     * @param nativeObj         native codec instance handle
     * @param samples_nativeObj native matrix handle for interleaved sample rows
     * @return true when the native encoder accepts the samples
     */
    private static native boolean write_0(long nativeObj, long samples_nativeObj);

    /**
     * Copies the next complete encoded item into the supplied packet matrix.
     *
     * @param nativeObj         native codec instance handle
     * @param packets_nativeObj native matrix handle receiving encoded item bytes
     * @return true when a complete encoded item is available
     */
    private static native boolean nextItem_0(long nativeObj, long packets_nativeObj);

    /**
     * Flushes the encoder's remaining sample rows into a final packet matrix.
     *
     * @param nativeObj         native codec instance handle
     * @param packets_nativeObj native matrix handle receiving encoded item bytes
     * @return true when final encoded bytes are available
     */
    private static native boolean finish_0(long nativeObj, long packets_nativeObj);

    /**
     * Deletes the native waveform codec instance retained by the cleanup action.
     *
     * @param nativeObj native codec instance handle
     */
    private static native void delete(long nativeObj);

}
