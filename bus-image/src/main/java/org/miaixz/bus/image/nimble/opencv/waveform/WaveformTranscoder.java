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
package org.miaixz.bus.image.nimble.opencv.waveform;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import org.miaixz.bus.core.xyz.IoKit;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.UID;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.Sequence;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.galaxy.io.ImageEncodingOptions;
import org.miaixz.bus.image.galaxy.io.ImageInputStream;
import org.miaixz.bus.image.galaxy.io.ImageInputStream.IncludeBulkData;
import org.miaixz.bus.image.galaxy.io.ImageOutputStream;
import org.miaixz.bus.image.nimble.codec.TransferSyntaxType;
import org.miaixz.bus.image.nimble.opencv.waveform.T261Parameters.SignalType;
import org.miaixz.bus.opencv.waveform.WaveformReader;

/**
 * Transcodes DICOM waveform groups using bounded-memory sample windows.
 *
 * @author Kimi Liu
 */
public class WaveformTranscoder implements Closeable {

    /**
     * Input stream supplying the DICOM file metadata and waveform dataset.
     */
    private final ImageInputStream dis;
    /**
     * Transfer syntax read from the source DICOM stream.
     */
    private final String srcTransferSyntax;
    /**
     * Requested transfer syntax for the transcoded dataset.
     */
    private String destTransferSyntax;
    /**
     * Whether the output includes File Meta Information.
     */
    private boolean includeFileMetaInformation = true;
    /**
     * Whether source file metadata is retained when output metadata is written.
     */
    private boolean retainFileMetaInformation;
    /**
     * Whether closing this transcoder closes its input stream.
     */
    private boolean closeInputStream = true;
    /**
     * Whether the output stream is closed after transcoding.
     */
    private boolean closeOutputStream = true;
    /**
     * Whether input bulk-data spool files are deleted when this transcoder closes.
     */
    private boolean deleteBulkDataFiles = true;
    /**
     * Encoding options applied to the DICOM output stream.
     */
    private ImageEncodingOptions encOpts = ImageEncodingOptions.DEFAULT;
    /**
     * Optional parent directory for waveform spool files.
     */
    private File tmpDir;
    /**
     * Configured lossy quantization step; zero means no explicit lossy setting.
     */
    private double stepSize;
    /**
     * Signal prediction preset applied to T.261 encoding.
     */
    private SignalType signalType = SignalType.ECG;
    /**
     * Number of sample rows per frame sequence, or zero for the codec default.
     */
    private int intraPeriod;
    /**
     * T.261 profile level, with zero retaining the native default.
     */
    private int profileLevel;

    /**
     * Initializes a transcoder over the supplied input and reads its source transfer syntax.
     *
     * @param f source DICOM waveform file
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    public WaveformTranscoder(File f) throws IOException {
        this(new ImageInputStream(f));
    }

    /**
     * Initializes a transcoder over the supplied input and reads its source transfer syntax.
     *
     * @param dis DICOM input stream; closure follows the configured input ownership policy
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    public WaveformTranscoder(ImageInputStream dis) throws IOException {
        this.dis = dis;
        dis.setIncludeBulkData(IncludeBulkData.URI);
        dis.readFileMetaInformation();
        srcTransferSyntax = dis.getTransferSyntax();
        destTransferSyntax = srcTransferSyntax;
    }

    /**
     * Returns the transfer syntax read from the source stream.
     *
     * @return source transfer syntax UID
     */
    public String getSourceTransferSyntax() {
        return srcTransferSyntax;
    }

    /**
     * Returns the requested output transfer syntax.
     *
     * @return destination transfer syntax UID
     */
    public String getDestinationTransferSyntax() {
        return destTransferSyntax;
    }

    /**
     * Selects a supported native, deflated or T.261 waveform output syntax.
     *
     * @param tsuid source or destination DICOM transfer syntax UID
     * @throws NullPointerException     if a required waveform configuration value is null
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public void setDestinationTransferSyntax(String tsuid) {
        if (tsuid == null)
            throw new NullPointerException("tsuid");
        if (UID.from(tsuid) == null)
            throw new IllegalArgumentException("Unknown waveform transfer syntax: " + tsuid);
        TransferSyntaxType type = TransferSyntaxType.forUID(tsuid);
        if (type != TransferSyntaxType.NATIVE && type != TransferSyntaxType.DEFLATED && type != TransferSyntaxType.T261)
            throw new IllegalArgumentException("Unsupported waveform transfer syntax: " + tsuid);
        this.destTransferSyntax = tsuid;
    }

    /**
     * Controls whether output includes File Meta Information in Explicit VR Little Endian.
     *
     * @param includeFileMetaInformation whether to write a File Meta Information header
     */
    public void setIncludeFileMetaInformation(boolean includeFileMetaInformation) {
        this.includeFileMetaInformation = includeFileMetaInformation;
    }

    /**
     * Controls whether source file metadata is retained with an updated transfer syntax.
     *
     * @param retainFileMetaInformation whether to retain source file metadata while updating its transfer syntax
     */
    public void setRetainFileMetaInformation(boolean retainFileMetaInformation) {
        this.retainFileMetaInformation = retainFileMetaInformation;
    }

    /**
     * Controls whether closing this transcoder also closes the supplied input stream.
     *
     * @param closeInputStream whether closing the transcoder also closes its input stream
     */
    public void setCloseInputStream(boolean closeInputStream) {
        this.closeInputStream = closeInputStream;
    }

    /**
     * Controls whether the supplied output stream is closed after transcoding.
     *
     * @param closeOutputStream whether transcoding closes the supplied output stream
     */
    public void setCloseOutputStream(boolean closeOutputStream) {
        this.closeOutputStream = closeOutputStream;
    }

    /**
     * Controls whether closing this transcoder deletes its input bulk-data spool files.
     *
     * @param deleteBulkDataFiles whether closing the transcoder deletes input bulk-data spool files
     */
    public void setDeleteBulkDataFiles(boolean deleteBulkDataFiles) {
        this.deleteBulkDataFiles = deleteBulkDataFiles;
    }

    /**
     * Selects the encoding options applied to the output DICOM dataset.
     *
     * @param encOpts DICOM dataset encoding options
     */
    public void setEncodingOptions(ImageEncodingOptions encOpts) {
        this.encOpts = encOpts;
    }

    /**
     * Selects the parent directory for waveform spool files.
     *
     * @param tmpDir waveform spool directory, or null for the system temporary directory
     */
    public void setTemporaryDirectory(File tmpDir) {
        this.tmpDir = tmpDir;
    }

    /**
     * Selects the finite quantization step used for lossy T.261 waveform output.
     *
     * @param stepSize lossy quantization step; values above 1.0 enable lossy coding
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public void setStepSize(double stepSize) {
        if (!Double.isFinite(stepSize) || stepSize < 0 || stepSize > Integer.MAX_VALUE / 1000.0)
            throw new IllegalArgumentException("Invalid waveform step size");
        this.stepSize = stepSize;
    }

    /**
     * Rejects lossy output unless an explicit quantization step above one has been configured.
     *
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    private void checkStepSize() {
        if (T261TransferSyntax.isLossy(destTransferSyntax) && stepSize <= 1.0)
            throw new IllegalArgumentException(
                    stepSize == 0 ? "The T.261 lossy transfer syntax requires a step size above 1.0"
                            : "T.261 lossy step size " + stepSize + " must be above 1.0 (1.0 is lossless)");
    }

    /**
     * Selects the signal prediction preset for T.261 encoding.
     *
     * @param signalType signal prediction preset for the waveform encoder
     * @throws NullPointerException if a required waveform configuration value is null
     */
    public void setSignalType(SignalType signalType) {
        if (signalType == null)
            throw new NullPointerException("signalType");
        this.signalType = signalType;
    }

    /**
     * Selects the number of sample rows per frame sequence, or the codec default when zero.
     *
     * @param intraPeriod sample rows per frame sequence, or zero for the codec default
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public void setIntraPeriod(int intraPeriod) {
        if (intraPeriod < 0)
            throw new IllegalArgumentException("Negative intra period");
        this.intraPeriod = intraPeriod;
    }

    /**
     * Selects a waveform profile level from zero through eleven.
     *
     * @param profileLevel T.261 profile level from 0 through 11
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public void setProfileLevel(int profileLevel) {
        if (profileLevel < 0 || profileLevel > 11)
            throw new IllegalArgumentException("Invalid T.261 profile level");
        this.profileLevel = profileLevel;
    }

    /**
     * Tests whether either the source or destination syntax requires T.261 waveform coding.
     *
     * @return true when decoding or encoding T.261 waveform data
     */
    public boolean isWaveformTranscoding() {
        return T261TransferSyntax.isT261(srcTransferSyntax) || T261TransferSyntax.isT261(destTransferSyntax);
    }

    /**
     * Builds validated encoder settings from the multiplex group and this transcoder's options.
     *
     * @param desc validated metadata describing the multiplex group
     * @return T.261 encoder parameters for the group
     * @throws IllegalArgumentException if waveform arguments or codec parameters are outside their supported ranges
     */
    public T261Parameters t261Parameters(WaveformDescriptor desc) {
        if (!desc.getInterpretation().isSigned())
            throw new IllegalArgumentException("Sup 253 restricts T.261 to signed samples (SB, SS, SL); the Item uses "
                    + desc.getInterpretation());
        if (desc.getBitsStored() > WaveformDescriptor.T261_MAX_BITS_STORED)
            throw new IllegalArgumentException("Waveform Bits Stored " + desc.getBitsStored() + " exceeds the "
                    + WaveformDescriptor.T261_MAX_BITS_STORED + " bits of T.261");
        checkStepSize();
        boolean lossless = !T261TransferSyntax.isLossy(destTransferSyntax);
        return new T261Parameters(desc.getChannels(), desc.getBitsAllocated(), desc.getBitsStored(),
                desc.getSamplingFrequency(), lossless, lossless ? 0 : stepSize, signalType, intraPeriod, profileLevel);
    }

    /**
     * Transcodes waveform data using bounded-memory sample windows and the configured stream ownership policy.
     *
     * @param dest destination DICOM file
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    public void transcode(File dest) throws IOException {
        checkStepSize();
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(dest), 1 << 16)) {
            transcode(out);
        }
    }

    /**
     * Transcodes waveform data using bounded-memory sample windows and the configured stream ownership policy.
     *
     * @param out destination stream; closure follows the configured output ownership policy
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    public void transcode(OutputStream out) throws IOException {
        Attributes dataset;
        List<EncodedWaveform> encoded;
        try {
            checkStepSize();
            dataset = dis.readDataset();
            encoded = transcode(dataset, srcTransferSyntax);
        } catch (IOException | RuntimeException | Error failure) {
            if (closeOutputStream) {
                try {
                    out.close();
                } catch (IOException closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
            throw failure;
        }
        try {
            Attributes fmi = null;
            if (includeFileMetaInformation) {
                Attributes srcFmi = dis.getFileMetaInformation();
                if (retainFileMetaInformation && srcFmi != null) {
                    fmi = new Attributes(srcFmi);
                    fmi.setString(Tag.TransferSyntaxUID, VR.UI, destTransferSyntax);
                } else {
                    fmi = dataset.createFileMetaInformation(destTransferSyntax);
                }
            }
            ImageOutputStream dos = new ImageOutputStream(out,
                    fmi != null ? UID.ExplicitVRLittleEndian.uid : destTransferSyntax);
            dos.setEncodingOptions(encOpts);
            try {
                dos.writeDataset(fmi, dataset);
                dos.finish();
            } finally {
                if (closeOutputStream)
                    dos.close();
                else
                    dos.flush();
            }
        } finally {
            EncodedWaveform.closeAll(encoded);
        }
    }

    /**
     * Replaces each multiplex group's Waveform Data in place, retaining completed spools until the caller has written
     * the dataset.
     *
     * @param dataset  mutable DICOM dataset whose Waveform Sequence is transcoded in place
     * @param srcTsuid transfer syntax in which the dataset was read
     * @return spooled waveform values that the caller must close after writing
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    public List<EncodedWaveform> transcode(Attributes dataset, String srcTsuid) throws IOException {
        boolean srcT261 = T261TransferSyntax.isT261(srcTsuid);
        boolean dstT261 = T261TransferSyntax.isT261(destTransferSyntax);
        List<EncodedWaveform> encoded = new ArrayList<EncodedWaveform>();
        if (!srcT261 && !dstT261)
            return encoded;
        if (dataset.contains(Tag.PixelData))
            throw new IOException("T.261 waveform transfer syntaxes cannot contain Pixel Data");
        Sequence groups = dataset.getSequence(Tag.WaveformSequence);
        if (groups == null || groups.isEmpty())
            throw new IOException("No Waveform Sequence in the data set");
        try {
            for (Attributes item : groups) {
                WaveformDescriptor desc = WaveformDescriptor.of(item);
                WaveformReader reader = WaveformReaders.open(item, desc, srcTsuid);
                try {
                    if (reader.length() != desc.getNumberOfSamples())
                        throw new IOException("Waveform sample count does not match the multiplex group descriptor");
                    EncodedWaveform value = dstT261 ? EncodedWaveform.encodeT261(reader, t261Parameters(desc), tmpDir)
                            : EncodedWaveform.decodeNative(reader, desc, tmpDir);
                    encoded.add(value);
                    value.setTo(item);
                } catch (IOException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IOException("Transcoding the waveform group " + desc.getLabel(), e);
                } finally {
                    try {
                        reader.close();
                    } catch (Exception e) {
                        throw new IOException("Closing the waveform reader", e);
                    }
                }
            }
        } catch (IOException e) {
            EncodedWaveform.closeAll(encoded);
            throw e;
        } catch (RuntimeException e) {
            EncodedWaveform.closeAll(encoded);
            throw e;
        }
        return encoded;
    }

    /**
     * Closes the waveform codec or transcoder and releases resources according to its ownership policy.
     *
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    @Override
    public void close() throws IOException {
        if (closeInputStream)
            IoKit.closeQuietly(dis);
        if (deleteBulkDataFiles)
            for (File tmpFile : dis.getBulkDataFiles())
                tmpFile.delete();
    }

}
