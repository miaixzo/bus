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
import org.miaixz.bus.image.nimble.codec.jpeg.JPEGParser;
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
     * Writes the dicom file.
     *
     * @param data     the data.
     * @param syntax   the syntax.
     * @param editable the editable.
     * @param desc     the desc.
     * @param file     the file.
     * @return true if the condition is met; otherwise false.
     */
    public static boolean writeDicomFile(
            Attributes data,
            AdaptTransferSyntax syntax,
            Editable<PlanarImage> editable,
            BytesWithImageDescriptor desc,
            File file) {
        if (desc == null) {
            if (UID.ImplicitVRLittleEndian.uid.equals(syntax.suitable)
                    || UID.ExplicitVRBigEndian.uid.equals(syntax.suitable)) {
                syntax.suitable = UID.ImplicitVRLittleEndian.uid;
            }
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
            imgData = geDicomOutputData(reader, syntax.requested, desc, editable);
        } catch (IOException e) {
            Logger.error(false, "Image", "Get DicomOutputData", e);
            return false;
        }
        checkSyntax(syntax, imgData);

        Attributes dataSet = new Attributes(data);
        dataSet.remove(Tag.PixelData);
        String dstTsuid = syntax.suitable;
        try (ImageOutputStream dos = new ImageOutputStream(
                new BufferedOutputStream(new FileOutputStream(file), Builder.FILE_BUFFER_SIZE), dstTsuid)) {
            dos.writeFileMetaInformation(dataSet.createFileMetaInformation(dstTsuid));
            writeImage(syntax, desc, imgData, dataSet, dstTsuid, dos);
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
     * Writes the image.
     *
     * @param syntax   the syntax.
     * @param desc     the desc.
     * @param imgData  the img data.
     * @param dataSet  the data set.
     * @param dstTsuid the dst tsuid.
     * @param dos      the dos.
     * @throws IOException if the operation cannot be completed.
     */
    private static void writeImage(
            AdaptTransferSyntax syntax,
            BytesWithImageDescriptor desc,
            ImageOutputData imgData,
            Attributes dataSet,
            String dstTsuid,
            ImageOutputStream dos) throws IOException {
        if (ImageOutputData.isNativeSyntax(dstTsuid)) {
            imgData.writRawImageData(dos, dataSet);
        } else {
            JpegWriteParam jpegWriteParam = JpegWriteParam.buildDicomImageWriteParam(dstTsuid);
            if (jpegWriteParam.getCompressionQuality() > 0) {
                int quality = syntax.getJpegQuality() <= 0 ? 85 : syntax.getJpegQuality();
                jpegWriteParam.setCompressionQuality(quality);
            }
            if (jpegWriteParam.getCompressionRatioFactor() > 0 && syntax.getCompressionRatioFactor() > 0) {
                jpegWriteParam.setCompressionRatioFactor(syntax.getCompressionRatioFactor());
            }
            int[] jpegWriteParams = imgData.adaptTagsToCompressedImage(
                    dataSet,
                    imgData.getFirstImage().get(),
                    desc.getImageDescriptor(),
                    jpegWriteParam);
            imgData.writeCompressedImageData(dos, dataSet, jpegWriteParams);
        }
    }

    /**
     * Executes the check syntax operation.
     *
     * @param syntax  the syntax.
     * @param imgData the img data.
     */
    public static void checkSyntax(AdaptTransferSyntax syntax, ImageOutputData imgData) {
        if (!syntax.requested.equals(imgData.getTsuid())) {
            syntax.suitable = imgData.getTsuid();
            Logger.warn(
                    false,
                    "Image",
                    "Transcoding into {} is not possible, used instead {}",
                    syntax.requested,
                    syntax.suitable);
        }
    }

    /**
     * Builds the data writer.
     *
     * @param data     the data.
     * @param syntax   the syntax.
     * @param editable the editable.
     * @param desc     the desc.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    public static DataWriter buildDataWriter(
            Attributes data,
            AdaptTransferSyntax syntax,
            Editable<PlanarImage> editable,
            BytesWithImageDescriptor desc) throws IOException {
        if (desc == null) {
            syntax.suitable = syntax.original;
            return (out, tsuid) -> {
                try (ImageOutputStream writer = new ImageOutputStream(out, tsuid)) {
                    writer.writeDataset(null, data);
                    writer.finish();
                }
            };
        }

        ImageReader reader = new ImageReader(Transcoder.IMAGE_READER_SPI);
        ImageOutputData imgData = geDicomOutputData(reader, syntax.requested, desc, editable);
        checkSyntax(syntax, imgData);

        return (out, tsuid) -> {
            Attributes dataSet = new Attributes(data);
            dataSet.remove(Tag.PixelData);
            try (ImageOutputStream dos = new ImageOutputStream(out, tsuid)) {
                writeImage(syntax, desc, imgData, dataSet, tsuid, dos);
            } catch (Exception e) {
                Logger.error(false, "Image", "Transcoding image data", e);
            } finally {
                reader.dispose();
            }
        };
    }

    /**
     * Determines whether transcodable.
     *
     * @param origUid the orig uid.
     * @param desUid  the des uid.
     * @return true if the condition is met; otherwise false.
     */
    private static boolean isTranscodable(String origUid, String desUid) {
        if (!desUid.equals(origUid)) {
            return !(Builder.isNative(origUid) && Builder.isNative(desUid));
        }
        return false;
    }

    /**
     * Executes the image transcode operation.
     *
     * @param data    the data.
     * @param syntax  the syntax.
     * @param context the context.
     * @return the operation result.
     */
    public static BytesWithImageDescriptor imageTranscode(
            Attributes data,
            AdaptTransferSyntax syntax,
            EditorContext context) {

        VR.Holder pixeldataVR = new VR.Holder();
        Object pixdata = data.getValue(Tag.PixelData, pixeldataVR);
        if (pixdata != null && ImageReader.isSupportedSyntax(syntax.original)
                && ImageOutputData.isSupportedSyntax(syntax.requested)
                && (context.hasPixelProcessing() || isTranscodable(syntax.original, syntax.requested))) {

            ImageDescriptor imdDesc = new ImageDescriptor(data);
            ByteBuffer[] mfByteBuffer = new ByteBuffer[1];
            ArrayList<Integer> fragmentsPositions = new ArrayList<>();
            return new BytesWithImageDescriptor() {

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
                 * Reads byte order from bulk data or encapsulated fragments, defaulting to little endian for inline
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
                    return false;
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
                 * Reads the selected native frame or encoded fragments, decoding RLE frames when required.
                 *
                 * @param frame the zero-based image frame index
                 * @return a buffer containing the selected frame bytes; empty when no stored bits are available
                 * @throws IOException if frame decoding or payload serialization fails
                 */
                @Override
                public ByteBuffer getBytes(int frame) throws IOException {
                    ImageDescriptor desc = getImageDescriptor();
                    int bitsStored = desc.getBitsStored();
                    if (bitsStored < 1) {
                        return ByteBuffer.wrap(EMPTY_BYTES);
                    } else {
                        Fragments fragments = null;
                        BulkData bulkData = null;
                        boolean bigEndian = isBigEndian();
                        if (pixdata instanceof BulkData bck) {
                            bulkData = bck;
                        } else if (pixdata instanceof Fragments frag) {
                            fragments = frag;
                        }

                        boolean hasFragments = fragments != null;
                        if (!hasFragments && bulkData != null) {
                            int frameLength = desc.getPhotometricInterpretation().frameLength(
                                    desc.getColumns(),
                                    desc.getRows(),
                                    desc.getSamples(),
                                    desc.getBitsAllocated());
                            if (mfByteBuffer[0] == null) {
                                mfByteBuffer[0] = ByteBuffer.wrap(bulkData.toBytes(pixeldataVR.vr, bigEndian));
                            }

                            if (mfByteBuffer[0].limit() < frame * frameLength + frameLength) {
                                throw new IOException("Frame out of the stream limit");
                            }

                            byte[] bytes = new byte[frameLength];
                            mfByteBuffer[0].position(frame * frameLength);
                            mfByteBuffer[0].get(bytes, 0, frameLength);
                            return ByteBuffer.wrap(bytes);
                        } else if (hasFragments) {
                            int nbFragments = fragments.size();
                            int numberOfFrame = desc.getFrames();
                            if (numberOfFrame == 1) {
                                int length = 0;
                                for (int i = 0; i < nbFragments - 1; i++) {
                                    BulkData b = (BulkData) fragments.get(i + 1);
                                    length += b.length();
                                }
                                ByteArrayOutputStream out = new ByteArrayOutputStream(length);
                                for (int i = 0; i < nbFragments - 1; i++) {
                                    BulkData b = (BulkData) fragments.get(i + 1);
                                    byte[] bytes = b.toBytes(pixeldataVR.vr, bigEndian);
                                    out.write(bytes, 0, bytes.length);
                                }
                                return ByteBuffer.wrap(out.toByteArray());
                            } else {
                                // Multi-frames where each frames can have multiple fragments.
                                if (fragmentsPositions.isEmpty()) {
                                    if (UID.RLELossless.uid.equals(syntax.original)) {
                                        for (int i = 1; i < nbFragments; i++) {
                                            fragmentsPositions.add(i);
                                        }
                                    } else {
                                        for (int i = 1; i < nbFragments; i++) {
                                            BulkData b = (BulkData) fragments.get(i);
                                            try (ByteArrayOutputStream out = new ByteArrayOutputStream(b.length())) {
                                                byte[] bytes = b.toBytes(pixeldataVR.vr, bigEndian);
                                                out.write(bytes, 0, bytes.length);
                                                try (SeekableInMemoryByteChannel channel = new SeekableInMemoryByteChannel(
                                                        out.toByteArray())) {
                                                    new JPEGParser(channel);
                                                    fragmentsPositions.add(i);
                                                }
                                            } catch (Exception e) {
                                                // Not jpeg stream
                                            }
                                        }
                                    }
                                }

                                if (fragmentsPositions.size() == numberOfFrame) {
                                    int start = fragmentsPositions.get(frame);
                                    int end = (frame + 1) >= fragmentsPositions.size() ? nbFragments
                                            : fragmentsPositions.get(frame + 1);

                                    int length = 0;
                                    for (int i = 0; i < end - start; i++) {
                                        BulkData b = (BulkData) fragments.get(start + i);
                                        length += b.length();
                                    }
                                    ByteArrayOutputStream out = new ByteArrayOutputStream(length);
                                    for (int i = 0; i < end - start; i++) {
                                        BulkData b = (BulkData) fragments.get(start + i);
                                        byte[] bytes = b.toBytes(pixeldataVR.vr, bigEndian);
                                        out.write(bytes, 0, bytes.length);
                                    }
                                    return ByteBuffer.wrap(out.toByteArray());
                                } else {
                                    throw new IOException("Cannot match all the fragments to all the frames!");
                                }
                            }
                        }
                    }
                    throw new IOException("Neither fragments nor BulkData!");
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

            };
        }
        return null;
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
     * Executes the ge dicom output data operation.
     *
     * @param reader      the reader.
     * @param outputTsuid the output tsuid.
     * @param desc        the desc.
     * @param editable    the editable.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    private static ImageOutputData geDicomOutputData(
            ImageReader reader,
            String outputTsuid,
            BytesWithImageDescriptor desc,
            Editable<PlanarImage> editable) throws IOException {
        reader.setInput(desc);
        var images = reader.getLazyPlanarImages(IMAGE_READ_PARAM, editable);
        return new ImageOutputData(images, desc.getImageDescriptor(), outputTsuid);
    }

    /**
     * Tracks original, requested and selected transfer syntaxes together with image-compression settings.
     *
     * @author Kimi Liu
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
         * Sets the suitable.
         *
         * @param suitable the suitable.
         */
        public void setSuitable(String suitable) {
            if (TransferSyntaxType.forUID(suitable) != TransferSyntaxType.UNKNOWN) {
                this.suitable = suitable;
            }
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
         * Sets the jpeg quality.
         *
         * @param jpegQuality the jpeg quality.
         */
        public void setJpegQuality(int jpegQuality) {
            this.jpegQuality = jpegQuality;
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
         * Sets the compression ratio factor.
         *
         * @param compressionRatioFactor the compression ratio factor.
         */
        public void setCompressionRatioFactor(int compressionRatioFactor) {
            this.compressionRatioFactor = compressionRatioFactor;
        }

    }

}
