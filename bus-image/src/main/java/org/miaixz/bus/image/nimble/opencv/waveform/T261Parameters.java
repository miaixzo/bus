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

import org.miaixz.bus.opencv.core.MatOfInt;

/**
 * Validated parameters for the native T.261 waveform encoder.
 *
 * @param channels          number of interleaved channels in each sample row
 * @param bitsAllocated     sample container width in bits: 8, 16 or 32
 * @param bitsStored        significant sample width in bits; zero selects the codec default where supported
 * @param samplingFrequency sampling frequency in hertz, or zero when unspecified
 * @param lossless          whether the encoder must preserve every sample exactly
 * @param stepSize          lossy quantization step; values above 1.0 enable lossy coding
 * @param signalType        signal prediction preset for the waveform encoder
 * @param intraPeriod       sample rows per frame sequence, or zero for the codec default
 * @param profileLevel      T.261 profile level from 0 through 11
 * @author Kimi Liu
 */
public record T261Parameters(int channels, int bitsAllocated, int bitsStored, double samplingFrequency,
        boolean lossless, double stepSize, SignalType signalType, int intraPeriod, int profileLevel) {

    /**
     * Signal prediction presets supported by the T.261 waveform encoder.
     *
     * @author Kimi Liu
     */
    public enum SignalType {

        /**
         * Electrocardiographic signal prediction preset.
         */
        ECG(0),

        /**
         * Electroencephalographic signal prediction preset.
         */
        EEG(1),

        /**
         * Electromyographic signal prediction preset.
         */
        EMG(2);

        /**
         * Numeric signal prediction preset passed to the native codec.
         */
        private final int code;

        /**
         * Associates a signal prediction preset with its native parameter code.
         *
         * @param code numeric signal prediction preset understood by the native codec
         */
        SignalType(int code) {
            this.code = code;
        }

        /**
         * Returns the signal prediction identifier understood by the native codec.
         *
         * @return numeric signal prediction code
         */
        public int code() {
            return code;
        }

    }

    /**
     * Validates encoder limits and supplies the ECG preset when no signal type is specified.
     *
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public T261Parameters {
        if (channels <= 0 || channels > 1024) {
            throw new IllegalArgumentException("Channels must be 1..1024: " + channels);
        }
        if (bitsAllocated != 8 && bitsAllocated != 16 && bitsAllocated != 32) {
            throw new IllegalArgumentException("Bits allocated must be 8, 16 or 32: " + bitsAllocated);
        }
        if (bitsStored < 0 || bitsStored > 24 || bitsStored > bitsAllocated) {
            throw new IllegalArgumentException("Bits stored must be 1..24 and <= bits allocated");
        }
        if (!Double.isFinite(samplingFrequency) || samplingFrequency < 0 || samplingFrequency > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid sampling frequency");
        }
        if (!Double.isFinite(stepSize) || stepSize < 0 || stepSize > Integer.MAX_VALUE / 1000.0
                || !lossless && stepSize <= 1.0) {
            throw new IllegalArgumentException(
                    "Lossy step size must be finite, above 1.0 and fit the native parameter range");
        }
        if (intraPeriod < 0 || profileLevel < 0 || profileLevel > 11) {
            throw new IllegalArgumentException("Invalid intra period or profile level");
        }
        if (signalType == null) {
            signalType = SignalType.ECG;
        }
    }

    /**
     * Creates validated lossless waveform encoder settings using the default signal preset.
     *
     * @param channels          number of interleaved channels in each sample row
     * @param bitsAllocated     sample container width in bits: 8, 16 or 32
     * @param bitsStored        significant sample width in bits; zero selects the codec default where supported
     * @param samplingFrequency sampling frequency in hertz, or zero when unspecified
     * @return lossless encoder parameters
     */
    public static T261Parameters lossless(int channels, int bitsAllocated, int bitsStored, double samplingFrequency) {
        return new T261Parameters(channels, bitsAllocated, bitsStored, samplingFrequency, true, 0, SignalType.ECG, 0,
                0);
    }

    /**
     * Creates validated lossy waveform encoder settings using the requested quantization step.
     *
     * @param channels          number of interleaved channels in each sample row
     * @param bitsAllocated     sample container width in bits: 8, 16 or 32
     * @param bitsStored        significant sample width in bits; zero selects the codec default where supported
     * @param samplingFrequency sampling frequency in hertz, or zero when unspecified
     * @param stepSize          lossy quantization step; values above 1.0 enable lossy coding
     * @return lossy encoder parameters
     */
    public static T261Parameters lossy(
            int channels,
            int bitsAllocated,
            int bitsStored,
            double samplingFrequency,
            double stepSize) {
        return new T261Parameters(channels, bitsAllocated, bitsStored, samplingFrequency, false, stepSize,
                SignalType.ECG, 0, 0);
    }

    /**
     * Returns an immutable copy using a different signal prediction preset.
     *
     * @param type replacement signal prediction preset
     * @return parameters with the replacement signal preset
     */
    public T261Parameters withSignalType(SignalType type) {
        return new T261Parameters(channels, bitsAllocated, bitsStored, samplingFrequency, lossless, stepSize, type,
                intraPeriod, profileLevel);
    }

    /**
     * Returns an immutable copy with the requested frame sequence length.
     *
     * @param samples sample rows per frame sequence, or zero for the codec default
     * @return parameters with the replacement intra period
     */
    public T261Parameters withIntraPeriod(int samples) {
        return new T261Parameters(channels, bitsAllocated, bitsStored, samplingFrequency, lossless, stepSize,
                signalType, samples, profileLevel);
    }

    /**
     * Allocates native integer parameters, scaling the quantization step and applying codec defaults.
     *
     * @return parameter matrix that the caller must release
     */
    public MatOfInt toMatOfInt() {
        int[] values = new int[WaveformCodec.DICOM_WF_PARAM_INTRA_PERIOD + 1];
        values[WaveformCodec.DICOM_WF_PARAM_CHANNELS] = channels;
        values[WaveformCodec.DICOM_WF_PARAM_BITS_ALLOCATED] = bitsAllocated;
        values[WaveformCodec.DICOM_WF_PARAM_BITS_STORED] = bitsStored == 0 ? Math.min(bitsAllocated, 24) : bitsStored;
        values[WaveformCodec.DICOM_WF_PARAM_SAMPLING_FREQUENCY] = (int) Math.floor(samplingFrequency);
        values[WaveformCodec.DICOM_WF_PARAM_LOSSLESS] = lossless ? 1 : 0;
        values[WaveformCodec.DICOM_WF_PARAM_STEP_SIZE] = lossless ? 0 : (int) Math.round(stepSize * 1000);
        values[WaveformCodec.DICOM_WF_PARAM_SIGNAL_TYPE] = signalType.code();
        values[WaveformCodec.DICOM_WF_PARAM_PROFILE_LEVEL] = profileLevel;
        values[WaveformCodec.DICOM_WF_PARAM_INTRA_PERIOD] = intraPeriod;
        return new MatOfInt(values);
    }

}
