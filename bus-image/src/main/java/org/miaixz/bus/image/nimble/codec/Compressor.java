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

import java.awt.image.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import javax.imageio.*;
import javax.imageio.stream.FileImageInputStream;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import org.miaixz.bus.core.xyz.ByteKit;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.galaxy.data.*;
import org.miaixz.bus.image.galaxy.io.ImageEncodingOptions;
import org.miaixz.bus.image.galaxy.io.ImageOutputStream;
import org.miaixz.bus.image.metric.Property;
import org.miaixz.bus.image.nimble.BufferedImages;
import org.miaixz.bus.image.nimble.Overlays;
import org.miaixz.bus.image.nimble.codec.jpeg.PatchJPEGLS;
import org.miaixz.bus.image.nimble.codec.jpeg.PatchJPEGLSOutputStream;
import org.miaixz.bus.logger.Logger;

/**
 * Compresses DICOM pixel frames, updates dataset encoding attributes and optionally verifies decoded pixel error.
 *
 * @author Kimi Liu
 */
public class Compressor extends Decompressor implements Closeable {

    /**
     * The pixeldata vr value.
     */
    private final VR.Holder pixeldataVR = new VR.Holder();

    /**
     * The pixeldata value.
     */
    private BulkData pixeldata;

    /**
     * The compressor value.
     */
    private ImageWriter compressor;

    /**
     * The verifier value.
     */
    private ImageReader verifier;

    /**
     * The patch jpegls value.
     */
    private PatchJPEGLS patchJPEGLS;

    /**
     * The compress param value.
     */
    private ImageWriteParam compressParam;

    /**
     * The iis value.
     */
    private ImageInputStream iis;

    /**
     * The ex value.
     */
    private IOException ex;

    /**
     * The embedded overlays value.
     */
    private int[] embeddedOverlays;

    /**
     * The max pixel value error value.
     */
    private int maxPixelValueError = -1;

    /**
     * The avg pixel value block size value.
     */
    private int avgPixelValueBlockSize = 1;

    /**
     * The bits compressed value.
     */
    private int bitsCompressed;

    /**
     * The bi2 value.
     */
    private BufferedImage bi2;

    /**
     * The verify param value.
     */
    private ImageReadParam verifyParam;

    /**
     * Creates a new instance.
     *
     * @param dataset the dataset.
     * @param from    the from.
     */
    public Compressor(Attributes dataset, String from) {
        super(dataset, from);

        Object pixeldata = dataset.getValue(Tag.PixelData, pixeldataVR);
        if (pixeldata == null)
            return;

        if (pixeldata instanceof BulkData) {
            this.pixeldata = (BulkData) pixeldata;
            if (pmi.isSubSampled())
                throw new UnsupportedOperationException("Unsupported Photometric Interpretation: " + pmi);
            if (this.pixeldata.length() < length)
                throw new IllegalArgumentException(
                        "Pixel data too short: " + this.pixeldata.length() + " instead " + length + " bytes");
        }
        embeddedOverlays = Overlays.getEmbeddedOverlayGroupOffsets(dataset);
    }

    /**
     * Executes the compress operation.
     *
     * @param tsuid  the tsuid.
     * @param params the params.
     * @return true if the condition is met; otherwise false.
     * @throws IOException if the operation cannot be completed.
     */
    public boolean compress(String tsuid, Property... params) throws IOException {

        if (tsuid == null)
            throw new NullPointerException("desttsuid");

        if (frames == 0)
            return false;

        ImageWriterFactory.ImageWriterParam param = ImageWriterFactory.getImageWriterParam(tsuid);
        if (param == null)
            throw new UnsupportedOperationException("Unsupported Transfer Syntax: " + tsuid);

        this.compressor = ImageWriterFactory.getImageWriter(param);
        Logger.debug(false, "Image", "Compressor: class={}", compressor.getClass().getName());
        this.patchJPEGLS = param.patchJPEGLS;

        this.compressParam = compressor.getDefaultWriteParam();
        for (Property property : cat(param.getImageWriteParams(), params)) {
            String name = property.getName();
            if (name.equals("maxPixelValueError"))
                this.maxPixelValueError = ((Number) property.getValue()).intValue();
            else if (name.equals("avgPixelValueBlockSize"))
                this.avgPixelValueBlockSize = ((Number) property.getValue()).intValue();
            else if (name.equals("bitsCompressed"))
                this.bitsCompressed = ((Number) property.getValue()).intValue();
            else {
                if (compressParam.getCompressionMode() != ImageWriteParam.MODE_EXPLICIT)
                    compressParam.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                property.setAt(compressParam);
            }
        }

        if (maxPixelValueError >= 0) {
            ImageReaderFactory.ImageReaderParam readerParam = ImageReaderFactory.getImageReaderParam(tsuid);
            if (readerParam == null)
                throw new UnsupportedOperationException("Unsupported Transfer Syntax: " + tsuid);

            this.verifier = ImageReaderFactory.getImageReader(readerParam);
            this.verifyParam = verifier.getDefaultReadParam();
            Logger.debug(false, "Image", "Verifier: class={}", verifier.getClass().getName());
        }

        TransferSyntaxType tstype = TransferSyntaxType.forUID(tsuid);
        if (decompressor == null || super.tstype == TransferSyntaxType.RLE)
            bi = createBufferedImage(
                    Math.min(bitsStored, tstype.getMaxBitsStored()),
                    super.tstype == TransferSyntaxType.RLE || banded,
                    signed && tstype.canEncodeSigned());
        Fragments compressedPixeldata = dataset.newFragments(Tag.PixelData, VR.OB, frames + 1);
        compressedPixeldata.add(Value.NULL);
        for (int i = 0; i < frames; i++) {
            CompressedFrame frame = new CompressedFrame(i);
            if (embeddedOverlays.length != 0)
                frame.compress();
            compressedPixeldata.add(frame);
        }
        if (samples > 1) {
            dataset.setString(Tag.PhotometricInterpretation, VR.CS, pmiAfterDecompression.compress(tsuid).toString());
            dataset.setInt(Tag.PlanarConfiguration, VR.US, tstype.getPlanarConfiguration());
        }
        for (int gg0000 : embeddedOverlays) {
            dataset.setInt(Tag.OverlayBitsAllocated | gg0000, VR.US, 1);
            dataset.setInt(Tag.OverlayBitPosition | gg0000, VR.US, 0);
        }
        return true;
    }

    /**
     * Executes the cat operation.
     *
     * @param a the a.
     * @param b the b.
     * @return the operation result.
     */
    private Property[] cat(Property[] a, Property[] b) {
        if (a.length == 0)
            return b;
        if (b.length == 0)
            return a;
        Property[] c = new Property[a.length + b.length];
        System.arraycopy(a, 0, c, 0, a.length);
        System.arraycopy(b, 0, c, a.length, b.length);
        return c;
    }

    /**
     * Executes the close operation.
     */
    public void close() {
        if (iis != null)
            try {
                iis.close();
            } catch (IOException ignore) {
            }
        dispose();
    }

    /**
     * Executes the dispose operation.
     */
    @Override
    public void dispose() {
        super.dispose();

        if (compressor != null)
            compressor.dispose();

        if (verifier != null)
            verifier.dispose();

        compressor = null;
        verifier = null;
    }

    /**
     * Reads the frame.
     *
     * @param frameIndex the frame index.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    public BufferedImage readFrame(int frameIndex) throws IOException {
        if (iis == null)
            iis = new FileImageInputStream(file);

        if (decompressor != null)
            return decompressFrame(iis, frameIndex);

        iis.setByteOrder(pixeldata.bigEndian() ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
        iis.seek(pixeldata.offset() + (long) frameLength * frameIndex);
        DataBuffer db = bi.getRaster().getDataBuffer();
        switch (db.getDataType()) {
            case DataBuffer.TYPE_BYTE:
                byte[][] data = ((DataBufferByte) db).getBankData();
                for (byte[] bs : data)
                    iis.readFully(bs);
                if (pixeldata.bigEndian() && pixeldataVR.vr == VR.OW)
                    ByteKit.swapShorts(data);
                break;

            case DataBuffer.TYPE_USHORT:
                readFully(((DataBufferUShort) db).getData());
                break;

            case DataBuffer.TYPE_SHORT:
                readFully(((DataBufferShort) db).getData());
                break;

            default:
                throw new UnsupportedOperationException("Unsupported Datatype: " + db.getDataType());
        }
        return bi;
    }

    /**
     * Executes the verify operation.
     *
     * @param cache the cache.
     * @param index the index.
     * @throws IOException if the operation cannot be completed.
     */
    private void verify(MemoryCacheImageOutputStream cache, int index) throws IOException {
        if (verifier == null)
            return;

        cache.seek(0);
        verifier.setInput(cache);
        verifyParam.setDestination(bi2);
        long start = System.currentTimeMillis();
        bi2 = verifier.read(0, verifyParam);
        int maxDiff = maxDiff(bi.getRaster(), bi2.getRaster());
        long end = System.currentTimeMillis();
        if (Logger.isDebugEnabled())
            Logger.debug(
                    false,
                    "Image",
                    "Verified compressed frame #{} in {} ms - max pixel value error: maxPixelValueError={}",
                    index + 1,
                    end - start,
                    maxDiff);
        if (maxDiff > maxPixelValueError)
            throw new IOException("Decompressed pixel data differs up to " + maxDiff + " from original pixel data");

    }

    /**
     * Executes the max diff operation.
     *
     * @param raster  the raster.
     * @param raster2 the raster2.
     * @return the operation result.
     */
    private int maxDiff(WritableRaster raster, WritableRaster raster2) {
        ComponentSampleModel csm = (ComponentSampleModel) raster.getSampleModel();
        ComponentSampleModel csm2 = (ComponentSampleModel) raster2.getSampleModel();
        DataBuffer db = raster.getDataBuffer();
        DataBuffer db2 = raster2.getDataBuffer();
        int blockSize = avgPixelValueBlockSize;
        if (blockSize > 1) {
            int w = csm.getWidth();
            int h = csm.getHeight();
            int maxY = (h / blockSize - 1) * blockSize;
            int maxX = (w / blockSize - 1) * blockSize;
            int[] samples = new int[blockSize * blockSize];
            int diff, maxDiff = 0;
            for (int b = 0; b < csm.getNumBands(); b++)
                for (int y = 0; y < maxY; y += blockSize) {
                    for (int x = 0; x < maxX; x += blockSize) {
                        if (maxDiff < (diff = Math.abs(
                                sum(csm.getSamples(x, y, blockSize, blockSize, b, samples, db))
                                        - sum(csm2.getSamples(x, y, blockSize, blockSize, b, samples, db2)))))
                            maxDiff = diff;
                    }
                }
            return maxDiff / samples.length;
        }
        switch (db.getDataType()) {
            case DataBuffer.TYPE_BYTE:
                return maxDiff(csm, ((DataBufferByte) db).getBankData(), csm2, ((DataBufferByte) db2).getBankData());

            case DataBuffer.TYPE_USHORT:
                return maxDiff(csm, ((DataBufferUShort) db).getData(), csm2, ((DataBufferUShort) db2).getData());

            case DataBuffer.TYPE_SHORT:
                return maxDiff(csm, ((DataBufferShort) db).getData(), csm2, ((DataBufferShort) db2).getData());

            default:
                throw new UnsupportedOperationException("Unsupported Datatype: " + db.getDataType());
        }
    }

    /**
     * Executes the sum operation.
     *
     * @param samples the samples.
     * @return the operation result.
     */
    private int sum(int[] samples) {
        int sum = 0;
        for (int sample : samples)
            sum += sample;
        return sum;
    }

    /**
     * Executes the max diff operation.
     *
     * @param csm   the csm.
     * @param data  the data.
     * @param csm2  the csm2.
     * @param data2 the data2.
     * @return the operation result.
     */
    private int maxDiff(ComponentSampleModel csm, short[] data, ComponentSampleModel csm2, short[] data2) {
        int w = csm.getWidth() * csm.getPixelStride();
        int h = csm.getHeight();
        int stride = csm.getScanlineStride();
        int stride2 = csm2.getScanlineStride();
        int diff, maxDiff = 0;
        for (int y = 0; y < h; y++) {
            for (int j = w, i = y * stride, i2 = y * stride2; j-- > 0; i++, i2++) {
                if (maxDiff < (diff = Math.abs(data[i] - data2[i2])))
                    maxDiff = diff;
            }
        }
        return maxDiff;
    }

    /**
     * Executes the max diff operation.
     *
     * @param csm    the csm.
     * @param banks  the banks.
     * @param csm2   the csm2.
     * @param banks2 the banks2.
     * @return the operation result.
     */
    private int maxDiff(ComponentSampleModel csm, byte[][] banks, ComponentSampleModel csm2, byte[][] banks2) {
        int w = csm.getWidth();
        int h = csm.getHeight();
        int bands = csm.getNumBands();
        int stride = csm.getScanlineStride();
        int pixelStride = csm.getPixelStride();
        int[] bankIndices = csm.getBankIndices();
        int[] bandOffsets = csm.getBandOffsets();
        int stride2 = csm2.getScanlineStride();
        int pixelStride2 = csm2.getPixelStride();
        int[] bankIndices2 = csm2.getBankIndices();
        int[] bandOffsets2 = csm2.getBandOffsets();
        int diff, maxDiff = 0;
        for (int b = 0; b < bands; b++) {
            byte[] bank = banks[bankIndices[b]];
            byte[] bank2 = banks2[bankIndices2[b]];
            int off = bandOffsets[b];
            int off2 = bandOffsets2[b];
            for (int y = 0; y < h; y++) {
                for (int x = w, i = y * stride + off,
                        i2 = y * stride2 + off2; x-- > 0; i += pixelStride, i2 += pixelStride2) {
                    if (maxDiff < (diff = Math.abs(bank[i] - bank2[i2])))
                        maxDiff = diff;
                }
            }
        }
        return maxDiff;
    }

    /**
     * Executes the nullify unused bits operation.
     *
     * @param bitsStored the bits stored.
     * @param bi         the bi.
     */
    private void nullifyUnusedBits(int bitsStored, BufferedImage bi) {
        DataBuffer db = bi.getRaster().getDataBuffer();
        switch (db.getDataType()) {
            case DataBuffer.TYPE_USHORT:
                nullifyUnusedBits(bitsStored, ((DataBufferUShort) db).getData());
                break;

            case DataBuffer.TYPE_SHORT:
                nullifyUnusedBits(bitsStored, ((DataBufferShort) db).getData());
                break;
        }
    }

    /**
     * Executes the nullify unused bits operation.
     *
     * @param bitsStored the bits stored.
     * @param data       the data.
     */
    private void nullifyUnusedBits(int bitsStored, short[] data) {
        int mask = (1 << bitsStored) - 1;
        for (int i = 0; i < data.length; i++)
            data[i] &= mask;
    }

    /**
     * Executes the extract embedded overlays operation.
     *
     * @param frameIndex the frame index.
     * @param bi         the bi.
     */
    private void extractEmbeddedOverlays(int frameIndex, BufferedImage bi) {
        for (int gg0000 : embeddedOverlays) {
            int ovlyRow = dataset.getInt(Tag.OverlayRows | gg0000, 0);
            int ovlyColumns = dataset.getInt(Tag.OverlayColumns | gg0000, 0);
            int ovlyBitPosition = dataset.getInt(Tag.OverlayBitPosition | gg0000, 0);
            int mask = 1 << ovlyBitPosition;
            int ovlyLength = ovlyRow * ovlyColumns;
            byte[] ovlyData = dataset.getSafeBytes(Tag.OverlayData | gg0000);
            if (ovlyData == null) {
                ovlyData = new byte[(((ovlyLength * frames + 7) >>> 3) + 1) & (~1)];
                dataset.setBytes(Tag.OverlayData | gg0000, VR.OB, ovlyData);
            }
            Overlays.extractFromPixeldata(bi.getRaster(), mask, ovlyData, ovlyLength * frameIndex, ovlyLength);
            Logger.debug(
                    false,
                    "Image",
                    "Extracted embedded overlay #{} from bit #{} of frame #{}",
                    (gg0000 >>> 17) + 1,
                    ovlyBitPosition,
                    frameIndex + 1);
        }
    }

    /**
     * Reads the fully.
     *
     * @param data the data.
     * @throws IOException if the operation cannot be completed.
     */
    private void readFully(short[] data) throws IOException {
        iis.readFully(data, 0, data.length);
    }

    /**
     * Retargetable output stream used to route a cached compressed frame to its current destination.
     *
     * @author Kimi Liu
     */
    private static class CacheOutputStream extends FilterOutputStream {

        /**
         * Creates a new instance.
         */
        public CacheOutputStream() {
            super(null);
        }

        /**
         * Executes the set operation.
         *
         * @param out the out.
         */
        public void set(OutputStream out) {
            this.out = out;
        }

    }

    /**
     * Memory-cache output that retains encoded frame bytes and ignores flush requests during compression.
     *
     * @author Kimi Liu
     */
    private static class FlushlessMemoryCacheImageOutputStream extends MemoryCacheImageOutputStream
            implements BytesWithImageImageDescriptor {

        /**
         * The image descriptor value.
         */
        private final ImageDescriptor imageDescriptor;

        /**
         * Creates a new instance.
         *
         * @param stream          the stream.
         * @param imageDescriptor the image descriptor.
         */
        public FlushlessMemoryCacheImageOutputStream(OutputStream stream, ImageDescriptor imageDescriptor) {
            super(stream);
            this.imageDescriptor = imageDescriptor;
        }

        /**
         * Executes the flush operation.
         *
         * @throws IOException if the operation cannot be completed.
         */
        @Override
        public void flush() throws IOException {
            // defer flush to writeTo()
            Logger.debug(false, "Image", "Ignore invoke of MemoryCacheImageOutputStream.flush()");
        }

        /**
         * Gets the bytes.
         *
         * @return the bytes.
         * @throws IOException if the operation cannot be completed.
         */
        @Override
        public ByteBuffer getBytes() throws IOException {
            byte[] array = new byte[8192];
            int length = 0;
            int read;
            while ((read = this.read(array, length, array.length - length)) > 0) {
                if ((length += read) == array.length)
                    array = Arrays.copyOf(array, array.length << 1);
            }
            return ByteBuffer.wrap(array, 0, length);
        }

        /**
         * Gets the image descriptor.
         *
         * @return the image descriptor.
         */
        @Override
        public ImageDescriptor getImageDescriptor() {
            return imageDescriptor;
        }

    }

    /**
     * Lazy compressed pixel-frame value that caches encoded bytes and can write itself as a DICOM fragment.
     *
     * @author Kimi Liu
     */
    private class CompressedFrame implements Value {

        /**
         * The frame index value.
         */
        private final int frameIndex;

        /**
         * The cacheout value.
         */
        private final CacheOutputStream cacheout = new CacheOutputStream();

        /**
         * The stream length value.
         */
        private int streamLength;

        /**
         * The cache value.
         */
        private MemoryCacheImageOutputStream cache;

        /**
         * Creates a new instance.
         *
         * @param frameIndex the frame index.
         * @throws IOException if the operation cannot be completed.
         */
        public CompressedFrame(int frameIndex) throws IOException {
            this.frameIndex = frameIndex;
        }

        /**
         * Determines whether empty.
         *
         * @return true if the condition is met; otherwise false.
         */
        @Override
        public boolean isEmpty() {
            return false;
        }

        /**
         * Converts this value to bytes.
         *
         * @param vr        the vr.
         * @param bigEndian the big endian.
         * @return the operation result.
         * @throws IOException if the operation cannot be completed.
         */
        @Override
        public byte[] toBytes(VR vr, boolean bigEndian) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            writeTo(out);
            return out.toByteArray();
        }

        /**
         * Writes the to.
         *
         * @param out the out.
         * @param vr  the vr.
         * @throws IOException if the operation cannot be completed.
         */
        @Override
        public void writeTo(ImageOutputStream out, VR vr) throws IOException {
            writeTo(out);
        }

        /**
         * Executes the calc length operation.
         *
         * @param encOpts    the enc opts.
         * @param explicitVR the explicit vr.
         * @param vr         the vr.
         * @return the operation result.
         */
        @Override
        public int calcLength(ImageEncodingOptions encOpts, boolean explicitVR, VR vr) {
            return getEncodedLength(encOpts, explicitVR, vr);
        }

        /**
         * Gets the encoded length.
         *
         * @param encOpts    the enc opts.
         * @param explicitVR the explicit vr.
         * @param vr         the vr.
         * @return the encoded length.
         */
        @Override
        public int getEncodedLength(ImageEncodingOptions encOpts, boolean explicitVR, VR vr) {
            try {
                compress();
            } catch (IOException e) {
                return -1;
            }
            return (streamLength + 1) & ~1;
        }

        /**
         * Writes the to.
         *
         * @param out the out.
         * @throws IOException if the operation cannot be completed.
         */
        private void writeTo(OutputStream out) throws IOException {
            compress();
            try {
                cacheout.set(out);
                long start = System.currentTimeMillis();
                cache.seek(streamLength);
                cache.flushBefore(streamLength);
                if ((streamLength & 1) != 0)
                    out.write(0);
                long end = System.currentTimeMillis();
                Logger.debug(false, "Image", "Flushed frame #{} from memory in {} ms", frameIndex + 1, end - start);
            } finally {
                try {
                    cache.close();
                } catch (IOException ignore) {
                }
                cache = null;
            }
        }

        /**
         * Executes the compress operation.
         *
         * @throws IOException if the operation cannot be completed.
         */
        private void compress() throws IOException {
            if (cache != null)
                return;

            if (ex != null)
                throw ex;

            try {
                BufferedImage bi = Compressor.this.readFrame(frameIndex);
                Compressor.this.extractEmbeddedOverlays(frameIndex, bi);
                if (bitsStored < bitsAllocated)
                    Compressor.this.nullifyUnusedBits(bitsStored, bi);
                if (imageDescriptor.is16BitsAllocated8BitsStored()) {
                    bi = BufferedImages.convertShortsToBytes(bi, null);
                }
                cache = new FlushlessMemoryCacheImageOutputStream(cacheout, imageDescriptor);
                compressor.setOutput(patchJPEGLS != null ? new PatchJPEGLSOutputStream(cache, patchJPEGLS) : cache);
                long start = System.currentTimeMillis();
                compressor.write(null, new IIOImage(bi, null, null), compressParam);
                long end = System.currentTimeMillis();
                streamLength = (int) cache.getStreamPosition();
                if (Logger.isDebugEnabled())
                    Logger.debug(
                            false,
                            "Image",
                            "Compressed frame #{} {}:1 in {} ms",
                            frameIndex + 1,
                            (float) sizeOf(bi) / streamLength,
                            end - start);
                Compressor.this.verify(cache, frameIndex);
            } catch (IOException ex) {
                cache = null;
                Compressor.this.ex = ex;
                throw ex;
            }
        }

    }

}
