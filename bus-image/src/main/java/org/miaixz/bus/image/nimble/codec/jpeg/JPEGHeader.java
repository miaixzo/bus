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
package org.miaixz.bus.image.nimble.codec.jpeg;

import org.miaixz.bus.core.xyz.ByteKit;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.UID;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.VR;

/**
 * Indexes JPEG marker offsets in encoded bytes and derives image attributes and transfer-syntax information.
 *
 * @author Kimi Liu
 */
public class JPEGHeader {

    /**
     * The data value.
     */
    private final byte[] data;

    /**
     * The offsets value.
     */
    private final int[] offsets;

    /**
     * Creates a new instance.
     *
     * @param data       the data.
     * @param lastMarker the last marker.
     */
    public JPEGHeader(byte[] data, int lastMarker) {
        int n = 0;
        for (int offset = 0; (offset = nextMarker(data, offset)) != -1;) {
            n++;
            int marker = data[offset++] & 255;
            if (JPEG.isStandalone(marker))
                continue;
            if (offset + 1 >= data.length)
                break;
            if (marker == lastMarker)
                break;
            offset += ByteKit.bytesToUShortBE(data, offset);
        }
        this.data = data;
        this.offsets = new int[n];
        for (int i = 0, offset = 0; i < n; i++) {
            offsets[i] = (offset = nextMarker(data, offset));
            if (!JPEG.isStandalone(data[offset++] & 255))
                offset += ByteKit.bytesToUShortBE(data, offset);
        }
    }

    /**
     * Executes the next marker operation.
     *
     * @param data the data.
     * @param from the from.
     * @return the operation result.
     */
    private static int nextMarker(byte[] data, int from) {
        for (int i = from + 1; i < data.length; i++) {
            if (data[i - 1] == -1 && data[i] != -1 && data[i] != 0) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Executes the offset of operation.
     *
     * @param marker the marker.
     * @return the operation result.
     */
    public int offsetOf(int marker) {
        for (int i = 0; i < offsets.length; i++) {
            if (marker(i) == marker)
                return offsets[i];
        }
        return -1;
    }

    /**
     * Executes the offset sof operation.
     *
     * @return the operation result.
     */
    public int offsetSOF() {
        for (int i = 0; i < offsets.length; i++) {
            if (JPEG.isSOF(marker(i)))
                return offsets[i];
        }
        return -1;
    }

    /**
     * Executes the offset after app operation.
     *
     * @return the operation result.
     */
    public int offsetAfterAPP() {
        for (int i = 1; i < offsets.length; i++) {
            if (!JPEG.isAPP(marker(i)))
                return offsets[i];
        }
        return -1;
    }

    /**
     * Executes the offset operation.
     *
     * @param index the index.
     * @return the operation result.
     */
    public int offset(int index) {
        return offsets[index];
    }

    /**
     * Executes the marker operation.
     *
     * @param index the index.
     * @return the operation result.
     */
    public int marker(int index) {
        return data[offsets[index]] & 255;
    }

    /**
     * Executes the number of markers operation.
     *
     * @return the operation result.
     */
    public int numberOfMarkers() {
        return offsets.length;
    }

    /**
     * Return corresponding Image Pixel Description Macro Attributes
     *
     * @param attrs target {@code Attributes} or {@code null}
     * @return Image Pixel Description Macro Attributes
     */
    public Attributes toAttributes(Attributes attrs) {
        int offsetSOF = offsetSOF();
        if (offsetSOF == -1)
            return null;

        if (attrs == null)
            attrs = new Attributes(10);

        int sof = data[offsetSOF] & 255;
        int p = data[offsetSOF + 3] & 0xff;
        int y = ((data[offsetSOF + 3 + 1] & 0xff) << 8) | (data[offsetSOF + 3 + 2] & 0xff);
        int x = ((data[offsetSOF + 3 + 3] & 0xff) << 8) | (data[offsetSOF + 3 + 4] & 0xff);
        int nf = data[offsetSOF + 3 + 5] & 0xff;
        attrs.setInt(Tag.SamplesPerPixel, VR.US, nf);
        if (nf == 3) {
            attrs.setString(
                    Tag.PhotometricInterpretation,
                    VR.CS,
                    (sof == JPEG.SOF3 || sof == JPEG.SOF55) ? "RGB" : "YBR_FULL_422");
            attrs.setInt(Tag.PlanarConfiguration, VR.US, 0);
        } else {
            attrs.setString(Tag.PhotometricInterpretation, VR.CS, "MONOCHROME2");
        }
        attrs.setInt(Tag.Rows, VR.US, y);
        attrs.setInt(Tag.Columns, VR.US, x);
        attrs.setInt(Tag.BitsAllocated, VR.US, p > 8 ? 16 : 8);
        attrs.setInt(Tag.BitsStored, VR.US, p);
        attrs.setInt(Tag.HighBit, VR.US, p - 1);
        attrs.setInt(Tag.PixelRepresentation, VR.US, 0);
        if (!(sof == JPEG.SOF3 || (sof == JPEG.SOF55 && ss() == 0)))
            attrs.setString(Tag.LossyImageCompression, VR.CS, "01");
        return attrs;
    }

    /**
     * Gets the transfer syntax uid.
     *
     * @return the transfer syntax uid.
     */
    public String getTransferSyntaxUID() {
        int sofOffset = offsetSOF();
        if (sofOffset == -1)
            return null;

        switch (data[sofOffset] & 255) {
            case JPEG.SOF0:
                return UID.JPEGBaseline8Bit.uid;

            case JPEG.SOF1:
                return UID.JPEGExtended12Bit.uid;

            case JPEG.SOF2:
                return UID.JPEGFullProgressionNonHierarchical1012.uid;

            case JPEG.SOF3:
                return ss() == 1 ? UID.JPEGLosslessSV1.uid : UID.JPEGLossless.uid;

            case JPEG.SOF55:
                return ss() == 0 ? UID.JPEGLSLossless.uid : UID.JPEGLSNearLossless.uid;
        }
        return null;
    }

    /**
     * Executes the ss operation.
     *
     * @return the operation result.
     */
    private int ss() {
        int offsetSOS = offsetOf(JPEG.SOS);
        return offsetSOS != -1 ? data[offsetSOS + 6] & 255 : -1;
    }

}
