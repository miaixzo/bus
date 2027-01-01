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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.image.Builder;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.UID;
import org.miaixz.bus.image.galaxy.SupplierEx;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.galaxy.io.ImageOutputStream;
import org.miaixz.bus.image.nimble.codec.TransferSyntaxType;
import org.miaixz.bus.image.nimble.opencv.PlanarImage;
import org.miaixz.bus.image.nimble.stream.ImageDescriptor;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.opencv.core.CvType;
import org.miaixz.bus.opencv.core.Mat;
import org.miaixz.bus.opencv.core.MatOfInt;
import org.miaixz.bus.opencv.imgcodecs.Imgcodecs;

/**
 * Supplies output image frames with their descriptor and adapts DICOM pixel attributes and transfer syntax to the data.
 *
 * @author Kimi Liu
 */
public class ImageOutputData {

    /**
     * The images value.
     */
    private final List<SupplierEx<PlanarImage, IOException>> images;

    /**
     * The desc value.
     */
    private final ImageDescriptor desc;

    /**
     * The tsuid value.
     */
    private final String tsuid;

    /**
     * Creates a new instance.
     *
     * @param images the images.
     * @param desc   the desc.
     * @param tsuid  the tsuid.
     * @throws IOException if the operation cannot be completed.
     */
    public ImageOutputData(List<SupplierEx<PlanarImage, IOException>> images, ImageDescriptor desc, String tsuid)
            throws IOException {
        if (Objects.requireNonNull(images).isEmpty()) {
            throw new IllegalStateException("No image found!");
        }
        this.images = new ArrayList<>(images);
        this.desc = Objects.requireNonNull(desc);
        int type = CvType.depth(getFirstImage().get().type());
        String candidate = adaptSuitableSyntax(desc.getBitsStored(), type, Objects.requireNonNull(tsuid));
        this.tsuid = UID.JPEGLSNearLossless.uid.equals(candidate) && type != CvType.CV_8U
                && (type != CvType.CV_16U || desc.isSigned()) ? UID.JPEGLSLossless.uid : candidate;
        if (!isSupportedSyntax(this.tsuid)) {
            throw new IllegalStateException(this.tsuid + " is not supported as encoding syntax!");
        }
    }

    /**
     * Creates a new instance.
     *
     * @param image the image.
     * @param desc  the desc.
     * @param tsuid the tsuid.
     * @throws IOException if the operation cannot be completed.
     */
    public ImageOutputData(SupplierEx<PlanarImage, IOException> image, ImageDescriptor desc, String tsuid)
            throws IOException {
        this(Collections.singletonList(image), desc, tsuid);
    }

    /**
     * Creates a new instance.
     *
     * @param image the image.
     * @param desc  the desc.
     * @param tsuid the tsuid.
     * @throws IOException if the operation cannot be completed.
     */
    public ImageOutputData(PlanarImage image, ImageDescriptor desc, String tsuid) throws IOException {
        this(Collections.singletonList(() -> image), desc, tsuid);
    }

    /**
     * Selects a transfer syntax compatible with the stored precision and encoder sample type.
     *
     * @param bitStored significant bits per input sample
     * @param type      OpenCV sample depth
     * @param dstTsuid  requested output transfer syntax UID
     * @return a compatible syntax UID, or the requested UID when unknown
     */
    public static String adaptSuitableSyntax(int bitStored, int type, String dstTsuid) {
        if (UID.from(Objects.requireNonNull(dstTsuid)) == null) {
            return dstTsuid;
        }
        if (bitStored <= 1 && !isNativeSyntax(dstTsuid)) {
            return UID.ExplicitVRLittleEndian.uid;
        }
        switch (UID.from(dstTsuid)) {
            case UID.ImplicitVRLittleEndian:
            case UID.ExplicitVRLittleEndian:
                return UID.ExplicitVRLittleEndian.uid;

            case UID.JPEGBaseline8Bit:
                return type <= CvType.CV_8S ? dstTsuid
                        : type <= CvType.CV_16S ? UID.JPEGLosslessSV1.uid : UID.ExplicitVRLittleEndian.uid;

            case UID.JPEGExtended12Bit:
            case UID.JPEGSpectralSelectionNonHierarchical68:
            case UID.JPEGFullProgressionNonHierarchical1012:
                return type <= CvType.CV_16U && bitStored <= 12 ? dstTsuid
                        : type <= CvType.CV_16S ? UID.JPEGLosslessSV1.uid : UID.ExplicitVRLittleEndian.uid;

            case UID.JPEGLossless:
            case UID.JPEGLosslessSV1:
            case UID.JPEGLSLossless:
            case UID.JPEGLSNearLossless:
            case UID.JPEG2000Lossless:
            case UID.JPEG2000:
                return type <= CvType.CV_16S ? dstTsuid : UID.ExplicitVRLittleEndian.uid;

            case UID.JPEGXLLossless:
            case UID.JPEGXLJPEGRecompression:
                return type <= CvType.CV_16S ? UID.JPEGXLLossless.uid : UID.ExplicitVRLittleEndian.uid;

            case UID.JPEGXL:
                return type <= CvType.CV_8S ? dstTsuid
                        : type <= CvType.CV_16S ? UID.JPEGXLLossless.uid : UID.ExplicitVRLittleEndian.uid;

            default:
                return dstTsuid;
        }
    }

    /**
     * Updates frame attributes using the precision and color model actually written by the encoder.
     *
     * @param data  the data.
     * @param img   the img.
     * @param desc  the desc.
     * @param param the param.
     * @return the operation result.
     */
    public int[] adaptTagsToCompressedImage(
            Attributes data,
            PlanarImage img,
            ImageDescriptor desc,
            JpegWriteParam param) {
        int cvType = img.type();
        int elemSize = (int) img.elemSize1();
        int channels = CvType.channels(cvType);
        int depth = CvType.depth(cvType);
        boolean signed = depth != CvType.CV_8U && (depth != CvType.CV_16U || desc.isSigned());
        int dcmFlags = signed ? Imgcodecs.DICOM_FLAG_SIGNED : Imgcodecs.DICOM_FLAG_UNSIGNED;
        int epi = channels == 1 ? Imgcodecs.EPI_Monochrome2 : Imgcodecs.EPI_RGB;
        int bitAllocated = elemSize * 8;
        int bitCompressed = desc.getBitsCompressed();
        if (bitCompressed > bitAllocated) {
            bitCompressed = bitAllocated;
        }
        int bitCompressedForEncoder = bitCompressed;
        int jpeglsNLE = param.getNearLosslessError();
        TransferSyntaxType ts = param.getType();
        int compressType = Imgcodecs.DICOM_CP_JPG;
        if (ts == TransferSyntaxType.JPEG_2000) {
            compressType = Imgcodecs.DICOM_CP_J2K;
        } else if (ts == TransferSyntaxType.JPEG_XL) {
            compressType = Imgcodecs.DICOM_CP_JXL;
            if (UID.from(param.getTransferSyntaxUid()) != UID.JPEGXL || elemSize == 2) {
                param.setCompressionQuality(100);
            }
        } else if (ts == TransferSyntaxType.JPEG_LS) {
            compressType = Imgcodecs.DICOM_CP_JPLS;
            if (signed) {
                Logger.warn(
                        false,
                        "Image",
                        "Force compression to JPEG-LS lossless as lossy is not adapted to signed data.");
                jpeglsNLE = 0;
                // Extend to bit allocated to avoid exception as negative values are treated as large
                // positive values
                bitCompressedForEncoder = 16;
            }
        } else {
            // JPEG encoder
            if (bitCompressed <= 8) {
                bitCompressedForEncoder = bitCompressed = 8;
            } else if (bitCompressed <= 12) {
                if (signed && param.getPrediction() > 1) {
                    Logger.warn(
                            false,
                            "Image",
                            "Force JPEGLosslessNonHierarchical14 compression to 16-bit with signed data.");
                    bitCompressed = 12;
                    bitCompressedForEncoder = 16;
                } else {
                    bitCompressedForEncoder = bitCompressed = 12;
                }
            } else {
                bitCompressedForEncoder = bitCompressed = 16;
            }
        }

        // Specific case not well supported by jpeg and jpeg-ls encoder that reduce the stream to 8-bit
        if (ts != TransferSyntaxType.JPEG_2000 && bitCompressedForEncoder == 8 && bitAllocated == 16) {
            bitCompressedForEncoder = 12;
        }

        int[] params = new int[18];
        params[Imgcodecs.DICOM_PARAM_IMREAD] = Imgcodecs.IMREAD_UNCHANGED; // Image flags
        params[Imgcodecs.DICOM_PARAM_DCM_IMREAD] = dcmFlags; // DICOM flags
        params[Imgcodecs.DICOM_PARAM_WIDTH] = img.width(); // Image width
        params[Imgcodecs.DICOM_PARAM_HEIGHT] = img.height(); // Image height
        params[Imgcodecs.DICOM_PARAM_COMPRESSION] = compressType; // Type of compression
        params[Imgcodecs.DICOM_PARAM_COMPONENTS] = channels; // Number of components
        params[Imgcodecs.DICOM_PARAM_BITS_PER_SAMPLE] = bitCompressedForEncoder; // Bits per sample
        params[Imgcodecs.DICOM_PARAM_INTERLEAVE_MODE] = Imgcodecs.ILV_SAMPLE; // Interleave mode
        params[Imgcodecs.DICOM_PARAM_COLOR_MODEL] = epi; // Photometric interpretation
        params[Imgcodecs.DICOM_PARAM_JPEG_MODE] = param.getJpegMode(); // JPEG Codec mode
        params[Imgcodecs.DICOM_PARAM_JPEGLS_LOSSY_ERROR] = jpeglsNLE; // Lossy error for jpeg-ls
        params[Imgcodecs.DICOM_PARAM_J2K_COMPRESSION_FACTOR] = param.getCompressionRatioFactor(); // JPEG2000 factor of
        // compression ratio
        params[Imgcodecs.DICOM_PARAM_JPEG_QUALITY] = param.getCompressionQuality(); // JPEG lossy quality
        params[Imgcodecs.DICOM_PARAM_JPEG_PREDICTION] = param.getPrediction(); // JPEG lossless prediction
        params[Imgcodecs.DICOM_PARAM_JPEG_PT_TRANSFORM] = param.getPointTransform(); // JPEG lossless transformation
        // point
        params[Imgcodecs.DICOM_PARAM_JXL_EFFORT] = param.getJxlEffort();
        params[Imgcodecs.DICOM_PARAM_JXL_DECODING_SPEED] = param.getJxlDecodingSpeed();

        data.setInt(Tag.Columns, VR.US, img.width());
        data.setInt(Tag.Rows, VR.US, img.height());
        data.setInt(Tag.SamplesPerPixel, VR.US, channels);
        data.setInt(Tag.BitsAllocated, VR.US, bitAllocated);
        bitCompressed = Math.min(bitAllocated, Math.max(bitCompressed, bitCompressedForEncoder));
        data.setInt(Tag.BitsStored, VR.US, bitCompressed);
        data.setInt(Tag.HighBit, VR.US, bitCompressed - 1);
        data.setInt(Tag.PixelRepresentation, VR.US, signed ? 1 : 0);
        updatePhotometric(data, img, desc);
        if (img.channels() > 1 && isAdaptableSyntax(tsuid)) {
            data.setString(Tag.PhotometricInterpretation, VR.CS, Photometric.YBR_FULL.name());
        }
        return params;
    }

    /**
     * Writes the decoded frame layout, including stored precision and color conversion, into the output dataset.
     *
     * @param data the data.
     * @param img  the img.
     * @param desc the desc.
     */
    public static void adaptTagsToRawImage(Attributes data, PlanarImage img, ImageDescriptor desc) {
        int cvType = img.type();
        int channels = CvType.channels(cvType);
        int signed = CvType.depth(cvType) == CvType.CV_16S || desc.isSigned() ? 1 : 0;
        data.setInt(Tag.Columns, VR.US, img.width());
        data.setInt(Tag.Rows, VR.US, img.height());
        data.setInt(Tag.SamplesPerPixel, VR.US, channels);
        int bitsAllocated = isUnsignedInt(img, desc) ? Integer.SIZE : (int) img.elemSize1() * 8;
        int bitsStored = Math.min(desc.getBitsStored(), bitsAllocated);
        data.setInt(Tag.BitsAllocated, VR.US, bitsAllocated);
        data.setInt(Tag.BitsStored, VR.US, bitsStored);
        data.setInt(Tag.HighBit, VR.US, bitsStored - 1);
        data.setInt(Tag.PixelRepresentation, VR.US, signed);
        updatePhotometric(data, img, desc);
    }

    /**
     * Describes the decoded sample order and records irreversible color rounding independently of compression.
     *
     * @param data output pixel attributes
     * @param img  decoded frame
     * @param desc original color representation
     */
    private static void updatePhotometric(Attributes data, PlanarImage img, ImageDescriptor desc) {
        String pmi = desc.getPhotometricInterpretation().toString();
        if (img.channels() > 1) {
            if (switch (desc.getPhotometricInterpretation()) {
                case YBR_FULL, YBR_FULL_422, YBR_PARTIAL_422, YBR_PARTIAL_420 -> true;
                default -> false;
            }) {
                data.setString(Tag.LossyImageCompression, VR.CS, "01");
            }
            pmi = Photometric.RGB.toString();
            data.setInt(Tag.PlanarConfiguration, VR.US, 0);
            RGBImageVoiLut.removePaletteColorLookupTable(data);
        }
        data.setString(Tag.PhotometricInterpretation, VR.CS, pmi);
    }

    /**
     * Distinguishes unsigned 32-bit integer samples promoted for exact arithmetic from actual double pixel data.
     *
     * @param image decoded frame
     * @param desc  original pixel description
     * @return true when output requires unsigned integer words
     */
    private static boolean isUnsignedInt(PlanarImage image, ImageDescriptor desc) {
        return image.depth() == CvType.CV_64F && desc.getBitsAllocated() == Integer.SIZE && !desc.isSigned();
    }

    /**
     * Gets the first image.
     *
     * @return the first image.
     */
    public SupplierEx<PlanarImage, IOException> getFirstImage() {
        return images.get(0);
    }

    /**
     * Gets the images.
     *
     * @return the images.
     */
    public List<SupplierEx<PlanarImage, IOException>> getImages() {
        return images;
    }

    /**
     * Gets the tsuid.
     *
     * @return the tsuid.
     */
    public String getTsuid() {
        return tsuid;
    }

    /**
     * Determines whether adaptable syntax.
     *
     * @param uid the uid.
     * @return true if the condition is met; otherwise false.
     */
    public static boolean isAdaptableSyntax(String uid) {
        if (UID.from(Objects.requireNonNull(uid)) == null) {
            return false;
        }
        switch (UID.from(uid)) {
            case UID.JPEGBaseline8Bit:
            case UID.JPEGExtended12Bit:
            case UID.JPEGSpectralSelectionNonHierarchical68:
            case UID.JPEGFullProgressionNonHierarchical1012:
                return true;

            default:
                return false;
        }
    }

    /**
     * Determines whether native syntax.
     *
     * @param uid the uid.
     * @return true if the condition is met; otherwise false.
     */
    public static boolean isNativeSyntax(String uid) {
        if (UID.from(Objects.requireNonNull(uid)) == null) {
            return false;
        }
        switch (UID.from(uid)) {
            case UID.ImplicitVRLittleEndian:
            case UID.ExplicitVRLittleEndian:
                return true;

            default:
                return false;
        }
    }

    /**
     * Determines whether supported syntax.
     *
     * @param uid the uid.
     * @return true if the condition is met; otherwise false.
     */
    public static boolean isSupportedSyntax(String uid) {
        Objects.requireNonNull(uid, "Transfer syntax UID");
        if (UID.from(uid) == null) {
            return false;
        }
        switch (UID.from(uid)) {
            case UID.ImplicitVRLittleEndian:
            case UID.ExplicitVRLittleEndian:
            case UID.JPEGBaseline8Bit:
            case UID.JPEGExtended12Bit:
            case UID.JPEGSpectralSelectionNonHierarchical68:
            case UID.JPEGFullProgressionNonHierarchical1012:
            case UID.JPEGLossless:
            case UID.JPEGLosslessSV1:
            case UID.JPEGLSLossless:
            case UID.JPEGLSNearLossless:
            case UID.JPEG2000Lossless:
            case UID.JPEG2000:
            case UID.JPEGXLLossless:
            case UID.JPEGXLJPEGRecompression:
            case UID.JPEGXL:
                // case UID.JPEG2000Part2MultiComponentLosslessOnly:
                // case UID.JPEG2000Part2MultiComponent:
                return true;

            default:
                return false;
        }
    }

    /**
     * Writes the dataset and frames using the encoding selected for the decoded samples. Both file and network writers
     * use this path so that compression fallback updates the same pixel attributes.
     *
     * @param stream  destination configured for the selected transfer syntax
     * @param dataset output attributes without the source pixel data
     * @param options compression settings, or {@code null} for codec defaults or native output
     * @throws IOException if a frame cannot be decoded, encoded or written
     */
    public void writeImageData(ImageOutputStream stream, Attributes dataset, JpegWriteParam options)
            throws IOException {
        if (isNativeSyntax(tsuid)) {
            writeNativeFrames(stream, dataset);
            return;
        }
        JpegWriteParam settings = options != null && tsuid.equals(options.getTransferSyntaxUid()) ? options
                : JpegWriteParam.buildDicomImageWriteParam(tsuid);
        int[] parameters = adaptTagsToCompressedImage(dataset, getFirstImage().get(), desc, settings);
        writeCompressedImageData(stream, dataset, parameters);
    }

    /**
     * Writes the compressed image data.
     *
     * @param dos     destination configured for encapsulated pixels
     * @param dataSet attributes to update with the measured frame compression ratio
     * @param params  native encoder settings for the selected transfer syntax
     * @throws IOException if encoding or writing a frame fails
     */
    public void writeCompressedImageData(ImageOutputStream dos, Attributes dataSet, int[] params) throws IOException {
        Mat buf = null;
        MatOfInt dicomParams = null;
        try {
            dicomParams = new MatOfInt(params);
            PlanarImage first = getFirstImage().get();
            double uncompressedFrameSize = frameSizeInBytes(first);
            for (int i = 0; i < images.size(); i++) {
                PlanarImage image = i == 0 ? first : images.get(i).get();
                boolean releaseSrc = image.isReleasedAfterProcessing();
                PlanarImage writeImg = Builder.isJpeg2000(tsuid) || Builder.isJpegXL(tsuid) ? image
                        : RGBImageVoiLut.bgr2rgb(image);
                if (releaseSrc && writeImg != image) {
                    image.release();
                }
                ImageReader.closeMat(buf);
                buf = null;
                try {
                    buf = Imgcodecs.dicomJpgWrite(writeImg.toMat(), dicomParams, Normal.EMPTY);
                } finally {
                    if (releaseSrc || writeImg != image) {
                        writeImg.release();
                    }
                }
                if (buf.empty()) {
                    throw new IOException("Native encoding error: null image");
                }
                int compressedLength = buf.width() * buf.height() * (int) buf.elemSize();
                if (i == 0) {
                    adaptCompressionRatio(dataSet, params, uncompressedFrameSize / compressedLength);
                    dos.writeDataset(null, dataSet);
                    dos.writeHeader(Tag.PixelData, VR.OB, -1);
                    dos.writeHeader(Tag.Item, null, 0);
                }
                byte[] bSrcData = new byte[compressedLength];
                buf.get(0, 0, bSrcData);
                dos.writeHeader(Tag.Item, null, bSrcData.length + (bSrcData.length & 1));
                dos.write(bSrcData);
                if ((bSrcData.length & 1) != 0) {
                    dos.write(0);
                }
            }
            dos.writeHeader(Tag.SequenceDelimitationItem, null, 0);
        } catch (RuntimeException failure) {
            throw new IOException("Native encoding error", failure);
        } finally {
            ImageReader.closeMat(dicomParams);
            ImageReader.closeMat(buf);
        }
    }

    /**
     * Writes native pixel data, preserving the original unsigned 32-bit sample width for promoted integer frames.
     *
     * @param dos  output stream configured for native pixels
     * @param data dataset to update before writing the pixel bytes
     * @throws UncheckedIOException if the underlying writer or frame supplier fails
     */
    public void writRawImageData(ImageOutputStream dos, Attributes data) {
        try {
            writeNativeFrames(dos, data);
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot write native pixel data", failure);
        }
    }

    /**
     * Serializes all native frames as one even-length value with padding only after the final frame.
     *
     * @param dos  destination dataset stream
     * @param data attributes whose pixel layout is updated from the first frame
     * @throws IOException if a frame cannot be obtained or the output stream fails
     */
    private void writeNativeFrames(ImageOutputStream dos, Attributes data) throws IOException {
        PlanarImage firstImage = getFirstImage().get();
        adaptTagsToRawImage(data, firstImage, desc);
        dos.writeDataset(null, data);

        int width = firstImage.width();
        int height = firstImage.height();
        int layout = firstImage.type();
        int type = CvType.depth(layout);
        int imgSize = Math.multiplyExact(width, height);
        int channels = CvType.channels(layout);
        boolean unsignedInt = isUnsignedInt(firstImage, desc);
        int sampleSize = unsignedInt ? Integer.BYTES : (int) firstImage.elemSize1();
        int length = Math.multiplyExact(Math.multiplyExact(images.size(), imgSize), channels * sampleSize);
        dos.writeHeader(Tag.PixelData, sampleSize == 1 ? VR.OB : VR.OW, Math.addExact(length, length & 1));

        int count = Math.multiplyExact(imgSize, channels);
        ByteBuffer buffer = ByteBuffer.allocate(Math.multiplyExact(count, sampleSize)).order(ByteOrder.LITTLE_ENDIAN);
        Object samples = switch (type) {
            case CvType.CV_8U, CvType.CV_8S -> buffer.array();
            case CvType.CV_16U, CvType.CV_16S -> new short[count];
            case CvType.CV_32S -> new int[count];
            case CvType.CV_32F -> new float[count];
            case CvType.CV_64F -> new double[count];
            default -> throw new IOException("Unsupported native pixel depth: " + type);
        };
        for (int i = 0; i < images.size(); i++) {
            PlanarImage frame = i == 0 ? firstImage : images.get(i).get();
            PlanarImage rgb = frame;
            try {
                if (frame.type() != layout || frame.width() != width || frame.height() != height) {
                    throw new IOException("Inconsistent pixel layout at frame " + i);
                }
                rgb = RGBImageVoiLut.bgr2rgb(frame);
                buffer.clear();
                switch (samples) {
                    case byte[] values -> rgb.get(0, 0, values);
                    case short[] values -> {
                        rgb.get(0, 0, values);
                        buffer.asShortBuffer().put(values);
                    }
                    case int[] values -> {
                        rgb.get(0, 0, values);
                        buffer.asIntBuffer().put(values);
                    }
                    case float[] values -> {
                        rgb.get(0, 0, values);
                        buffer.asFloatBuffer().put(values);
                    }
                    case double[] values -> {
                        rgb.get(0, 0, values);
                        if (unsignedInt) {
                            for (double value : values) {
                                buffer.putInt((int) (long) value);
                            }
                        } else {
                            buffer.asDoubleBuffer().put(values);
                        }
                    }
                    default -> throw new IOException("Unsupported sample buffer");
                }
                dos.write(buffer.array());
            } finally {
                if (rgb != frame) {
                    rgb.release();
                }
                if (frame.isReleasedAfterProcessing()) {
                    frame.release();
                }
            }
        }
        if ((length & 1) != 0) {
            dos.write(0);
        }
    }

    /**
     * Executes the adapt compression ratio operation.
     *
     * @param dataSet the data set.
     * @param params  the params.
     * @param ratio   the ratio.
     */
    private void adaptCompressionRatio(Attributes dataSet, int[] params, double ratio) {
        if (TransferSyntaxType.isLossyCompression(tsuid)) {
            setLossyCompressionTags(dataSet, params[Imgcodecs.DICOM_PARAM_COMPRESSION], ratio);
        }
    }

    /**
     * Appends a value to an array.
     *
     * @param array the array.
     * @param value the value.
     * @return the updated array.
     */
    private double[] appendToArray(double[] array, double value) {
        double[] result = Arrays.copyOf(array, array.length + 1);
        result[result.length - 1] = value;
        return result;
    }

    /**
     * Gets the frame size in bytes.
     *
     * @param image the image.
     * @return the frame size.
     */
    private static double frameSizeInBytes(PlanarImage image) {
        return (double) image.width() * image.height() * image.elemSize();
    }

    /**
     * Gets the compression method.
     *
     * @param compressType the compression type.
     * @return the compression method.
     */
    private String getCompressionMethod(int compressType) {
        return switch (compressType) {
            case Imgcodecs.DICOM_CP_J2K -> "ISO_15444_1";
            case Imgcodecs.DICOM_CP_JPLS -> "ISO_14495_1";
            case Imgcodecs.DICOM_CP_JXL -> "ISO_18181_1";
            default -> "ISO_10918_1";
        };
    }

    /**
     * Sanitizes compression methods.
     *
     * @param methods the methods.
     * @return the sanitized methods.
     */
    private String[] sanitizeCompressionMethods(String[] methods) {
        for (int i = 0; i < methods.length; i++) {
            if (!StringKit.hasText(methods[i])) {
                methods[i] = "unknown";
            }
        }
        return methods;
    }

    /**
     * Sets lossy compression tags.
     *
     * @param dataSet      the data set.
     * @param compressType the compression type.
     * @param ratio        the compression ratio.
     */
    private void setLossyCompressionTags(Attributes dataSet, int compressType, double ratio) {
        dataSet.setString(Tag.LossyImageCompression, VR.CS, "01");

        String method = getCompressionMethod(compressType);
        dataSet.setString(Tag.LossyImageCompressionMethod, VR.CS, updateCompressionMethods(dataSet, method));
        if (ratio > 0 && Double.isFinite(ratio)) {
            dataSet.setDouble(Tag.LossyImageCompressionRatio, VR.DS, updateCompressionRatios(dataSet, ratio));
        } else {
            Logger.warn(false, "Image", "Cannot compute the lossy compression ratio of {}", method);
        }
    }

    /**
     * Updates compression methods.
     *
     * @param dataSet the data set.
     * @param method  the method.
     * @return the updated methods.
     */
    private String[] updateCompressionMethods(Attributes dataSet, String method) {
        String[] existing = Builder
                .getStringArrayFromDicomElement(dataSet, Tag.LossyImageCompressionMethod, Normal.EMPTY_STRING_ARRAY);
        String[] updated = Arrays.copyOf(existing, existing.length + 1);
        updated[updated.length - 1] = method;
        return sanitizeCompressionMethods(updated);
    }

    /**
     * Updates compression ratios.
     *
     * @param dataSet the data set.
     * @param ratio   the ratio.
     * @return the updated ratios.
     */
    private double[] updateCompressionRatios(Attributes dataSet, double ratio) {
        double[] existing = dataSet.getDoubles(Tag.LossyImageCompressionRatio);
        return existing == null ? new double[] { ratio } : appendToArray(existing, ratio);
    }

}
