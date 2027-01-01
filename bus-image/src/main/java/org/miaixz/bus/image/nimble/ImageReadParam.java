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

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Optional;
import java.util.OptionalDouble;

import javax.imageio.IIOParamController;
import javax.imageio.ImageTypeSpecifier;

import org.miaixz.bus.image.Builder;
import org.miaixz.bus.image.nimble.opencv.lut.LutShape;

/**
 * DICOM image-reading and rendering parameters for windowing, LUTs, padding, overlays and presentation states.
 *
 * @author Kimi Liu
 */
public class ImageReadParam extends javax.imageio.ImageReadParam {

    /**
     * The not compatible value.
     */
    private static final String NOT_COMPATIBLE = "Not compatible with the native DICOM Decoder";

    /**
     * The window center value.
     */
    private Double windowCenter;

    /**
     * The window width value.
     */
    private Double windowWidth;

    /**
     * The level min value.
     */
    private Double levelMin;

    /**
     * The level max value.
     */
    private Double levelMax;

    /**
     * The voi lut shape value.
     */
    private LutShape voiLutShape;

    /**
     * The apply pixel padding value.
     */
    private Boolean applyPixelPadding;

    /**
     * The inverse lut value.
     */
    private Boolean inverseLut;

    /**
     * The fill outside lut range value.
     */
    private Boolean fillOutsideLutRange;

    /**
     * The apply window level to color image value.
     */
    private Boolean applyWindowLevelToColorImage;

    /**
     * The keep rgb for lossy jpeg value.
     */
    private Boolean keepRgbForLossyJpeg;

    /**
     * The release image after processing value.
     */
    private Boolean releaseImageAfterProcessing;

    /**
     * The presentation state value.
     */
    private PresentationLutObject presentationState;

    /**
     * The window index value.
     */
    private int windowIndex;

    /**
     * The voi lut index value.
     */
    private int voiLUTIndex;

    /**
     * The overlay activation mask value.
     */
    private int overlayActivationMask = 0xf;

    /**
     * The overlay grayscale value value.
     */
    private int overlayGrayscaleValue = 0xffff;

    /**
     * The overlay color value.
     */
    private Color overlayColor;

    /**
     * Requested VOI output precision; rendering clamps configured values to the supported 8-to-16-bit range.
     */
    private Integer outputBits;

    /**
     * Whether supplemental palettes color the upper stored-value range; null uses the enabled default.
     */
    private Boolean applySupplementalPalette;

    /**
     * Per-request floating-point conversion override, or null to retain the reader-wide compatibility setting.
     */
    private Boolean allowFloatImageConversion;

    /**
     * Creates a new instance.
     */
    public ImageReadParam() {
        this.canSetSourceRenderSize = true;
    }

    /**
     * Creates a new instance.
     *
     * @param param the param.
     */
    public ImageReadParam(javax.imageio.ImageReadParam param) {
        this();
        this.sourceRegion = param.getSourceRegion();
        this.sourceRenderSize = param.getSourceRenderSize();
    }

    /**
     * Gets the apply pixel padding.
     *
     * @return the apply pixel padding.
     */
    public Optional<Boolean> getApplyPixelPadding() {
        return Optional.ofNullable(applyPixelPadding);
    }

    /**
     * Returns the explicit supplemental palette policy.
     *
     * @return the configured policy, or an empty optional to enable supplemental palettes by default
     */
    public Optional<Boolean> getApplySupplementalPalette() {
        return Optional.ofNullable(applySupplementalPalette);
    }

    /**
     * Gets the apply window level to color image.
     *
     * @return the apply window level to color image.
     */
    public Optional<Boolean> getApplyWindowLevelToColorImage() {
        return Optional.ofNullable(applyWindowLevelToColorImage);
    }

    /**
     * Gets the fill outside lut range.
     *
     * @return the fill outside lut range.
     */
    public Optional<Boolean> getFillOutsideLutRange() {
        return Optional.ofNullable(fillOutsideLutRange);
    }

    /**
     * Gets the inverse lut.
     *
     * @return the inverse lut.
     */
    public Optional<Boolean> getInverseLut() {
        return Optional.ofNullable(inverseLut);
    }

    /**
     * Gets the keep rgb for lossy jpeg.
     *
     * @return the keep rgb for lossy jpeg.
     */
    public Optional<Boolean> getKeepRgbForLossyJpeg() {
        return Optional.ofNullable(keepRgbForLossyJpeg);
    }

    /**
     * Gets the level max.
     *
     * @return the level max.
     */
    public OptionalDouble getLevelMax() {
        return Builder.getOptionalDouble(levelMax);
    }

    /**
     * Gets the level min.
     *
     * @return the level min.
     */
    public OptionalDouble getLevelMin() {
        return Builder.getOptionalDouble(levelMin);
    }

    /**
     * Returns the explicitly requested VOI output precision.
     *
     * @return the configured bit count, or an empty optional to use eight-bit output
     */
    public Optional<Integer> getOutputBits() {
        return Optional.ofNullable(outputBits);
    }

    /**
     * Gets the overlay activation mask.
     *
     * @return the overlay activation mask.
     */
    public int getOverlayActivationMask() {
        return overlayActivationMask;
    }

    /**
     * Gets the overlay color.
     *
     * @return the overlay color.
     */
    public Optional<Color> getOverlayColor() {
        return Optional.ofNullable(overlayColor);
    }

    /**
     * Gets the overlay grayscale value.
     *
     * @return the overlay grayscale value.
     */
    public int getOverlayGrayscaleValue() {
        return overlayGrayscaleValue;
    }

    /**
     * Gets the presentation state.
     *
     * @return the presentation state.
     */
    public Optional<PresentationLutObject> getPresentationState() {
        return Optional.ofNullable(presentationState);
    }

    /**
     * Gets the release image after processing.
     *
     * @return the release image after processing.
     */
    public Optional<Boolean> getReleaseImageAfterProcessing() {
        return Optional.ofNullable(releaseImageAfterProcessing);
    }

    /**
     * Gets the voi lut index.
     *
     * @return the voi lut index.
     */
    public int getVoiLUTIndex() {
        return voiLUTIndex;
    }

    /**
     * Gets the voi lut shape.
     *
     * @return the voi lut shape.
     */
    public Optional<LutShape> getVoiLutShape() {
        return Optional.ofNullable(voiLutShape);
    }

    /**
     * Gets the window center.
     *
     * @return the window center.
     */
    public OptionalDouble getWindowCenter() {
        return Builder.getOptionalDouble(windowCenter);
    }

    /**
     * Gets the window index.
     *
     * @return the window index.
     */
    public int getWindowIndex() {
        return windowIndex;
    }

    /**
     * Gets the window width.
     *
     * @return the window width.
     */
    public OptionalDouble getWindowWidth() {
        return Builder.getOptionalDouble(windowWidth);
    }

    /**
     * Tests whether this request explicitly enables floating-point conversion after modality rescaling.
     *
     * @return true when enabled for this request; false when disabled or left to the reader-wide setting
     */
    public boolean isAllowFloatImageConversion() {
        return Boolean.TRUE.equals(allowFloatImageConversion);
    }

    /**
     * Overrides the reader-wide conversion setting for this request. Floating-point conversion avoids clipping when
     * modality-rescaled values exceed the original sample type. Series conversion decisions remain cached until
     * {@link ImageReader#removeSeriesToFloatImages(String)} is called.
     *
     * @param allow whether this request may convert rescaled samples to floating point
     */
    public void setAllowFloatImageConversion(boolean allow) {
        allowFloatImageConversion = allow;
    }

    /**
     * Sets the apply pixel padding.
     *
     * @param applyPixelPadding the apply pixel padding.
     */
    public void setApplyPixelPadding(Boolean applyPixelPadding) {
        this.applyPixelPadding = applyPixelPadding;
    }

    /**
     * Whether the Supplemental Palette Color LUT of a grayscale image colors its upper range (true by default); false
     * displays the whole range in grayscale, which PS3.3 C.8.16.2 also allows.
     *
     * @param applySupplementalPalette whether to apply the palette; null restores the enabled default
     */
    public void setApplySupplementalPalette(Boolean applySupplementalPalette) {
        this.applySupplementalPalette = applySupplementalPalette;
    }

    /**
     * Sets the apply window level to color image.
     *
     * @param applyWindowLevelToColorImage the apply window level to color image.
     */
    public void setApplyWindowLevelToColorImage(Boolean applyWindowLevelToColorImage) {
        this.applyWindowLevelToColorImage = applyWindowLevelToColorImage;
    }

    /**
     * Sets the controller.
     *
     * @param controller the controller.
     */
    @Override
    public void setController(IIOParamController controller) {
        throw new UnsupportedOperationException(NOT_COMPATIBLE);
    }

    /**
     * Sets the destination.
     *
     * @param destination the destination.
     */
    @Override
    public void setDestination(BufferedImage destination) {
        throw new UnsupportedOperationException(NOT_COMPATIBLE);
    }

    /**
     * Sets the destination bands.
     *
     * @param destinationBands the destination bands.
     */
    @Override
    public void setDestinationBands(int[] destinationBands) {
        throw new UnsupportedOperationException(NOT_COMPATIBLE);
    }

    /**
     * Sets the destination offset.
     *
     * @param destinationOffset the destination offset.
     */
    @Override
    public void setDestinationOffset(Point destinationOffset) {
        throw new UnsupportedOperationException(NOT_COMPATIBLE);
    }

    /**
     * Sets the destination type.
     *
     * @param destinationType the destination type.
     */
    @Override
    public void setDestinationType(ImageTypeSpecifier destinationType) {
        throw new UnsupportedOperationException(NOT_COMPATIBLE);
    }

    /**
     * Sets the fill outside lut range.
     *
     * @param fillOutsideLutRange the fill outside lut range.
     */
    public void setFillOutsideLutRange(Boolean fillOutsideLutRange) {
        this.fillOutsideLutRange = fillOutsideLutRange;
    }

    /**
     * Sets the inverse lut.
     *
     * @param inverseLut the inverse lut.
     */
    public void setInverseLut(Boolean inverseLut) {
        this.inverseLut = inverseLut;
    }

    /**
     * Sets the keep rgb for lossy jpeg.
     *
     * @param keepRgbForLossyJpeg the keep rgb for lossy jpeg.
     */
    public void setKeepRgbForLossyJpeg(Boolean keepRgbForLossyJpeg) {
        this.keepRgbForLossyJpeg = keepRgbForLossyJpeg;
    }

    /**
     * Executes the image. operation.
     *
     * @param levelMax the max DICOM value in the image.
     */
    public void setLevelMax(Double levelMax) {
        this.levelMax = levelMax;
    }

    /**
     * Executes the image. operation.
     *
     * @param levelMin the min DICOM value in the image.
     */
    public void setLevelMin(Double levelMin) {
        this.levelMin = levelMin;
    }

    /**
     * Bit depth of the windowed output, 8 by default. Above 8 the VOI stage yields a 16-bit index image over
     * {@code [0, 2^bits - 1]}; ignored when a presentation LUT follows the VOI LUT.
     *
     * @param outputBits the requested bit count, clamped during rendering to 8 through 16; null restores the default
     */
    public void setOutputBits(Integer outputBits) {
        this.outputBits = outputBits;
    }

    /**
     * Sets the overlay activation mask.
     *
     * @param overlayActivationMask the overlay activation mask.
     */
    public void setOverlayActivationMask(int overlayActivationMask) {
        this.overlayActivationMask = overlayActivationMask;
    }

    /**
     * Sets the overlay color.
     *
     * @param overlayColor the overlay color.
     */
    public void setOverlayColor(Color overlayColor) {
        this.overlayColor = overlayColor;
    }

    /**
     * Sets the overlay grayscale value.
     *
     * @param overlayGrayscaleValue the overlay grayscale value.
     */
    public void setOverlayGrayscaleValue(int overlayGrayscaleValue) {
        this.overlayGrayscaleValue = overlayGrayscaleValue;
    }

    /**
     * Sets the presentation state.
     *
     * @param presentationState the presentation state.
     */
    public void setPresentationState(PresentationLutObject presentationState) {
        this.presentationState = presentationState;
    }

    /**
     * Sets the release image after processing.
     *
     * @param releaseImageAfterProcessing the release image after processing.
     */
    public void setReleaseImageAfterProcessing(Boolean releaseImageAfterProcessing) {
        this.releaseImageAfterProcessing = releaseImageAfterProcessing;
    }

    /**
     * Sets the source bands.
     *
     * @param sourceBands the source bands.
     */
    @Override
    public void setSourceBands(int[] sourceBands) {
        throw new UnsupportedOperationException(NOT_COMPATIBLE);
    }

    /**
     * Sets the source progressive passes.
     *
     * @param minPass   the min pass.
     * @param numPasses the num passes.
     */
    @Override
    public void setSourceProgressivePasses(int minPass, int numPasses) {
        throw new UnsupportedOperationException(NOT_COMPATIBLE);
    }

    /**
     * Sets the source subsampling.
     *
     * @param sourceXSubsampling the source x subsampling.
     * @param sourceYSubsampling the source y subsampling.
     * @param subsamplingXOffset the subsampling x offset.
     * @param subsamplingYOffset the subsampling y offset.
     */
    @Override
    public void setSourceSubsampling(
            int sourceXSubsampling,
            int sourceYSubsampling,
            int subsamplingXOffset,
            int subsamplingYOffset) {
        throw new UnsupportedOperationException(NOT_COMPATIBLE);
    }

    /**
     * Sets the voi lut index.
     *
     * @param voiLUTIndex the voi lut index.
     */
    public void setVoiLUTIndex(int voiLUTIndex) {
        this.voiLUTIndex = Math.max(voiLUTIndex, 0);
    }

    /**
     * Sets the voi lut shape.
     *
     * @param voiLutShape the voi lut shape.
     */
    public void setVoiLutShape(LutShape voiLutShape) {
        this.voiLutShape = voiLutShape;
    }

    /**
     * Executes the values. operation.
     *
     * @param windowCenter the center of window DICOM values.
     */
    public void setWindowCenter(Double windowCenter) {
        this.windowCenter = windowCenter;
    }

    /**
     * Sets the window index.
     *
     * @param windowIndex the window index.
     */
    public void setWindowIndex(int windowIndex) {
        this.windowIndex = Math.max(windowIndex, 0);
    }

    /**
     * Executes the level. operation.
     *
     * @param windowWidth the width from low to high input DICOM values around level.
     */
    public void setWindowWidth(Double windowWidth) {
        this.windowWidth = windowWidth;
    }

    /**
     * Resolves an explicit request override against the legacy reader-wide conversion setting.
     *
     * @param defaultValue the reader-wide setting used when this request has no override
     * @return whether floating-point conversion is enabled for this read
     */
    boolean resolveFloatImageConversion(boolean defaultValue) {
        return allowFloatImageConversion == null ? defaultValue : allowFloatImageConversion;
    }

}
