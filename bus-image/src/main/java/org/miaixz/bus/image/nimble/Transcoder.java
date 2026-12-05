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
import java.io.OutputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.miaixz.bus.core.io.file.FileName;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.FileKit;
import org.miaixz.bus.image.Builder;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.galaxy.SupplierEx;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.io.ImageInputStream;
import org.miaixz.bus.image.galaxy.io.ImageOutputStream;
import org.miaixz.bus.image.metric.Editable;
import org.miaixz.bus.image.nimble.opencv.ImageCV;
import org.miaixz.bus.image.nimble.opencv.ImageIOHandler;
import org.miaixz.bus.image.nimble.opencv.PlanarImage;
import org.miaixz.bus.image.nimble.opencv.op.MaskArea;
import org.miaixz.bus.image.nimble.opencv.waveform.T261TransferSyntax;
import org.miaixz.bus.image.nimble.opencv.waveform.WaveformTranscoder;
import org.miaixz.bus.image.nimble.stream.ImageDescriptor;
import org.miaixz.bus.image.nimble.stream.ImageFileInputStream;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.opencv.core.CvType;
import org.miaixz.bus.opencv.core.MatOfInt;
import org.miaixz.bus.opencv.imgcodecs.Imgcodecs;

/**
 * Converts DICOM files to image formats or other DICOM transfer syntaxes using the requested rendering and codec
 * options.
 *
 * @author Kimi Liu
 */
public class Transcoder {

    /**
     * The image reader spi value.
     */
    public static final ImageReaderSpi IMAGE_READER_SPI = new ImageReaderSpi();

    /**
     * The image read param value.
     */
    private static final ImageReadParam IMAGE_READ_PARAM = new ImageReadParam();

    static {
        IMAGE_READ_PARAM.setReleaseImageAfterProcessing(true);
    }

    /**
     * Constructs a new {@code Transcoder} instance.
     */
    public Transcoder() {
        // No initialization required.
    }

    /**
     * Convert a DICOM image to a standard image with some rendering parameters
     *
     * @param srcPath the path to a single source DICOM file; it must exist and be a regular file, not a directory
     * @param dstPath the path of the destination image or the path of a directory in which the source image filename
     *                will be used
     * @param params  the standard image conversion parameters
     * @return the converted image paths
     * @throws Exception if the image conversion fails
     */
    public static List<Path> dcm2image(Path srcPath, Path dstPath, TranscodeParam params) throws Exception {
        List<Path> outFiles = new ArrayList<>();
        Format format = params.getFormat();
        ImageReader reader = new ImageReader(IMAGE_READER_SPI);
        MatOfInt map = null;
        try (ImageFileInputStream inputStream = new ImageFileInputStream(srcPath)) {
            map = format == Format.JPEG ? new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, getCompressionRatio(params))
                    : null;
            reader.setInput(inputStream, false, false);
            int nbFrames = reader.getImageDescriptor().getFrames();
            int indexSize = (int) Math.log10(nbFrames);
            indexSize = nbFrames > 1 ? indexSize + 1 : 0;
            for (int i = 0; i < nbFrames; i++) {
                PlanarImage source = reader.getPlanarImage(i, params.getReadParam());
                if (source == null) {
                    throw new IOException("Cannot read frame " + i);
                }
                PlanarImage rendered = null;
                try {
                    boolean rawImg = isPreserveRawImage(params, format, source.type());
                    rendered = rawImg
                            ? ImageRendering
                                    .getRawRenderedImage(source, reader.getImageDescriptor(), params.getReadParam(), i)
                            : ImageRendering.getDefaultRenderedImage(
                                    source,
                                    reader.getImageDescriptor(),
                                    params.getReadParam(),
                                    i);
                    Path outPath = writeImage(rendered, getOutputPath(srcPath, dstPath), format, map, i + 1, indexSize);
                    outFiles.add(outPath);
                } finally {
                    if (rendered != null && rendered != source) {
                        rendered.release();
                    }
                    source.release();
                }
            }
        } finally {
            if (map != null) {
                map.release();
            }
            reader.dispose();
        }
        return outFiles;
    }

    /**
     * Converts a DICOM image or waveform file to the requested transfer syntax.
     *
     * @param srcPath the path to a single source DICOM file; it must exist and be a regular file, not a directory
     * @param dstPath the path of the destination image or the path of a directory in which the source image filename
     *                will be used
     * @param params  the DICOM conversion parameters
     * @return the result
     * @throws IOException if an I/O error occurs
     */
    public static Path dcm2dcm(Path srcPath, Path dstPath, TranscodeParam params) throws IOException {
        Path outPath = adaptFileExtension(getOutputPath(srcPath, dstPath), ".dcm", ".dcm");

        try (OutputStream output = new java.io.BufferedOutputStream(Files.newOutputStream(outPath),
                Builder.FILE_BUFFER_SIZE)) {
            dcm2dcm(srcPath, output, params);
        } catch (Exception e) {
            FileKit.remove(outPath);
            throw e;
        }

        return outPath;
    }

    /**
     * Converts a DICOM image or waveform dataset to the requested transfer syntax. Waveform-only datasets use the
     * waveform pipeline even when both transfer syntaxes are native; their sample data does not require Pixel Data.
     *
     * @param srcPath      the path to a single source DICOM file; it must exist and be a regular file, not a directory
     * @param outputStream the output stream where the transcoded data will be written
     * @param params       the DICOM conversion parameters
     * @throws IOException if an I/O error occurs
     */
    public static void dcm2dcm(Path srcPath, OutputStream outputStream, TranscodeParam params) throws IOException {
        String sourceSyntax;
        boolean waveformOnly;
        try (ImageInputStream input = new ImageInputStream(srcPath.toFile())) {
            input.setIncludeBulkData(ImageInputStream.IncludeBulkData.NO);
            input.readFileMetaInformation();
            sourceSyntax = input.getTransferSyntax();
            Attributes header = input.readDatasetUntilPixelData();
            waveformOnly = header.contains(Tag.WaveformSequence) && input.tag() != Tag.PixelData;
        }
        if (waveformOnly || T261TransferSyntax.isT261(sourceSyntax)
                || T261TransferSyntax.isT261(params.getOutputTsuid())) {
            try (WaveformTranscoder transcoder = new WaveformTranscoder(srcPath.toFile())) {
                transcoder.setDestinationTransferSyntax(params.getOutputTsuid());
                transcoder.setStepSize(params.getWaveformStepSize());
                transcoder.setSignalType(params.getWaveformSignalType());
                transcoder.setIntraPeriod(params.getWaveformIntraPeriod());
                transcoder.setProfileLevel(params.getWaveformProfileLevel());
                transcoder.setCloseOutputStream(false);
                transcoder.transcode(outputStream);
            }
            return;
        }
        ImageReader reader = new ImageReader(IMAGE_READER_SPI);
        reader.setInput(new ImageFileInputStream(srcPath), false, false);

        ImageMetaData imageMetaData = reader.getStreamMetadata();
        if (imageMetaData == null) {
            throw new IOException("No DICOM metadata available from the image reader");
        }
        Attributes dataSet = new Attributes(imageMetaData.getDicomObject());
        dataSet.remove(Tag.PixelData);

        Editable<PlanarImage> mask = getMask(dataSet, params);
        ImageReadParam dicomParams = params.getReadParam();
        if (dicomParams == null) {
            dicomParams = IMAGE_READ_PARAM;
        } else {
            dicomParams.setReleaseImageAfterProcessing(true);
        }
        List<SupplierEx<PlanarImage, IOException>> images = reader.getLazyPlanarImages(dicomParams, mask);
        String dstTsuid = params.getOutputTsuid();
        JpegWriteParam writeParams = params.getWriteJpegParam();
        ImageDescriptor desc = imageMetaData.getImageDescriptor();

        ImageOutputData imgData = new ImageOutputData(images, desc, dstTsuid);
        if (!dstTsuid.equals(imgData.getTsuid())) {
            dstTsuid = imgData.getTsuid();
            if (!ImageOutputData.isNativeSyntax(dstTsuid)) {
                writeParams = JpegWriteParam.buildDicomImageWriteParam(dstTsuid);
            }
            Logger.warn(false, "Image", "Transcoding into {} is not possible, decompressing {}", dstTsuid, srcPath);
        }
        try (ImageOutputStream dos = new ImageOutputStream(outputStream, dstTsuid)) {
            dos.writeFileMetaInformation(dataSet.createFileMetaInformation(dstTsuid));
            if (ImageOutputData.isNativeSyntax(dstTsuid)) {
                imgData.writRawImageData(dos, dataSet);
            } else {
                int[] jpegWriteParams = imgData
                        .adaptTagsToCompressedImage(dataSet, imgData.getFirstImage().get(), desc, writeParams);
                imgData.writeCompressedImageData(dos, dataSet, jpegWriteParams);
            }
        } catch (Exception e) {
            Logger.error(false, "Image", "Transcoding image data", e);
        } finally {
            reader.dispose();
        }
    }

    /**
     * Gets the masked image.
     *
     * @param m the m.
     * @return the masked image.
     */
    public static Editable<PlanarImage> getMaskedImage(MaskArea m) {
        if (m != null) {
            return img -> {
                ImageCV mask = MaskArea.drawShape(img.toMat(), m);
                if (img.isReleasedAfterProcessing()) {
                    img.release();
                    mask.setReleasedAfterProcessing(true);
                }
                return mask;
            };
        }
        return null;
    }

    /**
     * Gets the mask.
     *
     * @param dataSet the data set.
     * @param params  the params.
     * @return the mask.
     */
    private static Editable<PlanarImage> getMask(Attributes dataSet, TranscodeParam params) {
        String stationName = dataSet.getString(Tag.StationName, Symbol.STAR);
        return getMaskedImage(params.getMask(stationName));
    }

    /**
     * Gets the compression ratio.
     *
     * @param params the params.
     * @return the compression ratio.
     */
    private static int getCompressionRatio(TranscodeParam params) {
        if (params == null) {
            return 80;
        }
        return params.getJpegCompressionQuality().orElse(80);
    }

    /**
     * Determines whether preserve raw image.
     *
     * @param params the params.
     * @param format the format.
     * @param cvType the cv type.
     * @return true if the condition is met; otherwise false.
     */
    private static boolean isPreserveRawImage(TranscodeParam params, Format format, int cvType) {
        if (params == null) {
            return false;
        }
        boolean value = params.isPreserveRawImage().orElse(false);
        if (value) {
            if (format == Format.HDR || cvType == CvType.CV_8U) {
                return true; // Convert all values in double so do not apply W/L
            } else if (cvType == CvType.CV_16U) {
                return format.support16U;
            } else if (cvType == CvType.CV_16S) {
                return format.support16S;
            } else if (cvType == CvType.CV_32F) {
                return format.support32F;
            } else if (cvType == CvType.CV_64F) {
                return format.support64F;
            }
        }
        return value;
    }

    /**
     * Executes the adapt file extension operation.
     *
     * @param path   the path.
     * @param inExt  the in ext.
     * @param outExt the out ext.
     * @return the operation result.
     */
    private static Path adaptFileExtension(Path path, String inExt, String outExt) {
        String fname = path.getFileName().toString();
        String suffix = FileName.getSuffix(fname);
        if (suffix.equals(outExt)) {
            return path;
        }
        if (suffix.endsWith(inExt)) {
            return FileSystems.getDefault()
                    .getPath(path.getParent().toString(), fname.substring(0, fname.length() - inExt.length()) + outExt);
        }
        return path.resolveSibling(fname + outExt);
    }

    /**
     * Writes the image.
     *
     * @param img       the img.
     * @param path      the path.
     * @param ext       the ext.
     * @param map       the map.
     * @param index     the index.
     * @param indexSize the index size.
     * @return the operation result.
     */
    private static Path writeImage(PlanarImage img, Path path, Format ext, MatOfInt map, int index, int indexSize) {
        Path outPath = adaptFileExtension(path, ".dcm", ext.extension);
        outPath = addFileIndex(outPath, index, indexSize);
        if (map == null) {
            if (!ImageIOHandler.writeImage(img.toMat(), outPath)) {
                Logger.error(false, "Image", "Cannot Transform to {} {}", ext, img);
                FileKit.remove(outPath);
            }
        } else {
            if (!ImageIOHandler.writeImage(img.toMat(), outPath, map)) {
                Logger.error(false, "Image", "Cannot Transform to {} {}", ext, img);
                FileKit.remove(outPath);
            }
        }
        return outPath;
    }

    /**
     * Get the combined path. If output is a file, it is returned as is. If output is a directory, the input filename is
     * added to the output path.
     *
     * @param input  The input filename
     * @param output The output path
     * @return The name of the file without extension.
     */
    public static Path getOutputPath(Path input, Path output) {
        if (Files.isDirectory(output)) {
            return FileSystems.getDefault().getPath(output.toString(), input.getFileName().toString());
        } else {
            return output;
        }
    }

    /**
     * Add a file index to the file name. The index number is added before the file extension.
     *
     * @param path      the file path
     * @param index     the index to add the filename
     * @param indexSize the minimal number of digits of the index (0 padding)
     * @return the new path
     */
    public static Path addFileIndex(Path path, int index, int indexSize) {
        if (indexSize < 1) {
            return path;
        }
        String pattern = "$1-%0" + indexSize + "d$2";
        String insert = String.format(pattern, index);
        return path.resolveSibling(path.getFileName().toString().replaceFirst("(.*?)(\\.[^.]+)?$", insert));
    }

    /**
     * Output image formats with their file extensions and supported integer/floating-point pixel depths.
     *
     * @author Kimi Liu
     */
    public enum Format {

        /**
         * Constant for the jpeg value.
         */
        JPEG(".jpg", false, false, false, false),
        /**
         * Constant for the png value.
         */
        PNG(".png", true, false, false, false),
        /**
         * Constant for the tif value.
         */
        TIF(".tif", true, false, true, true),
        /**
         * Constant for the jp2 value.
         */
        JP2(".jp2", true, false, false, false),
        /**
         * Constant for the pnm value.
         */
        PNM(".pnm", true, false, false, false),
        /**
         * Constant for the bmp value.
         */
        BMP(".bmp", false, false, false, false),
        /**
         * The hdr value.
         */
        HDR(".hdr", false, false, false, true);

        /**
         * The extension value.
         */
        final String extension;

        /**
         * The support16 u value.
         */
        final boolean support16U;

        /**
         * The support16 s value.
         */
        final boolean support16S;

        /**
         * The support32 f value.
         */
        final boolean support32F;

        /**
         * The support64 f value.
         */
        final boolean support64F;

        /**
         * Creates a new instance.
         *
         * @param ext        the ext.
         * @param support16U the support16 u.
         * @param support16S the support16 s.
         * @param support32F the support32 f.
         * @param support64F the support64 f.
         */
        Format(String ext, boolean support16U, boolean support16S, boolean support32F, boolean support64F) {
            this.extension = ext;
            this.support16U = support16U;
            this.support16S = support16S;
            this.support32F = support32F;
            this.support64F = support64F;
        }

    }

}
