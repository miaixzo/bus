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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.miaixz.bus.core.xyz.StreamKit;
import org.miaixz.bus.image.Tag;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.BulkData;
import org.miaixz.bus.image.galaxy.data.Fragments;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.nimble.opencv.OpenCVNativeLoader;
import org.miaixz.bus.opencv.waveform.NativeWaveformReader;
import org.miaixz.bus.opencv.waveform.WaveformReader;

/**
 * Opens native or T.261 waveform readers for DICOM bulk data.
 *
 * @author Kimi Liu
 */
public final class WaveformReaders {

    static {
        OpenCVNativeLoader.loader();
    }

    /**
     * Prevents construction of the waveform reader factory.
     */
    private WaveformReaders() {
        // No initialization required.
    }

    /**
     * Opens a waveform item as a file-backed or memory-backed windowed reader using its transfer syntax.
     *
     * @param item  DICOM Waveform Sequence item for one multiplex group
     * @param tsuid source or destination DICOM transfer syntax UID
     * @return reader owned by the caller and requiring close after use
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    public static WaveformReader open(Attributes item, String tsuid) throws IOException {
        return open(item, WaveformDescriptor.of(item), tsuid);
    }

    /**
     * Opens a waveform item as a file-backed or memory-backed windowed reader using its transfer syntax.
     *
     * @param item  DICOM Waveform Sequence item for one multiplex group
     * @param desc  validated metadata describing the multiplex group
     * @param tsuid source or destination DICOM transfer syntax UID
     * @return reader owned by the caller and requiring close after use
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    public static WaveformReader open(Attributes item, WaveformDescriptor desc, String tsuid) throws IOException {
        VR.Holder vr = new VR.Holder();
        Object value = item.getValue(Tag.WaveformData, vr);
        if (value == null)
            throw new IOException("No Waveform Data in the Waveform Sequence Item");
        if (T261TransferSyntax.isT261(tsuid))
            return openT261(value, desc);
        return openNative(value, desc, item.bigEndian());
    }

    /**
     * Opens encapsulated T.261 payloads from file regions where possible, otherwise from memory.
     *
     * @param value waveform bytes, bulk data or encapsulated fragments
     * @param desc  validated metadata describing the multiplex group
     * @return T.261 reader owned by the caller
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    private static WaveformReader openT261(Object value, WaveformDescriptor desc) throws IOException {
        if (value instanceof Fragments) {
            Fragments fragments = (Fragments) value;
            List<BulkData> items = bulkItems(fragments);
            if (items != null) {
                long[] positions = new long[items.size()];
                long[] lengths = new long[items.size()];
                for (int i = 0; i < items.size(); i++) {
                    positions[i] = items.get(i).offset();
                    lengths[i] = items.get(i).longLength();
                }
                return T261WaveformReader.ofFile(pathOf(items.get(0)), positions, lengths, desc.getSamplingFrequency());
            }
            return T261WaveformReader.ofMemory(concatenate(fragments), desc.getSamplingFrequency());
        }
        if (value instanceof BulkData)
            return T261WaveformReader.ofMemory(readAll((BulkData) value), desc.getSamplingFrequency());
        if (value instanceof byte[])
            return T261WaveformReader.ofMemory((byte[]) value, desc.getSamplingFrequency());
        throw new IOException("Unsupported Waveform Data value: " + value.getClass().getName());
    }

    /**
     * Opens native waveform samples using their declared byte order and logical sample length.
     *
     * @param value            waveform bytes, bulk data or encapsulated fragments
     * @param desc             validated metadata describing the multiplex group
     * @param datasetBigEndian whether in-memory native samples use big-endian byte order
     * @return native reader owned by the caller
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    private static WaveformReader openNative(Object value, WaveformDescriptor desc, boolean datasetBigEndian)
            throws IOException {
        if (value instanceof BulkData) {
            BulkData bulk = (BulkData) value;
            return NativeWaveformReader.ofFile(
                    pathOf(bulk),
                    bulk.offset(),
                    Math.min(bulk.longLength(), desc.getNativeLength()),
                    desc.getChannels(),
                    desc.getInterpretation(),
                    bulk.bigEndian(),
                    desc.getSamplingFrequency());
        }
        if (value instanceof byte[]) {
            byte[] bytes = (byte[]) value;
            return NativeWaveformReader.ofMemory(
                    ByteBuffer.wrap(bytes, 0, (int) Math.min(bytes.length, desc.getNativeLength())),
                    desc.getChannels(),
                    desc.getInterpretation(),
                    datasetBigEndian,
                    desc.getSamplingFrequency());
        }
        if (value instanceof Fragments)
            throw new IOException("Encapsulated Waveform Data in a native transfer syntax");
        throw new IOException("Unsupported Waveform Data value: " + value.getClass().getName());
    }

    /**
     * Extracts file-backed data items while skipping the leading Basic Offset Table.
     *
     * @param fragments encapsulated waveform fragments with the Basic Offset Table at index zero
     * @return bulk data items, or null for empty or mixed in-memory fragments
     */
    private static List<BulkData> bulkItems(Fragments fragments) {
        List<BulkData> items = new ArrayList<BulkData>(fragments.size());
        for (int i = 1; i < fragments.size(); i++) {
            Object fragment = fragments.get(i);
            if (fragment instanceof BulkData)
                items.add((BulkData) fragment);
            else
                return null;
        }
        return items.isEmpty() ? null : items;
    }

    /**
     * Concatenates encoded data items without including the Basic Offset Table.
     *
     * @param fragments encapsulated waveform fragments with the Basic Offset Table at index zero
     * @return contiguous encoded item bytes
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    private static byte[] concatenate(Fragments fragments) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 1; i < fragments.size(); i++) {
            Object fragment = fragments.get(i);
            if (fragment instanceof byte[])
                out.write((byte[]) fragment);
            else if (fragment instanceof BulkData)
                out.write(readAll((BulkData) fragment));
        }
        return out.toByteArray();
    }

    /**
     * Reads the full referenced bulk payload and closes the input stream.
     *
     * @param bulk bulk data reference to the local waveform payload
     * @return referenced waveform payload bytes
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    private static byte[] readAll(BulkData bulk) throws IOException {
        byte[] bytes = new byte[bulk.length()];
        InputStream in = bulk.openStream();
        try {
            StreamKit.readFully(in, bytes, 0, bytes.length);
        } finally {
            in.close();
        }
        return bytes;
    }

    /**
     * Resolves a bulk data URI to a local file path without fragment offset parameters.
     *
     * @param bulk bulk data reference to the local waveform payload
     * @return local path containing the referenced waveform bytes
     * @throws IOException if DICOM data or waveform payloads cannot be opened, read, encoded or written
     */
    static Path pathOf(BulkData bulk) throws IOException {
        try {
            return Paths.get(URI.create(bulk.uriWithoutOffsetAndLength()));
        } catch (IllegalArgumentException e) {
            throw new IOException("Bulk data is not a local file: " + bulk.getURI(), e);
        }
    }

}
