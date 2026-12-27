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
package org.miaixz.bus.image.galaxy.dict;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.zip.GZIPInputStream;

import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.xyz.ResourceKit;
import org.miaixz.bus.core.xyz.UrlKit;
import org.miaixz.bus.crypto.Holder;
import org.miaixz.bus.image.galaxy.data.ElementDictionary;

/**
 * Loads built-in private dictionaries from one bounded, versioned classpath resource on JVM and Native Image.
 * <p>
 * Initialization performs no I/O until a lookup is requested. Resource URLs are resolved by {@link ResourceKit}
 * relative to this class and opened as streams through {@link UrlKit}, without conversion to filesystem paths. Only
 * creator keys present in the resource enter the finite instance cache, including explicit compatibility aliases. No
 * generated vendor classes are loaded. Creator strings are matched exactly without case or whitespace normalization.
 *
 * @author Kimi Liu
 */
public final class PrivateDictionaryLoader {

    /**
     * Resource path resolved through this module's own class.
     */
    private static final String DICT_DATA = "/org/miaixz/bus/image/galaxy/dict/dict-data.bin";
    /**
     * Maximum accepted compressed and uncompressed resource size.
     */
    private static final int MAX_BYTES = 16 << 20;
    /**
     * Lock guarding the first complete resource-index publication.
     */
    private static final Object LOCK = new Object();
    /**
     * Finite cache populated only for creators present in the resource.
     */
    private static final ConcurrentMap<String, ElementDictionary> DICTIONARIES = new ConcurrentHashMap<>();
    /**
     * Integrity-checked creator blocks; lookup arrays are validated on first use.
     */
    private static volatile Map<String, byte[]> blocks;

    /**
     * Private constructor for the private DICOM dictionary loader.
     */
    private PrivateDictionaryLoader() {
        // No initialization required.
    }

    /**
     * Returns a cached built-in dictionary, without performing external SPI discovery.
     *
     * @param creator exact creator identifier, including a supported compatibility alias
     * @return the built-in dictionary, or null when the creator is null, empty or unknown
     * @throws IllegalStateException if the packaged resource or selected dictionary block is invalid
     */
    public static ElementDictionary getElementDictionary(String creator) {
        if (creator == null || creator.isEmpty())
            return null;
        ElementDictionary cached = DICTIONARIES.get(creator);
        if (cached != null)
            return cached;
        byte[] block = blocks().get(creator);
        if (block == null)
            return null;
        return DICTIONARIES.computeIfAbsent(creator, key -> {
            try {
                return new PrivateElementDictionary(key, new PrivateDictionaryData(block));
            } catch (IOException failure) {
                throw new IllegalStateException("Invalid built-in private dictionary: " + key, failure);
            }
        });
    }

    /**
     * Lazily publishes the integrity-checked creator index; failed loads leave no partial state. Lookup arrays within
     * each creator block are validated when that dictionary is first requested.
     *
     * @return immutable creator blocks
     * @throws IllegalStateException if the resource cannot be loaded or validated
     */
    private static Map<String, byte[]> blocks() {
        Map<String, byte[]> current = blocks;
        if (current != null)
            return current;
        synchronized (LOCK) {
            current = blocks;
            if (current == null) {
                var resourceUrl = ResourceKit.getResourceUrl(DICT_DATA, PrivateDictionaryLoader.class);
                try (InputStream stream = resourceUrl == null ? null : UrlKit.getStream(resourceUrl)) {
                    if (stream == null)
                        throw new IOException("Missing resource: " + DICT_DATA);
                    current = readResource(stream);
                } catch (IOException | NoSuchAlgorithmException | InternalException failure) {
                    throw new IllegalStateException("Cannot load private dictionary resource: " + DICT_DATA, failure);
                }
                blocks = current;
            }
            return current;
        }
    }

    /**
     * Validates resource framing, checksum and creator-index structure without retaining open streams. Tag arrays and
     * reverse aliases inside individual blocks are decoded and validated on first dictionary lookup.
     *
     * @param stream resource input, closed by the caller
     * @return immutable creator blocks
     * @throws IOException              if framing, integrity, encoding or index validation fails
     * @throws NoSuchAlgorithmException if the JDK cannot provide SHA-256
     */
    static Map<String, byte[]> readResource(InputStream stream) throws IOException, NoSuchAlgorithmException {
        var input = new DataInputStream(stream);
        if (input.readInt() != 0x42444943 || input.readUnsignedShort() != 1 || input.readUnsignedShort() != 0)
            throw new IOException("Unsupported private dictionary resource format");
        int rawLength = input.readInt();
        int compressedLength = input.readInt();
        if (rawLength < 4 || rawLength > MAX_BYTES || compressedLength <= 0 || compressedLength > MAX_BYTES)
            throw new IOException("Invalid private dictionary resource length");
        byte[] expected = input.readNBytes(32);
        byte[] compressed = input.readNBytes(compressedLength);
        if (expected.length != 32 || compressed.length != compressedLength || input.read() != -1)
            throw new IOException("Truncated or trailing private dictionary resource bytes");
        byte[] payload;
        try (var gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            payload = gzip.readNBytes(rawLength + 1);
            if (payload.length != rawLength)
                throw new IOException("Private dictionary expanded length mismatch");
        }
        if (!MessageDigest.isEqual(expected, Holder.getMessageDigest("SHA-256").digest(payload)))
            throw new IOException("Private dictionary checksum mismatch");
        var indexed = new HashMap<String, byte[]>();
        try (var data = new DataInputStream(new ByteArrayInputStream(payload))) {
            int count = PrivateDictionaryData.readCount(data);
            if (count == 0 || count > 4096)
                throw new IOException("Invalid private creator count");
            for (int i = 0; i < count; i++) {
                String creator = PrivateDictionaryData.readString(data);
                int size = data.readInt();
                if (creator.isEmpty() || size < 12 || size > data.available())
                    throw new IOException("Invalid private creator block");
                if (indexed.putIfAbsent(creator, data.readNBytes(size)) != null)
                    throw new IOException("Duplicate private creator: " + creator);
            }
            if (data.read() != -1)
                throw new IOException("Trailing private dictionary payload");
        }
        return Map.copyOf(indexed);
    }

}
