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

import org.miaixz.bus.opencv.core.CvType;

/**
 * Integer sample representations and their corresponding OpenCV matrix depths.
 * <p>
 * The enum names are also DICOM Waveform Sample Interpretation defined terms. OpenCV has no unsigned 32-bit integer
 * depth, so {@link #UL} retains its raw bits in {@link CvType#CV_32S}; numerical consumers must explicitly reinterpret
 * those bits when an unsigned value is required.
 *
 * @author Kimi Liu
 */
public enum WaveformSampleInterpretation {

    /**
     * Signed 8-bit integer samples.
     */
    SB(8, true, CvType.CV_8S),

    /**
     * Unsigned 8-bit integer samples.
     */
    UB(8, false, CvType.CV_8U),

    /**
     * Signed 16-bit integer samples.
     */
    SS(16, true, CvType.CV_16S),

    /**
     * Unsigned 16-bit integer samples.
     */
    US(16, false, CvType.CV_16U),

    /**
     * Signed 32-bit integer samples.
     */
    SL(32, true, CvType.CV_32S),

    /**
     * Unsigned 32-bit integer samples retained as raw bits in a signed 32-bit matrix.
     */
    UL(32, false, CvType.CV_32S);

    /**
     * Number of allocated bits in one channel's sample value.
     */
    private final int bitsAllocated;
    /**
     * Whether sample values use a signed integer representation.
     */
    private final boolean signed;
    /**
     * Single-channel OpenCV type used to retain the sample bits.
     */
    private final int cvType;

    /**
     * Defines an integer sample layout and its matrix representation.
     *
     * @param bitsAllocated allocated bits per channel sample
     * @param signed        whether the encoded integer representation is signed
     * @param cvType        single-channel OpenCV type that retains the encoded sample bits
     */
    WaveformSampleInterpretation(int bitsAllocated, boolean signed, int cvType) {
        this.bitsAllocated = bitsAllocated;
        this.signed = signed;
        this.cvType = cvType;
    }

    /**
     * Returns the storage width of one channel sample.
     *
     * @return allocated bits per sample: 8, 16 or 32
     */
    public int bitsAllocated() {
        return bitsAllocated;
    }

    /**
     * Indicates whether encoded sample values are signed integers.
     *
     * @return true for signed representations; false for unsigned representations
     */
    public boolean isSigned() {
        return signed;
    }

    /**
     * Returns the matrix element type used to retain this representation.
     *
     * @return the single-channel OpenCV type; both 32-bit representations use {@code CV_32S}
     */
    public int cvType() {
        return cvType;
    }

    /**
     * Returns the storage width of one channel sample in bytes.
     *
     * @return allocated bytes per sample: 1, 2 or 4
     */
    public int bytesPerSample() {
        return bitsAllocated / 8;
    }

    /**
     * Resolves a supported DICOM defined term after trimming surrounding whitespace and converting to upper case with
     * the root locale.
     *
     * @param definedTerm one of {@code SB}, {@code UB}, {@code SS}, {@code US}, {@code SL} or {@code UL}
     * @return the corresponding integer sample representation
     * @throws IllegalArgumentException if the term is null or does not identify a supported representation
     */
    public static WaveformSampleInterpretation fromDicom(String definedTerm) {
        if (definedTerm == null) {
            throw new IllegalArgumentException("Waveform Sample Interpretation is required");
        }
        String term = definedTerm.trim().toUpperCase(java.util.Locale.ROOT);
        for (WaveformSampleInterpretation value : values()) {
            if (value.name().equals(term)) {
                return value;
            }
        }
        throw new IllegalArgumentException("Unsupported Waveform Sample Interpretation: " + definedTerm);
    }

}
