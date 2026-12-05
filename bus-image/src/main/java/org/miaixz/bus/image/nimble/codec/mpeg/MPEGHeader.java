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
package org.miaixz.bus.image.nimble.codec.mpeg;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.VR;

/**
 * Reads MPEG sequence-header fields and translates dimensions, aspect ratio and timing into DICOM attributes.
 *
 * @author Kimi Liu
 */
public class MPEGHeader {

    /**
     * The fps value.
     */
    static final int[] FPS = { 24, 1001, 24, 1000, 25, 1000, 30, 1001, 30, 1000, 50, 1000, 60, 1001, 60, 1000 };

    /**
     * The aspect ratio 1 1 value.
     */
    private static final String[] ASPECT_RATIO_1_1 = { Symbol.ONE, Symbol.ONE };

    /**
     * The aspect ratio 4 3 value.
     */
    private static final String[] ASPECT_RATIO_4_3 = { Symbol.FOUR, Symbol.THREE };

    /**
     * The aspect ratio 16 9 value.
     */
    private static final String[] ASPECT_RATIO_16_9 = { "16", Symbol.NINE };

    /**
     * The aspect ratio 221 100 value.
     */
    private static final String[] ASPECT_RATIO_221_100 = { "221", "100" };

    /**
     * The aspect ratios value.
     */
    private static final String[][] ASPECT_RATIOS = { ASPECT_RATIO_1_1, ASPECT_RATIO_4_3, ASPECT_RATIO_16_9,
            ASPECT_RATIO_221_100 };

    /**
     * The data value.
     */
    private final byte[] data;

    /**
     * The seq header offset value.
     */
    private final int seqHeaderOffset;

    /**
     * Creates a new instance.
     *
     * @param data the data.
     */
    public MPEGHeader(byte[] data) {
        this.data = data;
        this.seqHeaderOffset = findSequenceHeaderOffset(data);
    }

    /**
     * Finds the offset of the MPEG sequence header start code (0x00 0x00 0x01 0xB3).
     *
     * @param data the byte array to search in
     * @return the offset after the start code, or -1 if not found
     */
    private static int findSequenceHeaderOffset(byte[] data) {
        if (data == null || data.length < 4) {
            return -1;
        }

        // Search for the sequence header start code: 0x00 0x00 0x01 0xB3
        for (int i = 0; i <= data.length - 4; i++) {
            if (data[i] == 0x00 && data[i + 1] == 0x00 && data[i + 2] == 0x01 && data[i + 3] == (byte) 0xB3) {
                return i + 4;
            }
        }

        return -1;
    }

    /**
     * Sets the image attributes.
     *
     * @param attrs     the attrs.
     * @param numFrames the num frames.
     * @param rows      the rows.
     * @param columns   the columns.
     * @return the operation result.
     */
    public static Attributes setImageAttributes(Attributes attrs, int numFrames, int rows, int columns) {
        attrs.setInt(Tag.SamplesPerPixel, VR.US, 3);
        attrs.setString(Tag.PhotometricInterpretation, VR.CS, "YBR_PARTIAL_420");
        attrs.setInt(Tag.PlanarConfiguration, VR.US, 0);
        attrs.setInt(Tag.FrameIncrementPointer, VR.AT, Tag.FrameTime);
        attrs.setInt(Tag.NumberOfFrames, VR.IS, numFrames);
        attrs.setInt(Tag.Rows, VR.US, rows);
        attrs.setInt(Tag.Columns, VR.US, columns);
        attrs.setInt(Tag.BitsAllocated, VR.US, 8);
        attrs.setInt(Tag.BitsStored, VR.US, 8);
        attrs.setInt(Tag.HighBit, VR.US, 7);
        attrs.setInt(Tag.PixelRepresentation, VR.US, 0);
        attrs.setString(Tag.LossyImageCompression, VR.CS, "01");
        return attrs;
    }

    /**
     * Determines whether valid.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isValid() {
        return seqHeaderOffset != -1;
    }

    /**
     * Return corresponding Image Pixel Description Macro Attributes
     *
     * @param attrs  target {@code Attributes} or {@code null}
     * @param length MPEG stream length
     * @return Image Pixel Description Macro Attributes
     */
    public Attributes toAttributes(Attributes attrs, long length) {
        if (seqHeaderOffset == -1)
            return null;

        if (attrs == null)
            attrs = new Attributes(15);

        int off = seqHeaderOffset;
        int x = ((data[off + 1] & 0xFF) << 4) | ((data[off + 2] & 0xF0) >> 4);
        int y = ((data[off + 2] & 0x0F) << 8) | (data[off + 3] & 0xFF);
        int aspectRatio = (data[off + 4] >> 4) & 0x0F;
        int frameRate = data[off + 4] & 0x0F;
        int bitRate = ((data[off + 5] & 0xFF) << 10) | ((data[off + 6] & 0xFF) << 2) | ((data[off + 7] & 0xC0) >> 6);
        int numFrames = 9999;
        if (frameRate > 0 && frameRate < 9) {
            int frameRate2 = (frameRate - 1) << 1;
            attrs.setInt(Tag.CineRate, VR.IS, FPS[frameRate2]);
            attrs.setFloat(Tag.FrameTime, VR.DS, ((float) FPS[frameRate2 + 1]) / FPS[frameRate2]);
            if (bitRate > 0)
                numFrames = (int) (20 * length * FPS[frameRate2] / FPS[frameRate2 + 1] / bitRate);
        }
        if (aspectRatio > 0 && aspectRatio < 5)
            attrs.setString(Tag.PixelAspectRatio, VR.IS, ASPECT_RATIOS[aspectRatio - 1]);
        return setImageAttributes(attrs, numFrames, y, x);
    }

}
