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
package org.miaixz.bus.image.nimble.codec;

import java.awt.*;
import java.awt.color.ColorSpace;
import java.awt.image.*;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;

import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.FileImageInputStream;
import javax.imageio.stream.ImageInputStream;

import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.galaxy.data.*;
import org.miaixz.bus.image.galaxy.io.ImageEncodingOptions;
import org.miaixz.bus.image.galaxy.io.ImageOutputStream;
import org.miaixz.bus.image.nimble.Photometric;
import org.miaixz.bus.image.nimble.codec.jpeg.PatchJPEGLS;
import org.miaixz.bus.image.nimble.codec.jpeg.PatchJPEGLSInputStream;
import org.miaixz.bus.image.nimble.stream.SegmentedInputImageStream;
import org.miaixz.bus.logger.Logger;

/**
 * Decodes encapsulated DICOM pixel frames and writes native pixel values with the appropriate sample layout.
 *
 * @author Kimi Liu
 */
public class Decompressor {

    /**
     * The dataset value.
     */
    protected final Attributes dataset;

    /**
     * The tsuid value.
     */
    protected final String tsuid;

    /**
     * The tstype value.
     */
    protected final TransferSyntaxType tstype;

    /**
     * The pixeldata fragments value.
     */
    protected Fragments pixeldataFragments;

    /**
     * The file value.
     */
    protected File file;

    /**
     * The rows value.
     */
    protected int rows;

    /**
     * The cols value.
     */
    protected int cols;

    /**
     * The samples value.
     */
    protected int samples;

    /**
     * The pmi value.
     */
    protected Photometric pmi;

    /**
     * The pmi after decompression value.
     */
    protected Photometric pmiAfterDecompression;

    /**
     * The bits allocated value.
     */
    protected int bitsAllocated;

    /**
     * The bits stored value.
     */
    protected int bitsStored;

    /**
     * The banded value.
     */
    protected boolean banded;

    /**
     * The signed value.
     */
    protected boolean signed;

    /**
     * The frames value.
     */
    protected int frames;

    /**
     * The frame length value.
     */
    protected int frameLength;

    /**
     * The length value.
     */
    protected int length;

    /**
     * The bi value.
     */
    protected BufferedImage bi;

    /**
     * The decompressor value.
     */
    protected ImageReader decompressor;

    /**
     * The read param value.
     */
    protected ImageReadParam readParam;

    /**
     * The patch jpeg ls value.
     */
    protected PatchJPEGLS patchJpegLS;

    /**
     * The image descriptor value.
     */
    protected ImageDescriptor imageDescriptor;

    /**
     * The frame start fragments value.
     */
    private int[] frameStartFragments;

    /**
     * Creates a new instance.
     *
     * @param dataset the dataset.
     * @param tsuid   the tsuid.
     */
    public Decompressor(Attributes dataset, String tsuid) {
        if (tsuid == null)
            throw new NullPointerException("tsuid");

        this.dataset = dataset;
        this.tsuid = tsuid;
        this.tstype = TransferSyntaxType.forUID(tsuid);
        Object pixeldata = dataset.getValue(Tag.PixelData);
        if (pixeldata == null)
            return;

        if (tstype == null)
            throw new IllegalArgumentException("Unknown Transfer Syntax: " + tsuid);
        this.rows = dataset.getInt(Tag.Rows, 0);
        this.cols = dataset.getInt(Tag.Columns, 0);
        this.samples = dataset.getInt(Tag.SamplesPerPixel, 0);
        this.pmi = Photometric.fromString(dataset.getString(Tag.PhotometricInterpretation, "MONOCHROME2"));
        this.pmiAfterDecompression = pmi;
        this.bitsAllocated = dataset.getInt(Tag.BitsAllocated, 8);
        this.bitsStored = dataset.getInt(Tag.BitsStored, bitsAllocated);
        this.banded = dataset.getInt(Tag.PlanarConfiguration, 0) != 0;
        this.signed = dataset.getInt(Tag.PixelRepresentation, 0) != 0;
        this.frames = dataset.getInt(Tag.NumberOfFrames, 1);
        this.frameLength = rows * cols * samples * bitsAllocated / 8;
        this.length = frameLength * frames;
        this.imageDescriptor = new ImageDescriptor(dataset);

        if (pixeldata instanceof Fragments) {
            if (!tstype.isPixeldataEncapsulated())
                throw new IllegalArgumentException("Encapusulated Pixel Data" + "with Transfer Syntax: " + tsuid);
            this.pixeldataFragments = (Fragments) pixeldata;

            int numFragments = pixeldataFragments.size();
            if (numFragments < frames + 1)
                throw new IllegalArgumentException(
                        "Number of Pixel Data Fragments: " + numFragments + " does not match " + frames);

            this.file = ((BulkData) pixeldataFragments.get(1)).getFile();
            ImageReaderFactory.ImageReaderParam param = ImageReaderFactory.getImageReaderParam(tsuid);
            if (param == null)
                throw new UnsupportedOperationException("Unsupported Transfer Syntax: " + tsuid);

            this.decompressor = ImageReaderFactory.getImageReader(param);
            Logger.debug(false, "Image", "Decompressor: class={}", decompressor.getClass().getName());
            this.readParam = decompressor.getDefaultReadParam();
            this.patchJpegLS = param.patchJPEGLS;
            this.pmiAfterDecompression = pmi.isYBR() && TransferSyntaxType.isYBRCompression(tsuid) ? Photometric.RGB
                    : pmi;
        } else {
            this.file = ((BulkData) pixeldata).getFile();
        }
    }

    /**
     * Executes the decompress operation.
     *
     * @param dataset the dataset.
     * @param tsuid   the tsuid.
     * @return true if the condition is met; otherwise false.
     */
    public static boolean decompress(Attributes dataset, String tsuid) {
        return new Decompressor(dataset, tsuid).decompress();
    }

    /**
     * Executes the size of operation.
     *
     * @param bi the bi.
     * @return the operation result.
     */
    static int sizeOf(BufferedImage bi) {
        DataBuffer db = bi.getData().getDataBuffer();
        return db.getSize() * db.getNumBanks() * (DataBuffer.getDataTypeSize(db.getDataType()) >>> 3);
    }

    /**
     * Executes the bgr2rgb operation.
     *
     * @param bs the bs.
     */
    private static void bgr2rgb(byte[] bs) {
        for (int i = 0, j = 2; j < bs.length; i += 3, j += 3) {
            byte b = bs[i];
            bs[i] = bs[j];
            bs[j] = b;
        }
    }

    /**
     * Writes the to.
     *
     * @param sm   the sm.
     * @param data the data.
     * @param out  the out.
     * @throws IOException if the operation cannot be completed.
     */
    private static void writeTo(SampleModel sm, short[] data, OutputStream out) throws IOException {
        int h = sm.getHeight();
        int w = sm.getWidth();
        int stride = ((ComponentSampleModel) sm).getScanlineStride();
        byte[] b = new byte[w * 2];
        for (int y = 0; y < h; ++y) {
            for (int i = 0, j = y * stride; i < b.length;) {
                short s = data[j++];
                b[i++] = (byte) s;
                b[i++] = (byte) (s >> 8);
            }
            out.write(b);
        }
    }

    /**
     * Writes the to.
     *
     * @param sm   the sm.
     * @param data the data.
     * @param out  the out.
     * @throws IOException if the operation cannot be completed.
     */
    private static void writeTo(SampleModel sm, int[] data, OutputStream out) throws IOException {
        int h = sm.getHeight();
        int w = sm.getWidth();
        int stride = ((SinglePixelPackedSampleModel) sm).getScanlineStride();
        byte[] b = new byte[w * 3];
        for (int y = 0; y < h; ++y) {
            for (int i = 0, j = y * stride; i < b.length;) {
                int s = data[j++];
                b[i++] = (byte) (s >> 16);
                b[i++] = (byte) (s >> 8);
                b[i++] = (byte) s;
            }
            out.write(b);
        }
    }

    /**
     * Executes the dispose operation.
     */
    public void dispose() {
        if (decompressor != null)
            decompressor.dispose();

        decompressor = null;
    }

    /**
     * Executes the decompress operation.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean decompress() {
        if (decompressor == null)
            return false;

        if (tstype == TransferSyntaxType.RLE)
            bi = createBufferedImage(bitsStored, true, signed);

        dataset.setValue(Tag.PixelData, VR.OW, new Value() {

            /**
             * Returns whether this value has no content.
             *
             * @return {@code true} if the value has no content
             */
            @Override
            public boolean isEmpty() {
                return false;
            }

            /**
             * Returns the encoded form of this value.
             *
             * @param vr        the value representation
             * @param bigEndian whether the bytes are big-endian
             * @return the encoded bytes
             * @throws IOException if an I/O error occurs
             */
            @Override
            public byte[] toBytes(VR vr, boolean bigEndian) throws IOException {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                Decompressor.this.writeTo(out);
                return out.toByteArray();
            }

            /**
             * Writes this value to the output stream.
             *
             * @param out the output stream
             * @param vr  the value representation
             * @throws IOException if an I/O error occurs
             */
            @Override
            public void writeTo(ImageOutputStream out, VR vr) throws IOException {
                Decompressor.this.writeTo(out);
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
                return getEncodedLength(encOpts, explicitVR, vr);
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
                return (length + 1) & ~1;
            }

        });
        if (samples > 1) {
            dataset.setString(Tag.PhotometricInterpretation, VR.CS, pmiAfterDecompression.toString());

            dataset.setInt(Tag.PlanarConfiguration, VR.US, tstype.getPlanarConfiguration());
        }
        return true;
    }

    /**
     * Creates the buffered image.
     *
     * @param bitsStored the bits stored.
     * @param banded     the banded.
     * @param signed     the signed.
     * @return the operation result.
     */
    protected BufferedImage createBufferedImage(int bitsStored, boolean banded, boolean signed) {
        int dataType = bitsAllocated > 8 ? (signed ? DataBuffer.TYPE_SHORT : DataBuffer.TYPE_USHORT)
                : DataBuffer.TYPE_BYTE;
        ComponentColorModel cm = samples == 1
                ? new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_GRAY), new int[] { bitsStored }, false, // hasAlpha
                        false, // isAlphaPremultiplied,
                        Transparency.OPAQUE, dataType)
                : new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_sRGB),
                        new int[] { bitsStored, bitsStored, bitsStored }, false, // hasAlpha
                        false, // isAlphaPremultiplied,
                        Transparency.OPAQUE, dataType);

        SampleModel sm = banded ? new BandedSampleModel(dataType, cols, rows, samples)
                : new PixelInterleavedSampleModel(dataType, cols, rows, samples, cols * samples, bandOffsets());
        WritableRaster raster = Raster.createWritableRaster(sm, null);
        return new BufferedImage(cm, raster, false, null);
    }

    /**
     * Executes the band offsets operation.
     *
     * @return the operation result.
     */
    private int[] bandOffsets() {
        int[] offsets = new int[samples];
        for (int i = 0; i < samples; i++)
            offsets[i] = i;
        return offsets;
    }

    /**
     * Writes the to.
     *
     * @param out the out.
     * @throws IOException if the operation cannot be completed.
     */
    public void writeTo(OutputStream out) throws IOException {
        ImageInputStream iis = createImageInputStream();
        try {
            for (int i = 0; i < frames; ++i)
                writeFrameTo(iis, i, out);
            if ((length & 1) != 0)
                out.write(0);
        } finally {
            try {
                iis.close();
            } catch (IOException ignore) {
            }
            decompressor.dispose();
        }
    }

    /**
     * Creates the image input stream.
     *
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    public FileImageInputStream createImageInputStream() throws IOException {
        return new FileImageInputStream(file);
    }

    /**
     * Writes the frame to.
     *
     * @param iis        the iis.
     * @param frameIndex the frame index.
     * @param out        the out.
     * @throws IOException if the operation cannot be completed.
     */
    public void writeFrameTo(ImageInputStream iis, int frameIndex, OutputStream out) throws IOException {
        writeTo(decompressFrame(iis, frameIndex).getRaster(), out);
    }

    /**
     * Executes the decompress frame operation.
     *
     * @param iis   the iis.
     * @param index the index.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    protected BufferedImage decompressFrame(ImageInputStream iis, int index) throws IOException {
        SegmentedInputImageStream siis;
        if (pixeldataFragments.size() - 1 == frames) {
            siis = new SegmentedInputImageStream(iis, pixeldataFragments, index);
        } else {
            if (frameStartFragments == null) {
                frameStartFragments = SegmentedInputImageStream.frameStartFragments(pixeldataFragments, frames, iis);
            }
            int first = frameStartFragments[index];
            int last = index + 1 < frames ? frameStartFragments[index + 1] : pixeldataFragments.size();
            siis = new SegmentedInputImageStream(iis, pixeldataFragments, first, last);
        }
        siis.setImageDescriptor(imageDescriptor);
        siis.setFile(file);
        decompressor.setInput(patchJpegLS != null ? new PatchJPEGLSInputStream(siis, patchJpegLS) : siis);
        readParam.setDestination(bi);
        long start = System.currentTimeMillis();
        bi = decompressor.read(0, readParam);
        long end = System.currentTimeMillis();
        if (Logger.isDebugEnabled())
            Logger.debug(
                    false,
                    "Image",
                    "Decompressed frame #{} 1:{} in {} ms",
                    index + 1,
                    (float) sizeOf(bi) / siis.getStreamPosition(),
                    end - start);
        return bi;
    }

    /**
     * Writes the to.
     *
     * @param raster the raster.
     * @param out    the out.
     * @throws IOException if the operation cannot be completed.
     */
    private void writeTo(Raster raster, OutputStream out) throws IOException {
        SampleModel sm = raster.getSampleModel();
        DataBuffer db = raster.getDataBuffer();
        switch (db.getDataType()) {
            case DataBuffer.TYPE_BYTE:
                writeTo(sm, ((DataBufferByte) db).getBankData(), out);
                break;

            case DataBuffer.TYPE_USHORT:
                writeTo(sm, ((DataBufferUShort) db).getData(), out);
                break;

            case DataBuffer.TYPE_SHORT:
                writeTo(sm, ((DataBufferShort) db).getData(), out);
                break;

            case DataBuffer.TYPE_INT:
                writeTo(sm, ((DataBufferInt) db).getData(), out);
                break;

            default:
                throw new UnsupportedOperationException("Unsupported Datatype: " + db.getDataType());
        }
    }

    /**
     * Writes the to.
     *
     * @param sm       the sm.
     * @param bankData the bank data.
     * @param out      the out.
     * @throws IOException if the operation cannot be completed.
     */
    private void writeTo(SampleModel sm, byte[][] bankData, OutputStream out) throws IOException {
        int h = sm.getHeight();
        int w = sm.getWidth();
        ComponentSampleModel csm = (ComponentSampleModel) sm;
        int len = w * csm.getPixelStride();
        int stride = csm.getScanlineStride();
        if (csm.getBandOffsets()[0] != 0)
            bgr2rgb(bankData[0]);
        if (imageDescriptor.getBitsAllocated() == 16) {
            byte[] buf = new byte[len << 1];
            int j0 = 0;
            if (out instanceof ImageOutputStream) {
                j0 = ((ImageOutputStream) out).isBigEndian() ? 1 : 0;
            }
            for (byte[] b : bankData)
                for (int y = 0, off = 0; y < h; ++y, off += stride) {
                    out.write(to16BitsAllocated(b, off, len, buf, j0));
                }
        } else {
            for (byte[] b : bankData)
                for (int y = 0, off = 0; y < h; ++y, off += stride)
                    out.write(b, off, len);
        }
    }

    /**
     * Converts this value to 16 bits allocated.
     *
     * @param b   the b.
     * @param off the off.
     * @param len the len.
     * @param buf the buf.
     * @param j0  the j0.
     * @return the operation result.
     */
    private byte[] to16BitsAllocated(byte[] b, int off, int len, byte[] buf, int j0) {
        for (int i = 0, j = j0; i < len; i++, j++, j++) {
            buf[j] = b[off + i];
        }
        return buf;
    }

}
