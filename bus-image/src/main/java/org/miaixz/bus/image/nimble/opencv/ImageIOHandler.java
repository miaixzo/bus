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
import java.awt.image.RenderedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.miaixz.bus.core.io.file.FileName;
import org.miaixz.bus.core.xyz.FileKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.image.Builder;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.opencv.core.CvException;
import org.miaixz.bus.opencv.core.CvType;
import org.miaixz.bus.opencv.core.Mat;
import org.miaixz.bus.opencv.core.MatOfInt;
import org.miaixz.bus.opencv.imgcodecs.Imgcodecs;

/**
 * Provides image I/O operations for medical imaging applications.
 * <p>
 * Handles reading, writing, and thumbnail generation with OpenCV optimized codecs. Supports various image formats
 * including JPEG, PNG, TIFF, BMP, and medical imaging formats.
 *
 * @author Kimi Liu
 */
public class ImageIOHandler {

    /**
     * Resolves the absolute filename passed to native image and waveform codecs. Windows extended paths must not
     * contain relative segments. Other platforms resolve symbolic links before parent segments.
     *
     * @param path source or destination file
     * @return absolute filename suitable for the native codec
     */
    public static String toNativePath(Path path) {
        Path absolute = path.toAbsolutePath();
        return File.separatorChar == '\\' ? windowsPath(absolute.normalize().toString()) : absolute.toString();
    }

    /**
     * Adds a Windows extended-length prefix to long local and network paths, preserving device paths.
     *
     * @param absolute normalized absolute Windows filename
     * @return filename with an extended prefix only when the legacy path limit is reached
     */
    static String windowsPath(String absolute) {
        if (absolute.length() < 260) {
            return absolute;
        }
        String name = absolute.replace('/', '\\');
        if (name.startsWith("\\\\?\\") || name.startsWith("\\\\.\\")) {
            return absolute;
        }
        return name.startsWith("\\\\") ? "\\\\?\\UNC\\" + name.substring(2) : "\\\\?\\" + name;
    }

    /**
     * The null source image error value.
     */
    public static final String NULL_SOURCE_IMAGE_ERROR = "Source image cannot be null";

    /**
     * The png compression level value.
     */
    private static final int PNG_COMPRESSION_LEVEL = 9;

    /**
     * The thumbnail jpeg quality value.
     */
    private static final int THUMBNAIL_JPEG_QUALITY = 85;

    /**
     * Creates a new instance.
     */
    public ImageIOHandler() {
        // No initialization required.
    }

    /**
     * Creates a thumbnail image with aspect ratio preservation.
     *
     * @param source    the source PlanarImage to thumbnail
     * @param iconDim   the target thumbnail dimensions
     * @param keepRatio if {@code true}, preserves aspect ratio
     * @return a new {@link ImageCV} containing the thumbnail
     * @throws IllegalArgumentException if parameters are invalid
     */
    public static ImageCV buildThumbnail(PlanarImage source, Dimension iconDim, boolean keepRatio) {
        Objects.requireNonNull(source, NULL_SOURCE_IMAGE_ERROR);
        Objects.requireNonNull(iconDim, "Icon dimensions cannot be null");

        if (iconDim.width <= 0 || iconDim.height <= 0) {
            throw new IllegalArgumentException("Icon dimensions must be positive: " + iconDim);
        }

        var sourceMat = source.toMat();
        if (sourceMat.empty()) {
            throw new IllegalArgumentException("Source image cannot be empty");
        }

        var targetSize = calculateTargetSize(sourceMat, iconDim, keepRatio);
        return createThumbnailFromSize(sourceMat, targetSize);
    }

    /**
     * Reads an image from file with optional metadata extraction from EXIF.
     *
     * @param path the image file path to read - must exist and be readable
     * @param tags optional list to populate with extracted metadata tags
     * @return a new {@link ImageCV} containing the loaded image data, or {@code null} if failed
     * @throws IllegalArgumentException if path is null or not readable
     */
    public static ImageCV readImage(Path path, List<String> tags) {
        try {
            return readImageWithCvException(path, tags);
        } catch (OutOfMemoryError | CvException e) {
            Logger.error(false, "Image", "Reading image failed", e);
            return null;
        }
    }

    /**
     * Reads an image from file with exception propagation, preserving its channel count and sample depth rather than
     * using the native decoder's default color conversion.
     *
     * @param path the image file path to read
     * @param tags optional metadata tag list
     * @return a new {@link ImageCV} with the loaded image
     * @throws CvException              if the image cannot be read or is corrupted
     * @throws IllegalArgumentException if path is null or not readable
     */
    public static ImageCV readImageWithCvException(Path path, List<String> tags) {
        validateReadablePath(path);

        if (tags == null) {
            return handleImageConversion(path, Imgcodecs.imread(toNativePath(path), Imgcodecs.IMREAD_UNCHANGED));
        }
        MatOfInt metadataTypes = new MatOfInt();
        List<Mat> metadataList = new ArrayList<>();
        try {
            var image = handleImageConversion(
                    path,
                    Imgcodecs.imreadWithMetadata(
                            toNativePath(path),
                            metadataTypes,
                            metadataList,
                            Imgcodecs.IMREAD_UNCHANGED));
            try {
                List<String> exifTags = MetadataParser.parseExifParseMetadata(metadataList, metadataTypes);
                tags.clear();
                tags.addAll(exifTags);
            } catch (RuntimeException e) {
                image.release();
                throw e;
            }
            return image;
        } finally {
            metadataTypes.release();
            metadataList.forEach(Mat::release);
        }
    }

    /**
     * Validates the readable path.
     * <p>
     * ======= Validation methods =======.
     *
     * @param path the path.
     */
    public static void validateReadablePath(Path path) {
        Objects.requireNonNull(path, "File path cannot be null");

        if (!Files.isReadable(path)) {
            throw new IllegalArgumentException("File path is not readable: " + path.toAbsolutePath());
        }
    }

    /**
     * Validates the source.
     *
     * @param source the source.
     */
    public static void validateSource(Mat source) {
        Objects.requireNonNull(source, NULL_SOURCE_IMAGE_ERROR);
        if (source.empty()) {
            throw new IllegalArgumentException("Source image cannot be empty");
        }
    }

    /**
     * Writes an OpenCV Mat image to file with automatic format detection.
     *
     * @param source the Mat image to write - must not be empty
     * @param path   the output file path - parent directories will be created if needed
     * @return {@code true} if successfully written
     * @throws IllegalArgumentException if source is null/empty or path is null
     */
    public static boolean writeImage(Mat source, Path path) {
        validateWriteParameters(source, path);
        return writeImageInternal(source, path, null);
    }

    /**
     * Writes a Java RenderedImage to file with format conversion.
     *
     * @param source the RenderedImage to write
     * @param path   the output file path
     * @return {@code true} if successfully written
     * @throws IllegalArgumentException if source or path is null
     */
    public static boolean writeImage(RenderedImage source, Path path) {
        Objects.requireNonNull(source, "RenderedImage cannot be null");
        Objects.requireNonNull(path, "Output path cannot be null");
        try (var mat = ImageConversion.toMat(source)) {
            return writeImageInternal(mat, path, null);
        } catch (Exception e) {
            Logger.error(
                    false,
                    "Image",
                    "Error converting RenderedImage to Mat for path: {}",
                    path.toAbsolutePath(),
                    e);
            return false;
        }
    }

    /**
     * Writes an image with custom encoding parameters.
     *
     * @param source the Mat image to write
     * @param path   the output file path
     * @param params the encoding parameters as {@link MatOfInt} containing parameter pairs: (parameter_id, value,
     *               parameter_id, value, ...)
     *               <p>
     *               Common parameters include:
     *               <ul>
     *               <li>{@code Imgcodecs.IMWRITE_JPEG_QUALITY} - JPEG quality (0-100)
     *               <li>{@code Imgcodecs.IMWRITE_PNG_COMPRESSION} - PNG compression (0-9)
     *               <li>{@code Imgcodecs.IMWRITE_TIFF_COMPRESSION} - TIFF compression type
     *               </ul>
     * @return {@code true} if the image was successfully written, {@code false} otherwise
     * @throws IllegalArgumentException if source is null/empty or path is null
     */
    public static boolean writeImage(Mat source, Path path, MatOfInt params) {
        validateWriteParameters(source, path);
        return writeImageInternal(source, path, params);
    }

    /**
     * Writes an image in PNG format with maximum compression.
     *
     * @param source the Mat image to write
     * @param path   the output file path - extension will be enforced as .png
     * @return {@code true} if successfully written
     * @throws IllegalArgumentException if source is null/empty or path is null
     */
    public static boolean writePNG(Mat source, Path path) {
        validateWriteParameters(source, path);

        var pngPath = ensurePngExtension(path);
        var convertedSource = convertForPngIfNeeded(source);

        var params = new MatOfInt(Imgcodecs.IMWRITE_PNG_COMPRESSION, PNG_COMPRESSION_LEVEL);
        try {
            return writeImageInternal(convertedSource, pngPath, params);
        } finally {
            params.release();
            if (convertedSource != source) {
                ImageConversion.releaseMat(convertedSource);
            }
        }
    }

    /**
     * Creates and writes a thumbnail image with automatic size optimization.
     *
     * @param source  the source Mat image
     * @param path    the output thumbnail file path
     * @param maxSize the maximum dimension for the thumbnail
     * @return {@code true} if successfully created and written
     * @throws IllegalArgumentException if parameters are invalid
     */
    public static boolean writeThumbnail(Mat source, Path path, int maxSize) {
        validateWriteParameters(source, path);
        if (maxSize <= 0) {
            throw new IllegalArgumentException("Maximum size must be positive: " + maxSize);
        }

        var params = new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, THUMBNAIL_JPEG_QUALITY);
        try (var thumbnail = createThumbnail(source, maxSize)) {
            return writeImageInternal(thumbnail, path, params);
        } catch (Exception e) {
            Logger.error(false, "Image", "Error creating thumbnail for path: {}", path.toAbsolutePath(), e);
            return false;
        } finally {
            params.release();
        }
    }

    /**
     * Executes the calculate target size operation.
     *
     * @param sourceMat the source mat.
     * @param iconDim   the icon dim.
     * @param keepRatio the keep ratio.
     * @return the operation result.
     */
    private static Dimension calculateTargetSize(Mat sourceMat, Dimension iconDim, boolean keepRatio) {
        if (keepRatio) {
            var maxSize = Math.min(iconDim.width, iconDim.height);
            return calculateThumbnailSize(sourceMat.cols(), sourceMat.rows(), maxSize);
        }
        return new Dimension(iconDim.width, iconDim.height);
    }

    /**
     * Executes the calculate thumbnail size operation.
     *
     * @param originalWidth  the original width.
     * @param originalHeight the original height.
     * @param maxSize        the max size.
     * @return the operation result.
     */
    private static Dimension calculateThumbnailSize(int originalWidth, int originalHeight, int maxSize) {
        var scale = Math.min(maxSize / (double) originalHeight, (double) maxSize / originalWidth);
        return scale < 1.0
                ? new Dimension(Math.max(1, (int) (scale * originalWidth)), Math.max(1, (int) (scale * originalHeight)))
                : new Dimension(originalWidth, originalHeight);
    }

    /**
     * Selects a PNG-compatible matrix depth, preserving unsigned byte and unsigned short inputs and converting boolean
     * samples to eight-bit zero and one values.
     *
     * @param source the source.
     * @return the source or a converted matrix that the caller must release when distinct from the source
     */
    private static Mat convertForPngIfNeeded(Mat source) {
        var depth = CvType.depth(source.type());
        if (depth == CvType.CV_8U || depth == CvType.CV_16U) {
            return source;
        }
        if (depth == CvType.CV_Bool) {
            return ImageConversion.boolToByteDepth(source);
        }
        var dstImg = new Mat();
        source.convertTo(dstImg, CvType.CV_16UC(source.channels()));
        return dstImg;
    }

    /**
     * Creates the thumbnail.
     *
     * @param source  the source.
     * @param maxSize the max size.
     * @return the operation result.
     */
    private static ImageCV createThumbnail(Mat source, int maxSize) {
        var thumbSize = calculateThumbnailSize(source.cols(), source.rows(), maxSize);
        return createThumbnailFromSize(source, thumbSize);
    }

    /**
     * Creates the thumbnail from size.
     *
     * @param sourceMat  the source mat.
     * @param targetSize the target size.
     * @return the operation result.
     */
    private static ImageCV createThumbnailFromSize(Mat sourceMat, Dimension targetSize) {
        return shouldScale(sourceMat, targetSize) ? ImageTransformer.scale(sourceMat, targetSize)
                : shareData(sourceMat);
    }

    /**
     * Executes the ensure png extension operation.
     *
     * @param path the path.
     * @return the operation result.
     */
    private static Path ensurePngExtension(Path path) {
        var fileName = path.getFileName().toString();
        if (!StringKit.toLowerCase(fileName).endsWith(".png")) {
            return path.resolveSibling(FileName.mainName(fileName) + ".png");
        }
        return path;
    }

    /**
     * Executes the handle image conversion operation.
     *
     * @param path the path.
     * @param mat  the mat.
     * @return the operation result.
     */
    private static ImageCV handleImageConversion(Path path, Mat mat) {
        try {
            if (mat.empty()) {
                throw new CvException("Failed to read image or unsupported format: " + path);
            }
            return ImageCV.fromMat(mat);
        } finally {
            mat.release();
        }
    }

    /**
     * Executes the prepare output path operation.
     *
     * @param path the path.
     * @throws IOException if the operation cannot be completed.
     */
    private static void prepareOutputPath(Path path) throws IOException {
        Builder.prepareToWriteFile(path.toFile());
        if (!Files.exists(path)) {
            Files.createFile(path);
        }
        if (!Files.isWritable(path)) {
            throw new IOException("Path is not writable: " + path);
        }
    }

    /**
     * Returns an independently releasable header sharing the source pixels.
     *
     * @param source the source matrix
     * @return an image whose release does not release the caller's matrix header
     */
    private static ImageCV shareData(Mat source) {
        ImageCV result = new ImageCV();
        source.assignTo(result);
        return result;
    }

    /**
     * Determines whether scale.
     *
     * @param source     the source.
     * @param targetSize the target size.
     * @return true if the condition is met; otherwise false.
     */
    private static boolean shouldScale(Mat source, Dimension targetSize) {
        return targetSize.width < source.cols() || targetSize.height < source.rows();
    }

    /**
     * Validates the write parameters.
     *
     * @param source the source.
     * @param path   the path.
     */
    private static void validateWriteParameters(Mat source, Path path) {
        Objects.requireNonNull(source, NULL_SOURCE_IMAGE_ERROR);
        Objects.requireNonNull(path, "Output path cannot be null");
        if (source.empty()) {
            throw new IllegalArgumentException("Source image cannot be empty");
        }
    }

    /**
     * Writes the image internal.
     *
     * @param source the source.
     * @param path   the path.
     * @param params the params.
     * @return true if the condition is met; otherwise false.
     */
    private static boolean writeImageInternal(Mat source, Path path, MatOfInt params) {
        try {
            prepareOutputPath(path);
            var filename = toNativePath(path);
            var success = params != null ? Imgcodecs.imwrite(filename, source, params)
                    : Imgcodecs.imwrite(filename, source);

            if (!success) {
                Logger.warn(false, "Image", "Failed to write image to: {}", path);
                FileKit.remove(path);
            }
            return success;

        } catch (Exception | OutOfMemoryError e) {
            Logger.error(false, "Image", "Error writing image to path: {}", path, e);
            FileKit.remove(path);
            return false;
        }
    }

}
