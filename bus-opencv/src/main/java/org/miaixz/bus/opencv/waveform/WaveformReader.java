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

import org.miaixz.bus.opencv.core.Mat;

/**
 * Windowed access to the samples of a DICOM waveform multiplex group.
 *
 * @author Kimi Liu
 */
public interface WaveformReader extends AutoCloseable {

    int channels();

    double samplingFrequency();

    long length();

    int type();

    int preferredWindow();

    Mat read(long start, int count);

    default double[] readChannel(long start, int count, int channel) {
        if (channel < 0 || channel >= channels()) {
            throw new IllegalArgumentException("Channel out of range: " + channel);
        }
        Mat window = read(start, count);
        try {
            double[] values = new double[window.rows()];
            Mat column = window.col(channel);
            try {
                Mat asDouble = new Mat();
                try {
                    column.convertTo(asDouble, org.miaixz.bus.opencv.core.CvType.CV_64F);
                    asDouble.get(0, 0, values);
                } finally {
                    asDouble.release();
                }
            } finally {
                column.release();
            }
            return values;
        } finally {
            window.release();
        }
    }

    @Override
    void close();

}
