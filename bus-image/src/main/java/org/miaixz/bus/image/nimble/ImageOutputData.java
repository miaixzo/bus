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
        this.tsuid = ImageOutputData.adaptSuitableSyntax(desc.getBitsStored(), type, Objects.requireNonNull(tsuid));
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
     * Executes the adapt tags to raw image operation.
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
        int bitsAllocated = (int) img.elemSize1() * 8;
        int bitsStored = Math.min(desc.getBitsStored(), bitsAllocated);
        data.setInt(Tag.BitsAllocated, VR.US, bitsAllocated);
        data.setInt(Tag.BitsStored, VR.US, bitsStored);
        data.setInt(Tag.HighBit, VR.US, bitsStored - 1);
        data.setInt(Tag.PixelRepresentation, VR.US, signed);
        String pmi = desc.getPhotometricInterpretation().toString();
        if (img.channels() > 1) {
            pmi = Photometric.RGB.toString();
            data.setInt(Tag.PlanarConfiguration, VR.US, 0);
            RGBImageVoiLut.removePaletteColorLookupTable(data);
        }
        data.setString(Tag.PhotometricInterpretation, VR.CS, pmi);
    }

    /**
     * Executes the adapt suitable syntax operation.
     *
     * @param bitStored the bit stored.
     * @param type      the type.
     * @param dstTsuid  the dst tsuid.
     * @return the operation result.
     */
    public static String adaptSuitableSyntax(int bitStored, int type, String dstTsuid) {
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
                return type <= CvType.CV_32F ? dstTsuid : UID.ExplicitVRLittleEndian.uid;

            case UID.JPEGXLJPEGRecompression:
            case UID.JPEGXL:
                return type <= CvType.CV_8S ? dstTsuid
                        : type <= CvType.CV_32F ? UID.JPEGXLLossless.uid : UID.ExplicitVRLittleEndian.uid;

            default:
                return dstTsuid;
        }
    }

    /**
     * Determines whether adaptable syntax.
     *
     * @param uid the uid.
     * @return true if the condition is met; otherwise false.
     */
    public static boolean isAdaptableSyntax(String uid) {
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
     * Gets the frame size in bytes.
     *
     * @param image the image.
     * @return the frame size.
     */
    private static double frameSizeInBytes(PlanarImage image) {
        return (double) image.width() * image.height() * image.elemSize();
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
     * Writes the compressed image data.
     *
     * @param dos     the dos.
     * @param dataSet the data set.
     * @param params  the params.
     * @throws IOException if the operation cannot be completed.
     */
    public void writeCompressedImageData(ImageOutputStream dos, Attributes dataSet, int[] params) throws IOException {
        Mat buf = null;
        MatOfInt dicomParams = null;
        try {
            dicomParams = new MatOfInt(params);
            double uncompressedFrameSize = frameSizeInBytes(images.get(0).get());
            for (int i = 0; i < images.size(); i++) {
                PlanarImage image = images.get(i).get();
                boolean releaseSrc = image.isReleasedAfterProcessing();
                PlanarImage writeImg = Builder.isJpeg2000(tsuid) || Builder.isJpegXL(tsuid) ? image
                        : RGBImageVoiLut.bgr2rgb(image);
                if (releaseSrc && !writeImg.equals(image)) {
                    image.release();
                }
                buf = Imgcodecs.dicomJpgWrite(writeImg.toMat(), dicomParams, Normal.EMPTY);
                if (buf.empty()) {
                    writeImg.release();
                    throw new IOException("Native encoding error: null image");
                }
                int compressedLength = buf.width() * buf.height() * (int) buf.elemSize();
                if (i == 0) {
                    adaptCompressionRatio(dataSet, params, uncompressedFrameSize / compressedLength);
                    dos.writeDataset(null, dataSet);
                    dos.writeHeader(Tag.PixelData, VR.OB, -1);
                    dos.writeHeader(Tag.Item, null, 0);
                }
                if (releaseSrc) {
                    writeImg.release();
                }

                byte[] bSrcData = new byte[compressedLength];
                buf.get(0, 0, bSrcData);
                dos.writeHeader(Tag.Item, null, bSrcData.length);
                dos.write(bSrcData);
            }
            dos.writeHeader(Tag.SequenceDelimitationItem, null, 0);
        } catch (Throwable t) {
            throw new IOException("Native encoding error", t);
        } finally {
            ImageReader.closeMat(dicomParams);
            ImageReader.closeMat(buf);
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
     * Executes the writ raw image data operation.
     *
     * @param dos  the dos.
     * @param data the data.
     */
    public void writRawImageData(ImageOutputStream dos, Attributes data) {
        try {
            PlanarImage fistImage = getFirstImage().get();
            adaptTagsToRawImage(data, fistImage, desc);
            dos.writeDataset(null, data);

            int type = CvType.depth(fistImage.type());
            int imgSize = fistImage.width() * fistImage.height();
            int channels = CvType.channels(fistImage.type());
            int length = images.size() * imgSize * (int) fistImage.elemSize();
            dos.writeHeader(Tag.PixelData, VR.OB, length);

            if (type <= CvType.CV_8S) {
                byte[] srcData = new byte[imgSize * channels];
                for (SupplierEx<PlanarImage, IOException> image : images) {
                    PlanarImage img = RGBImageVoiLut.bgr2rgb(image.get());
                    img.get(0, 0, srcData);
                    dos.write(srcData);
                }
            } else if (type <= CvType.CV_16S) {
                short[] srcData = new short[imgSize * channels];
                ByteBuffer bb = ByteBuffer.allocate(srcData.length * 2);
                bb.order(ByteOrder.LITTLE_ENDIAN);
                for (SupplierEx<PlanarImage, IOException> image : images) {
                    PlanarImage img = RGBImageVoiLut.bgr2rgb(image.get());
                    img.get(0, 0, srcData);
                    bb.asShortBuffer().put(srcData);
                    dos.write(bb.array());
                }
            } else if (type == CvType.CV_32S) {
                int[] srcData = new int[imgSize * channels];
                ByteBuffer bb = ByteBuffer.allocate(srcData.length * 4);
                bb.order(ByteOrder.LITTLE_ENDIAN);
                for (SupplierEx<PlanarImage, IOException> image : images) {
                    PlanarImage img = RGBImageVoiLut.bgr2rgb(image.get());
                    img.get(0, 0, srcData);
                    bb.asIntBuffer().put(srcData);
                    dos.write(bb.array());
                }
            } else if (type == CvType.CV_32F) {
                float[] srcData = new float[imgSize * channels];
                ByteBuffer bb = ByteBuffer.allocate(srcData.length * 4);
                bb.order(ByteOrder.LITTLE_ENDIAN);
                for (SupplierEx<PlanarImage, IOException> image : images) {
                    PlanarImage img = RGBImageVoiLut.bgr2rgb(image.get());
                    img.get(0, 0, srcData);
                    bb.asFloatBuffer().put(srcData);
                    dos.write(bb.array());
                }
            } else if (type == CvType.CV_64F) {
                double[] srcData = new double[imgSize * channels];
                ByteBuffer bb = ByteBuffer.allocate(srcData.length * 8);
                bb.order(ByteOrder.LITTLE_ENDIAN);
                for (SupplierEx<PlanarImage, IOException> image : images) {
                    PlanarImage img = RGBImageVoiLut.bgr2rgb(image.get());
                    img.get(0, 0, srcData);
                    bb.asDoubleBuffer().put(srcData);
                    dos.write(bb.array());
                }
            } else {
                throw new IllegalStateException("Cannot write this unknown image type");
            }
        } catch (Exception e) {
            Logger.error(false, "Image", "Writing raw pixel data", e);
        }
    }

    /**
     * Executes the adapt tags to compressed image operation.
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
        Photometric pmi = desc.getPhotometricInterpretation();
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
        if (ts != TransferSyntaxType.JPEG_2000 && bitCompressed == 8 && bitAllocated == 16) {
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
        data.setInt(Tag.BitsStored, VR.US, bitCompressed);
        data.setInt(Tag.HighBit, VR.US, bitCompressed - 1);
        data.setInt(Tag.PixelRepresentation, VR.US, signed ? 1 : 0);
        if (img.channels() > 1) {
            data.setInt(Tag.PlanarConfiguration, VR.US, 0);
            pmi = Photometric.RGB.compress(tsuid);
        }
        data.setString(Tag.PhotometricInterpretation, VR.CS, pmi.toString());
        return params;
    }

}
