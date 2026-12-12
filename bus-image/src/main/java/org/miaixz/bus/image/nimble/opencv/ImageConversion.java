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
package org.miaixz.bus.image.nimble.opencv;

import java.awt.*;
import java.awt.color.ColorSpace;
import java.awt.geom.AffineTransform;
import java.awt.image.*;
import java.util.Arrays;
import java.util.Hashtable;
import java.util.List;

import org.miaixz.bus.opencv.core.Core;
import org.miaixz.bus.opencv.core.CvType;
import org.miaixz.bus.opencv.core.Mat;
import org.miaixz.bus.opencv.core.MatOfInt;

/**
 * Conversions between OpenCV Mat and Java2D images (gray and RGB, all OpenCV depths).
 *
 * @author Kimi Liu
 */
public class ImageConversion {

    /**
     * Band offsets for interleaved RGB data.
     */
    private static final int[] RGB_OFFSETS = { 0, 1, 2 };

    /**
     * Band offsets for interleaved BGR data.
     */
    private static final int[] BGR_OFFSETS = { 2, 1, 0 };

    /**
     * Band offsets used by three-bank planar RGB data.
     */
    private static final int[] BANDED_RGB_OFFSETS = { 0, 0, 0 };

    /**
     * Creates an image converter with no per-instance state.
     */
    public ImageConversion() {
        // No initialization required.
    }

    /**
     * Converts a Mat to a BufferedImage. Supports 1 channel (gray) and 3 channels (BGR) for all OpenCV depths.
     *
     * @param matrix the Mat to convert, may be null
     * @return the BufferedImage, or null if input is null
     * @throws UnsupportedOperationException if the Mat has an unsupported format
     */
    public static BufferedImage toBufferedImage(Mat matrix) {
        if (matrix == null) {
            return null;
        }
        int cols = matrix.cols();
        int rows = matrix.rows();
        int type = matrix.type();
        int channels = CvType.channels(type);
        int bpp = (CvType.ELEM_SIZE(type) * 8) / channels;
        int dataType = convertToDataType(type);

        ColorModel colorModel = createColorModel(channels, bpp, dataType);
        WritableRaster raster = createRaster(colorModel, channels, cols, rows, dataType);
        populateRasterFromMat(matrix, raster);
        return new BufferedImage(colorModel, raster, false, null);
    }

    /**
     * Converts a planar image to a buffered image.
     *
     * @param matrix the planar image to convert, or {@code null}
     * @return the converted image, or {@code null} when the input is {@code null}
     */
    public static BufferedImage toBufferedImage(PlanarImage matrix) {
        return matrix == null ? null : toBufferedImage(matrix.toMat());
    }

    /**
     * Releases the native memory of a Mat, ignoring null.
     *
     * @param mat the matrix to release, or {@code null}
     */
    public static void releaseMat(Mat mat) {
        if (mat != null) {
            mat.release();
        }
    }

    /**
     * Releases the native memory of a PlanarImage, ignoring null.
     *
     * @param img the planar image to release, or {@code null}
     */
    public static void releasePlanarImage(PlanarImage img) {
        if (img != null) {
            img.release();
        }
    }

    /**
     * Converts an OpenCV type to the corresponding DataBuffer type.
     *
     * @param cvType the OpenCV matrix type
     * @return the corresponding {@link DataBuffer} type constant
     * @throws UnsupportedOperationException if the depth is not supported
     */
    public static int convertToDataType(int cvType) {
        return switch (CvType.depth(cvType)) {
            case CvType.CV_8U, CvType.CV_8S, CvType.CV_Bool -> DataBuffer.TYPE_BYTE;
            case CvType.CV_16U -> DataBuffer.TYPE_USHORT;
            case CvType.CV_16S -> DataBuffer.TYPE_SHORT;
            case CvType.CV_32S -> DataBuffer.TYPE_INT;
            case CvType.CV_32F -> DataBuffer.TYPE_FLOAT;
            case CvType.CV_64F -> DataBuffer.TYPE_DOUBLE;
            default -> throw new UnsupportedOperationException("Unsupported CvType value: " + cvType);
        };
    }

    /**
     * Copies a boolean matrix to unsigned byte depth so its zero and one samples can be read through the Java bindings.
     * Other depths and null are returned unchanged. The caller owns and must release the result only when it differs
     * from the input; the input is never modified or released.
     *
     * @param matrix source matrix, or null
     * @return an unsigned byte copy for boolean depth, otherwise the supplied matrix
     */
    public static Mat boolToByteDepth(Mat matrix) {
        if (matrix == null || CvType.depth(matrix.type()) != CvType.CV_Bool) {
            return matrix;
        }
        Mat converted = new Mat();
        try {
            matrix.convertTo(converted, CvType.CV_8UC(matrix.channels()));
            return converted;
        } catch (RuntimeException | Error failure) {
            converted.release();
            throw failure;
        }
    }

    /**
     * Converts a rendered image to an OpenCV matrix using BGR channel order.
     *
     * @param img the image to convert
     * @return the converted matrix
     */
    public static ImageCV toMat(RenderedImage img) {
        return toMat(img, null, true, false);
    }

    /**
     * Converts a region of a rendered image to an OpenCV matrix using BGR channel order.
     *
     * @param img    the image to convert
     * @param region the source region, or {@code null} for the complete image
     * @return the converted matrix
     */
    public static ImageCV toMat(RenderedImage img, Rectangle region) {
        return toMat(img, region, true, false);
    }

    /**
     * Converts a region of a rendered image to an OpenCV matrix.
     *
     * @param img    the image to convert
     * @param region the source region, or {@code null} for the complete image
     * @param toBGR  whether three-channel pixels should use BGR order
     * @return the converted matrix
     */
    public static ImageCV toMat(RenderedImage img, Rectangle region, boolean toBGR) {
        return toMat(img, region, toBGR, false);
    }

    /**
     * Converts a RenderedImage to a Mat. Tightly packed rasters are copied in one native call; any other layout (packed
     * int pixels, sub-images, padded rows) is read through the Raster API.
     *
     * @param img            the image to convert
     * @param region         the region to convert, null for the whole image
     * @param toBGR          true to order the channels of 3-band images as BGR, false for RGB
     * @param forceShortType true to store 16-bit unsigned samples as signed short
     * @return the converted image
     */
    public static ImageCV toMat(RenderedImage img, Rectangle region, boolean toBGR, boolean forceShortType) {
        Raster raster = getRaster(img, region);
        SampleModel sampleModel = raster.getSampleModel();
        if (isBinary(sampleModel)) {
            return createBinaryMat(raster);
        }
        if (sampleModel instanceof ComponentSampleModel model && isTightlyPacked(raster, model)) {
            return fromPackedBuffer(raster, model, toBGR, forceShortType);
        }
        return fromSamples(raster, toBGR, forceShortType);
    }

    /**
     * Returns the bounds of a planar image.
     *
     * @param img the image whose bounds are requested
     * @return a rectangle covering the complete image
     */
    public static Rectangle getBounds(PlanarImage img) {
        return new Rectangle(0, 0, img.width(), img.height());
    }

    /**
     * Renders a RenderedImage into a new BufferedImage of the given type.
     *
     * @param src       the source image
     * @param imageType the target {@link BufferedImage} type
     * @return the rendered buffered image
     */
    public static BufferedImage convertTo(RenderedImage src, int imageType) {
        var dst = new BufferedImage(src.getWidth(), src.getHeight(), imageType);
        var g2d = dst.createGraphics();
        try {
            g2d.drawRenderedImage(src, new AffineTransform());
        } finally {
            g2d.dispose();
        }
        return dst;
    }

    /**
     * True for 1 bit per pixel, single band sample models.
     *
     * @param sm the sample model to inspect
     * @return {@code true} when the model represents one-bit single-band pixels
     */
    public static boolean isBinary(SampleModel sm) {
        return sm instanceof MultiPixelPackedSampleModel model && model.getPixelBitStride() == 1
                && sm.getNumBands() == 1;
    }

    /**
     * Returns the image itself when it is a BufferedImage, otherwise copies it into one.
     *
     * @param img the rendered image to convert
     * @return the original buffered image or a converted copy
     */
    public static BufferedImage convertRenderedImage(RenderedImage img) {
        if (img == null) {
            return null;
        }
        if (img instanceof BufferedImage bufferedImage) {
            return bufferedImage;
        }
        ColorModel cm = img.getColorModel();
        WritableRaster raster = cm.createCompatibleWritableRaster(img.getWidth(), img.getHeight());
        var result = new BufferedImage(cm, raster, cm.isAlphaPremultiplied(), createImageProperties(img));
        img.copyData(raster);
        return result;
    }

    /**
     * Unpacks 1-bit pixels into one byte per pixel (0 or 1).
     *
     * @param raster the binary raster
     * @param rect   the region to unpack
     * @return unpacked pixel values
     * @throws IllegalArgumentException if the raster is not binary
     */
    public static byte[] getUnpackedBinaryData(Raster raster, Rectangle rect) {
        SampleModel sm = raster.getSampleModel();
        if (!isBinary(sm)) {
            throw new IllegalArgumentException("Not a binary raster!");
        }
        var mpp = (MultiPixelPackedSampleModel) sm;
        DataBuffer dataBuffer = raster.getDataBuffer();

        int dx = rect.x - raster.getSampleModelTranslateX();
        int dy = rect.y - raster.getSampleModelTranslateY();
        int lineStride = mpp.getScanlineStride();
        int eltOffset = dataBuffer.getOffset() + mpp.getOffset(dx, dy);
        int bitOffset = mpp.getBitOffset(dx);

        byte[] result = new byte[rect.width * rect.height];
        if (dataBuffer instanceof DataBufferByte buffer) {
            unpackBits(buffer.getData(), rect, eltOffset, bitOffset, lineStride, result);
        } else if (dataBuffer instanceof DataBufferShort buffer) {
            unpackBits(buffer.getData(), rect, eltOffset, bitOffset, lineStride, result);
        } else if (dataBuffer instanceof DataBufferUShort buffer) {
            unpackBits(buffer.getData(), rect, eltOffset, bitOffset, lineStride, result);
        } else if (dataBuffer instanceof DataBufferInt buffer) {
            unpackBits(buffer.getData(), rect, eltOffset, bitOffset, lineStride, result);
        }
        return result;
    }

    /**
     * Creates a Java2D color model compatible with a grayscale or RGB OpenCV matrix.
     *
     * @param channels number of matrix channels
     * @param bpp      bits per channel
     * @param dataType Java2D data-buffer type
     * @return compatible color model
     * @throws UnsupportedOperationException if the channel count is unsupported
     */
    private static ColorModel createColorModel(int channels, int bpp, int dataType) {
        return switch (channels) {
            case 1 -> new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_GRAY), new int[] { bpp }, false,
                    true, Transparency.OPAQUE, dataType);
            case 3 -> new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_sRGB), new int[] { bpp, bpp, bpp },
                    false, false, Transparency.OPAQUE, dataType);
            default -> throw new UnsupportedOperationException("No implementation to handle " + channels + " channels");
        };
    }

    /**
     * Creates a writable raster whose memory layout matches the source matrix.
     *
     * @param colorModel compatible color model
     * @param channels   number of channels
     * @param cols       raster width
     * @param rows       raster height
     * @param dataType   Java2D data-buffer type
     * @return writable raster
     */
    private static WritableRaster createRaster(ColorModel colorModel, int channels, int cols, int rows, int dataType) {
        if (channels == 1) {
            return colorModel.createCompatibleWritableRaster(cols, rows);
        }
        // Interleaved BGR layout matching the OpenCV memory order, for every data type
        var sampleModel = new PixelInterleavedSampleModel(dataType, cols, rows, channels, cols * channels, BGR_OFFSETS);
        return Raster.createWritableRaster(sampleModel, null);
    }

    /**
     * Copies matrix samples into the primitive array backing a raster.
     *
     * @param matrix source matrix
     * @param raster destination raster
     * @throws UnsupportedOperationException if the raster uses an unsupported buffer type
     */
    private static void populateRasterFromMat(Mat matrix, WritableRaster raster) {
        DataBuffer buf = raster.getDataBuffer();
        if (buf instanceof DataBufferByte buffer) {
            Mat bytes = boolToByteDepth(matrix);
            try {
                bytes.get(0, 0, buffer.getData());
            } finally {
                if (bytes != matrix) {
                    bytes.release();
                }
            }
        } else if (buf instanceof DataBufferUShort buffer) {
            matrix.get(0, 0, buffer.getData());
        } else if (buf instanceof DataBufferShort buffer) {
            matrix.get(0, 0, buffer.getData());
        } else if (buf instanceof DataBufferInt buffer) {
            matrix.get(0, 0, buffer.getData());
        } else if (buf instanceof DataBufferFloat buffer) {
            matrix.get(0, 0, buffer.getData());
        } else if (buf instanceof DataBufferDouble buffer) {
            matrix.get(0, 0, buffer.getData());
        } else {
            throw new UnsupportedOperationException("Unsupported DataBuffer type: " + buf.getClass().getSimpleName());
        }
    }

    /**
     * Obtains raster data for an optional region, avoiding a copy for a complete buffered image.
     *
     * @param img    source image
     * @param region requested region, or null for the complete image
     * @return source raster or copied raster data
     */
    private static Raster getRaster(RenderedImage img, Rectangle region) {
        if (region != null) {
            return img.getData(region);
        }
        return img instanceof BufferedImage bufferedImage ? bufferedImage.getRaster() : img.getData();
    }

    /**
     * Tests whether raster samples are stored consecutively without origin offsets or row padding.
     *
     * @param raster raster to inspect
     * @param model  component sample model
     * @return {@code true} when the backing buffer can be copied directly
     */
    private static boolean isTightlyPacked(Raster raster, ComponentSampleModel model) {
        DataBuffer buffer = raster.getDataBuffer();
        int bands = model.getNumBands();
        int width = raster.getWidth();
        boolean originAtZero = raster.getMinX() == raster.getSampleModelTranslateX()
                && raster.getMinY() == raster.getSampleModelTranslateY()
                && Arrays.stream(buffer.getOffsets()).allMatch(offset -> offset == 0);
        if (!originAtZero) {
            return false;
        }
        if (model instanceof BandedSampleModel) {
            return bands == 3 && buffer instanceof DataBufferByte && buffer.getNumBanks() == 3
                    && model.getScanlineStride() == width && Arrays.equals(model.getBandOffsets(), BANDED_RGB_OFFSETS);
        }
        return buffer.getNumBanks() == 1 && model.getPixelStride() == bands
                && model.getScanlineStride() == width * bands;
    }

    /**
     * Converts a tightly packed component raster by copying its primitive backing buffer.
     *
     * @param raster         source raster
     * @param model          source component layout
     * @param toBGR          whether three-channel output should use BGR order
     * @param forceShortType whether unsigned-short input should be interpreted as signed short
     * @return converted OpenCV image
     */
    private static ImageCV fromPackedBuffer(
            Raster raster,
            ComponentSampleModel model,
            boolean toBGR,
            boolean forceShortType) {
        int rows = raster.getHeight();
        int cols = raster.getWidth();
        int channels = model.getNumBands();
        DataBuffer buffer = raster.getDataBuffer();

        ImageCV mat;
        if (buffer instanceof DataBufferByte bufferByte) {
            if (model instanceof BandedSampleModel) {
                return createBandedRGBMat(bufferByte, rows, cols, toBGR);
            }
            mat = new ImageCV(rows, cols, CvType.CV_8UC(channels));
            mat.put(0, 0, bufferByte.getData());
        } else if (buffer instanceof DataBufferUShort bufferUShort) {
            int type = forceShortType ? CvType.CV_16SC(channels) : CvType.CV_16UC(channels);
            mat = new ImageCV(rows, cols, type);
            mat.put(0, 0, bufferUShort.getData());
        } else if (buffer instanceof DataBufferShort bufferShort) {
            mat = new ImageCV(rows, cols, CvType.CV_16SC(channels));
            mat.put(0, 0, bufferShort.getData());
        } else if (buffer instanceof DataBufferInt bufferInt) {
            mat = new ImageCV(rows, cols, CvType.CV_32SC(channels));
            mat.put(0, 0, bufferInt.getData());
        } else if (buffer instanceof DataBufferFloat bufferFloat) {
            mat = new ImageCV(rows, cols, CvType.CV_32FC(channels));
            mat.put(0, 0, bufferFloat.getData());
        } else if (buffer instanceof DataBufferDouble bufferDouble) {
            mat = new ImageCV(rows, cols, CvType.CV_64FC(channels));
            mat.put(0, 0, bufferDouble.getData());
        } else {
            return fromSamples(raster, toBGR, forceShortType);
        }
        return applyColorConversion(mat, model.getBandOffsets(), toBGR);
    }

    /**
     * Converts an arbitrary raster through the Raster sample API in band order.
     *
     * @param raster         source raster
     * @param toBGR          whether three-channel output should use BGR order
     * @param forceShortType whether 16-bit integer input should use signed depth
     * @return converted OpenCV image
     */
    private static ImageCV fromSamples(Raster raster, boolean toBGR, boolean forceShortType) {
        int rows = raster.getHeight();
        int cols = raster.getWidth();
        int bands = raster.getNumBands();
        int x = raster.getMinX();
        int y = raster.getMinY();
        int transferType = raster.getTransferType();

        ImageCV mat;
        if (transferType == DataBuffer.TYPE_FLOAT) {
            mat = new ImageCV(rows, cols, CvType.CV_32FC(bands));
            mat.put(0, 0, raster.getPixels(x, y, cols, rows, (float[]) null));
        } else if (transferType == DataBuffer.TYPE_DOUBLE) {
            mat = new ImageCV(rows, cols, CvType.CV_64FC(bands));
            mat.put(0, 0, raster.getPixels(x, y, cols, rows, (double[]) null));
        } else {
            int[] pixels = raster.getPixels(x, y, cols, rows, (int[]) null);
            int depth = integerDepth(raster, forceShortType);
            if (depth == CvType.CV_16U || depth == CvType.CV_16S) {
                // Keeps the 16 bits as stored, like the packed path, instead of saturating on conversion
                mat = new ImageCV(rows, cols, CvType.makeType(depth, bands));
                mat.put(0, 0, toShorts(pixels));
            } else {
                try (var samples = new ImageCV(rows, cols, CvType.CV_32SC(bands))) {
                    samples.put(0, 0, pixels);
                    mat = new ImageCV();
                    samples.convertTo(mat, CvType.makeType(depth, bands));
                }
            }
        }
        return toBGR && bands == 3 ? swapRedBlue(mat) : mat;
    }

    /**
     * Narrows integer samples while preserving their low 16 bits.
     *
     * @param pixels integer samples
     * @return short samples
     */
    private static short[] toShorts(int[] pixels) {
        var shorts = new short[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            shorts[i] = (short) pixels[i];
        }
        return shorts;
    }

    /**
     * Chooses an OpenCV integer depth from raster sample sizes and signedness.
     *
     * @param raster         source raster
     * @param forceShortType whether 16-bit input should be treated as signed
     * @return OpenCV depth constant
     */
    private static int integerDepth(Raster raster, boolean forceShortType) {
        int maxBits = Arrays.stream(raster.getSampleModel().getSampleSize()).max().orElse(8);
        if (maxBits <= 8) {
            return CvType.CV_8U;
        }
        if (maxBits <= 16) {
            boolean signed = forceShortType || raster.getTransferType() == DataBuffer.TYPE_SHORT;
            return signed ? CvType.CV_16S : CvType.CV_16U;
        }
        return CvType.CV_32S;
    }

    /**
     * Expands a one-bit raster into an eight-bit single-channel matrix.
     *
     * @param raster binary raster
     * @return unpacked matrix
     */
    private static ImageCV createBinaryMat(Raster raster) {
        var mat = new ImageCV(raster.getHeight(), raster.getWidth(), CvType.CV_8UC1);
        mat.put(0, 0, getUnpackedBinaryData(raster, raster.getBounds()));
        return mat;
    }

    /**
     * Merges three byte banks from a planar RGB raster into an interleaved matrix.
     *
     * @param bufferByte planar byte buffer
     * @param rows       image height
     * @param cols       image width
     * @param toBGR      whether output channels should be ordered BGR
     * @return interleaved three-channel matrix
     */
    private static ImageCV createBandedRGBMat(DataBufferByte bufferByte, int rows, int cols, boolean toBGR) {
        var b = new Mat(rows, cols, CvType.CV_8UC1);
        var g = new Mat(rows, cols, CvType.CV_8UC1);
        var r = new Mat(rows, cols, CvType.CV_8UC1);
        try {
            b.put(0, 0, bufferByte.getData(2));
            g.put(0, 0, bufferByte.getData(1));
            r.put(0, 0, bufferByte.getData(0));
            var result = new ImageCV(rows, cols, CvType.CV_8UC3);
            Core.merge(toBGR ? List.of(b, g, r) : List.of(r, g, b), result);
            return result;
        } finally {
            b.release();
            g.release();
            r.release();
        }
    }

    /**
     * Swaps red and blue when the source band offsets differ from the requested channel order.
     *
     * @param mat     source matrix
     * @param offsets source band offsets
     * @param toBGR   whether BGR output is requested
     * @return original or channel-swapped matrix
     */
    private static ImageCV applyColorConversion(ImageCV mat, int[] offsets, boolean toBGR) {
        boolean swap = Arrays.equals(offsets, toBGR ? RGB_OFFSETS : BGR_OFFSETS);
        return swap ? swapRedBlue(mat) : mat;
    }

    /**
     * Swaps red and blue in one native pass and releases the source matrix.
     *
     * @param mat source three-channel matrix
     * @return matrix with red and blue exchanged
     */
    private static ImageCV swapRedBlue(ImageCV mat) {
        var swapped = new ImageCV(mat.size(), mat.type());
        var fromTo = new MatOfInt(0, 2, 1, 1, 2, 0);
        try {
            Core.mixChannels(List.of(mat), List.of(swapped), fromTo);
        } finally {
            fromTo.release();
            mat.release();
        }
        return swapped;
    }

    /**
     * Copies defined image properties into the legacy table expected by {@link BufferedImage}.
     *
     * @param img source image
     * @return copied properties, or null when none are defined
     */
    private static Hashtable<String, Object> createImageProperties(RenderedImage img) {
        String[] keys = img.getPropertyNames();
        if (keys == null || keys.length == 0) {
            return null;
        }
        var properties = new Hashtable<String, Object>(keys.length);
        for (String key : keys) {
            properties.put(key, img.getProperty(key));
        }
        return properties;
    }

    /**
     * Unpacks a region from a byte-backed one-bit raster.
     *
     * @param data       packed source words
     * @param rect       region dimensions
     * @param eltOffset  first source element
     * @param bitOffset  first bit within the source element
     * @param lineStride source elements per scan line
     * @param result     destination bytes
     */
    private static void unpackBits(
            byte[] data,
            Rectangle rect,
            int eltOffset,
            int bitOffset,
            int lineStride,
            byte[] result) {
        int k = 0;
        for (int y = 0; y < rect.height; y++) {
            int bit = eltOffset * 8 + bitOffset;
            for (int x = 0; x < rect.width; x++, bit++) {
                result[k++] = (byte) ((data[bit >> 3] >> (7 - (bit & 7))) & 1);
            }
            eltOffset += lineStride;
        }
    }

    /**
     * Unpacks a region from a short-backed one-bit raster.
     *
     * @param data       packed source words
     * @param rect       region dimensions
     * @param eltOffset  first source element
     * @param bitOffset  first bit within the source element
     * @param lineStride source elements per scan line
     * @param result     destination bytes
     */
    private static void unpackBits(
            short[] data,
            Rectangle rect,
            int eltOffset,
            int bitOffset,
            int lineStride,
            byte[] result) {
        int k = 0;
        for (int y = 0; y < rect.height; y++) {
            int bit = eltOffset * 16 + bitOffset;
            for (int x = 0; x < rect.width; x++, bit++) {
                result[k++] = (byte) ((data[bit >> 4] >> (15 - (bit & 15))) & 1);
            }
            eltOffset += lineStride;
        }
    }

    /**
     * Unpacks a region from an integer-backed one-bit raster.
     *
     * @param data       packed source words
     * @param rect       region dimensions
     * @param eltOffset  first source element
     * @param bitOffset  first bit within the source element
     * @param lineStride source elements per scan line
     * @param result     destination bytes
     */
    private static void unpackBits(
            int[] data,
            Rectangle rect,
            int eltOffset,
            int bitOffset,
            int lineStride,
            byte[] result) {
        int k = 0;
        for (int y = 0; y < rect.height; y++) {
            int bit = eltOffset * 32 + bitOffset;
            for (int x = 0; x < rect.width; x++, bit++) {
                result[k++] = (byte) ((data[bit >> 5] >> (31 - (bit & 31))) & 1);
            }
            eltOffset += lineStride;
        }
    }

}
