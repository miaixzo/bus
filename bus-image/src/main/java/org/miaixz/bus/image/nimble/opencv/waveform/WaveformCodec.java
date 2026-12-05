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
 * DICOM waveform codec parameters and one-shot bindings to the shared OpenCV library.
 *
 * @author Kimi Liu
 */
public final class WaveformCodec {

    /**
     * Native parameter index for the number of waveform channels.
     */
    public static final int DICOM_WF_PARAM_CHANNELS = 0;
    /**
     * Native parameter index for the sample container width.
     */
    public static final int DICOM_WF_PARAM_BITS_ALLOCATED = 1;
    /**
     * Native parameter index for the significant sample width.
     */
    public static final int DICOM_WF_PARAM_BITS_STORED = 2;
    /**
     * Native parameter index for the integer sampling frequency in hertz.
     */
    public static final int DICOM_WF_PARAM_SAMPLING_FREQUENCY = 3;
    /**
     * Native parameter index for enabling exact sample preservation.
     */
    public static final int DICOM_WF_PARAM_LOSSLESS = 4;
    /**
     * Native parameter index for the quantization step scaled by one thousand.
     */
    public static final int DICOM_WF_PARAM_STEP_SIZE = 5;
    /**
     * Native parameter index for the signal prediction preset.
     */
    public static final int DICOM_WF_PARAM_SIGNAL_TYPE = 6;
    /**
     * Native parameter index for the first sample row to decode.
     */
    public static final int DICOM_WF_PARAM_START_SAMPLE = 7;
    /**
     * Native parameter index for the number of sample rows to decode.
     */
    public static final int DICOM_WF_PARAM_NUM_SAMPLES = 8;
    /**
     * Native parameter index for the waveform profile level.
     */
    public static final int DICOM_WF_PARAM_PROFILE_LEVEL = 9;
    /**
     * Native parameter index for the frame sequence length in sample rows.
     */
    public static final int DICOM_WF_PARAM_INTRA_PERIOD = 10;

    /**
     * Prevents construction of the native waveform binding utility.
     */
    private WaveformCodec() {
        // No initialization required.
    }

    /**
     * Decodes an encoded waveform buffer into a caller-owned sample matrix.
     *
     * @param buffer     encoded T.261 stream matrix
     * @param parameters validated waveform codec parameters
     * @return decoded sample matrix that the caller must release
     */
    public static Mat dicomWaveformRead(Mat buffer, MatOfInt parameters) {
        Objects.requireNonNull(buffer);
        Objects.requireNonNull(parameters);
        return new Mat(dicomWaveformRead_0(buffer.nativeObj, parameters.nativeObj));
    }

    /**
     * Encodes interleaved sample rows into a caller-owned packet matrix.
     *
     * @param samples    sample rows or a destination matrix, as required by the operation
     * @param parameters validated waveform codec parameters
     * @return encoded packet matrix that the caller must release
     */
    public static Mat dicomWaveformWrite(Mat samples, MatOfInt parameters) {
        Objects.requireNonNull(samples);
        Objects.requireNonNull(parameters);
        return new Mat(dicomWaveformWrite_0(samples.nativeObj, parameters.nativeObj));
    }

    /**
     * Decodes an encoded waveform buffer into a caller-owned sample matrix.
     *
     * @param buffer     encoded T.261 stream matrix
     * @param parameters validated waveform codec parameters
     * @return native address of the caller-owned output matrix
     */
    private static native long dicomWaveformRead_0(long buffer, long parameters);

    /**
     * Encodes interleaved sample rows into a caller-owned packet matrix.
     *
     * @param samples    sample rows or a destination matrix, as required by the operation
     * @param parameters validated waveform codec parameters
     * @return native address of the caller-owned output matrix
     */
    private static native long dicomWaveformWrite_0(long samples, long parameters);

}
