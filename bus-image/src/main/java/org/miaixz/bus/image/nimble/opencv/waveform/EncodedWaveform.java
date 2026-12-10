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
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;

import org.miaixz.bus.core.center.function.ConsumerX;
import org.miaixz.bus.core.xyz.IoKit;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.BulkData;
import org.miaixz.bus.image.galaxy.data.Fragments;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.nimble.opencv.OpenCVNativeLoader;
import org.miaixz.bus.opencv.core.CvType;
import org.miaixz.bus.opencv.core.Mat;
import org.miaixz.bus.opencv.waveform.WaveformReader;

/**
 * Owns a spooled waveform value until its DICOM data set has been written.
 *
 * @author Kimi Liu
 */
public final class EncodedWaveform implements Closeable {

    /**
     * Owner-only permissions applied atomically when a spool file is created on POSIX file systems. Other platforms
     * retain their default file access controls.
     */
    private static final FileAttribute<?>[] OWNER_ONLY = FileSystems.getDefault().supportedFileAttributeViews()
            .contains("posix")
                    ? new FileAttribute<?>[] {
                            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")) }
                    : new FileAttribute<?>[0];

    static {

        OpenCVNativeLoader.loader();
    }

    /**
     * Owned spool file that remains available until this value is closed.
     */
    private final File file;
    /**
     * DICOM value representation of the encoded waveform data.
     */
    private final VR vr;
    /**
     * Bulk data reference or encapsulated fragments backed by the spool file.
     */
    private final Object value;
    /**
     * Number of encoded stream items, excluding the Basic Offset Table.
     */
    private final int items;
    /**
     * Number of sample rows represented by each channel.
     */
    private final long samples;

    /**
     * Takes ownership of a completed waveform spool and its DICOM value.
     *
     * @param file    owned spool file
     * @param vr      waveform value representation
     * @param value   bulk data reference or encapsulated fragments
     * @param items   number of encoded data items
     * @param samples sample rows per channel
     */
    private EncodedWaveform(File file, VR vr, Object value, int items, long samples) {
        this.file = file;
        this.vr = vr;
        this.value = value;
        this.items = items;
        this.samples = samples;
    }

    /**
     * Encodes sample windows into T.261 items and a Basic Offset Table backed by an owner-private spool file. The
     * source remains owned by the caller; close the returned value only after its dataset has been written.
     *
     * @param source     windowed source of interleaved channel samples
     * @param parameters waveform encoder settings
     * @param tmpDir     spool directory, or null for the system temporary directory
     * @return the completed encoded value owning its spool file
     * @throws IOException if the spool cannot be created or written
     */
    public static EncodedWaveform encodeT261(WaveformReader source, T261Parameters parameters, File tmpDir)
            throws IOException {
        final File file = createSpoolFile("t261-", ".bws", tmpDir);
        try {
            final List<Long> lengths = new ArrayList<Long>();
            final OutputStream out = new BufferedOutputStream(new FileOutputStream(file), 1 << 16);
            try {
                T261WaveformWriter.encode(source, parameters, new ConsumerX<byte[]>() {

                    /**
                     * Writes an encoded item to the spool and records its unpadded payload length.
                     *
                     * @param item DICOM Waveform Sequence item for one multiplex group
                     * @throws UncheckedIOException if writing an encoded item to its spool fails
                     */
                    @Override
                    public void accepting(byte[] item) {
                        try {
                            out.write(item);
                            lengths.add((long) item.length);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }

                });
            } catch (UncheckedIOException e) {
                throw e.getCause();
            } finally {
                out.close();
            }
            return new EncodedWaveform(file, VR.OB, fragmentsOf(file, lengths), lengths.size(), source.length());
        } catch (IOException e) {
            file.delete();
            throw e;
        } catch (RuntimeException e) {
            file.delete();
            throw e;
        }
    }

    /**
     * Writes signed waveform windows as native little-endian samples in an owner-private spool, including even-length
     * padding. The source remains owned by the caller.
     *
     * @param source decoded sample windows
     * @param desc   multiplex group metadata describing the native sample representation
     * @param tmpDir spool directory, or null for the system temporary directory
     * @return the native waveform value owning its spool file
     * @throws IOException if channel counts differ, the representation is unsigned or spool I/O fails
     */
    public static EncodedWaveform decodeNative(WaveformReader source, WaveformDescriptor desc, File tmpDir)
            throws IOException {
        if (!desc.getInterpretation().isSigned())
            throw new IOException("T.261 carries signed samples; Waveform Sample Interpretation "
                    + desc.getInterpretation() + " is not supported");
        if (source.channels() != desc.getChannels())
            throw new IOException(
                    "The stream has " + source.channels() + " channels, the Item declares " + desc.getChannels());
        File file = createSpoolFile("waveform-", ".raw", tmpDir);
        try {
            long written = 0;
            OutputStream out = new BufferedOutputStream(new FileOutputStream(file), 1 << 16);
            try {
                long length = source.length();
                int window = Math.max(1, source.preferredWindow());
                for (long start = 0; start < length; start += window) {
                    int count = (int) Math.min(window, length - start);
                    Mat chunk = source.read(start, count);
                    try {
                        byte[] bytes = toLittleEndian(chunk, desc.getInterpretation().cvType());
                        out.write(bytes);
                        written += bytes.length;
                    } finally {
                        chunk.release();
                    }
                }
                if ((written & 1) != 0) {
                    out.write(0);
                    written++;
                }
            } finally {
                out.close();
            }
            VR vr = desc.getInterpretation().bytesPerSample() == 1 ? VR.OB : VR.OW;
            BulkData bulk = new BulkData(file.toURI().toString(), 0, written, false);
            return new EncodedWaveform(file, vr, bulk, 1, source.length());
        } catch (IOException e) {
            file.delete();
            throw e;
        } catch (RuntimeException e) {
            file.delete();
            throw e;
        }
    }

    /**
     * Creates a spool in the requested directory with owner-only POSIX access from its first observable instant.
     *
     * @param prefix spool filename prefix
     * @param suffix spool filename suffix
     * @param tmpDir requested directory, or null for the system temporary directory
     * @return the newly created empty spool file
     * @throws IOException if creation fails
     */
    private static File createSpoolFile(String prefix, String suffix, File tmpDir) throws IOException {
        return (tmpDir == null ? Files.createTempFile(prefix, suffix, OWNER_ONLY)
                : Files.createTempFile(tmpDir.toPath(), prefix, suffix, OWNER_ONLY)).toFile();
    }

    /**
     * Builds encapsulated waveform fragments and their Basic Offset Table without copying spool contents.
     *
     * @param file    completed spool containing the encoded item payloads
     * @param lengths unpadded lengths of the encoded payloads
     * @return fragments referencing the spool and a leading Basic Offset Table
     * @throws IllegalStateException if an item offset exceeds the table's unsigned 32-bit range
     */
    private static Fragments fragmentsOf(File file, List<Long> lengths) {
        String uri = file.toURI().toString();
        Fragments fragments = new Fragments(VR.OB, false, lengths.size() + 1);
        ByteBuffer table = ByteBuffer.allocate(4 * lengths.size()).order(ByteOrder.LITTLE_ENDIAN);
        long fileOffset = 0;
        long itemOffset = 0;
        for (long length : lengths) {
            if (itemOffset > 0xFFFFFFFFL)
                throw new IllegalStateException("Waveform stream beyond the 32-bit Basic Offset Table");
            table.putInt((int) itemOffset);
            fragments.add(new BulkData(uri, fileOffset, length, false));
            fileOffset += length;
            itemOffset += 8 + ((length + 1) & ~1L);
        }
        fragments.add(0, table.array());
        return fragments;
    }

    /**
     * Converts a sample window into signed little-endian bytes, releasing only a temporary conversion matrix.
     *
     * @param chunk  source sample window owned by the caller
     * @param cvType signed eight-bit, sixteen-bit or thirty-two-bit destination type
     * @return serialized native sample bytes
     * @throws IllegalArgumentException if the sample depth is unsupported
     */
    private static byte[] toLittleEndian(Mat chunk, int cvType) {
        Mat converted = chunk;
        if (chunk.type() != cvType) {
            converted = new Mat();
            chunk.convertTo(converted, cvType);
        }
        try {
            int count = (int) converted.total();
            switch (CvType.depth(cvType)) {
                case CvType.CV_8S: {
                    byte[] bytes = new byte[count];
                    converted.get(0, 0, bytes);
                    return bytes;
                }

                case CvType.CV_16S: {
                    short[] values = new short[count];
                    converted.get(0, 0, values);
                    ByteBuffer buf = ByteBuffer.allocate(2 * count).order(ByteOrder.LITTLE_ENDIAN);
                    buf.asShortBuffer().put(values);
                    return buf.array();
                }

                case CvType.CV_32S: {
                    int[] values = new int[count];
                    converted.get(0, 0, values);
                    ByteBuffer buf = ByteBuffer.allocate(4 * count).order(ByteOrder.LITTLE_ENDIAN);
                    buf.asIntBuffer().put(values);
                    return buf.array();
                }

                default:
                    throw new IllegalArgumentException("Unsupported sample type " + cvType);
            }
        } finally {
            if (converted != chunk)
                converted.release();
        }
    }

    /**
     * Returns the DICOM value backed by this spool.
     *
     * @return bulk data or encapsulated fragments valid until close
     */
    public Object getValue() {
        return value;
    }

    /**
     * Returns the value representation used for Waveform Data.
     *
     * @return waveform value representation
     */
    public VR getVR() {
        return vr;
    }

    /**
     * Returns the number of data items, excluding the Basic Offset Table.
     *
     * @return encoded data item count
     */
    public int getItems() {
        return items;
    }

    /**
     * Returns the number of sample rows represented by the value.
     *
     * @return samples per channel
     */
    public long getSamples() {
        return samples;
    }

    /**
     * Returns the owned spool file without transferring its ownership.
     *
     * @return spool file to retain until the DICOM value has been written
     */
    public File getFile() {
        return file;
    }

    /**
     * Installs this value as Waveform Data in the given multiplex group.
     *
     * @param item destination multiplex group; the spool must remain open until the dataset is written
     */
    public void setTo(Attributes item) {
        item.setValue(Tag.WaveformData, vr, value);
    }

    /**
     * Deletes the owned spool file, retaining the existing best-effort cleanup behavior.
     */
    @Override
    public void close() {
        file.delete();
    }

    /**
     * Closes all completed waveform values without interrupting cleanup when an individual close operation fails.
     *
     * @param encoded values whose spools are no longer needed
     */
    static void closeAll(List<EncodedWaveform> encoded) {
        for (EncodedWaveform value : encoded)
            IoKit.closeQuietly(value);
    }

}
