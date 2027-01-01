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

import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import javax.imageio.ImageTypeSpecifier;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.spi.ImageReaderSpi;

import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.xyz.IoKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.UID;
import org.miaixz.bus.image.galaxy.SupplierEx;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.BulkData;
import org.miaixz.bus.image.galaxy.data.Fragments;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.galaxy.io.BulkDataDescriptor;
import org.miaixz.bus.image.galaxy.io.ImageInputStream;
import org.miaixz.bus.image.metric.Editable;
import org.miaixz.bus.image.nimble.codec.TransferSyntaxType;
import org.miaixz.bus.image.nimble.codec.jpeg.JPEGParser;
import org.miaixz.bus.image.nimble.opencv.ImageCV;
import org.miaixz.bus.image.nimble.opencv.ImageConversion;
import org.miaixz.bus.image.nimble.opencv.ImageIOHandler;
import org.miaixz.bus.image.nimble.opencv.ImageTransformer;
import org.miaixz.bus.image.nimble.opencv.OpenCVNativeLoader;
import org.miaixz.bus.image.nimble.opencv.PlanarImage;
import org.miaixz.bus.image.nimble.opencv.lut.ModalityLutModule;
import org.miaixz.bus.image.nimble.stream.*;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.opencv.core.*;
import org.miaixz.bus.opencv.imgcodecs.Imgcodecs;
import org.miaixz.bus.opencv.imgproc.Imgproc;

/**
 * DICOM image reader for reading image data from DICOM objects.
 * <p>
 * This class supports DICOM objects that contain pixel data and uses the OpenCV native library to read compressed and
 * uncompressed pixel data. It provides image reading operations for raw images, modality LUT application, VOI LUT
 * application, and related workflows.
 * </p>
 *
 * @author Kimi Liu
 */
public class ImageReader extends javax.imageio.ImageReader {

    /**
     * Bulk data descriptor.
     */
    public static final BulkDataDescriptor BULK_DATA_DESCRIPTOR = (itemPointer, privateCreator, tag, vr, length) -> {
        int tagNormalized = Tag.normalizeRepeatingGroup(tag);
        if (tagNormalized == Tag.WaveformData) {
            return itemPointer.size() == 1 && itemPointer.get(0).sequenceTag == Tag.WaveformSequence;
        } else if (ImageReader.BULK_TAGS.contains(tagNormalized)) {
            return itemPointer.isEmpty();
        }
        if (Tag.isPrivateTag(tag)) {
            return length > 1000; // Do not read private values exceeding 1KB into memory
        }
        return switch (vr) {
            case OB, OD, OF, OL, OW, UN -> length > 64;
            default -> false;
        };
    };

    /**
     * Mapping from series UID to float image conversion state.
     */
    private static final Map<String, Boolean> series2FloatImages = new ConcurrentHashMap<>();

    /**
     * DICOM tags that should be handled as bulk data.
     */
    public static Set<Integer> BULK_TAGS = Set.of(
            Tag.PixelDataProviderURL,
            Tag.AudioSampleData,
            Tag.CurveData,
            Tag.SpectroscopyData,
            Tag.RedPaletteColorLookupTableData,
            Tag.GreenPaletteColorLookupTableData,
            Tag.BluePaletteColorLookupTableData,
            Tag.AlphaPaletteColorLookupTableData,
            Tag.LargeRedPaletteColorLookupTableData,
            Tag.LargeGreenPaletteColorLookupTableData,
            Tag.LargeBluePaletteColorLookupTableData,
            Tag.SegmentedRedPaletteColorLookupTableData,
            Tag.SegmentedGreenPaletteColorLookupTableData,
            Tag.SegmentedBluePaletteColorLookupTableData,
            Tag.SegmentedAlphaPaletteColorLookupTableData,
            Tag.OverlayData,
            Tag.EncapsulatedDocument,
            Tag.FloatPixelData,
            Tag.DoubleFloatPixelData,
            Tag.PixelData);

    /**
     * Whether float image conversion is allowed.
     */
    private static boolean allowFloatImageConversion = false;

    static {
        // Load local OpenCV library
        OpenCVNativeLoader loader = new OpenCVNativeLoader();
        loader.init();
    }

    /**
     * Fragment position list.
     */
    private final ArrayList<Integer> fragmentsPositions = new ArrayList<>();

    /**
     * Byte data with image descriptor.
     */
    private BytesWithImageDescriptor bdis;

    /**
     * DICOM image file input stream.
     */
    private ImageFileInputStream dis;

    /**
     * Native pixel stream cached for dataset inflation or frames sharing a partial byte.
     */
    private byte[] nativePixelData;

    /**
     * Creates a new instance.
     *
     * @param originatingProvider Image reader service provider.
     */
    public ImageReader(ImageReaderSpi originatingProvider) {
        super(originatingProvider);
    }

    /**
     * Adds a series-to-float-image mapping.
     *
     * @param seriesInstanceUID  Series instance UID.
     * @param forceToFloatImages Whether conversion to float images is forced.
     */
    public static void addSeriesToFloatImages(String seriesInstanceUID, Boolean forceToFloatImages) {
        series2FloatImages.put(seriesInstanceUID, forceToFloatImages);
    }

    /**
     * Applies the release-after-processing setting to the image.
     *
     * @param imageCV ImageCV object.
     * @param param   Image read parameters.
     * @return Processed ImageCV object.
     */
    public static ImageCV applyReleaseImageAfterProcessing(ImageCV imageCV, ImageReadParam param) {
        if (isReleaseImageAfterProcessing(param)) {
            imageCV.setReleasedAfterProcessing(true);
        }
        return imageCV;
    }

    /**
     * Determines whether rasters can be read.
     *
     * @return true if rasters can be read; otherwise false.
     */
    @Override
    public boolean canReadRaster() {
        return true;
    }

    /**
     * Closes the Mat object.
     *
     * @param mat Mat object to close.
     */
    public static void closeMat(Mat mat) {
        if (mat != null) {
            mat.release();
        }
    }

    /**
     * Releases resources.
     */
    @Override
    public void dispose() {
        resetInternalState();
    }

    /**
     * Gets the default read parameters.
     *
     * @return Default read parameters.
     */
    @Override
    public javax.imageio.ImageReadParam getDefaultReadParam() {
        return new ImageReadParam();
    }

    /**
     * Gets the force-to-float-image setting.
     *
     * @param seriesInstanceUID Series instance UID.
     * @return Whether conversion to float images is forced.
     */
    public static Boolean getForceToFloatImages(String seriesInstanceUID) {
        return series2FloatImages.get(seriesInstanceUID);
    }

    /**
     * Gets the image height.
     *
     * @param frameIndex Frame index.
     * @return Image height.
     */
    @Override
    public int getHeight(int frameIndex) {
        checkIndex(frameIndex);
        return getImageDescriptor().getRows();
    }

    /**
     * Gets the image descriptor.
     *
     * @return Image descriptor.
     */
    public ImageDescriptor getImageDescriptor() {
        if (bdis != null)
            return bdis.getImageDescriptor();
        if (dis == null) {
            throw new IllegalStateException("No image input configured");
        }
        return dis.getImageDescriptor();
    }

    /**
     * Gets the image metadata.
     *
     * @param frameIndex Frame index.
     * @return Image metadata.
     */
    @Override
    public IIOMetadata getImageMetadata(int frameIndex) {
        return null;
    }

    /**
     * Gets the image types.
     *
     * @param frameIndex Frame index.
     * @return Image type iterator.
     */
    @Override
    public Iterator<ImageTypeSpecifier> getImageTypes(int frameIndex) {
        throw new UnsupportedOperationException("not implemented");
    }

    /**
     * Gets the lazily loaded planar image list.
     *
     * @param param  Image read parameters.
     * @param editor Image editor.
     * @return List of lazily loaded planar image suppliers.
     */
    public List<SupplierEx<PlanarImage, IOException>> getLazyPlanarImages(
            ImageReadParam param,
            Editable<PlanarImage> editor) {
        int size = getImageDescriptor().getFrames();
        List<SupplierEx<PlanarImage, IOException>> suppliers = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            final int index = i;
            suppliers.add(new SupplierEx<>() {

                /**
                 * Whether the memoized supplier has completed its first invocation.
                 */
                boolean initialized;

                /**
                 * Current supplier used to initialize or return the memoized result.
                 */
                SupplierEx<PlanarImage, IOException> delegate = this::firstTime;

                /**
                 * Decodes and optionally edits the frame once, then returns the cached image for later requests.
                 *
                 * @return the cached frame image owned by the consumer
                 * @throws IOException if frame decoding or payload serialization fails
                 */
                @Override
                public PlanarImage get() throws IOException {
                    return delegate.get();
                }

                /**
                 * Initializes the memoized supplier once and publishes its cached result.
                 *
                 * @return the initialized supplier result
                 * @throws IOException if reading, writing or the transport fails
                 */
                private synchronized PlanarImage firstTime() throws IOException {
                    if (!initialized) {
                        PlanarImage img = getPlanarImage(index, param);
                        PlanarImage value;
                        if (editor == null) {
                            value = img;
                        } else {
                            try {
                                value = Objects.requireNonNull(editor.process(img), "Frame editor returned no image");
                            } catch (RuntimeException | Error e) {
                                img.release();
                                throw e;
                            }
                            if (value != img) {
                                img.release();
                            }
                        }
                        delegate = () -> value;
                        initialized = true;
                    }
                    return delegate.get();
                }

            });
        }
        return suppliers;
    }

    /**
     * Returns the number of regular images in the study, excluding overlays.
     *
     * @param allowSearch Whether searching is allowed.
     * @return Image count.
     */
    @Override
    public int getNumImages(boolean allowSearch) {
        return getImageDescriptor().getFrames();
    }

    /**
     * Gets the planar image.
     *
     * @return Planar image.
     * @throws IOException if an I/O error occurs.
     */
    public PlanarImage getPlanarImage() throws IOException {
        return getPlanarImage(0, null);
    }

    /**
     * Gets the planar image.
     *
     * @param frame Frame index.
     * @param param Image read parameters.
     * @return Planar image.
     * @throws IOException if an I/O error occurs.
     */
    public PlanarImage getPlanarImage(int frame, ImageReadParam param) throws IOException {
        if (frame < 0 || frame >= getImageDescriptor().getFrames()) {
            return null;
        }
        PlanarImage img = getRawImage(frame, param);
        ImageDescriptor desc = dis == null ? bdis.getImageDescriptor() : dis.getMetadata().getImageDescriptor();
        PlanarImage out = img;
        if (desc.getPhotometricInterpretation() == Photometric.PALETTE_COLOR) {
            Attributes paletteAttributes = dis == null ? bdis.getPaletteColorLookupTable()
                    : dis.getMetadata().getDicomObject();
            out = RGBImageVoiLut.getRGBImageFromPaletteColorModel(
                    out,
                    RGBImageVoiLut.getPaletteColorLookupTable(paletteAttributes));
        }
        if (param != null && param.getSourceRegion() != null) {
            out = ImageTransformer.crop(out.toMat(), param.getSourceRegion());
        }
        if (param != null && param.getSourceRenderSize() != null) {
            out = ImageTransformer.scale(out.toMat(), param.getSourceRenderSize(), Imgproc.INTER_LANCZOS4);
        }
        String seriesUID = desc.getSeriesInstanceUID();
        boolean floatConversion = param == null ? allowFloatImageConversion
                : param.resolveFloatImageConversion(allowFloatImageConversion);
        if (floatConversion && StringKit.hasText(seriesUID)) {
            Boolean isFloatPixelData = series2FloatImages.get(seriesUID);
            if (isFloatPixelData != Boolean.FALSE) {
                if (isFloatPixelData == null) {
                    out = rangeOutsideLut(out, desc, frame, false);
                    series2FloatImages.put(seriesUID, CvType.depth(out.type()) == CvType.CV_32F);
                } else {
                    out = rangeOutsideLut(out, desc, frame, true);
                }
            }
        }
        if (!img.equals(out)) {
            img.release();
        }
        return out;
    }

    /**
     * Gets all planar images.
     *
     * @return Planar image list.
     * @throws IOException if an I/O error occurs.
     */
    public List<PlanarImage> getPlanarImages() throws IOException {
        return getPlanarImages(null);
    }

    /**
     * Gets all planar images.
     *
     * @param param Image read parameters.
     * @return Planar image list.
     * @throws IOException if an I/O error occurs.
     */
    public List<PlanarImage> getPlanarImages(ImageReadParam param) throws IOException {
        List<PlanarImage> list = new ArrayList<>();
        for (int i = 0; i < getImageDescriptor().getFrames(); i++) {
            list.add(getPlanarImage(i, param));
        }
        return list;
    }

    /**
     * Gets the raw image.
     *
     * @param frame Frame index.
     * @param param Image read parameters.
     * @return Raw image.
     * @throws IOException if an I/O error occurs.
     */
    public PlanarImage getRawImage(int frame, ImageReadParam param) throws IOException {
        if (dis == null) {
            return getRawImageFromBytes(frame, param);
        } else {
            try {
                return getRawImageFromFile(frame, param);
            } catch (IOException | CvException failure) {
                throw new IOException("Cannot read pixel data for frame " + frame + " in " + dis.getPath(), failure);
            }
        }
    }

    /**
     * Gets the stream metadata. Metadata after pixel data may be omitted unless no image exists or getStreamMetadata
     * has been called with a node after pixel data.
     *
     * @return Stream metadata.
     * @throws IOException if an I/O error occurs.
     */
    @Override
    public ImageMetaData getStreamMetadata() throws IOException {
        return dis == null ? null : dis.getMetadata();
    }

    /**
     * Gets the image width.
     *
     * @param frameIndex Frame index.
     * @return Image width.
     */
    @Override
    public int getWidth(int frameIndex) {
        checkIndex(frameIndex);
        return getImageDescriptor().getColumns();
    }

    /**
     * Determines whether the image should be released after processing.
     *
     * @param param Image read parameters.
     * @return true if the image should be released after processing; otherwise false.
     */
    public static boolean isReleaseImageAfterProcessing(ImageReadParam param) {
        return param != null && param.getReleaseImageAfterProcessing().orElse(Boolean.FALSE);
    }

    /**
     * Determines whether the transfer syntax is supported.
     *
     * @param uid Transfer syntax UID.
     * @return true if the syntax is supported; otherwise false.
     */
    public static boolean isSupportedSyntax(String uid) {
        UID syntax = UID.from(uid);
        if (syntax == null) {
            return false;
        }
        return switch (syntax) {
            case UID.ImplicitVRLittleEndian, UID.ExplicitVRLittleEndian, UID.ExplicitVRBigEndian, UID.RLELossless, UID.JPEGBaseline8Bit, UID.JPEGExtended12Bit, UID.JPEGSpectralSelectionNonHierarchical68, UID.JPEGFullProgressionNonHierarchical1012, UID.JPEGLossless, UID.JPEGLosslessSV1, UID.JPEGLSLossless, UID.JPEGLSNearLossless, UID.JPEG2000Lossless, UID.JPEG2000, UID.JPEG2000MCLossless, UID.JPEG2000MC, UID.HTJ2KLossless, UID.HTJ2KLosslessRPCL, UID.HTJ2K, UID.JPEGXL, UID.JPEGXLLossless, UID.JPEGXLJPEGRecompression, UID.EncapsulatedUncompressedExplicitVRLittleEndian, UID.DeflatedImageFrameCompression, UID.DeflatedExplicitVRLittleEndian -> true;
            default -> false;
        };
    }

    /**
     * Reads the image.
     *
     * @param frameIndex Frame index.
     * @param param      Image read parameters.
     * @return Buffered image.
     */
    @Override
    public BufferedImage read(int frameIndex, javax.imageio.ImageReadParam param) {
        try {
            PlanarImage img = getPlanarImage(frameIndex, getDefaultReadParam(param));
            return ImageConversion.toBufferedImage(img);
        } catch (Exception e) {
            Logger.error(false, "Image", "Reading image", e);
            return null;
        }
    }

    /**
     * Reads the raster.
     *
     * @param frameIndex Frame index.
     * @param param      Image read parameters.
     * @return Raster.
     */
    @Override
    public Raster readRaster(int frameIndex, javax.imageio.ImageReadParam param) {
        try {
            PlanarImage img = getPlanarImage(frameIndex, getDefaultReadParam(param));
            return ImageConversion.toBufferedImage(img).getRaster();
        } catch (Exception e) {
            Logger.error(false, "Image", "Reading image", e);
            return null;
        }
    }

    /**
     * Removes a series-to-float-image mapping.
     *
     * @param seriesInstanceUID Series instance UID.
     */
    public static void removeSeriesToFloatImages(String seriesInstanceUID) {
        series2FloatImages.remove(seriesInstanceUID);
    }

    /**
     * Allows conversion to float images when the modality LUT result falls outside the original image type range.
     * <p>
     * Note: conversion is disabled by default. If conversion is enabled, <code>
     * removeSeriesToFloatImages()</code> must be called when the series is released.
     *
     * @param allowFloatImageConversion Whether conversion to float images is allowed.
     */
    public static void setAllowFloatImageConversion(boolean allowFloatImageConversion) {
        ImageReader.allowFloatImageConversion = allowFloatImageConversion;
    }

    /**
     * Sets the input source.
     *
     * @param input           Input source.
     * @param seekForwardOnly Whether seeking is forward-only.
     * @param ignoreMetadata  Whether metadata is ignored.
     */
    @Override
    public void setInput(Object input, boolean seekForwardOnly, boolean ignoreMetadata) {
        resetInternalState();
        if (input instanceof ImageFileInputStream) {
            super.setInput(input, seekForwardOnly, ignoreMetadata);
            this.dis = (ImageFileInputStream) input;
            dis.setIncludeBulkData(ImageInputStream.IncludeBulkData.URI);
            dis.setBulkDataDescriptor(BULK_DATA_DESCRIPTOR);
            // Avoid copying pixelData to temporary file
            dis.setURI(ImageFileInputStream.toBulkDataUri(dis.getPath()));
        } else if (input instanceof BytesWithImageDescriptor) {
            this.bdis = (BytesWithImageDescriptor) input;
        } else {
            throw new IllegalArgumentException("Unsupported inputStream: " + input.getClass().getName());
        }
    }

    /**
     * Gets the default read parameters.
     *
     * @param param Image read parameters.
     * @return DICOMImage read parameters.
     */
    protected ImageReadParam getDefaultReadParam(javax.imageio.ImageReadParam param) {
        ImageReadParam dcmParam;
        if (param instanceof ImageReadParam readParam) {
            dcmParam = readParam;
        } else {
            if (param == null) {
                dcmParam = new ImageReadParam();
            } else {
                dcmParam = new ImageReadParam(param);
            }
        }
        return dcmParam;
    }

    /**
     * Gets the raw image from bytes.
     *
     * @param frame Frame index.
     * @param param Image read parameters.
     * @return Raw image.
     * @throws IOException if an I/O error occurs.
     */
    protected PlanarImage getRawImageFromBytes(int frame, ImageReadParam param) throws IOException {
        if (bdis == null) {
            throw new IOException("No BytesWithImageDescriptor found");
        }
        ImageDescriptor desc = getImageDescriptor();
        String tsuid = bdis.getTransferSyntax();
        TransferSyntaxType type = TransferSyntaxType.forUID(tsuid);
        Photometric pmi = desc.getPhotometricInterpretation();
        if (isEncapsulatedNative(tsuid)) {
            return decodeNativeFrame(bdis.getBytes(frame), tsuid, desc, param);
        }
        boolean rawData = type == TransferSyntaxType.NATIVE || type == TransferSyntaxType.RLE
                || type == TransferSyntaxType.DEFLATED;
        int dcmFlags = (type.canEncodeSigned() && desc.isSigned()
                && !(rawData && StoredValue.needsUnsignedDecoding(desc))) ? Imgcodecs.DICOM_FLAG_SIGNED
                        : Imgcodecs.DICOM_FLAG_UNSIGNED;
        if (!rawData && byteYbr2rgb(pmi, tsuid, frame, param)) {
            dcmFlags |= Imgcodecs.DICOM_FLAG_YBR;
            if (type == TransferSyntaxType.JPEG_LS) {
                dcmFlags |= Imgcodecs.DICOM_FLAG_FORCE_RGB_CONVERSION;
            }
        }
        if (bdis.isBigEndian() && bdis.getPixelDataVR().numEndianBytes() > 1) {
            dcmFlags |= Imgcodecs.DICOM_FLAG_BIGENDIAN;
        }
        if (bdis.isFloatPixelData()) {
            dcmFlags |= Imgcodecs.DICOM_FLAG_FLOAT;
        }
        if (UID.RLELossless.uid.equals(tsuid)) {
            dcmFlags |= Imgcodecs.DICOM_FLAG_RLE;
        }
        return decodeBytes(
                bdis.getBytes(frame),
                desc,
                dcmFlags,
                rawData,
                bdis.getPixelDataVR().numEndianBytes(),
                param);
    }

    /**
     * Decodes one frame without changing the source buffer's position, including direct and sliced buffers.
     *
     * @param bytes    frame bytes up to the buffer limit
     * @param desc     pixel layout for the frame
     * @param flags    native decoder flags
     * @param raw      whether to decode native or RLE bytes
     * @param streamVR endian unit size of the source value representation
     * @param param    optional image ownership settings
     * @return decoded samples normalized to the declared stored range
     * @throws IOException if the frame is empty or cannot be decoded
     */
    private static ImageCV decodeBytes(
            ByteBuffer bytes,
            ImageDescriptor desc,
            int flags,
            boolean raw,
            int streamVR,
            ImageReadParam param) throws IOException {
        ByteBuffer source = bytes.slice();
        if (!source.hasRemaining()) {
            throw new IOException("Empty pixel data");
        }
        if (raw && desc.isBanded() && desc.getSamples() == 3 && desc.getPhotometricInterpretation() == Photometric.RGB
                && (flags & Imgcodecs.DICOM_FLAG_RLE) == 0) {
            int unit = desc.getBitsAllocated() / Byte.SIZE;
            int pixels = Math.multiplyExact(desc.getColumns(), desc.getRows());
            int plane = Math.multiplyExact(pixels, unit);
            if (unit == 0 || source.remaining() < 3L * plane) {
                throw new EOFException("Incomplete planar color samples");
            }
            byte[] interleaved = new byte[3 * plane];
            for (int c = 0; c < 3; c++) {
                for (int p = 0; p < pixels; p++) {
                    source.get(c * plane + p * unit, interleaved, (p * 3 + c) * unit, unit);
                }
            }
            source = ByteBuffer.wrap(interleaved);
        }
        Mat buffer = new Mat(1, source.remaining(), CvType.CV_8UC1);
        try {
            if (source.hasArray()) {
                buffer.put(0, 0, source.array(), source.arrayOffset(), source.remaining());
            } else {
                byte[] data = new byte[source.remaining()];
                source.get(data);
                buffer.put(0, 0, data);
            }
            Mat decoded;
            if (raw) {
                MatOfInt parameters = rawParameters(desc, flags, streamVR, false);
                try {
                    decoded = Imgcodecs.dicomRawMatRead(buffer, parameters, desc.getPhotometricInterpretation().name());
                } finally {
                    parameters.release();
                }
            } else {
                decoded = Imgcodecs.dicomJpgMatRead(buffer, flags, Imgcodecs.IMREAD_UNCHANGED);
            }
            return decodedImage(decoded, desc, raw, param);
        } finally {
            buffer.release();
        }
    }

    /**
     * Builds the native decoder parameters without narrowing samples stored in wider containers.
     *
     * @param desc     pixel layout of the source frame
     * @param flags    native decoder flags
     * @param streamVR endian unit size of the input stream
     * @param file     whether the source still has its on-disk sample layout
     * @return parameter matrix owned by the caller
     */
    private static MatOfInt rawParameters(ImageDescriptor desc, int flags, int streamVR, boolean file) {
        int bits = desc.getBitsStored();
        if (bits <= 8 && desc.getBitsAllocated() > 8) {
            bits = 9;
        }
        return new MatOfInt(Imgcodecs.IMREAD_UNCHANGED, flags, desc.getColumns(), desc.getRows(),
                Imgcodecs.DICOM_CP_UNKNOWN, desc.getSamples(), bits,
                desc.isBanded() && (file || desc.getPhotometricInterpretation() != Photometric.RGB
                        || (flags & Imgcodecs.DICOM_FLAG_RLE) != 0) ? Imgcodecs.ILV_NONE : Imgcodecs.ILV_SAMPLE,
                streamVR);
    }

    /**
     * Rejects empty decoder output and applies stored sample semantics before rendering.
     *
     * @param decoded decoder matrix whose ownership is transferred to this method
     * @param desc    pixel layout of the source frame
     * @param raw     whether the frame uses an integer container rather than a compressed image codec
     * @param param   optional image ownership settings
     * @return image managed according to the requested release policy
     * @throws IOException if no pixels were decoded
     */
    private static ImageCV decodedImage(Mat decoded, ImageDescriptor desc, boolean raw, ImageReadParam param)
            throws IOException {
        ImageCV image;
        try {
            if (decoded == null || decoded.empty()) {
                throw new IOException("Cannot decode frame pixel data");
            }
            image = ImageCV.fromMat(decoded);
        } finally {
            if (!(decoded instanceof ImageCV) || decoded.empty()) {
                closeMat(decoded);
            }
        }
        try {
            return applyReleaseImageAfterProcessing(StoredValue.normalize(image, desc, raw), param);
        } catch (RuntimeException | Error failure) {
            image.release();
            throw failure;
        }
    }

    /**
     * Gets the raw image from a file.
     *
     * @param frame Frame index.
     * @param param Image read parameters.
     * @return Raw image.
     * @throws IOException if an I/O error occurs.
     */
    protected PlanarImage getRawImageFromFile(int frame, ImageReadParam param) throws IOException {
        if (dis == null) {
            throw new IOException("No image input stream configured");
        }
        Attributes dcm = dis.getMetadata().getDicomObject();
        boolean floatPixData = false;
        VR.Holder pixeldataVR = new VR.Holder();
        Object pixdata = dcm.getValue(Tag.PixelData, pixeldataVR);
        if (pixdata == null) {
            pixdata = dcm.getValue(Tag.FloatPixelData, pixeldataVR);
            if (pixdata != null) {
                floatPixData = true;
            }
        }
        if (pixdata == null) {
            pixdata = dcm.getValue(Tag.DoubleFloatPixelData, pixeldataVR);
            if (pixdata != null) {
                floatPixData = true;
            }
        }
        ImageDescriptor desc = getImageDescriptor();
        int bitsStored = desc.getBitsStored();
        if (pixdata == null || bitsStored < 1) {
            throw new IOException("No pixel data in this DICOM object");
        }
        Fragments pixeldataFragments = null;
        BulkData bulkData = null;
        boolean bigendian = false;
        if (pixdata instanceof BulkData) {
            bulkData = (BulkData) pixdata;
            bigendian = bulkData.bigEndian();
        } else if (dcm.getString(Tag.PixelDataProviderURL) != null) {
            // TODO Handle JPIP
            // Always little endian:
            // http://dicom.nema.org/medical/dicom/2017b/output/chtml/part05/sect_A.6.html
        } else if (pixdata instanceof Fragments) {
            pixeldataFragments = (Fragments) pixdata;
            bigendian = pixeldataFragments.bigEndian();
        }
        String tsuid = dis.getMetadata().getTransferSyntaxUID();
        TransferSyntaxType type = TransferSyntaxType.forUID(tsuid);
        Photometric pmi = desc.getPhotometricInterpretation();
        boolean rawData = pixeldataFragments == null || type == TransferSyntaxType.NATIVE
                || type == TransferSyntaxType.RLE;
        int dcmFlags = (type.canEncodeSigned() && desc.isSigned()
                && !(rawData && StoredValue.needsUnsignedDecoding(desc))) ? Imgcodecs.DICOM_FLAG_SIGNED
                        : Imgcodecs.DICOM_FLAG_UNSIGNED;
        if (bigendian && pixeldataVR.vr.numEndianBytes() > 1) {
            dcmFlags |= Imgcodecs.DICOM_FLAG_BIGENDIAN;
        }
        if (floatPixData) {
            dcmFlags |= Imgcodecs.DICOM_FLAG_FLOAT;
        }
        if (UID.RLELossless.uid.equals(tsuid)) {
            dcmFlags |= Imgcodecs.DICOM_FLAG_RLE;
        }
        boolean packed = desc.getBitsAllocated() == 1
                && (long) desc.getColumns() * desc.getRows() * desc.getSamples() % Byte.SIZE != 0;
        if (bulkData != null && (type == TransferSyntaxType.DEFLATED || packed)) {
            if (nativePixelData == null) {
                nativePixelData = bulkData.toBytes(pixeldataVR.vr, bigendian);
            }
            return decodeBytes(
                    desc.nativeFrame(nativePixelData, frame),
                    desc,
                    dcmFlags,
                    true,
                    pixeldataVR.vr.numEndianBytes(),
                    param);
        }
        ExtendSegmentedInputImageStream seg = buildSegmentedImageInputStream(frame, pixeldataFragments, bulkData);
        if (isEncapsulatedNative(tsuid)) {
            return decodeNativeFrame(ByteBuffer.wrap(readSegments(seg, Integer.MAX_VALUE)), tsuid, desc, param);
        }
        if (!rawData && fileYbr2rgb(pmi, tsuid, seg, param)) {
            dcmFlags |= Imgcodecs.DICOM_FLAG_YBR;
            if (type == TransferSyntaxType.JPEG_LS) {
                dcmFlags |= Imgcodecs.DICOM_FLAG_FORCE_RGB_CONVERSION;
            }
        }
        if (bulkData != null && desc.isBanded() && pmi == Photometric.RGB) {
            return decodeBytes(
                    ByteBuffer.wrap(readSegments(seg, Integer.MAX_VALUE)),
                    desc,
                    dcmFlags,
                    true,
                    pixeldataVR.vr.numEndianBytes(),
                    param);
        }
        String filename = ImageIOHandler.toNativePath(seg.path());
        var positions = new MatOfDouble(Arrays.stream(seg.segmentPositions()).asDoubleStream().toArray());
        var lengths = new MatOfDouble(Arrays.stream(seg.segmentLengths()).asDoubleStream().toArray());
        try {
            Mat decoded;
            if (rawData) {
                MatOfInt parameters = rawParameters(desc, dcmFlags, pixeldataVR.vr.numEndianBytes(), true);
                try {
                    decoded = Imgcodecs.dicomRawFileRead(filename, positions, lengths, parameters, pmi.name());
                } finally {
                    parameters.release();
                }
            } else {
                decoded = Imgcodecs
                        .dicomJpgFileRead(filename, positions, lengths, dcmFlags, Imgcodecs.IMREAD_UNCHANGED);
            }
            return decodedImage(decoded, desc, rawData, param);
        } finally {
            positions.release();
            lengths.release();
        }
    }

    /**
     * Handles values outside the LUT range.
     *
     * @param input      Input image.
     * @param desc       Image descriptor.
     * @param frameIndex Frame index.
     * @param forceFloat Whether conversion to float is forced.
     * @return Processed image.
     */
    static PlanarImage rangeOutsideLut(PlanarImage input, ImageDescriptor desc, int frameIndex, boolean forceFloat) {
        ModalityLutModule modalityLut = desc.getModalityLutForFrame(frameIndex);
        boolean reset = modalityLut.isReset();
        boolean forceToFloat = forceFloat || reset;
        OptionalDouble rescaleSlope = modalityLut.getRescaleSlope();
        if (forceToFloat || rescaleSlope.isPresent()) {
            double slope = rescaleSlope.orElse(1.0);
            double intercept = modalityLut.getRescaleIntercept().orElse(0.0);
            PlanarImage values = ImageRendering.getImageWithoutEmbeddedOverlay(input, desc, frameIndex);
            try {
                Core.MinMaxLocResult minMax = ImageAdapter.getMinMaxValues(values, desc, frameIndex);
                Pair<Double, Double> rescale = getRescaleSlopeAndIntercept(slope, intercept, minMax);
                if (forceToFloat || slope < 0.5 || rangeOutsideLut(rescale, desc)) {
                    if (!reset) {
                        desc.resetModalityLutForFrame(frameIndex);
                    }
                    ImageCV dstImg = new ImageCV();
                    boolean invertLUT = desc.getPhotometricInterpretation() == Photometric.MONOCHROME1;
                    double alpha = slope;
                    double beta = intercept;
                    if (invertLUT) {
                        alpha = -slope;
                        beta = rescale.getRight() + rescale.getLeft() - intercept;
                    }
                    values.toImageCV().convertTo(dstImg, CvType.CV_32F, alpha, beta);
                    return dstImg;
                }
            } finally {
                if (values != input) {
                    values.release();
                }
            }
        }
        return input;
    }

    /**
     * Builds a segmented image input stream.
     *
     * @param frameIndex Frame index.
     * @param fragments  Fragments.
     * @param bulkData   Bulk data.
     * @return Segmented image input stream.
     * @throws IOException if an I/O error occurs.
     */
    private ExtendSegmentedInputImageStream buildSegmentedImageInputStream(
            int frameIndex,
            Fragments fragments,
            BulkData bulkData) throws IOException {
        long[] offsets;
        int[] length;
        ImageDescriptor desc = getImageDescriptor();
        boolean hasFragments = fragments != null;
        if (frameIndex < 0 || frameIndex >= desc.getFrames()) {
            throw new IOException("No frame at index " + frameIndex);
        }
        if (!hasFragments && bulkData != null) {
            int frameLength = desc.getFrameLength();
            if (frameLength < 1 || (frameIndex + 1L) * frameLength > bulkData.longLength()) {
                throw new EOFException("Missing or truncated pixel data for frame " + frameIndex);
            }
            offsets = new long[1];
            length = new int[offsets.length];
            offsets[0] = bulkData.offset() + (long) frameIndex * frameLength;
            length[0] = frameLength;
        } else if (hasFragments) {
            int frames = desc.getFrames();
            if (fragmentsPositions.isEmpty()) {
                fragmentsPositions.addAll(frameStarts(fragments, frames));
            }
            if (fragmentsPositions.size() != frames) {
                throw new IOException("Cannot match the fragments to all frames");
            }
            int start = fragmentsPositions.get(frameIndex);
            int end = frameIndex + 1 == frames ? fragments.size() : fragmentsPositions.get(frameIndex + 1);
            offsets = new long[end - start];
            length = new int[offsets.length];
            for (int i = 0; i < offsets.length; i++) {
                if (!(fragments.get(start + i) instanceof BulkData item)) {
                    throw new IOException("Missing file segment for fragment " + (start + i));
                }
                offsets[i] = item.offset();
                length[i] = item.length();
            }
        } else {
            throw new IOException("Neither fragments nor BulkData!");
        }
        return new ExtendSegmentedInputImageStream(bulkData == null ? dis.getPath() : bulkData.getFile().toPath(),
                offsets, length, desc);
    }

    /**
     * Maps unsigned Basic Offset Table entries to fragment item starts. If the table is missing or invalid, uses JPEG,
     * JPEG-LS, JPEG 2000 and JPEG XL signatures instead of requiring a complete header in the first fragment.
     *
     * @param fragments offset table followed by the encoded frame fragments
     * @param frames    number of frames declared in the dataset
     * @return one-based fragment indexes in frame order, or an empty list if the boundaries are ambiguous
     * @throws IOException if the source file cannot be read
     */
    public static List<Integer> frameStarts(Fragments fragments, int frames) throws IOException {
        List<Integer> starts = new ArrayList<>();
        if (frames < 1 || fragments.size() <= frames) {
            return starts;
        }
        if (frames == 1 || fragments.size() == frames + 1) {
            for (int i = 1; i <= frames; i++) {
                starts.add(i);
            }
            return starts;
        }
        Object table = fragments.get(0);
        if (table instanceof BulkData bulk && bulk.longLength() == 4L * frames) {
            table = bulk.toBytes(VR.OB, false);
        }
        long offset = 0;
        if (table instanceof byte[] bytes && bytes.length == 4L * frames) {
            ByteBuffer entries = ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            long expected = Integer.toUnsignedLong(entries.getInt());
            for (int i = 1; i < fragments.size(); i++) {
                if (i == 1 && expected != 0) {
                    break;
                }
                if (offset == expected) {
                    starts.add(i);
                    if (!entries.hasRemaining()) {
                        return starts;
                    }
                    expected = Integer.toUnsignedLong(entries.getInt());
                }
                Object item = fragments.get(i);
                if (item instanceof BulkData bulk) {
                    offset += 8L + bulk.longLength();
                } else if (item instanceof byte[] value) {
                    offset += 8L + value.length;
                } else {
                    throw new IOException("Invalid pixel fragment " + i);
                }
            }
            starts.clear();
        }
        for (int i = 1; i < fragments.size(); i++) {
            Object item = fragments.get(i);
            byte[] header;
            if (item instanceof BulkData bulk) {
                try (InputStream stream = bulk.openStream()) {
                    header = stream.readNBytes(Math.min(12, bulk.length()));
                }
            } else if (item instanceof byte[] bytes) {
                header = bytes;
            } else {
                continue;
            }
            if (header.length >= 2 && header[0] == -1
                    && (header[1] == 10 || header.length >= 3 && header[1] == -40 && header[2] == -1
                            || header.length >= 4 && header[1] == 79 && header[2] == -1 && header[3] == 81)
                    || header.length >= 8 && ByteBuffer.wrap(header).getInt() == 12
                            && (ByteBuffer.wrap(header).getInt(4) == 0x6A502020
                                    || ByteBuffer.wrap(header).getInt(4) == 0x4A584C20)) {
                starts.add(i);
            }
        }
        return starts.size() == frames && starts.getFirst() == 1 ? starts : List.of();
    }

    /**
     * Joins the file segments of one frame, optionally stopping after the JPEG header probe.
     *
     * @param seg   file-backed segments for the selected frame
     * @param limit maximum number of bytes to read
     * @return contiguous frame bytes or the requested prefix
     * @throws IOException if the file is truncated or the frame exceeds the Java buffer limit
     */
    private static byte[] readSegments(ExtendSegmentedInputImageStream seg, int limit) throws IOException {
        long size = Arrays.stream(seg.segmentLengths()).asLongStream().sum();
        if (size <= 0 || size > Integer.MAX_VALUE && limit == Integer.MAX_VALUE) {
            throw new IOException("Invalid frame length: " + size);
        }
        ByteBuffer data = ByteBuffer.allocate((int) Math.min(size, limit));
        try (var channel = Files.newByteChannel(seg.path())) {
            for (int i = 0; i < seg.segmentLengths().length && data.hasRemaining(); i++) {
                channel.position(seg.segmentPositions()[i]);
                data.limit(data.position() + Math.min(data.remaining(), seg.segmentLengths()[i]));
                while (data.hasRemaining()) {
                    if (channel.read(data) < 0) {
                        throw new EOFException("Incomplete frame segment");
                    }
                }
                data.limit(data.capacity());
            }
        }
        return data.array();
    }

    /**
     * Identifies transfer syntaxes carrying one native or raw-deflated frame per fragment.
     *
     * @param tsuid transfer syntax UID
     * @return true if the fragment contains native sample bytes after optional inflation
     */
    public static boolean isEncapsulatedNative(String tsuid) {
        return UID.from(tsuid) != null && TransferSyntaxType.forUID(tsuid) == TransferSyntaxType.ENCAPSULATED_NATIVE;
    }

    /**
     * Reads a complete native frame from an encapsulated item, ignoring the even-length item padding.
     *
     * @param bytes encoded item bytes
     * @param tsuid encapsulated native transfer syntax
     * @param desc  pixel layout of the frame
     * @param param optional image ownership settings
     * @return normalized native frame
     * @throws IOException if the item is truncated or cannot be inflated
     */
    private static ImageCV decodeNativeFrame(ByteBuffer bytes, String tsuid, ImageDescriptor desc, ImageReadParam param)
            throws IOException {
        int length = desc.getFrameLength();
        if (length <= 0) {
            throw new IOException("Invalid native frame length: " + length);
        }
        ByteBuffer source = bytes.slice();
        if (UID.DeflatedImageFrameCompression.uid.equals(tsuid)) {
            Inflater inflater = new Inflater(true);
            try {
                inflater.setInput(source);
                byte[] data = new byte[length];
                int written = 0;
                while (written < length && !inflater.finished()) {
                    int count = inflater.inflate(data, written, length - written);
                    if (count == 0) {
                        break;
                    }
                    written += count;
                }
                if (written != length
                        || !inflater.finished() && (inflater.inflate(new byte[1]) != 0 || !inflater.finished())) {
                    throw new IOException("Deflated frame does not match its declared dimensions");
                }
                source = ByteBuffer.wrap(data, 0, written);
            } catch (DataFormatException failure) {
                throw new IOException("Invalid deflated image frame", failure);
            } finally {
                inflater.end();
            }
        }
        if (source.remaining() < length) {
            throw new EOFException("Truncated native image frame");
        }
        int flags = desc.isSigned() && !StoredValue.needsUnsignedDecoding(desc) ? Imgcodecs.DICOM_FLAG_SIGNED
                : Imgcodecs.DICOM_FLAG_UNSIGNED;
        return decodeBytes(source.limit(length), desc, flags, true, Math.max(1, desc.getBitsAllocated() / 8), param);
    }

    /**
     * Determines whether an image read from bytes should be converted from YBR to RGB.
     *
     * @param pmi   Photometric interpretation.
     * @param tsuid Transfer syntax UID.
     * @param frame Frame index.
     * @param param Image read parameters.
     * @return true if conversion is required; otherwise false.
     */
    private boolean byteYbr2rgb(Photometric pmi, String tsuid, int frame, ImageReadParam param) {
        BooleanSupplier isYbrModel = () -> {
            try (SeekableInMemoryByteChannel channel = new SeekableInMemoryByteChannel(
                    headerPrefix(bdis.getBytes(frame)))) {
                return isYbrModel(channel, pmi, param);
            } catch (Exception e) {
                Logger.error(false, "Image", "Cannot read jpeg header", e);
            }
            return pmi != Photometric.RGB;
        };
        return ybr2rgb(pmi, tsuid, isYbrModel);
    }

    /**
     * Copies the encoded frame prefix for color inspection without requiring an array-backed buffer.
     *
     * @param bytes encoded frame buffer
     * @return at most 256 KiB of frame header bytes
     */
    private static byte[] headerPrefix(ByteBuffer bytes) {
        ByteBuffer source = bytes.slice();
        byte[] header = new byte[Math.min(256 * 1024, source.remaining())];
        source.get(header);
        return header;
    }

    /**
     * Checks whether the index is valid.
     *
     * @param frameIndex Frame index.
     */
    private void checkIndex(int frameIndex) {
        if (frameIndex < 0 || frameIndex >= getImageDescriptor().getFrames())
            throw new IndexOutOfBoundsException("imageIndex: " + frameIndex);
    }

    /**
     * Determines whether an image read from a file should be converted from YBR to RGB.
     *
     * @param pmi   Photometric interpretation.
     * @param tsuid Transfer syntax UID.
     * @param seg   Segmented input image stream.
     * @param param Image read parameters.
     * @return true if conversion is required; otherwise false.
     */
    private boolean fileYbr2rgb(
            Photometric pmi,
            String tsuid,
            ExtendSegmentedInputImageStream seg,
            ImageReadParam param) {
        BooleanSupplier isYbrModel = () -> {
            try (var channel = new SeekableInMemoryByteChannel(readSegments(seg, 256 * 1024))) {
                return isYbrModel(channel, pmi, param);
            } catch (IOException e) {
                Logger.error(false, "Image", "Cannot read jpeg header", e);
            }
            return pmi != Photometric.RGB;
        };
        return ybr2rgb(pmi, tsuid, isYbrModel);
    }

    /**
     * Gets the rescale slope and intercept.
     *
     * @param slope     Slope.
     * @param intercept Intercept.
     * @param minMax    Minimum and maximum value result.
     * @return Rescale slope and intercept pair.
     */
    private static Pair<Double, Double> getRescaleSlopeAndIntercept(
            double slope,
            double intercept,
            Core.MinMaxLocResult minMax) {
        double min = minMax.minVal * slope + intercept;
        double max = minMax.maxVal * slope + intercept;
        return new Pair<>(Math.min(min, max), Math.max(min, max));
    }

    /**
     * Determines whether the image uses a YBR color model.
     *
     * @param channel Channel.
     * @param pmi     Photometric interpretation.
     * @param param   Image read parameters.
     * @return true if the image uses a YBR color model; otherwise false.
     * @throws IOException if an I/O error occurs.
     */
    private static boolean isYbrModel(SeekableByteChannel channel, Photometric pmi, ImageReadParam param)
            throws IOException {
        JPEGParser parser = new JPEGParser(channel);
        String tsuid = null;
        try {
            tsuid = parser.getTransferSyntaxUID();
        } catch (InternalException e) {
            Logger.warn(false, "Image", "Cannot parse jpeg type", e);
        }
        if (tsuid != null && !TransferSyntaxType.isLossyCompression(tsuid)) {
            return pmi != Photometric.RGB;
        }
        boolean keepRgbForLossyJpeg;
        if (param == null) {
            keepRgbForLossyJpeg = false;
        } else {
            keepRgbForLossyJpeg = param.getKeepRgbForLossyJpeg().orElse(Boolean.FALSE);
        }
        if (pmi != Photometric.RGB || !keepRgbForLossyJpeg) {
            // When RGB has JFIF header or is not RGB component (error from some manufacturers), force JPEG baseline
            // (1.2.840.10008.1.2.4.50) to convert to YBR_FULL_422 color model.
            return !"RGB".equals(parser.getParams().colorPhotometricInterpretation());
        }
        return false;
    }

    /**
     * Determines whether values are outside the LUT range.
     *
     * @param rescale Rescale parameters.
     * @param desc    Image descriptor.
     * @return true if values are outside the LUT range; otherwise false.
     */
    private static boolean rangeOutsideLut(Pair<Double, Double> rescale, ImageDescriptor desc) {
        boolean outputSigned = rescale.getLeft() < 0 || desc.isSigned();
        Pair<Double, Double> minMax = RGBImageVoiLut.getMinMax(desc.getBitsAllocated(), outputSigned);
        return rescale.getLeft() + 1 < minMax.getLeft() || rescale.getRight() - 1 > minMax.getRight();
    }

    /**
     * Resets the internal state.
     */
    private void resetInternalState() {
        IoKit.close(dis);
        dis = null;
        bdis = null;
        fragmentsPositions.clear();
        nativePixelData = null;
    }

    /**
     * Determines whether YBR data should be converted to RGB.
     *
     * @param pmi        Photometric interpretation.
     * @param tsuid      Transfer syntax UID.
     * @param isYbrModel Supplier that determines whether the image uses a YBR model.
     * @return true if conversion is required; otherwise false.
     */
    private static boolean ybr2rgb(Photometric pmi, String tsuid, BooleanSupplier isYbrModel) {
        // Options only applicable to IJG native decoder
        switch (pmi) {
            case MONOCHROME1:
            case MONOCHROME2:
            case PALETTE_COLOR:
            case YBR_ICT:
            case YBR_RCT:
                return false;

            default:
                break;
        }
        return switch (UID.from(tsuid)) {
            case UID.JPEGBaseline8Bit, UID.JPEGExtended12Bit, UID.JPEGSpectralSelectionNonHierarchical68, UID.JPEGFullProgressionNonHierarchical1012 -> {
                yield isYbrModel.getAsBoolean();
            }
            default -> pmi.name().startsWith("YBR");
        };
    }

}
