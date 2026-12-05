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
 * Windowed, sample-major access to multichannel waveform data.
 * <p>
 * Each returned matrix contains one row per sampling instant and one column per waveform channel. Its elements are
 * single-channel scalar values of the depth reported by {@link #type()}; waveform channels are represented by matrix
 * columns, not by the OpenCV channel count. Callers must release matrices returned by {@link #read(long, int)}. Closing
 * the reader releases its source resources, not matrices already returned to a caller.
 *
 * @author Kimi Liu
 */
public interface WaveformReader extends AutoCloseable {

    /**
     * Returns the number of interleaved waveform channels.
     *
     * @return the number of columns in a sample window
     */
    int channels();

    /**
     * Returns the sampling frequency shared by the channels.
     *
     * @return sampling instants per second, or zero when the frequency is unknown
     */
    double samplingFrequency();

    /**
     * Returns the number of sampling instants available per channel.
     *
     * @return recording length in multichannel sample frames, not individual scalar values
     */
    long length();

    /**
     * Returns the OpenCV element type used for sample matrices.
     *
     * @return a single-channel OpenCV type encoding the sample depth
     */
    int type();

    /**
     * Returns the preferred number of sample frames to read in one request.
     *
     * @return a window size suitable for the implementation's buffering or frame layout
     */
    int preferredWindow();

    /**
     * Reads a window beginning at the supplied sample-frame index. A request extending beyond the recording may return
     * fewer rows than requested.
     *
     * @param start zero-based index of the first sampling instant
     * @param count positive number of sample frames requested
     * @return a sample matrix whose native storage must be released by the caller
     * @throws IllegalArgumentException if the requested start or count is outside the implementation's valid range
     * @throws IllegalStateException    if the implementation rejects reads after closing
     */
    Mat read(long start, int count);

    /**
     * Reads one channel as double-precision values and releases all temporary matrices. Conversion follows the matrix's
     * OpenCV depth; unsigned 32-bit samples stored as signed integers are not reinterpreted as unsigned.
     *
     * @param start   zero-based index of the first sampling instant
     * @param count   positive number of sample frames requested
     * @param channel zero-based waveform channel index
     * @return one value per row of the window returned by {@link #read(long, int)}
     * @throws IllegalArgumentException if the channel is out of range or the underlying reader rejects the window
     * @throws IllegalStateException    if the underlying reader rejects reads after closing
     */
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

    /**
     * Releases resources owned by the reader. Previously returned matrices remain the caller's responsibility.
     */
    @Override
    void close();

}
