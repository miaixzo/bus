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
 * DICOM sample representations and their corresponding OpenCV types.
 *
 * @author Kimi Liu
 */
public enum WaveformSampleInterpretation {

    SB(8, true, CvType.CV_8S),

    UB(8, false, CvType.CV_8U),

    SS(16, true, CvType.CV_16S),

    US(16, false, CvType.CV_16U),

    SL(32, true, CvType.CV_32S),

    UL(32, false, CvType.CV_32S);

    private final int bitsAllocated;
    private final boolean signed;
    private final int cvType;

    WaveformSampleInterpretation(int bitsAllocated, boolean signed, int cvType) {
        this.bitsAllocated = bitsAllocated;
        this.signed = signed;
        this.cvType = cvType;
    }

    public int bitsAllocated() {
        return bitsAllocated;
    }

    public boolean isSigned() {
        return signed;
    }

    public int cvType() {
        return cvType;
    }

    public int bytesPerSample() {
        return bitsAllocated / 8;
    }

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
