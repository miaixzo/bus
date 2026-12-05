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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.UID;
import org.miaixz.bus.image.galaxy.SafeBuffer;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.nimble.codec.XPEGParser;
import org.miaixz.bus.image.nimble.codec.mp4.MP4FileType;

/**
 * Parses JPEG-family and JPEG 2000 headers from a seekable channel to derive DICOM image encoding metadata.
 *
 * @author Kimi Liu
 */
public class JPEGParser implements XPEGParser {

    /**
     * Four-character code {@code jP  } identifying a JPEG 2000 signature box.
     */
    private static final long JPEG2000_SIGNATURE_BOX = 0x6a5020200d0a870aL;

    /**
     * Jp2c;
     */
    private static final int CONTIGUOUS_CODESTREAM_BOX = 0x6a703263;

    /**
     * The buf value.
     */
    private final ByteBuffer buf = ByteBuffer.allocate(8);

    /**
     * The code stream position value.
     */
    private final long codeStreamPosition;

    /**
     * The params value.
     */
    private final Params params;

    /**
     * The position after app value.
     */
    private long positionAfterAPP = -1L;

    /**
     * Creates a new instance.
     *
     * @param channel the channel.
     * @throws IOException if the operation cannot be completed.
     */
    public JPEGParser(SeekableByteChannel channel) throws IOException {
        seekCodeStream(channel);
        codeStreamPosition = channel.position();
        switch (readUShort(channel)) {
            case JPEG.FF_SOI:
                params = new JPEGParams(channel);
                break;

            case JPEG.FF_SOC:
                params = new JPEG2000Params(channel);
                break;

            default:
                throw new IOException("JPEG SOI/SOC marker not found");
        }
    }

    /**
     * Returns the string representation.
     *
     * @return the string representation.
     */
    @Override
    public String toString() {
        return "JPEGParser{" + "codeStreamPos=" + codeStreamPosition + ", posAfterAPP=" + positionAfterAPP + ", "
                + params + Symbol.C_BRACE_RIGHT;
    }

    /**
     * Gets the params.
     *
     * @return the params.
     */
    public Params getParams() {
        return params;
    }

    /**
     * Gets the code stream position.
     *
     * @return the code stream position.
     */
    @Override
    public long getCodeStreamPosition() {
        return codeStreamPosition;
    }

    /**
     * Gets the position after app segments.
     *
     * @return the position after app segments.
     */
    @Override
    public long getPositionAfterAPPSegments() {
        return positionAfterAPP;
    }

    /**
     * Gets the mp4 file type.
     *
     * @return the mp4 file type.
     */
    @Override
    public MP4FileType getMP4FileType() {
        return null;
    }

    /**
     * Gets the attributes.
     *
     * @param attrs the attrs.
     * @return the attributes.
     */
    @Override
    public Attributes getAttributes(Attributes attrs) {
        if (attrs == null)
            attrs = new Attributes(10);

        int samples = params.samplesPerPixel();
        attrs.setInt(Tag.SamplesPerPixel, VR.US, samples);
        if (samples == 3) {
            attrs.setString(Tag.PhotometricInterpretation, VR.CS, params.colorPhotometricInterpretation());
            attrs.setInt(Tag.PlanarConfiguration, VR.US, 0);
        } else {
            attrs.setString(Tag.PhotometricInterpretation, VR.CS, "MONOCHROME2");
        }
        attrs.setInt(Tag.Rows, VR.US, params.rows());
        attrs.setInt(Tag.Columns, VR.US, params.columns());
        int bitsStored = params.bitsStored();
        attrs.setInt(Tag.BitsAllocated, VR.US, bitsStored > 8 ? 16 : 8);
        attrs.setInt(Tag.BitsStored, VR.US, bitsStored);
        attrs.setInt(Tag.HighBit, VR.US, bitsStored - 1);
        attrs.setInt(Tag.PixelRepresentation, VR.US, params.pixelRepresentation());
        if (params.lossyImageCompression())
            attrs.setString(Tag.LossyImageCompression, VR.CS, "01");
        return attrs;
    }

    /**
     * Gets the transfer syntax uid.
     *
     * @param fragmented the fragmented.
     * @return the transfer syntax uid.
     * @throws IOException if the operation cannot be completed.
     */
    @Override
    public String getTransferSyntaxUID(boolean fragmented) throws IOException {
        return params.transferSyntaxUID();
    }

    /**
     * Executes the seek code stream operation.
     *
     * @param channel the channel.
     * @throws IOException if the operation cannot be completed.
     */
    private void seekCodeStream(SeekableByteChannel channel) throws IOException {
        long startPos = channel.position();
        if (readInt(channel) != 12 || readLong(channel) != JPEG2000_SIGNATURE_BOX) {
            channel.position(startPos);
            return;
        }

        long size = channel.size();
        long boxPos = channel.position();
        long boxLengthType;
        while ((int) (boxLengthType = readLong(channel)) != CONTIGUOUS_CODESTREAM_BOX) {
            long boxLength = boxLengthType >>> 32;
            if (boxLength == 1)
                boxLength = readLong(channel);
            if (boxLength <= 0 || (boxPos += boxLength) > size) {
                channel.position(startPos);
                return;
            }
            channel.position(boxPos);
        }
    }

    /**
     * Reads data into the parser buffer.
     *
     * @param channel the channel.
     * @param length  the length.
     * @throws IOException if the operation cannot be completed.
     */
    private void readFully(SeekableByteChannel channel, int length) throws IOException {
        SafeBuffer.clear(buf).limit(length);
        while (buf.hasRemaining()) {
            if (channel.read(buf) == -1)
                throw new IOException("JPEG stream truncated");
        }
        SafeBuffer.rewind(buf);
    }

    /**
     * Reads the u short.
     *
     * @param channel the channel.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    private int readUShort(SeekableByteChannel channel) throws IOException {
        readFully(channel, 2);
        return buf.getShort() & 0xffff;
    }

    /**
     * Reads the int.
     *
     * @param channel the channel.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    private int readInt(SeekableByteChannel channel) throws IOException {
        readFully(channel, 4);
        return buf.getInt();
    }

    /**
     * Reads the long.
     *
     * @param channel the channel.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    private long readLong(SeekableByteChannel channel) throws IOException {
        readFully(channel, 8);
        return buf.getLong();
    }

    /**
     * Executes the skip operation.
     *
     * @param channel the channel.
     * @param n       the n.
     * @throws IOException if the operation cannot be completed.
     */
    private void skip(SeekableByteChannel channel, long n) throws IOException {
        channel.position(channel.position() + n);
    }

    /**
     * Executes the next segment operation.
     *
     * @param channel the channel.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    private Segment nextSegment(SeekableByteChannel channel) throws IOException {
        int v = readInt(channel);
        requiresFF(channel, v >>> 24);
        int marker = (v >> 16) & 0xff;
        while (JPEG.isStandalone(marker)) {
            marker = v & 0xff;
            v = (v << 16) | readUShort(channel);
            requiresFF(channel, v >>> 24);
        }
        return new Segment(marker, (v & 0xffff) - 2);
    }

    /**
     * Executes the requires ff operation.
     *
     * @param channel the channel.
     * @param v       the v.
     * @throws IOException if the operation cannot be completed.
     */
    private void requiresFF(SeekableByteChannel channel, int v) throws IOException {
        if (v != 0xff)
            throw new IOException(String.format("unexpected %2XH on position %d", v, channel.position() - 4));
    }

    /**
     * Image dimensions, sample layout and transfer-syntax metadata extracted from a JPEG-family code stream.
     *
     * @author Kimi Liu
     */
    public interface Params {

        /**
         * Executes the samples per pixel operation.
         *
         * @return the operation result.
         */
        int samplesPerPixel();

        /**
         * Executes the rows operation.
         *
         * @return the operation result.
         */
        int rows();

        /**
         * Executes the columns operation.
         *
         * @return the operation result.
         */
        int columns();

        /**
         * Executes the bits stored operation.
         *
         * @return the operation result.
         */
        int bitsStored();

        /**
         * Executes the pixel representation operation.
         *
         * @return the operation result.
         */
        int pixelRepresentation();

        /**
         * Executes the lossy image compression operation.
         *
         * @return true if the condition is met; otherwise false.
         */
        boolean lossyImageCompression();

        /**
         * Executes the color photometric interpretation operation.
         *
         * @return the operation result.
         */
        String colorPhotometricInterpretation();

        /**
         * Executes the transfer syntax uid operation.
         *
         * @return the operation result.
         * @throws IOException if the operation cannot be completed.
         */
        String transferSyntaxUID() throws IOException;

    }

    /**
     * A JPEG marker and the number of bytes in its segment content.
     *
     * @author Kimi Liu
     */
    private static class Segment {

        /**
         * The marker value.
         */
        final int marker;

        /**
         * The content size value.
         */
        final int contentSize;

        /**
         * Creates a new instance.
         *
         * @param marker      the marker.
         * @param contentSize the content size.
         */
        private Segment(int marker, int contentSize) {
            this.marker = marker;
            this.contentSize = contentSize;
        }

    }

    /**
     * JPEG frame/scan parameters used to determine sample layout, photometric interpretation and transfer syntax.
     *
     * @author Kimi Liu
     */
    private class JPEGParams implements Params {

        /**
         * The sof value.
         */
        final int sof;

        /**
         * The sof params value.
         */
        final ByteBuffer sofParams;

        /**
         * The sos params value.
         */
        final ByteBuffer sosParams;

        /**
         * The rgb value.
         */
        boolean rgb = false;

        /**
         * The jfif value.
         */
        boolean jfif = false;

        /**
         * Creates a new instance.
         *
         * @param channel the channel.
         * @throws IOException if the operation cannot be completed.
         */
        JPEGParams(SeekableByteChannel channel) throws IOException {
            Segment segment;
            while (JPEG.isAPP((segment = nextSegment(channel)).marker)) {
                if (segment.marker == JPEG.APP0) {
                    jfif = true;
                }
                if (segment.marker == JPEG.APP14 && segment.contentSize >= 12) {
                    ByteBuffer buf = ByteBuffer.allocate(segment.contentSize);
                    channel.read(buf);

                    byte[] values = buf.array();
                    if (values[0] == 0x41 && values[1] == 0x64 && values[2] == 0x6F && values[3] == 0x62
                            && values[4] == 0x65 && values[11] == 0) {
                        // Found Adobe APP14 marker for RGB transform
                        rgb = true;
                    }
                } else {
                    skip(channel, segment.contentSize);
                }
                positionAfterAPP = channel.position();
            }
            while (!JPEG.isSOF(segment.marker)) {
                skip(channel, segment.contentSize);
                segment = nextSegment(channel);
            }
            sof = segment.marker;
            channel.read(sofParams = ByteBuffer.allocate(segment.contentSize));
            while ((segment = nextSegment(channel)).marker != JPEG.SOS) {
                skip(channel, segment.contentSize);
            }
            channel.read(sosParams = ByteBuffer.allocate(segment.contentSize));
        }

        /**
         * Executes the samples per pixel operation.
         *
         * @return the operation result.
         */
        @Override
        public int samplesPerPixel() {
            return sofParams.get(5) & 0xff;
        }

        /**
         * Executes the rows operation.
         *
         * @return the operation result.
         */
        @Override
        public int rows() {
            return sofParams.getShort(1) & 0xffff;
        }

        /**
         * Executes the columns operation.
         *
         * @return the operation result.
         */
        @Override
        public int columns() {
            return sofParams.getShort(3) & 0xffff;
        }

        /**
         * Executes the bits stored operation.
         *
         * @return the operation result.
         */
        @Override
        public int bitsStored() {
            return sofParams.get(0) & 0xff;
        }

        /**
         * Executes the pixel representation operation.
         *
         * @return the operation result.
         */
        @Override
        public int pixelRepresentation() {
            return 0;
        }

        /**
         * Executes the lossy image compression operation.
         *
         * @return true if the condition is met; otherwise false.
         */
        @Override
        public boolean lossyImageCompression() {
            return !(sof == JPEG.SOF3 || (sof == JPEG.SOF55 && sosParams.get(3) == 0));
        }

        /**
         * Determines whether rgb.
         *
         * @return true if the condition is met; otherwise false.
         */
        public boolean isRgb() {
            // Not JFIF or has RGB Components, see
            // https://entropymine.wordpress.com/2018/10/22/how-is-a-jpeg-images-color-type-determined/
            return !jfif && (rgb || (sofParams.limit() > 12 && (sofParams.get(6) & 0xff) == 0x52
                    && (sofParams.get(9) & 0xff) == 0x47 && (sofParams.get(12) & 0xff) == 0x42));
        }

        /**
         * Executes the color photometric interpretation operation.
         *
         * @return the operation result.
         */
        @Override
        public String colorPhotometricInterpretation() {
            if (samplesPerPixel() < 3) {
                return "MONOCHROME2";
            }

            if (sof == JPEG.SOF3 || sof == JPEG.SOF55 || isRgb()) {
                return "RGB";
            }
            return sof == JPEG.SOF0 ? "YBR_FULL_422" : "YBR_FULL";
        }

        /**
         * Executes the transfer syntax uid operation.
         *
         * @return the operation result.
         * @throws IOException if the operation cannot be completed.
         */
        @Override
        public String transferSyntaxUID() throws IOException {
            switch (sof) {
                case JPEG.SOF0:
                    return UID.JPEGBaseline8Bit.uid;

                case JPEG.SOF1:
                    return UID.JPEGExtended12Bit.uid;

                case JPEG.SOF2:
                    return UID.JPEGFullProgressionNonHierarchical1012.uid;

                case JPEG.SOF3:
                    return sosParams.get(3) == 1 ? UID.JPEGLosslessSV1.uid : UID.JPEGLossless.uid;

                case JPEG.SOF55:
                    return sosParams.get(3) == 0 ? UID.JPEGLSLossless.uid : UID.JPEGLSNearLossless.uid;
            }
            throw new IOException(String.format("JPEG SOF%d not supported", sof & 0xf));
        }

    }

    /**
     * JPEG 2000 size and coding parameters, including tiling, progression order and reversible/irreversible coding.
     *
     * @author Kimi Liu
     */
    private class JPEG2000Params implements Params {

        /**
         * The siz params value.
         */
        final ByteBuffer sizParams;

        /**
         * The cod params value.
         */
        final ByteBuffer codParams;

        /**
         * The tlm value.
         */
        final boolean tlm;

        /**
         * Creates a new instance.
         *
         * @param channel the channel.
         * @throws IOException if the operation cannot be completed.
         */
        JPEG2000Params(SeekableByteChannel channel) throws IOException {
            ByteBuffer sizParams = null;
            ByteBuffer codParams = null;
            boolean tlm = false;
            Segment segment;
            do {
                segment = nextSegment(channel);
                switch (segment.marker) {
                    case JPEG.SIZ:
                        channel.read(sizParams = ByteBuffer.allocate(segment.contentSize));
                        break;

                    case JPEG.COD:
                        channel.read(codParams = ByteBuffer.allocate(segment.contentSize));
                        break;

                    case JPEG.TLM:
                        tlm = true;
                    default:
                        skip(channel, segment.contentSize);
                }
            } while (segment.marker != JPEG.SOT);
            this.sizParams = sizParams;
            this.codParams = codParams;
            this.tlm = tlm;
        }

        /**
         * Executes the samples per pixel operation.
         *
         * @return the operation result.
         */
        @Override
        public int samplesPerPixel() {
            return sizParams.getShort(34) & 0xffff; // Csiz
        }

        /**
         * Executes the rows operation.
         *
         * @return the operation result.
         */
        @Override
        public int rows() {
            return sizParams.getInt(6) - sizParams.getInt(14); // Ysiz - YOsiz;
        }

        /**
         * Executes the columns operation.
         *
         * @return the operation result.
         */
        @Override
        public int columns() {
            return sizParams.getInt(2) - sizParams.getInt(10); // Xsiz - XOsiz;
        }

        /**
         * Executes the bits stored operation.
         *
         * @return the operation result.
         */
        @Override
        public int bitsStored() {
            return (sizParams.get(36) & 0x7f) + 1; // Ssiz
        }

        /**
         * Executes the pixel representation operation.
         *
         * @return the operation result.
         */
        @Override
        public int pixelRepresentation() {
            return sizParams.get(36) < 0 ? 1 : 0; // Ssiz
        }

        /**
         * Executes the lossy image compression operation.
         *
         * @return true if the condition is met; otherwise false.
         */
        @Override
        public boolean lossyImageCompression() {
            return codParams.get(9) == 0; // Wavelet Transformation
        }

        /**
         * Executes the color photometric interpretation operation.
         *
         * @return the operation result.
         */
        @Override
        public String colorPhotometricInterpretation() {
            return codParams.get(4) == 0 ? "RGB" // Multiple component transformation
                    : lossyImageCompression() ? "YBR_ICT" : "YBR_RCT";
        }

        /**
         * Executes the transfer syntax uid operation.
         *
         * @return the operation result.
         */
        @Override
        public String transferSyntaxUID() {
            return (sizParams.getShort(0) & 0b0100_0000_0000_0000) != 0
                    ? lossyImageCompression() ? UID.HTJ2K.uid
                            : isRPCL() ? UID.HTJ2KLosslessRPCL.uid : UID.HTJ2KLossless.uid
                    : lossyImageCompression() ? UID.JPEG2000.uid : UID.JPEG2000Lossless.uid;
        }

        /**
         * Returns the string representation.
         *
         * @return the string representation.
         */
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder(512);
            sb.append("JPEG2000Params{\n  SIZ{Lsiz=").append(sizParams.limit() + 2);
            sb.append(", Rsiz=").append(toBinaryString(sizParams.getShort(0) & 0xffff));
            sb.append(", Xsiz=").append(sizParams.getInt(2) & 0xffffffffL);
            sb.append(", Ysiz=").append(sizParams.getInt(6) & 0xffffffffL);
            sb.append(", XOsiz=").append(sizParams.getInt(10) & 0xffffffffL);
            sb.append(", YOsiz=").append(sizParams.getInt(14) & 0xffffffffL);
            sb.append(", XTsiz=").append(sizParams.getInt(18) & 0xffffffffL);
            sb.append(", YTsiz=").append(sizParams.getInt(22) & 0xffffffffL);
            sb.append(", XTOsiz=").append(sizParams.getInt(26) & 0xffffffffL);
            sb.append(", YTOsiz=").append(sizParams.getInt(30) & 0xffffffffL);
            sb.append(", numXTiles=").append(numXTiles());
            sb.append(", numYTiles=").append(numYTiles());
            sb.append(", Csiz=").append(sizParams.getShort(34) & 0xffff);
            sb.append(", Comps{");
            for (int i = 36; i + 2 < sizParams.limit();) {
                sb.append(Symbol.C_BRACE_LEFT);
                int ssiz = sizParams.get(i++);
                if (ssiz < 0)
                    sb.append('±');
                sb.append((ssiz & 0x7f) + 1).append(Symbol.C_COLON).append(sizParams.get(i++) & 0xff)
                        .append(Symbol.C_COLON).append(sizParams.get(i++) & 0xff).append(Symbol.C_BRACE_RIGHT)
                        .append(Symbol.C_COMMA);
            }
            sb.setLength(sb.length() - 1);
            sb.append("}},\n  COD{Lcod=").append(codParams.limit() + 2);
            sb.append(", Scod=").append(toBinaryString(codParams.get(0) & 0xff));
            sb.append(", SGcod{P=").append(toProgressionOrder(codParams.get(1) & 0xff));
            sb.append(", Layers=").append(codParams.getShort(2) & 0xffff);
            sb.append(", RCT/ICT=").append(codParams.get(4));
            sb.append("}, SPcod{NL=").append(decompositions());
            sb.append(", cb-width=").append(4 << (codParams.get(6) & 0xff));
            sb.append(", cb-height=").append(4 << (codParams.get(7) & 0xff));
            sb.append(", cb-style=").append(toBinaryString(codParams.get(8) & 0xff));
            sb.append(", Wavelet=").append(toTransformation(codParams.get(9) & 0xff));
            if (codParams.limit() > 10) {
                sb.append(", Precincts{");
                for (int i = 10; i < codParams.limit(); i++) {
                    sb.append(Symbol.C_BRACE_LEFT).append(codParams.get(i) & 0xf).append(Symbol.C_COMMA)
                            .append((codParams.get(i) & 0xf0) >>> 4).append(Symbol.C_BRACE_RIGHT)
                            .append(Symbol.C_COMMA);
                }
                sb.setLength(sb.length() - 1);
            }
            sb.append(tlm ? "}}}\n  TLM}" : "}}}}");
            return sb.toString();
        }

        /**
         * Converts this value to transformation.
         *
         * @param i the i.
         * @return the operation result.
         */
        private String toTransformation(int i) {
            switch (i) {
                case 0:
                    return "9-7";

                case 1:
                    return "5-3";
            }
            return Integer.toString(i);
        }

        /**
         * Converts this value to progression order.
         *
         * @param i the i.
         * @return the operation result.
         */
        private String toProgressionOrder(int i) {
            switch (i) {
                case 0:
                    return "LRCP";

                case 1:
                    return "RLCP";

                case 2:
                    return "RPCL";

                case 3:
                    return "PCRL";

                case 4:
                    return "CPRL";
            }
            return Integer.toString(i);
        }

        /**
         * Converts this value to binary string.
         *
         * @param i the i.
         * @return the operation result.
         */
        private String toBinaryString(int i) {
            String s = Integer.toBinaryString(i);
            int l = s.length();
            if (l <= 4)
                return s;
            StringBuilder sb = new StringBuilder(s);
            while (l > 4)
                sb.insert(l -= 4, Symbol.C_UNDERLINE);
            return sb.toString();
        }

        /**
         * Determines whether rpcl.
         *
         * @return true if the condition is met; otherwise false.
         */
        private boolean isRPCL() {
            return tlm && isProgressionOrderRPCL() && isBlockSize64x64() && numXTiles() == 1 && numYTiles() == 1
                    && (Math.min(rows(), columns()) >>> decompositions()) <= 64;
        }

        /**
         * Determines whether progression order rpcl.
         *
         * @return true if the condition is met; otherwise false.
         */
        private boolean isProgressionOrderRPCL() {
            return codParams.get(1) == 2;
        }

        /**
         * Executes the decompositions operation.
         *
         * @return the operation result.
         */
        private int decompositions() {
            return codParams.get(5) & 0xff;
        }

        /**
         * Determines whether block size64x64.
         *
         * @return true if the condition is met; otherwise false.
         */
        private boolean isBlockSize64x64() {
            return (codParams.get(6) & 0xff) == 4 && (codParams.get(7) & 0xff) == 4;
        }

        /**
         * Executes the num x tiles operation.
         *
         * @return the operation result.
         */
        private int numXTiles() {
            return numTiles(2, 18, 26);
        }

        /**
         * Executes the num y tiles operation.
         *
         * @return the operation result.
         */
        private int numYTiles() {
            return numTiles(6, 22, 30);
        }

        /**
         * Executes the num tiles operation.
         *
         * @param iSize  the i size.
         * @param iTsiz  the i tsiz.
         * @param iTOsiz the i t osiz.
         * @return the operation result.
         */
        private int numTiles(int iSize, int iTsiz, int iTOsiz) {
            long tSize = sizParams.getInt(iTsiz) & 0xffffffffL;
            return (int) (((sizParams.getInt(iSize) & 0xffffffffL) - (sizParams.getInt(iTOsiz) & 0xffffffffL) + tSize
                    - 1) / tSize);
        }

    }

}
