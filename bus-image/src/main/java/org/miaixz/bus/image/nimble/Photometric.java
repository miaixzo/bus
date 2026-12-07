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

import java.awt.color.ColorSpace;
import java.awt.image.BandedSampleModel;
import java.awt.image.ColorModel;
import java.awt.image.PixelInterleavedSampleModel;
import java.awt.image.SampleModel;

import org.miaixz.bus.image.UID;
import org.miaixz.bus.image.galaxy.data.Attributes;

/**
 * DICOM photometric interpretations with color-model, sampling-layout and compression-mapping behavior.
 *
 * @author Kimi Liu
 */
public enum Photometric {

    /**
     * The monochrome1 value.
     */
    MONOCHROME1(true, true, false, false) {

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            return ColorModelFactory.createMonochromeColorModel(bits, dataType);
        }

    },
    /**
     * The monochrome2 value.
     */
    MONOCHROME2(true, false, false, false) {

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            return ColorModelFactory.createMonochromeColorModel(bits, dataType);
        }

    },
    /**
     * The palette color value.
     */
    PALETTE_COLOR(false, false, false, false) {

        /**
         * Returns a string representation of this photometric interpretation.
         *
         * @return a string representation of this photometric interpretation
         */
        @Override
        public String toString() {
            return "PALETTE COLOR";
        }

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            return ColorModelFactory.createPaletteColorModel(bits, dataType, cspace, ds);
        }

    },
    /**
     * The rgb value.
     */
    RGB(false, false, false, false) {

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            return ColorModelFactory.createRGBColorModel(bits, dataType, cspace);
        }

        /**
         * Returns the photometric interpretation used with the given transfer syntax.
         *
         * @param tsuid the transfer syntax UID
         * @return the effective photometric interpretation
         */
        @Override
        public Photometric compress(String tsuid) {
            switch (UID.from(tsuid)) {
                case UID.JPEGBaseline8Bit:
                case UID.JPEGExtended12Bit:
                    return YBR_FULL_422;

                case UID.JPEGSpectralSelectionNonHierarchical68:
                case UID.JPEGFullProgressionNonHierarchical1012:
                    return YBR_FULL;

                case UID.JPEG2000Lossless:
                case UID.JPEG2000MCLossless:
                case UID.HTJ2KLossless:
                case UID.HTJ2KLosslessRPCL:
                    return YBR_RCT;

                case UID.JPEG2000:
                case UID.JPEG2000MC:
                case UID.HTJ2K:
                    return YBR_ICT;

                case UID.JPEGXL:
                case UID.JPEGXLLossless:
                case UID.JPEGXLJPEGRecompression:
                    return XYB;
            }
            return this;
        }

    },
    /**
     * The ybr full value.
     */
    YBR_FULL(false, false, true, false) {

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            return ColorModelFactory.createYBRFullColorModel(bits, dataType, new YBRColorSpace(cspace, YBR.FULL));
        }

    },
    /**
     * The ybr full 422 value.
     */
    YBR_FULL_422(false, false, true, true) {

        /**
         * Returns the number of bytes occupied by a frame with the given dimensions and sample layout.
         *
         * @param w             the width
         * @param h             the height
         * @param samples       the number of samples per pixel
         * @param bitsAllocated the number of allocated bits
         * @return the frame length in bytes
         */
        @Override
        public int frameLength(int w, int h, int samples, int bitsAllocated) {
            return ColorSubsampling.YBR_XXX_422.frameLength(w, h);
        }

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            return ColorModelFactory.createYBRColorModel(
                    bits,
                    dataType,
                    new YBRColorSpace(cspace, YBR.PARTIAL),
                    ColorSubsampling.YBR_XXX_422);
        }

        /**
         * Creates the sample model for this photometric interpretation.
         *
         * @param dataType the data type
         * @param w        the width
         * @param h        the height
         * @param samples  the number of samples per pixel
         * @param banded   whether the samples are banded
         * @return the sample model
         */
        @Override
        public SampleModel createSampleModel(int dataType, int w, int h, int samples, boolean banded) {
            return new SampledSampleModel(w, h, ColorSubsampling.YBR_XXX_422);
        }

    },
    /**
     * The ybr ict value.
     */
    YBR_ICT(false, false, true, false) {

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            throw new UnsupportedOperationException();
        }

    },
    /**
     * The ybr partial 420 value.
     */
    YBR_PARTIAL_420(false, false, true, true) {

        /**
         * Returns the number of bytes occupied by a frame with the given dimensions and sample layout.
         *
         * @param w             the width
         * @param h             the height
         * @param samples       the number of samples per pixel
         * @param bitsAllocated the number of allocated bits
         * @return the frame length in bytes
         */
        @Override
        public int frameLength(int w, int h, int samples, int bitsAllocated) {
            return ColorSubsampling.YBR_XXX_420.frameLength(w, h);
        }

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            return ColorModelFactory.createYBRColorModel(
                    bits,
                    dataType,
                    new YBRColorSpace(cspace, YBR.PARTIAL),
                    ColorSubsampling.YBR_XXX_420);
        }

        /**
         * Creates the sample model for this photometric interpretation.
         *
         * @param dataType the data type
         * @param w        the width
         * @param h        the height
         * @param samples  the number of samples per pixel
         * @param banded   whether the samples are banded
         * @return the sample model
         */
        @Override
        public SampleModel createSampleModel(int dataType, int w, int h, int samples, boolean banded) {
            return new SampledSampleModel(w, h, ColorSubsampling.YBR_XXX_420);
        }

    },
    /**
     * The ybr partial 422 value.
     */
    YBR_PARTIAL_422(false, false, true, true) {

        /**
         * Returns the number of bytes occupied by a frame with the given dimensions and sample layout.
         *
         * @param w             the width
         * @param h             the height
         * @param samples       the number of samples per pixel
         * @param bitsAllocated the number of allocated bits
         * @return the frame length in bytes
         */
        @Override
        public int frameLength(int w, int h, int samples, int bitsAllocated) {
            return ColorSubsampling.YBR_XXX_422.frameLength(w, h);
        }

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            return ColorModelFactory.createYBRColorModel(
                    bits,
                    dataType,
                    new YBRColorSpace(cspace, YBR.PARTIAL),
                    ColorSubsampling.YBR_XXX_422);
        }

        /**
         * Creates the sample model for this photometric interpretation.
         *
         * @param dataType the data type
         * @param w        the width
         * @param h        the height
         * @param samples  the number of samples per pixel
         * @param banded   whether the samples are banded
         * @return the sample model
         */
        @Override
        public SampleModel createSampleModel(int dataType, int w, int h, int samples, boolean banded) {
            return new SampledSampleModel(w, h, ColorSubsampling.YBR_XXX_422);
        }

    },
    /**
     * The ybr rct value.
     */
    YBR_RCT(false, false, true, false) {

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            throw new UnsupportedOperationException();
        }

    },
    /**
     * The xyb value.
     */
    XYB(false, false, true, false) {

        /**
         * Creates the color model for this photometric interpretation.
         *
         * @param bits     the number of bits per sample
         * @param dataType the data type
         * @param cspace   the color space
         * @param ds       the data set
         * @return the color model
         */
        @Override
        public ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds) {
            throw new UnsupportedOperationException();
        }

    };

    /**
     * The monochrome value.
     */
    private final boolean monochrome;

    /**
     * The inverse value.
     */
    private final boolean inverse;

    /**
     * The ybr value.
     */
    private final boolean ybr;

    /**
     * The sub sampled value.
     */
    private final boolean subSampled;

    /**
     * Creates a new instance.
     *
     * @param monochrome the monochrome.
     * @param inverse    the inverse.
     * @param ybr        the ybr.
     * @param subSampled the sub sampled.
     */
    Photometric(boolean monochrome, boolean inverse, boolean ybr, boolean subSampled) {
        this.monochrome = monochrome;
        this.inverse = inverse;
        this.ybr = ybr;
        this.subSampled = subSampled;
    }

    /**
     * Creates a value from the supplied input.
     *
     * @param s the s.
     * @return the operation result.
     */
    public static Photometric fromString(String s) {
        return s.equals("PALETTE COLOR") ? PALETTE_COLOR : valueOf(s);
    }

    /**
     * Executes the frame length operation.
     *
     * @param w             the w.
     * @param h             the h.
     * @param samples       the samples.
     * @param bitsAllocated the bits allocated.
     * @return the operation result.
     */
    public int frameLength(int w, int h, int samples, int bitsAllocated) {
        return w * h * samples * bitsAllocated / 8;
    }

    /**
     * Determines whether monochrome.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isMonochrome() {
        return monochrome;
    }

    /**
     * Determines whether ybr.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isYBR() {
        return ybr;
    }

    /**
     * Executes the compress operation.
     *
     * @param tsuid the tsuid.
     * @return the operation result.
     */
    public Photometric compress(String tsuid) {
        return this;
    }

    /**
     * Determines whether inverse.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isInverse() {
        return inverse;
    }

    /**
     * Determines whether sub sampled.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isSubSampled() {
        return subSampled;
    }

    /**
     * Creates the color model.
     *
     * @param bits     the bits.
     * @param dataType the data type.
     * @param cspace   the cspace.
     * @param ds       the ds.
     * @return the operation result.
     */
    public abstract ColorModel createColorModel(int bits, int dataType, ColorSpace cspace, Attributes ds);

    /**
     * Creates the sample model.
     *
     * @param dataType the data type.
     * @param w        the w.
     * @param h        the h.
     * @param samples  the samples.
     * @param banded   the banded.
     * @return the operation result.
     */
    public SampleModel createSampleModel(int dataType, int w, int h, int samples, boolean banded) {
        int[] indicies = new int[samples];
        for (int i = 1; i < samples; i++)
            indicies[i] = i;
        return banded && samples > 1 ? new BandedSampleModel(dataType, w, h, w, indicies, new int[samples])
                : new PixelInterleavedSampleModel(dataType, w, h, samples, w * samples, indicies);
    }

}
