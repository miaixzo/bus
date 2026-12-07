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
package org.miaixz.bus.image.galaxy.data;

import java.io.IOException;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.image.galaxy.io.ImageEncodingOptions;
import org.miaixz.bus.image.galaxy.io.ImageOutputStream;

/**
 * A DICOM value that can report its encoded length, produce bytes and write itself using a specified VR.
 *
 * @author Kimi Liu
 */
public interface Value {

    /**
     * The null value.
     */
    Value NULL = new Value() {

        /**
         * Returns whether this value has no content.
         *
         * @return {@code true} if the value has no content
         */
        @Override
        public boolean isEmpty() {
            return true;
        }

        /**
         * Returns the number of bytes required to encode this value.
         *
         * @param encOpts    the encoding options
         * @param explicitVR whether the value representation is explicit
         * @param vr         the value representation
         * @return the encoded length in bytes
         */
        @Override
        public int getEncodedLength(ImageEncodingOptions encOpts, boolean explicitVR, VR vr) {
            return vr == VR.SQ && encOpts.undefEmptySequenceLength ? -1 : 0;
        }

        /**
         * Writes this value to the output stream.
         *
         * @param dos the output stream
         * @param vr  the value representation
         */
        @Override
        public void writeTo(ImageOutputStream dos, VR vr) {
        }

        /**
         * Calculates the number of bytes required to encode this value.
         *
         * @param encOpts    the encoding options
         * @param explicitVR whether the value representation is explicit
         * @param vr         the value representation
         * @return the calculated length in bytes
         */
        @Override
        public int calcLength(ImageEncodingOptions encOpts, boolean explicitVR, VR vr) {
            return vr == VR.SQ && encOpts.undefEmptySequenceLength ? 8 : 0;
        }

        /**
         * Returns a string representation of this value.
         *
         * @return a string representation of this value
         */
        @Override
        public String toString() {
            return Normal.EMPTY;
        }

        /**
         * Returns the encoded form of this value.
         *
         * @param vr        the value representation
         * @param bigEndian whether the bytes are big-endian
         * @return the encoded bytes
         */
        @Override
        public byte[] toBytes(VR vr, boolean bigEndian) {
            return new byte[] {};
        }

    };

    /**
     * Determines whether empty.
     *
     * @return true if the condition is met; otherwise false.
     */
    boolean isEmpty();

    /**
     * Converts this value to bytes.
     *
     * @param vr        the vr.
     * @param bigEndian the big endian.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    byte[] toBytes(VR vr, boolean bigEndian) throws IOException;

    /**
     * Writes the to.
     *
     * @param out the out.
     * @param vr  the vr.
     * @throws IOException if the operation cannot be completed.
     */
    void writeTo(ImageOutputStream out, VR vr) throws IOException;

    /**
     * Executes the calc length operation.
     *
     * @param encOpts    the enc opts.
     * @param explicitVR the explicit vr.
     * @param vr         the vr.
     * @return the operation result.
     */
    int calcLength(ImageEncodingOptions encOpts, boolean explicitVR, VR vr);

    /**
     * Gets the encoded length.
     *
     * @param encOpts    the enc opts.
     * @param explicitVR the explicit vr.
     * @param vr         the vr.
     * @return the encoded length.
     */
    int getEncodedLength(ImageEncodingOptions encOpts, boolean explicitVR, VR vr);

}
