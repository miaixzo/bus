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

import java.io.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;

import org.miaixz.bus.core.xyz.FileKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.image.Builder;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.UID;
import org.miaixz.bus.image.galaxy.EditorContext;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.BulkData;
import org.miaixz.bus.image.galaxy.data.Fragments;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.galaxy.io.ImageOutputStream;
import org.miaixz.bus.image.metric.DataWriter;
import org.miaixz.bus.image.metric.Editable;
import org.miaixz.bus.image.nimble.*;
import org.miaixz.bus.image.nimble.codec.TransferSyntaxType;
import org.miaixz.bus.image.nimble.opencv.PlanarImage;
import org.miaixz.bus.logger.Logger;

/**
 * Bridges DICOM datasets, encoded frames and rendered images when writing files or building network data writers.
 *
 * @author Kimi Liu
 */
public class ImageAdapter {

    /**
     * The empty bytes value.
     */
    protected static final byte[] EMPTY_BYTES = {};

    /**
     * The image read param value.
     */
    private static final ImageReadParam IMAGE_READ_PARAM = new ImageReadParam();

    static {
        IMAGE_READ_PARAM.setReleaseImageAfterProcessing(true);
    }

    /**
     * Creates a new instance.
     */
    public ImageAdapter() {
        // No initialization required.
    }

    /**
     * Builds the data writer.
     *
     * @param data     source dataset to send
     * @param syntax   requested and selected encodings
     * @param editable optional operation applied to decoded frames
     * @param desc     source frames, or {@code null} for pass-through
     * @return the writer bound to the selected encoding
     * @throws IOException if the input frames cannot be prepared for the selected encoding
     */
    public static DataWriter buildDataWriter(
            Attributes data,
            AdaptTransferSyntax syntax,
            Editable<PlanarImage> editable,
            BytesWithImageDescriptor desc) throws IOException {
        if (desc == null) {
            String selected = passThroughSyntax(data, syntax);
            syntax.suitable = selected;
            return (out, tsuid) -> {
                if (!tsuid.equals(syntax.original)
                        && !(ImageOutputData.isNativeSyntax(selected) && ImageOutputData.isNativeSyntax(tsuid))) {
                    throw new IOException("Cannot change the pixel encoding without a transcoder: " + tsuid);
                }
                try (ImageOutputStream writer = new ImageOutputStream(out, tsuid)) {
                    writer.writeDataset(null, data);
                    writer.finish();
                }
            };
        }

        ImageReader reader = new ImageReader(Transcoder.IMAGE_READER_SPI);
        ImageOutputData imgData;
        try {
            imgData = getDicomOutputData(reader, syntax.requested, desc, editable);
            checkSyntax(syntax, imgData);
        } catch (IOException | RuntimeException failure) {
            reader.dispose();
            throw failure;
        }

        return (out, tsuid) -> {
            try (ImageOutputStream dos = new ImageOutputStream(out, tsuid)) {
                Attributes dataSet = new Attributes(data);
                dataSet.remove(Tag.PixelData);
                if (!imgData.getTsuid().equals(tsuid) && !(ImageOutputData.isNativeSyntax(tsuid)
                        && ImageOutputData.isNativeSyntax(imgData.getTsuid()))) {
                    throw new IOException("Negotiated transfer syntax does not match the encoded pixel data: " + tsuid);
                }
                writeImage(syntax, imgData, dataSet, dos);
            } finally {
                reader.dispose();
            }
        };
    }

    /**
     * Records the encoder's actual transfer syntax before file creation or association dispatch.
     *
     * @param syntax  requested and selected transfer syntaxes
     * @param imgData output frames with the selected encoder
     */
    public static void checkSyntax(AdaptTransferSyntax syntax, ImageOutputData imgData) {
        syntax.suitable = imgData.getTsuid();
        if (!syntax.requested.equals(syntax.suitable)) {
            Logger.warn(
                    false,
                    "Image",
                    "Transcoding into {} is not possible, used instead {}",
                    syntax.requested,
                    syntax.suitable);
        }
    }

    /**
     * Exposes frames for transcoding when both codecs support the operation, otherwise retains the source bytes.
     *
     * @param data    dataset containing the source pixel bytes
     * @param syntax  original and requested transfer syntaxes
     * @param context optional pixel editing context
     * @return a lazy frame provider, or {@code null} when the source payload is retained
     */
    public static BytesWithImageDescriptor imageTranscode(
            Attributes data,
            AdaptTransferSyntax syntax,
            EditorContext context) {

        VR.Holder pixeldataVR = new VR.Holder();
        Object pixdata = data.getValue(Tag.PixelData, pixeldataVR);
        if (pixdata != null && ImageReader.isSupportedSyntax(syntax.original)
                && (pixdata instanceof Fragments
                        || !TransferSyntaxType.forUID(syntax.original).isPixeldataEncapsulated())
                && ImageOutputData.isSupportedSyntax(syntax.requested)
                && (context != null && context.hasPixelProcessing()
                        || isTranscodable(syntax.original, syntax.requested))) {

            return new BytesWithImageDescriptor() {

                /**
                 * Pixel layout shared by all frames in the source dataset.
                 */
                private final ImageDescriptor imdDesc = new ImageDescriptor(data);

                /**
                 * One-based fragment indexes resolved when the first encapsulated frame is requested.
                 */
                private final ArrayList<Integer> fragmentsPositions = new ArrayList<>();

                /**
                 * Native pixel bytes fetched once for repeated or out-of-order frame access.
                 */
                private byte[] nativePixels;

                /**
                 * Reads the selected native frame or encoded fragments, decoding RLE frames when required.
                 *
                 * @param frame the zero-based image frame index
                 * @return a buffer containing the selected frame bytes; empty when no stored bits are available
                 * @throws IOException if frame decoding or payload serialization fails
                 */
                @Override
                public synchronized ByteBuffer getBytes(int frame) throws IOException {
                    ImageDescriptor desc = getImageDescriptor();
                    if (frame < 0 || frame >= desc.getFrames()) {
                        throw new IOException("Invalid frame number " + frame);
                    }
                    int bitsStored = desc.getBitsStored();
                    if (bitsStored < 1) {
                        return ByteBuffer.wrap(EMPTY_BYTES);
                    } else {
                        Fragments fragments = pixdata instanceof Fragments items ? items : null;
                        BulkData bulkData = pixdata instanceof BulkData bulk ? bulk : null;
                        boolean bigEndian = isBigEndian();

                        if (fragments == null && (bulkData != null || pixdata instanceof byte[])) {
                            if (nativePixels == null) {
                                nativePixels = bulkData == null ? (byte[]) pixdata
                                        : bulkData.toBytes(pixeldataVR.vr, bigEndian);
                            }
                            return desc.nativeFrame(nativePixels, frame);
                        } else if (fragments != null) {
                            int count = fragments.size();
                            if (count <= desc.getFrames()) {
                                throw new IOException("Fewer fragments than frames");
                            }
                            if (fragmentsPositions.isEmpty()) {
                                fragmentsPositions.addAll(ImageReader.frameStarts(fragments, desc.getFrames()));
                            }
                            if (fragmentsPositions.size() != desc.getFrames()) {
                                throw new IOException("Cannot identify the fragments of each frame");
                            }
                            int start = fragmentsPositions.get(frame);
                            int end = frame + 1 == desc.getFrames() ? count : fragmentsPositions.get(frame + 1);
                            ByteArrayOutputStream output = new ByteArrayOutputStream();
                            for (Object item : fragments.subList(start, end)) {
                                if (item instanceof BulkData bulk) {
                                    output.write(bulk.toBytes(VR.OB, false));
                                } else if (item instanceof byte[] bytes) {
                                    output.write(bytes);
                                } else {
                                    throw new IOException("Invalid pixel data fragment");
                                }
                            }
                            return ByteBuffer.wrap(output.toByteArray());
                        }
                    }
                    throw new IOException("No pixel bytes available");
                }

                /**
                 * Returns the descriptor associated with the in-memory frame source.
                 *
                 * @return the image descriptor for these encoded frames
                 */
                @Override
                public ImageDescriptor getImageDescriptor() {
                    return imdDesc;
                }

                /**
                 * Copies palette descriptors and data into a dataset used by palette expansion.
                 *
                 * @return the palette attribute dataset, possibly empty
                 */
                @Override
                public Attributes getPaletteColorLookupTable() {
                    Attributes dcm = new Attributes(9);
                    copyValue(data, dcm, Tag.RedPaletteColorLookupTableDescriptor);
                    copyValue(data, dcm, Tag.GreenPaletteColorLookupTableDescriptor);
                    copyValue(data, dcm, Tag.BluePaletteColorLookupTableDescriptor);
                    copyValue(data, dcm, Tag.RedPaletteColorLookupTableData);
                    copyValue(data, dcm, Tag.GreenPaletteColorLookupTableData);
                    copyValue(data, dcm, Tag.BluePaletteColorLookupTableData);
                    copyValue(data, dcm, Tag.SegmentedRedPaletteColorLookupTableData);
                    copyValue(data, dcm, Tag.SegmentedGreenPaletteColorLookupTableData);
                    copyValue(data, dcm, Tag.SegmentedBluePaletteColorLookupTableData);
                    return dcm;
                }

                /**
                 * Returns the value representation of the source pixel-data attribute.
                 *
                 * @return the pixel-data VR
                 */
                @Override
                public VR getPixelDataVR() {
                    return pixeldataVR.vr;
                }

                /**
                 * Returns the transfer syntax of the original encoded instance.
                 *
                 * @return the original transfer syntax UID string
                 */
                @Override
                public String getTransferSyntax() {
                    return syntax.original;
                }

                /**
                 * Reads byte order from bulk data or encapsulated fragments, using dataset byte order for inline
                 * values.
                 *
                 * @return whether the backing pixel data uses big-endian byte order
                 */
                @Override
                public boolean isBigEndian() {
                    if (pixdata instanceof BulkData bulkData) {
                        return bulkData.bigEndian();
                    } else if (pixdata instanceof Fragments fragments) {
                        return fragments.bigEndian();
                    }
                    return data.bigEndian();
                }

            };
        }
        return null;
    }

    /**
     * Writes the dataset with a file header that describes the actual pixel encoding, including pass-through data.
     *
     * @param data     source dataset with pixel attributes
     * @param syntax   requested transfer syntax and its selected fallback
     * @param editable optional frame edit operation
     * @param desc     frame source, or {@code null} to keep the original pixels
     * @param file     destination DICOM file
     * @return true only when the dataset was written and the stream closed successfully
     */
    public static boolean writeDicomFile(
            Attributes data,
            AdaptTransferSyntax syntax,
            Editable<PlanarImage> editable,
            BytesWithImageDescriptor desc,
            File file) {
        if (desc == null) {
            syntax.suitable = passThroughSyntax(data, syntax);
            try (ImageOutputStream writer = new ImageOutputStream(file)) {
                writer.writeDataset(data.createFileMetaInformation(syntax.suitable), data);
                writer.finish();
                return true;
            } catch (Exception e) {
                Logger.error(false, "Image", "Writing DICOM file", e);
                FileKit.remove(file);
                return false;
            }
        }

        ImageReader reader = new ImageReader(Transcoder.IMAGE_READER_SPI);
        ImageOutputData imgData;
        try {
            imgData = getDicomOutputData(reader, syntax.requested, desc, editable);
        } catch (IOException | RuntimeException e) {
            reader.dispose();
            Logger.error(false, "Image", "Get DicomOutputData", e);
            return false;
        }
        checkSyntax(syntax, imgData);

        Attributes dataSet = new Attributes(data);
        dataSet.remove(Tag.PixelData);
        String dstTsuid = syntax.suitable;
        try (ImageOutputStream dos = new ImageOutputStream(file)) {
            dos.writeFileMetaInformation(dataSet.createFileMetaInformation(dstTsuid));
            dos.switchTransferSyntax(dstTsuid);
            writeImage(syntax, imgData, dataSet, dos);
        } catch (Exception e) {
            Logger.error(false, "Image", "Transcoding image data", e);
            FileKit.remove(file);
            return false;
        } finally {
            reader.dispose();
        }

        return true;
    }

    /**
     * Copies the value.
     *
     * @param original the original.
     * @param copy     the copy.
     * @param tag      the tag.
     */
    private static void copyValue(Attributes original, Attributes copy, int tag) {
        if (original.containsValue(tag)) {
            copy.setValue(tag, original.getVR(tag), original.getValue(tag));
        }
    }

    /**
     * Prepares lazy decoded frames and selects a compatible output syntax.
     *
     * @param reader      frame decoder owned by the calling writer
     * @param outputTsuid requested transfer syntax UID
     * @param desc        source pixel data and frame layout
     * @param editable    optional operation applied to each decoded frame
     * @return the selected encoder and its lazy frames
     * @throws IOException if the operation cannot be completed.
     */
    private static ImageOutputData getDicomOutputData(
            ImageReader reader,
            String outputTsuid,
            BytesWithImageDescriptor desc,
            Editable<PlanarImage> editable) throws IOException {
        reader.setInput(desc);
        var images = reader.getLazyPlanarImages(IMAGE_READ_PARAM, editable);
        return new ImageOutputData(images, desc.getImageDescriptor(), outputTsuid);
    }

    /**
     * Chooses a syntax without re-encoding samples. Encapsulated payloads are tied to the original codec, while native
     * and metadata-only datasets may be serialized in either little-endian VR encoding.
     *
     * @param data   source dataset whose pixel payload is retained
     * @param syntax source and requested transfer syntaxes
     * @return the syntax matching the unchanged pixels
     */
    private static String passThroughSyntax(Attributes data, AdaptTransferSyntax syntax) {
        if (data.getValue(Tag.PixelData) instanceof Fragments
                || (data.containsValue(Tag.PixelData) && !Builder.isNative(syntax.original)
                        && !UID.DeflatedExplicitVRLittleEndian.uid.equals(syntax.original))) {
            return syntax.original;
        }
        if (UID.ExplicitVRBigEndian.uid.equals(syntax.requested)) {
            return UID.ImplicitVRLittleEndian.uid;
        }
        return ImageOutputData.isNativeSyntax(syntax.requested) ? syntax.requested : UID.ExplicitVRLittleEndian.uid;
    }

    /**
     * Determines whether a change in transfer syntax requires pixel decoding.
     *
     * @param origUid original transfer syntax UID
     * @param desUid  requested transfer syntax UID
     * @return false for an unchanged syntax or conversion between native byte layouts
     */
    private static boolean isTranscodable(String origUid, String desUid) {
        if (!desUid.equals(origUid)) {
            return !(Builder.isNative(origUid) && Builder.isNative(desUid));
        }
        return false;
    }

    /**
     * Applies the caller's compression preferences before writing the selected encoding.
     *
     * @param syntax  quality and ratio requested by the caller
     * @param imgData decoded frames and the compatible transfer syntax
     * @param dataSet output dataset without the original pixels
     * @param dos     destination stream configured for the selected transfer syntax
     * @throws IOException if an image cannot be encoded or written
     */
    private static void writeImage(
            AdaptTransferSyntax syntax,
            ImageOutputData imgData,
            Attributes dataSet,
            ImageOutputStream dos) throws IOException {
        JpegWriteParam options = null;
        if (!ImageOutputData.isNativeSyntax(imgData.getTsuid())) {
            options = JpegWriteParam.buildDicomImageWriteParam(imgData.getTsuid());
            if (options.getCompressionQuality() > 0) {
                options.setCompressionQuality(syntax.getJpegQuality() <= 0 ? 85 : syntax.getJpegQuality());
            }
            if (options.getCompressionRatioFactor() > 0 && syntax.getCompressionRatioFactor() > 0) {
                options.setCompressionRatioFactor(syntax.getCompressionRatioFactor());
            }
        }
        imgData.writeImageData(dos, dataSet, options);
    }

    /**
     * Tracks original, requested and selected transfer syntaxes together with image-compression settings.
     */
    public static class AdaptTransferSyntax {

        /**
         * The original value.
         */
        private final String original;

        /**
         * The requested value.
         */
        private final String requested;

        /**
         * The suitable value.
         */
        private String suitable;

        /**
         * The jpeg quality value.
         */
        private int jpegQuality;

        /**
         * The compression ratio factor value.
         */
        private int compressionRatioFactor;

        /**
         * Creates a new instance.
         *
         * @param original  the original.
         * @param requested the requested.
         */
        public AdaptTransferSyntax(String original, String requested) {
            if (!StringKit.hasText(original) || !StringKit.hasText(requested)) {
                throw new IllegalArgumentException("A non empty value is required");
            }
            this.original = original;
            this.requested = requested;
            this.suitable = requested;
            this.jpegQuality = 85;
        }

        /**
         * Gets the compression ratio factor.
         *
         * @return the compression ratio factor.
         */
        public int getCompressionRatioFactor() {
            return compressionRatioFactor;
        }

        /**
         * Gets the jpeg quality.
         *
         * @return the jpeg quality.
         */
        public int getJpegQuality() {
            return jpegQuality;
        }

        /**
         * Gets the original.
         *
         * @return the original.
         */
        public String getOriginal() {
            return original;
        }

        /**
         * Gets the requested.
         *
         * @return the requested.
         */
        public String getRequested() {
            return requested;
        }

        /**
         * Gets the suitable.
         *
         * @return the suitable.
         */
        public String getSuitable() {
            return suitable;
        }

        /**
         * Sets the compression ratio factor.
         *
         * @param compressionRatioFactor the compression ratio factor.
         */
        public void setCompressionRatioFactor(int compressionRatioFactor) {
            this.compressionRatioFactor = compressionRatioFactor;
        }

        /**
         * Sets the jpeg quality.
         *
         * @param jpegQuality the jpeg quality.
         */
        public void setJpegQuality(int jpegQuality) {
            this.jpegQuality = jpegQuality;
        }

        /**
         * Sets the suitable.
         *
         * @param suitable the suitable.
         */
        public void setSuitable(String suitable) {
            if (TransferSyntaxType.forUID(suitable) != TransferSyntaxType.UNKNOWN) {
                this.suitable = suitable;
            }
        }

    }

}
