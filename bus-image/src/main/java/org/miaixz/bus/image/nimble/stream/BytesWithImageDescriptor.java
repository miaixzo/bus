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
package org.miaixz.bus.image.nimble.stream;

import java.io.IOException;
import java.nio.ByteBuffer;

import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.VR;

/**
 * Provides encoded frame bytes together with transfer-syntax, pixel-type and palette metadata.
 *
 * @author Kimi Liu
 */
public interface BytesWithImageDescriptor extends ImageReaderDescriptor {

    /**
     * Gets the bytes.
     *
     * @param frame the frame.
     * @return the bytes.
     * @throws IOException if the operation cannot be completed.
     */
    ByteBuffer getBytes(int frame) throws IOException;

    /**
     * Gets the transfer syntax.
     *
     * @return the transfer syntax.
     */
    String getTransferSyntax();

    /**
     * Determines whether the pixel data uses big-endian byte ordering.
     *
     * @return true if the condition is met; otherwise false.
     */
    default boolean isBigEndian() {
        return false;
    }

    /**
     * Determines whether the pixel data contains floating-point values.
     *
     * @return true if the condition is met; otherwise false.
     */
    default boolean isFloatPixelData() {
        return false;
    }

    /**
     * Gets the pixel data vr.
     *
     * @return the pixel data vr.
     */
    VR getPixelDataVR();

    /**
     * Gets the palette color lookup table.
     *
     * @return the palette color lookup table.
     */
    Attributes getPaletteColorLookupTable();

}
