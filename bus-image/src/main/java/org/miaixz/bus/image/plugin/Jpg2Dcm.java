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
package org.miaixz.bus.image.plugin;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.ByteChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;

import javax.xml.parsers.ParserConfigurationException;

import org.xml.sax.SAXException;

import org.miaixz.bus.core.xyz.IoKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.UID;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.ElementDictionary;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.galaxy.io.ImageOutputStream;
import org.miaixz.bus.image.galaxy.io.SAXReader;
import org.miaixz.bus.image.nimble.ExifData;
import org.miaixz.bus.image.nimble.ExifToDicom;
import org.miaixz.bus.image.nimble.codec.XPEGParser;
import org.miaixz.bus.image.nimble.codec.jpeg.JPEG;
import org.miaixz.bus.image.nimble.codec.jpeg.JPEGParser;
import org.miaixz.bus.image.nimble.codec.mp4.MP4Parser;
import org.miaixz.bus.image.nimble.codec.mpeg.MPEG2Parser;
import org.miaixz.bus.logger.Logger;

/**
 * The {@code Jpg2Dcm} class provides functionality to encapsulate JPEG, MPEG, and MP4 files into a DICOM file format.
 * It reads the source media file, combines it with metadata, and writes a new DICOM file with the media data
 * encapsulated in the Pixel Data element.
 *
 * @author Kimi Liu
 */
public class Jpg2Dcm {

    /**
     * The buffer size for copying data.
     */
    private static final int BUFFER_SIZE = 8162;

    /**
     * The standard DICOM element dictionary.
     */
    private static final ElementDictionary DICT = ElementDictionary.getStandardElementDictionary();

    /**
     * Tags for UIDs that need to be generated if missing.
     */
    private static final int[] IUID_TAGS = { Tag.StudyInstanceUID, Tag.SeriesInstanceUID, Tag.SOPInstanceUID };

    /**
     * Type 2 tags that need to be present, even if with a null value.
     */
    private static final int[] TYPE2_TAGS = { Tag.ContentDate, Tag.ContentTime };

    /**
     * A set of static metadata to be merged into every created DICOM object.
     */
    private final Attributes staticMetadata = new Attributes();

    /**
     * A buffer for file I/O operations.
     */
    private final byte[] buf = new byte[BUFFER_SIZE];

    /**
     * A flag to exclude APPn segments from JPEG streams.
     */
    private boolean noAPPn;

    /**
     * A flag to indicate if the content is a VL Photographic Image.
     */
    private boolean photo;

    /**
     * The target Transfer Syntax UID.
     */
    private String tsuid;

    /**
     * The content type of the source file (e.g., image/jpeg).
     */
    private ContentType contentType;

    /**
     * The maximum length for each fragment of the encapsulated pixel data.
     */
    private long fragmentLength = 4294967294L;

    /**
     * Constructs a new Jpg2Dcm instance.
     */
    public Jpg2Dcm() {
        // No initialization required.
    }

    /**
     * Supplements the metadata with UIDs for Study, Series, and SOP Instance if they are missing.
     *
     * @param metadata The attributes to supplement.
     */
    private static void supplementMissingUIDs(Attributes metadata) {
        for (int tag : IUID_TAGS)
            if (!metadata.containsValue(tag))
                metadata.setString(tag, VR.UI, UID.createUID());
    }

    /**
     * Supplements a missing attribute in the metadata with a default value.
     *
     * @param metadata The attributes to supplement.
     * @param tag      The tag of the attribute.
     * @param value    The default value to set if the attribute is missing.
     */
    private static void supplementMissingValue(Attributes metadata, int tag, String value) {
        if (!metadata.containsValue(tag))
            metadata.setString(tag, DICT.vrOf(tag), value);
    }

    /**
     * Ensures that all Type 2 tags are present in the metadata, setting them to null if absent.
     *
     * @param metadata The attributes to supplement.
     */
    private static void supplementType2Tags(Attributes metadata) {
        for (int tag : TYPE2_TAGS)
            if (!metadata.contains(tag))
                metadata.setNull(tag, DICT.vrOf(tag));
    }

    /**
     * Sets whether to strip APPn markers from JPEG files.
     *
     * @param noAPPn {@code true} to strip APPn markers.
     */
    private void setNoAPPn(boolean noAPPn) {
        this.noAPPn = noAPPn;
    }

    /**
     * Sets whether to create a VL Photographic Image Storage SOP Instance.
     *
     * @param photo {@code true} for VL Photographic Image, {@code false} for Secondary Capture.
     */
    private void setPhoto(boolean photo) {
        this.photo = photo;
    }

    /**
     * Sets the Transfer Syntax UID for the output DICOM file.
     *
     * @param tsuid The Transfer Syntax UID.
     */
    private void setTSUID(String tsuid) {
        this.tsuid = tsuid;
    }

    /**
     * Sets the content type of the source file.
     *
     * @param s The content type string (e.g., "image/jpeg").
     * @throws IllegalArgumentException if the content type is not supported.
     */
    public void setContentType(String s) {
        ContentType contentType = ContentType.of(s);
        if (contentType == null)
            throw new IllegalArgumentException("Unsupported content type: " + s);
        this.contentType = contentType;
    }

    /**
     * Sets the maximum length for each pixel data fragment.
     *
     * @param fragmentLength The maximum fragment length.
     * @throws IllegalArgumentException if the length is out of the valid range.
     */
    public void setFragmentLength(long fragmentLength) {
        if (fragmentLength < 1024 || fragmentLength > 4294967294L)
            throw new IllegalArgumentException("Maximal Fragment Length must be in the range of [1024, 4294967294].");
        this.fragmentLength = fragmentLength & ~1;
    }

    /**
     * Converts a list of source files/directories to DICOM files.
     *
     * @param args A list where the last element is the destination and the others are sources.
     * @throws Exception if an error occurs during conversion.
     */
    private void convert(List<String> args) throws Exception {
        int argsSize = args.size();
        Path destPath = Paths.get(args.get(argsSize - 1));
        for (String src : args.subList(0, argsSize - 1)) {
            Path srcPath = Paths.get(src);
            if (Files.isDirectory(srcPath))
                Files.walkFileTree(srcPath, new Jpg2DcmFileVisitor(srcPath, destPath));
            else if (Files.isDirectory(destPath))
                convert(srcPath, destPath.resolve(srcPath.getFileName() + ".dcm"));
            else
                convert(srcPath, destPath);
        }
    }

    /**
     * Converts a single source file to a DICOM file.
     *
     * @param srcFilePath  The path to the source media file.
     * @param destFilePath The path for the destination DICOM file.
     * @throws Exception if an error occurs during conversion.
     */
    private void convert(Path srcFilePath, Path destFilePath) throws Exception {
        ContentType type = this.contentType;
        if (type == null) {
            String probeContentType = Files.probeContentType(srcFilePath);
            type = ContentType.of(probeContentType);
        }
        if (type == null) {
            throw new IOException("Cannot determine content type of " + srcFilePath);
        }

        Attributes fileMetadata = SAXReader.parse(IoKit.openFileOrURL(type.getSampleMetadataFile(photo)));
        fileMetadata.addAll(staticMetadata);
        if (type == ContentType.IMAGE_JPEG) {
            addExifAttributes(fileMetadata, srcFilePath, !noAPPn);
        }
        supplementMissingValue(fileMetadata, Tag.SOPClassUID, type.getSOPClassUID(photo));
        try (SeekableByteChannel channel = Files.newByteChannel(srcFilePath);
                ImageOutputStream dos = new ImageOutputStream(destFilePath.toFile())) {
            XPEGParser parser = type.newParser(channel);
            parser.getAttributes(fileMetadata);
            byte[] prefix = {};
            if (noAPPn && parser.getPositionAfterAPPSegments() > 0) {
                channel.position(parser.getPositionAfterAPPSegments());
                prefix = new byte[] { (byte) 0xFF, (byte) JPEG.SOI };
            } else {
                channel.position(parser.getCodeStreamPosition());
            }
            long codeStreamSize = channel.size() - channel.position() + prefix.length;
            dos.writeDataset(
                    fileMetadata.createFileMetaInformation(
                            tsuid != null ? tsuid : parser.getTransferSyntaxUID(codeStreamSize > fragmentLength)),
                    fileMetadata);
            dos.writeHeader(Tag.PixelData, VR.OB, -1);
            dos.writeHeader(Tag.Item, null, 0);
            do {
                long len = Math.min(codeStreamSize, fragmentLength);
                dos.writeHeader(Tag.Item, null, (int) ((len + 1) & ~1));
                dos.write(prefix);
                copy(channel, len - prefix.length, dos);
                if ((len & 1) != 0)
                    dos.write(0);
                prefix = new byte[] {};
                codeStreamSize -= len;
            } while (codeStreamSize > 0);
            dos.writeHeader(Tag.SequenceDelimitationItem, null, 0);
        }
    }

    /**
     * Completes unset DICOM attributes from JPEG EXIF metadata.
     *
     * @param attributes         the attributes to complete without overwriting caller values
     * @param jpegFile           the JPEG file
     * @param includeIdentifying whether serial numbers, owner information and GPS may be mapped
     */
    public static void addExifAttributes(Attributes attributes, Path jpegFile, boolean includeIdentifying) {
        try {
            ExifToDicom.fill(ExifData.readJpeg(jpegFile), attributes, includeIdentifying);
        } catch (IOException | RuntimeException e) {
            Logger.warn("Cannot read the EXIF metadata of {}", jpegFile, e);
        }
    }

    /**
     * Copies a specified number of bytes from a channel to an output stream.
     *
     * @param in  The source byte channel.
     * @param len The number of bytes to copy.
     * @param out The destination output stream.
     * @throws IOException if an I/O error occurs.
     */
    private void copy(ByteChannel in, long len, OutputStream out) throws IOException {
        ByteBuffer bb = ByteBuffer.wrap(buf);
        int read;
        while (len > 0) {
            bb.clear();
            bb.limit((int) Math.min(len, buf.length));
            read = in.read(bb);
            out.write(buf, 0, read);
            len -= read;
        }
    }

    /**
     * An enumeration of supported content types for encapsulation.
     *
     * @author Kimi Liu
     */
    private enum ContentType {

        /**
         * Represents JPEG image content.
         */
        IMAGE_JPEG {

            /**
             * Returns the sample metadata resource for this content type.
             *
             * @param photo whether the content is a photograph
             * @return the metadata resource path
             */
            @Override
            String getSampleMetadataFile(boolean photo) {
                return photo ? "resource:vlPhotographicImageMetadata.xml"
                        : "resource:secondaryCaptureImageMetadata.xml";
            }

            /**
             * Returns the SOP Class UID for this content type.
             *
             * @param photo whether the content is a photograph
             * @return the SOP Class UID
             */
            @Override
            String getSOPClassUID(boolean photo) {
                return photo ? UID.VLPhotographicImageStorage.uid : UID.SecondaryCaptureImageStorage.uid;
            }

            /**
             * Creates a parser for the given channel.
             *
             * @param channel the channel
             * @return the parser
             * @throws IOException if an I/O error occurs
             */
            @Override
            XPEGParser newParser(SeekableByteChannel channel) throws IOException {
                return new JPEGParser(channel);
            }

        },
        /**
         * Represents MPEG video content.
         */
        VIDEO_MPEG {

            /**
             * Creates a parser for the given channel.
             *
             * @param channel the channel
             * @return the parser
             * @throws IOException if an I/O error occurs
             */
            @Override
            XPEGParser newParser(SeekableByteChannel channel) throws IOException {
                return new MPEG2Parser(channel);
            }

        },
        /**
         * Represents MP4 video content.
         */
        VIDEO_MP4 {

            /**
             * Creates a parser for the given channel.
             *
             * @param channel the channel
             * @return the parser
             * @throws IOException if an I/O error occurs
             */
            @Override
            XPEGParser newParser(SeekableByteChannel channel) throws IOException {
                return new MP4Parser(channel);
            }

        };

        /**
         * Gets the ContentType enum constant for a given MIME type string.
         *
         * @param type The MIME type string.
         * @return The corresponding ContentType, or {@code null} if not supported.
         */
        static ContentType of(String type) {
            if (type == null)
                return null;
            switch (StringKit.toLowerCase(type)) {
                case "image/jpeg":
                case "image/jp2":
                case "image/j2c":
                case "image/jph":
                case "image/jphc":
                    return ContentType.IMAGE_JPEG;

                case "video/mpeg":
                    return ContentType.VIDEO_MPEG;

                case "video/mp4":
                case "video/quicktime":
                    return ContentType.VIDEO_MP4;
            }
            return null;
        }

        /**
         * Gets the path to a sample metadata file for this content type.
         *
         * @param photo {@code true} if the content is a photographic image.
         * @return The resource path to the metadata file.
         */
        String getSampleMetadataFile(boolean photo) {
            return "resource:vlPhotographicImageMetadata.xml";
        }

        /**
         * Gets the appropriate SOP Class UID for this content type.
         *
         * @param photo {@code true} if the content is a photographic image.
         * @return The SOP Class UID.
         */
        String getSOPClassUID(boolean photo) {
            return UID.VideoPhotographicImageStorage.uid;
        }

        /**
         * Creates a new parser for this content type.
         *
         * @param channel The channel containing the media data.
         * @return A new {@link XPEGParser} instance.
         * @throws IOException if an I/O error occurs.
         */
        abstract XPEGParser newParser(SeekableByteChannel channel) throws IOException;

    }

    /**
     * A file visitor to recursively find and convert media files in a directory.
     *
     * @author Kimi Liu
     */
    class Jpg2DcmFileVisitor extends SimpleFileVisitor<Path> {

        /**
         * The src path value.
         */
        private final Path srcPath;

        /**
         * The dest path value.
         */
        private final Path destPath;

        /**
         * Creates a new instance.
         *
         * @param srcPath  the src path.
         * @param destPath the dest path.
         */
        Jpg2DcmFileVisitor(Path srcPath, Path destPath) {
            this.srcPath = srcPath;
            this.destPath = destPath;
        }

        /**
         * Executes the visit file operation.
         *
         * @param srcFilePath the src file path.
         * @param attrs       the attrs.
         * @return the operation result.
         * @throws IOException if the operation cannot be completed.
         */
        @Override
        public FileVisitResult visitFile(Path srcFilePath, BasicFileAttributes attrs) throws IOException {
            Path destFilePath = resolveDestFilePath(srcFilePath);
            if (!Files.isDirectory(destFilePath))
                Files.createDirectories(destFilePath);
            Path outputPath = destFilePath.resolve(srcFilePath.getFileName() + ".dcm");
            long start = System.currentTimeMillis();
            try {
                Logger.debug(
                        true,
                        "Image",
                        "JPG to DICOM conversion started: fileName={}, outputName={}",
                        srcFilePath.getFileName(),
                        outputPath.getFileName());
                convert(srcFilePath, outputPath);
                Logger.info(
                        false,
                        "Image",
                        "JPG to DICOM conversion finished: fileName={}, outputName={}, elapsedMs={}",
                        srcFilePath.getFileName(),
                        outputPath.getFileName(),
                        System.currentTimeMillis() - start);
            } catch (SAXException | ParserConfigurationException e) {
                Logger.warn(
                        false,
                        "Image",
                        e,
                        "JPG to DICOM conversion metadata failed: fileName={}, exception={}",
                        srcFilePath.getFileName(),
                        e.getClass().getSimpleName());
                return FileVisitResult.TERMINATE;
            } catch (Exception e) {
                Logger.warn(
                        false,
                        "Image",
                        e,
                        "JPG to DICOM conversion failed: fileName={}, exception={}",
                        srcFilePath.getFileName(),
                        e.getClass().getSimpleName());
            }
            return FileVisitResult.CONTINUE;
        }

        /**
         * Executes the resolve dest file path operation.
         *
         * @param srcFilePath the src file path.
         * @return the operation result.
         */
        private Path resolveDestFilePath(Path srcFilePath) {
            int srcPathNameCount = srcPath.getNameCount();
            int srcFilePathNameCount = srcFilePath.getNameCount() - 1;
            if (srcPathNameCount == srcFilePathNameCount)
                return destPath;

            return destPath.resolve(srcFilePath.subpath(srcPathNameCount, srcFilePathNameCount));
        }

    }

}
