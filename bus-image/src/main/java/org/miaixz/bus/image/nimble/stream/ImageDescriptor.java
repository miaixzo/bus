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

import java.io.EOFException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import org.miaixz.bus.image.Builder;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.nimble.EmbeddedOverlay;
import org.miaixz.bus.image.nimble.OverlayData;
import org.miaixz.bus.image.nimble.Photometric;
import org.miaixz.bus.image.nimble.RGBImageVoiLut;
import org.miaixz.bus.image.nimble.opencv.LookupTableCV;
import org.miaixz.bus.image.nimble.opencv.lut.ModalityLutModule;
import org.miaixz.bus.image.nimble.opencv.lut.VoiLutModule;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.opencv.core.Core;
import org.miaixz.bus.opencv.core.Core.MinMaxLocResult;

/**
 * DICOM image metadata used for decoding and rendering, including frame-specific modality/VOI LUTs and overlays.
 *
 * @author Kimi Liu
 */
public class ImageDescriptor {

    /**
     * The rows value.
     */
    private final int rows;

    /**
     * The columns value.
     */
    private final int columns;

    /**
     * The samples value.
     */
    private final int samples;

    /**
     * The photometric value.
     */
    private final Photometric photometric;

    /**
     * The bits allocated value.
     */
    private final int bitsAllocated;

    /**
     * The bits stored value.
     */
    private final int bitsStored;

    /**
     * The bits compressed value.
     */
    private final int bitsCompressed;

    /**
     * The pixel representation value.
     */
    private final int pixelRepresentation;

    /**
     * The sop class uid value.
     */
    private final String sopClassUID;

    /**
     * The frames value.
     */
    private final int frames;

    /**
     * The embedded overlay value.
     */
    private final List<EmbeddedOverlay> embeddedOverlay;

    /**
     * The overlay data value.
     */
    private final List<OverlayData> overlayData;

    /**
     * The planar configuration value.
     */
    private final int planarConfiguration;

    /**
     * The presentation lut shape value.
     */
    private final String presentationLUTShape;

    /**
     * The modality value.
     */
    private final String modality;

    /**
     * The pixel padding value value.
     */
    private final Integer pixelPaddingValue;

    /**
     * The pixel padding range limit value.
     */
    private final Integer pixelPaddingRangeLimit;

    /**
     * The modality lut value.
     */
    private final ModalityLutModule modalityLUT;

    /**
     * The voi lut value.
     */
    private final VoiLutModule voiLUT;

    /**
     * The high bit value.
     */
    private final int highBit;

    /**
     * The station name value.
     */
    private final String stationName;

    /**
     * The pixel presentation value.
     */
    private final String pixelPresentation;

    /**
     * The series instance uid value.
     */
    private final String seriesInstanceUID;

    /**
     * The min max pixel values value.
     */
    private final List<Core.MinMaxLocResult> minMaxPixelValues;

    /**
     * The voi lut per frame value.
     */
    private final List<VoiLutModule> voiLutPerFrame;

    /**
     * The modality lut per frame value.
     */
    private final List<ModalityLutModule> modalityLutPerFrame;

    /**
     * The SOP Instance UID used to select image-specific presentation state items.
     */
    private final String sopInstanceUID;

    /**
     * The validated stored pixel range reported for the series, when available.
     */
    private final MinMaxLocResult seriesPixelRange;

    /**
     * The standard or supplemental palette used by the image.
     */
    private final LookupTableCV paletteColorLookupTable;

    /**
     * Creates a new instance.
     *
     * @param dcm the dcm.
     */
    public ImageDescriptor(Attributes dcm) {
        this(dcm, 0);
    }

    /**
     * Creates a new instance.
     *
     * @param dcm            the dcm.
     * @param bitsCompressed the bits compressed.
     */
    public ImageDescriptor(Attributes dcm, int bitsCompressed) {
        this.rows = dcm.getInt(Tag.Rows, 0);
        this.columns = dcm.getInt(Tag.Columns, 0);
        this.samples = dcm.getInt(Tag.SamplesPerPixel, 0);
        this.photometric = Photometric.fromString(dcm.getString(Tag.PhotometricInterpretation, "MONOCHROME2"));
        this.pixelPresentation = dcm.getString(Tag.PixelPresentation);
        this.bitsAllocated = Math.max(dcm.getInt(Tag.BitsAllocated, 8), 1);
        this.bitsStored = Math.min(Math.max(dcm.getInt(Tag.BitsStored, bitsAllocated), 1), bitsAllocated);
        this.highBit = Math.min(dcm.getInt(Tag.HighBit, bitsStored - 1), bitsAllocated - 1);
        this.bitsCompressed = bitsCompressed > 0 ? Math.min(bitsCompressed, bitsAllocated) : bitsStored;
        this.pixelRepresentation = dcm.getInt(Tag.PixelRepresentation, 0);
        this.planarConfiguration = dcm.getInt(Tag.PlanarConfiguration, 0);
        this.sopClassUID = dcm.getString(Tag.SOPClassUID);
        this.stationName = dcm.getString(Tag.StationName);
        this.frames = Math.max(dcm.getInt(Tag.NumberOfFrames, 1), 1);
        this.embeddedOverlay = EmbeddedOverlay.getEmbeddedOverlay(dcm);
        this.overlayData = OverlayData.getOverlayData(dcm, 0xffff);
        this.presentationLUTShape = dcm.getString(Tag.PresentationLUTShape);
        this.modality = dcm.getString(Tag.Modality);
        this.pixelPaddingValue = Builder.getIntegerFromDicomElement(dcm, Tag.PixelPaddingValue, null);
        this.pixelPaddingRangeLimit = Builder.getIntegerFromDicomElement(dcm, Tag.PixelPaddingRangeLimit, null);
        this.modalityLUT = new ModalityLutModule(dcm);
        this.voiLUT = new VoiLutModule(dcm);
        this.seriesInstanceUID = dcm.getString(Tag.SeriesInstanceUID);
        this.sopInstanceUID = dcm.getString(Tag.SOPInstanceUID);
        this.seriesPixelRange = readSeriesPixelRange(dcm, pixelRepresentation);
        this.paletteColorLookupTable = hasPaletteColorLookupTable() ? RGBImageVoiLut.getPaletteColorLookupTable(dcm)
                : null;
        this.minMaxPixelValues = new ArrayList<>(frames);
        this.voiLutPerFrame = new ArrayList<>(frames);
        this.modalityLutPerFrame = new ArrayList<>(frames);
        for (int i = 0; i < frames; i++) {
            this.minMaxPixelValues.add(null);
            this.voiLutPerFrame.add(null);
            this.modalityLutPerFrame.add(null);
        }
    }

    /**
     * Gets the bits allocated.
     *
     * @return the bits allocated.
     */
    public int getBitsAllocated() {
        return bitsAllocated;
    }

    /**
     * Gets the bits compressed.
     *
     * @return the bits compressed.
     */
    public int getBitsCompressed() {
        return bitsCompressed;
    }

    /**
     * Gets the bits stored.
     *
     * @return the bits stored.
     */
    public int getBitsStored() {
        return bitsStored;
    }

    /**
     * Gets the columns.
     *
     * @return the columns.
     */
    public int getColumns() {
        return columns;
    }

    /**
     * Gets the embedded overlay.
     *
     * @return the embedded overlay.
     */
    public List<EmbeddedOverlay> getEmbeddedOverlay() {
        return embeddedOverlay;
    }

    /**
     * Returns the byte count of one native frame, including any partial final byte.
     *
     * @return the native frame size before even-length item padding
     * @throws ArithmeticException if the frame exceeds the addressable buffer size
     */
    public int getFrameLength() {
        if (bitsAllocated == 1) {
            return Math.toIntExact(((long) rows * columns * samples + 7) / 8);
        }
        return photometric.frameLength(columns, rows, samples, bitsAllocated);
    }

    /**
     * Extracts a native frame from a continuous pixel stream. Single-bit frames start immediately after the preceding
     * pixel, so a frame boundary can fall inside a byte. Encapsulated items are already frame aligned.
     *
     * @param pixels native pixel bytes in dataset order
     * @param frame  zero-based frame number
     * @return a zero-based frame buffer with the first sample aligned to bit zero
     * @throws EOFException if the requested frame is missing or truncated
     */
    public ByteBuffer nativeFrame(byte[] pixels, int frame) throws EOFException {
        int length = getFrameLength();
        long bits = bitsAllocated == 1 ? (long) rows * columns * samples : (long) length * Byte.SIZE;
        if (frame < 0 || frame >= frames || length <= 0 || bits > (long) pixels.length * Byte.SIZE / (frame + 1L)) {
            throw new EOFException("Missing or truncated native frame " + frame);
        }
        long start = bits * frame;
        int offset = (int) (start / Byte.SIZE);
        if (bits % Byte.SIZE == 0) {
            return ByteBuffer.wrap(pixels, offset, length).slice();
        }
        int shift = (int) (start % Byte.SIZE);
        byte[] aligned = new byte[length];
        for (int i = 0; i < length; i++) {
            int value = Byte.toUnsignedInt(pixels[offset + i]);
            if (shift != 0 && offset + i + 1 < pixels.length) {
                value |= Byte.toUnsignedInt(pixels[offset + i + 1]) << Byte.SIZE;
            }
            aligned[i] = (byte) (value >>> shift);
        }
        aligned[length - 1] &= (byte) ((1 << (bits % Byte.SIZE)) - 1);
        return ByteBuffer.wrap(aligned);
    }

    /**
     * Gets the frames.
     *
     * @return the frames.
     */
    public int getFrames() {
        return frames;
    }

    /**
     * Gets the high bit.
     *
     * @return the high bit.
     */
    public int getHighBit() {
        return highBit;
    }

    /**
     * Computes the byte count of all native frames without padding between frames.
     *
     * @return the total length excluding any trailing DICOM value padding
     * @throws ArithmeticException if the dataset exceeds the addressable buffer size
     */
    public int getLength() {
        return bitsAllocated == 1
                ? Math.toIntExact((Math.multiplyExact((long) rows * columns * samples, frames) + 7) / 8)
                : Math.multiplyExact(getFrameLength(), frames);
    }

    /**
     * Gets the min max pixel value.
     *
     * @param frame the frame.
     * @return the min max pixel value.
     */
    public Core.MinMaxLocResult getMinMaxPixelValue(int frame) {
        if (frame < 0 || frame >= minMaxPixelValues.size()) {
            Logger.error(false, "Image", "Invalid frame index: frameIndex={}", frame);
            return null;
        }
        return minMaxPixelValues.get(frame);
    }

    /**
     * Gets the modality.
     *
     * @return the modality.
     */
    public String getModality() {
        return modality;
    }

    /**
     * Gets the modality lut.
     *
     * @return the modality lut.
     */
    public ModalityLutModule getModalityLUT() {
        return modalityLUT;
    }

    /**
     * Gets the modality lut for frame.
     *
     * @param frame the frame.
     * @return the modality lut for frame.
     */
    public ModalityLutModule getModalityLutForFrame(int frame) {
        return getLutModule(modalityLutPerFrame, modalityLUT, frame);
    }

    /**
     * Gets the overlay data.
     *
     * @return the overlay data.
     */
    public List<OverlayData> getOverlayData() {
        return overlayData;
    }

    /**
     * Returns the image's palette color lookup table.
     *
     * @return the lookup table, or {@code null} when unavailable
     */
    public LookupTableCV getPaletteColorLookupTable() {
        return paletteColorLookupTable;
    }

    /**
     * Gets the photometric interpretation.
     *
     * @return the photometric interpretation.
     */
    public Photometric getPhotometricInterpretation() {
        return photometric;
    }

    /**
     * Gets the pixel padding range limit.
     *
     * @return the pixel padding range limit.
     */
    public Integer getPixelPaddingRangeLimit() {
        return pixelPaddingRangeLimit;
    }

    /**
     * Gets the pixel padding value.
     *
     * @return the pixel padding value.
     */
    public Integer getPixelPaddingValue() {
        return pixelPaddingValue;
    }

    /**
     * Gets the pixel presentation.
     *
     * @return the pixel presentation.
     */
    public String getPixelPresentation() {
        return pixelPresentation;
    }

    /**
     * Gets the pixel representation.
     *
     * @return the pixel representation.
     */
    public int getPixelRepresentation() {
        return pixelRepresentation;
    }

    /**
     * Gets the planar configuration.
     *
     * @return the planar configuration.
     */
    public int getPlanarConfiguration() {
        return planarConfiguration;
    }

    /**
     * Gets the presentation lut shape.
     *
     * @return the presentation lut shape.
     */
    public String getPresentationLUTShape() {
        return presentationLUTShape;
    }

    /**
     * Gets the rows.
     *
     * @return the rows.
     */
    public int getRows() {
        return rows;
    }

    /**
     * Gets the samples.
     *
     * @return the samples.
     */
    public int getSamples() {
        return samples;
    }

    /**
     * Gets the series instance uid.
     *
     * @return the series instance uid.
     */
    public String getSeriesInstanceUID() {
        return seriesInstanceUID;
    }

    /**
     * Returns the stored pixel range reported for the series.
     *
     * @return the range, or {@code null} when unavailable
     */
    public MinMaxLocResult getSeriesPixelRange() {
        return seriesPixelRange;
    }

    /**
     * Gets the sop class uid.
     *
     * @return the sop class uid.
     */
    public String getSopClassUID() {
        return sopClassUID;
    }

    /**
     * Returns the SOP Instance UID.
     *
     * @return the SOP Instance UID
     */
    public String getSopInstanceUID() {
        return sopInstanceUID;
    }

    /**
     * Gets the station name.
     *
     * @return the station name.
     */
    public String getStationName() {
        return stationName;
    }

    /**
     * Gets the voi lut.
     *
     * @return the voi lut.
     */
    public VoiLutModule getVoiLUT() {
        return voiLUT;
    }

    /**
     * Gets the voi lut for frame.
     *
     * @param frame the frame.
     * @return the voi lut for frame.
     */
    public VoiLutModule getVoiLutForFrame(int frame) {
        return getLutModule(voiLutPerFrame, voiLUT, frame);
    }

    /**
     * Determines whether palette color lookup table.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean hasPaletteColorLookupTable() {
        return photometric == Photometric.PALETTE_COLOR || hasSupplementalPaletteColorLookupTable();
    }

    /**
     * Tests whether a monochrome image carries a supplemental color palette.
     *
     * @return whether supplemental color is declared
     */
    public boolean hasSupplementalPaletteColorLookupTable() {
        return photometric.isMonochrome()
                && ("MIXED".equalsIgnoreCase(pixelPresentation) || "COLOR".equalsIgnoreCase(pixelPresentation));
    }

    /**
     * Determines whether banded.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isBanded() {
        return samples > 1 && planarConfiguration != 0;
    }

    /**
     * Determines whether float pixel data.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isFloatPixelData() {
        return (bitsAllocated == 32 && !"RTDOSE".equals(modality)) || bitsAllocated == 64;
    }

    /**
     * Determines whether multiframe.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isMultiframe() {
        return frames > 1;
    }

    /**
     * Determines whether multiframe with embedded overlays.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isMultiframeWithEmbeddedOverlays() {
        return !embeddedOverlay.isEmpty() && frames > 1;
    }

    /**
     * Determines whether signed.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isSigned() {
        return pixelRepresentation != 0;
    }

    /**
     * Resets the modality LUT for the frame while retaining original rescale parameters.
     *
     * @param frame the frame.
     */
    public void resetModalityLutForFrame(int frame) {
        if (frame < 0 || frame >= modalityLutPerFrame.size()) {
            Logger.error(
                    false,
                    "Image",
                    "Unable to reset ModalityLutModule for invalid frame index: frameIndex={}",
                    frame);
            return;
        }
        ModalityLutModule current = getModalityLutForFrame(frame);
        Double slope = current.getRescaleSlope().isPresent() ? current.getRescaleSlope().getAsDouble() : null;
        Double intercept = current.getRescaleIntercept().isPresent() ? current.getRescaleIntercept().getAsDouble()
                : null;
        modalityLutPerFrame.set(
                frame,
                ModalityLutModule.getResetInstance(slope, intercept, current.getRescaleType().orElse(null)));
    }

    /**
     * Sets the min max pixel value.
     *
     * @param frame            the frame.
     * @param minMaxPixelValue the min max pixel value.
     */
    public void setMinMaxPixelValue(int frame, Core.MinMaxLocResult minMaxPixelValue) {
        if (frame < 0 || frame >= minMaxPixelValues.size()) {
            Logger.error(
                    false,
                    "Image",
                    "Unable to set MinMaxPixelValue for invalid frame index: frameIndex={}",
                    frame);
            return;
        }
        minMaxPixelValues.set(frame, minMaxPixelValue);
    }

    /**
     * Sets the modality lut for frame.
     *
     * @param frame       the frame.
     * @param modalityLut the modality lut.
     */
    public void setModalityLutForFrame(int frame, ModalityLutModule modalityLut) {
        if (frame < 0 || frame >= modalityLutPerFrame.size()) {
            Logger.error(
                    false,
                    "Image",
                    "Unable to set ModalityLutModule for invalid frame index: frameIndex={}",
                    frame);
            return;
        }
        modalityLutPerFrame.set(frame, modalityLut);
    }

    /**
     * Sets the voi lut for frame.
     *
     * @param frame  the frame.
     * @param voiLut the voi lut.
     */
    public void setVoiLutForFrame(int frame, VoiLutModule voiLut) {
        if (frame < 0 || frame >= voiLutPerFrame.size()) {
            Logger.error(false, "Image", "Unable to set VoiLutModule for invalid frame index: frameIndex={}", frame);
            return;
        }
        voiLutPerFrame.set(frame, voiLut);
    }

    /**
     * Gets the lut module.
     *
     * @param list    the list.
     * @param baseLut the base lut.
     * @param frame   the frame.
     * @return the lut module.
     * @param <T> the modality or VOI module type stored for each frame
     */
    private static <T> T getLutModule(List<T> list, T baseLut, int frame) {
        if (frame < 0 || frame >= list.size()) {
            if (frame != 0) {
                Logger.error(false, "Image", "Invalid frame index for LUT: frameIndex={}", frame);
            }
            return baseLut;
        }
        return list.get(frame) != null ? list.get(frame) : baseLut;
    }

    /**
     * Reads the series range, resolving ambiguous US/SS values using Pixel Representation.
     *
     * @param dcm            the image attributes
     * @param representation zero for unsigned pixels or one for signed pixels
     * @return the ordered range, or {@code null} when absent or invalid
     */
    private static MinMaxLocResult readSeriesPixelRange(Attributes dcm, int representation) {
        Integer min = Builder.getIntegerFromDicomElement(dcm, Tag.SmallestPixelValueInSeries, null);
        Integer max = Builder.getIntegerFromDicomElement(dcm, Tag.LargestPixelValueInSeries, null);
        if (min == null || max == null) {
            return null;
        }
        MinMaxLocResult range = new MinMaxLocResult();
        range.minVal = representation == 1 ? (short) min.intValue() : min;
        range.maxVal = representation == 1 ? (short) max.intValue() : max;
        return range.minVal <= range.maxVal ? range : null;
    }

}
