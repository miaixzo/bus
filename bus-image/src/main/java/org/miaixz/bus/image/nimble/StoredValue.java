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
package org.miaixz.bus.image.nimble;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.nimble.opencv.ImageCV;
import org.miaixz.bus.image.nimble.stream.ImageDescriptor;
import org.miaixz.bus.opencv.core.Core;
import org.miaixz.bus.opencv.core.CvType;
import org.miaixz.bus.opencv.core.Mat;
import org.miaixz.bus.opencv.core.Scalar;

/**
 * Interprets stored integer pixel samples and supplies shared lookup ramps for image rendering. Signed and unsigned
 * sample interpretation does not allocate native images; lookup ramps are created only when requested.
 *
 * @author Kimi Liu
 */
public abstract class StoredValue {

    /**
     * Constructs a new {@code StoredValue} instance.
     */
    public StoredValue() {
        // No initialization required.
    }

    /**
     * Checks whether native signed samples must be shifted before interpreting their sign bit.
     *
     * @param desc pixel layout from the dataset
     * @return true when the native decoder must read unsigned containers
     */
    static boolean needsUnsignedDecoding(ImageDescriptor desc) {
        return desc.isSigned() && desc.getHighBit() + 1 > desc.getBitsStored();
    }

    /**
     * Interprets decoded integer samples using the stored bit field and signedness of the dataset. Native frames retain
     * embedded overlay planes until rendering. Compressed samples of matching sign are saturated rather than wrapped
     * when lossy decoding overshoots the stored range.
     *
     * @param image          decoded matrix, released only when replaced
     * @param desc           pixel layout from the dataset
     * @param nativeEncoding whether samples are native or run-length encoded
     * @return the input when already valid, otherwise its normalized replacement
     */
    static ImageCV normalize(ImageCV image, ImageDescriptor desc, boolean nativeEncoding) {
        int depth = image.depth();
        if (image.empty() || depth > CvType.CV_32S || desc.getBitsStored() < 1) {
            return image;
        }
        boolean binary = desc.getBitsAllocated() == 1;
        if (binary && depth != CvType.CV_8U) {
            return image;
        }
        if (!binary && nativeEncoding && !desc.getEmbeddedOverlay().isEmpty()) {
            return image;
        }
        int width = (int) image.elemSize1() * Byte.SIZE;
        int bits = Math.min(desc.getBitsStored(), width);
        int shift = nativeEncoding && desc.getHighBit() < width ? Math.max(0, desc.getHighBit() + 1 - bits) : 0;
        boolean signed = desc.isSigned() && !binary;
        boolean decodedSigned = depth == CvType.CV_8S || depth == CvType.CV_16S || depth == CvType.CV_32S;
        int target = signed ? (bits <= 16 ? CvType.CV_16S : CvType.CV_32S)
                : (width == 8 ? CvType.CV_8U : width == 16 ? CvType.CV_16U : CvType.CV_32S);
        long sign = 1L << (bits - 1);
        long low = signed ? -sign : 0;
        long high = signed ? sign - 1 : 2 * sign - 1;
        if (shift == 0 && depth == target) {
            if (signed && bits == width || !signed && width < Integer.SIZE && bits == width) {
                return image;
            }
            Mat flat = image.channels() == 1 ? image : image.reshape(1);
            try {
                var range = Core.minMaxLoc(flat);
                if (range.minVal >= low && range.maxVal <= high) {
                    return image;
                }
            } finally {
                if (flat != image) {
                    flat.release();
                }
            }
        }

        ImageCV result = new ImageCV();
        try {
            if (binary || (!nativeEncoding && decodedSigned == signed)) {
                Core.min(image, Scalar.all(high), result);
                Core.max(result, Scalar.all(low), result);
            } else {
                unpack(image, result, bits, shift, signed, target);
            }
        } catch (RuntimeException | Error failure) {
            result.release();
            throw failure;
        }
        image.release();
        return result;
    }

    /**
     * Extracts aligned samples in row order, using logical shifts before two's-complement sign extension. Unsigned
     * 32-bit values exceeding the signed integer range require double precision to preserve all significant bits.
     *
     * @param source decoded image with integer storage
     * @param result destination receiving the interpreted values
     * @param bits   number of significant bits per sample
     * @param shift  number of unused low bits
     * @param signed whether the stored field represents a signed integer
     * @param target output depth for integer values
     */
    private static void unpack(ImageCV source, ImageCV result, int bits, int shift, boolean signed, int target) {
        int count = Math.multiplyExact(source.cols(), source.channels());
        Mat integers = new Mat();
        try {
            source.convertTo(integers, CvType.CV_32S);
            int[] row = new int[count];
            int extension = Integer.SIZE - bits;
            boolean wide = !signed && bits == Integer.SIZE;
            if (wide) {
                result.create(source.rows(), source.cols(), CvType.CV_64FC(source.channels()));
            }
            double[] unsigned = wide ? new double[count] : null;
            for (int y = 0; y < source.rows(); y++) {
                integers.get(y, 0, row);
                for (int x = 0; x < count; x++) {
                    int field = (row[x] >>> shift) << extension;
                    if (wide) {
                        unsigned[x] = Integer.toUnsignedLong(field);
                    } else {
                        row[x] = signed ? field >> extension : field >>> extension;
                    }
                }
                if (wide) {
                    result.put(y, 0, unsigned);
                } else {
                    integers.put(y, 0, row);
                }
            }
            if (!wide) {
                integers.convertTo(result, target);
            }
        } finally {
            integers.release();
        }
    }

    /**
     * Returns the largest sample representable by this stored bit depth.
     *
     * @return the maximum stored sample value
     */
    public abstract int maxValue();

    /**
     * Returns the smallest sample representable by this stored bit depth.
     *
     * @return the minimum stored sample value
     */
    public abstract int minValue();

    /**
     * Selects signed or unsigned interpretation from the dataset's pixel representation and stored bit depth.
     *
     * @param attrs the dataset supplying Bits Stored, Bits Allocated and Pixel Representation
     * @return the interpreter for the stored pixel values
     * @throws NullPointerException if the dataset is null
     */
    public static StoredValue valueOf(Attributes attrs) {
        int bitsStored = attrs.getInt(Tag.BitsStored, 0);
        if (bitsStored == 0)
            bitsStored = attrs.getInt(Tag.BitsAllocated, 8);
        return attrs.getInt(Tag.PixelRepresentation, 0) != 0 ? new Signed(bitsStored) : new Unsigned(bitsStored);
    }

    /**
     * Interprets the stored bits of a pixel as a signed or unsigned integer sample.
     *
     * @param pixel the pixel bit pattern
     * @return the interpreted sample value
     */
    public abstract int valueOf(int pixel);

    /**
     * Returns a shared one-row ramp for a single-channel 8-bit or 16-bit integer OpenCV type. Values follow unsigned
     * bit-pattern order, so signed ramps contain nonnegative values followed by negative values. Unsupported types
     * return null without initializing the cache or allocating a native image.
     *
     * @param cvType the complete OpenCV pixel type, including its channel count
     * @return the cached ramp, or null for unsupported pixel types; callers must not modify or release the ramp
     */
    static ImageCV ramp(int cvType) {
        if (CvType.channels(cvType) != 1 || CvType.depth(cvType) > CvType.CV_16S) {
            return null;
        }
        return RampCache.RAMPS.computeIfAbsent(cvType, StoredValue::createRamp);
    }

    /**
     * Allocates a ramp containing every bit pattern of a supported integer type in native lookup-table index order.
     *
     * @param cvType the single-channel 8-bit or 16-bit integer OpenCV type
     * @return the new native image owned exclusively by the shared cache
     */
    private static ImageCV createRamp(int cvType) {
        boolean sixteenBits = CvType.depth(cvType) >= CvType.CV_16U;
        int size = sixteenBits ? 1 << 16 : 1 << 8;
        var ramp = new ImageCV(1, size, cvType);
        if (sixteenBits) {
            short[] values = new short[size];
            for (int i = 0; i < size; i++) {
                values[i] = (short) i;
            }
            ramp.put(0, 0, values);
        } else {
            byte[] values = new byte[size];
            for (int i = 0; i < size; i++) {
                values[i] = (byte) i;
            }
            ramp.put(0, 0, values);
        }
        return ramp;
    }

    /**
     * Lazily owns shared native ramps without initializing a cache during ordinary pixel interpretation.
     */
    private static final class RampCache {

        /**
         * Shared ramps indexed by complete OpenCV type; cached images must never be modified or released by callers.
         */
        private static final Map<Integer, ImageCV> RAMPS = new ConcurrentHashMap<>();

        /**
         * Prevents construction of the cache holder.
         */
        private RampCache() {
            // No initialization required.
        }

    }

    /**
     * Interprets stored pixel bits as an unsigned integer and exposes the corresponding value range.
     */
    public static class Unsigned extends StoredValue {

        /**
         * The mask value.
         */
        private final int mask;

        /**
         * Creates a new instance.
         *
         * @param bitsStored the bits stored.
         */
        public Unsigned(int bitsStored) {
            this.mask = (1 << bitsStored) - 1;
        }

        /**
         * Executes the max value operation.
         *
         * @return the operation result.
         */
        @Override
        public int maxValue() {
            return mask;
        }

        /**
         * Executes the min value operation.
         *
         * @return the operation result.
         */
        @Override
        public int minValue() {
            return 0;
        }

        /**
         * Executes the value of operation.
         *
         * @param pixel the pixel.
         * @return the operation result.
         */
        @Override
        public int valueOf(int pixel) {
            return pixel & mask;
        }

    }

    /**
     * Interprets stored pixel bits using sign extension and exposes the corresponding signed value range.
     */
    public static class Signed extends StoredValue {

        /**
         * The bits stored value.
         */
        private final int bitsStored;

        /**
         * The shift value.
         */
        private final int shift;

        /**
         * Creates a new instance.
         *
         * @param bitsStored the bits stored.
         */
        public Signed(int bitsStored) {
            this.bitsStored = bitsStored;
            this.shift = 32 - bitsStored;
        }

        /**
         * Executes the max value operation.
         *
         * @return the operation result.
         */
        @Override
        public int maxValue() {
            return (1 << (bitsStored - 1)) - 1;
        }

        /**
         * Executes the min value operation.
         *
         * @return the operation result.
         */
        @Override
        public int minValue() {
            return -(1 << (bitsStored - 1));
        }

        /**
         * Executes the value of operation.
         *
         * @param pixel the pixel.
         * @return the operation result.
         */
        @Override
        public int valueOf(int pixel) {
            return pixel << shift >> shift;
        }

    }

}
