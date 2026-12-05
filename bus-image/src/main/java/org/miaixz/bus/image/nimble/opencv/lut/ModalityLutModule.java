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
package org.miaixz.bus.image.nimble.opencv.lut;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

import org.miaixz.bus.image.Builder;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.nimble.RGBImageVoiLut;
import org.miaixz.bus.image.nimble.opencv.LookupTableCV;
import org.miaixz.bus.logger.Logger;

/**
 * DICOM modality transformation defined by a lookup-table sequence or rescale slope, intercept and type.
 *
 * @author Kimi Liu
 */
public class ModalityLutModule {

    /**
     * The rescale slope value.
     */
    private OptionalDouble rescaleSlope;

    /**
     * The rescale intercept value.
     */
    private OptionalDouble rescaleIntercept;

    /**
     * The rescale type value.
     */
    private Optional<String> rescaleType;

    /**
     * The lut type value.
     */
    private Optional<String> lutType;

    /**
     * The lut explanation value.
     */
    private Optional<String> lutExplanation;

    /**
     * The lut value.
     */
    private Optional<LookupTableCV> lut;

    /**
     * The reset state value.
     */
    private boolean reset;

    /**
     * Whether the rescale slope already compensates for low-order overlay bits.
     */
    private boolean overlayBitMaskApplied;

    /**
     * Copies the modality values without duplicating the immutable lookup-table references.
     *
     * @param source the modality module whose values are copied
     */
    private ModalityLutModule(ModalityLutModule source) {
        rescaleSlope = source.rescaleSlope;
        rescaleIntercept = source.rescaleIntercept;
        rescaleType = source.rescaleType;
        lutType = source.lutType;
        lutExplanation = source.lutExplanation;
        lut = source.lut;
        reset = source.reset;
        overlayBitMaskApplied = source.overlayBitMaskApplied;
    }

    /**
     * Modality LUT Module
     * <p>
     * Note: Either a Modality LUT Sequence containing a single Item or Rescale Slope and Intercept values shall be
     * present but not both. This implementation only applies a warning in such a case.
     *
     * @param dcm the dcm value
     * @see <a href="http://dicom.nema.org/medical/dicom/current/output/chtml/part03/sect_C.11.html">C.11.1 Modality LUT
     *      Module</a>
     */
    public ModalityLutModule(Attributes dcm) {
        this.rescaleSlope = OptionalDouble.empty();
        this.rescaleIntercept = OptionalDouble.empty();
        this.rescaleType = Optional.empty();
        this.lutType = Optional.empty();
        this.lutExplanation = Optional.empty();
        this.lut = Optional.empty();
        this.reset = false;
        init(Objects.requireNonNull(dcm));
    }

    /**
     * Creates a reset instance with optional rescale parameters.
     *
     * @param rescaleSlope     the rescale slope.
     * @param rescaleIntercept the rescale intercept.
     * @param rescaleType      the rescale type.
     */
    private ModalityLutModule(Double rescaleSlope, Double rescaleIntercept, String rescaleType) {
        this.rescaleSlope = rescaleSlope == null ? OptionalDouble.empty() : OptionalDouble.of(rescaleSlope);
        this.rescaleIntercept = rescaleIntercept == null ? OptionalDouble.empty() : OptionalDouble.of(rescaleIntercept);
        this.rescaleType = Optional.ofNullable(rescaleType);
        this.lutType = Optional.empty();
        this.lutExplanation = Optional.empty();
        this.lut = Optional.empty();
        this.reset = true;
    }

    /**
     * Gets a reset identity instance.
     *
     * @return the reset instance.
     */
    public static ModalityLutModule getResetInstance() {
        return getResetInstance(null, null, null);
    }

    /**
     * Gets a reset identity instance that retains the original rescale parameters.
     *
     * @param rescaleSlope     the rescale slope.
     * @param rescaleIntercept the rescale intercept.
     * @param rescaleType      the rescale type.
     * @return the reset instance.
     */
    public static ModalityLutModule getResetInstance(Double rescaleSlope, Double rescaleIntercept, String rescaleType) {
        return new ModalityLutModule(rescaleSlope, rescaleIntercept, rescaleType);
    }

    /**
     * Executes the init operation.
     *
     * @param dcm the dcm.
     */
    private void init(Attributes dcm) {
        String modality = RGBImageVoiLut.getModality(dcm);
        if (dcm.containsValue(Tag.RescaleIntercept) && dcm.containsValue(Tag.RescaleSlope)) {
            this.rescaleSlope = OptionalDouble.of(Builder.getDoubleFromDicomElement(dcm, Tag.RescaleSlope, null));
            this.rescaleIntercept = OptionalDouble
                    .of(Builder.getDoubleFromDicomElement(dcm, Tag.RescaleIntercept, null));
            this.rescaleType = Optional.ofNullable(dcm.getString(Tag.RescaleType));
        }

        initModalityLUTSequence(dcm, modality);
        logModalityLutConsistency();
    }

    /**
     * Executes the init modality lut sequence operation.
     *
     * @param dcm      the dcm.
     * @param modality the modality.
     */
    private void initModalityLUTSequence(Attributes dcm, String modality) {
        Attributes dcmLut = dcm.getNestedDataset(Tag.ModalityLUTSequence);
        if (dcmLut != null && dcmLut.containsValue(Tag.ModalityLUTType) && dcmLut.containsValue(Tag.LUTDescriptor)
                && dcmLut.containsValue(Tag.LUTData)) {
            applyMLUT(dcm, modality, dcmLut);
        }
    }

    /**
     * Applies the mlut.
     *
     * @param dcm      the dcm.
     * @param modality the modality.
     * @param dcmLut   the dcm lut.
     */
    private void applyMLUT(Attributes dcm, String modality, Attributes dcmLut) {
        boolean canApplyMLUT = true;

        // See http://dicom.nema.org/medical/dicom/current/output/html/part04.html#figure_N.2-1 and
        // http://dicom.nema.org/medical/dicom/current/output/html/part03.html#sect_C.8.7.1.1.2
        if ("XA".equals(modality) || "XRF".equals(modality)) {
            String pixRel = dcm.getString(Tag.PixelIntensityRelationship);
            if (("LOG".equalsIgnoreCase(pixRel) || "DISP".equalsIgnoreCase(pixRel))) {
                canApplyMLUT = false;
            }
        }
        if (canApplyMLUT) {
            this.lutType = Optional.ofNullable(dcmLut.getString(Tag.ModalityLUTType));
            this.lutExplanation = Optional.ofNullable(dcmLut.getString(Tag.LUTExplanation));
            this.lut = RGBImageVoiLut.createLut(dcmLut);
        }
    }

    /**
     * Executes the log modality lut consistency operation.
     */
    private void logModalityLutConsistency() {
        if (rescaleIntercept.isPresent() && lut.isPresent()) {
            Logger.warn(
                    false,
                    "Image",
                    "Either a Modality LUT Sequence or Rescale Slope and Intercept values shall be present but not both!");
        }

        if (Logger.isTraceEnabled()) {
            if (lut.isPresent()) {
                if (rescaleIntercept.isPresent()) {
                    Logger.trace(
                            false,
                            "Image",
                            "Modality LUT Sequence shall NOT be present if Rescale Intercept is present");
                }
                if (lutType.isEmpty()) {
                    Logger.trace(false, "Image", "Modality Type is required if Modality LUT Sequence is present.");
                }
            } else if (rescaleIntercept.isPresent() && rescaleSlope.isEmpty()) {
                Logger.trace(false, "Image", "Modality Rescale Slope is required if Rescale Intercept is present.");
            }
        }
    }

    /**
     * Gets the rescale slope.
     *
     * @return the rescale slope.
     */
    public OptionalDouble getRescaleSlope() {
        return rescaleSlope;
    }

    /**
     * Gets the rescale intercept.
     *
     * @return the rescale intercept.
     */
    public OptionalDouble getRescaleIntercept() {
        return rescaleIntercept;
    }

    /**
     * Gets the rescale type.
     *
     * @return the rescale type.
     */
    public Optional<String> getRescaleType() {
        return rescaleType;
    }

    /**
     * Gets the lut type.
     *
     * @return the lut type.
     */
    public Optional<String> getLutType() {
        return lutType;
    }

    /**
     * Gets the lut explanation.
     *
     * @return the lut explanation.
     */
    public Optional<String> getLutExplanation() {
        return lutExplanation;
    }

    /**
     * Gets the lut.
     *
     * @return the lut.
     */
    public Optional<LookupTableCV> getLut() {
        return lut;
    }

    /**
     * Determines whether this module is a reset identity instance.
     *
     * @return true if this module is reset; otherwise false.
     */
    public boolean isReset() {
        return reset;
    }

    /**
     * Returns a frame-local module whose slope compensates for low-order overlay bits. An already adapted module is
     * returned unchanged; the original module is otherwise left untouched.
     *
     * @param shiftHighBit the number of low-order bits to discard, from 0 through 15
     * @return the adapted module, sharing the original LUT references
     * @throws IllegalArgumentException if the shift is outside the supported 16-bit pixel range
     */
    public ModalityLutModule withOverlayBitMask(int shiftHighBit) {
        if (overlayBitMaskApplied) {
            return this;
        }
        ModalityLutModule adapted = new ModalityLutModule(this);
        adapted.adaptWithOverlayBitMask(shiftHighBit);
        return adapted;
    }

    /**
     * Adjusts this module once to compensate for low-order overlay bits, retaining its original rescale slope and
     * intercept. Use {@link #withOverlayBitMask(int)} for modules shared between frames.
     *
     * @param shiftHighBit the number of low-order bits to discard, from 0 through 15
     * @throws IllegalArgumentException if the shift is outside the supported 16-bit pixel range
     */
    public void adaptWithOverlayBitMask(int shiftHighBit) {
        if (shiftHighBit < 0 || shiftHighBit > 15) {
            throw new IllegalArgumentException("Overlay bit shift must be between 0 and 15");
        }
        if (overlayBitMaskApplied) {
            return;
        }
        double rs = rescaleSlope.orElse(1.0);
        if (rescaleSlope.isEmpty()) {
            // Set valid modality LUT values
            if (rescaleIntercept.isEmpty()) {
                rescaleIntercept = OptionalDouble.of(0.0);
            }
            if (rescaleType.isEmpty()) {
                rescaleType = Optional.of("US");
            }
        }
        // Divide pixel value by (2 ^ rightBit) => remove right bits
        rs /= 1 << shiftHighBit;
        this.rescaleSlope = OptionalDouble.of(rs);
        overlayBitMaskApplied = true;
    }

}
