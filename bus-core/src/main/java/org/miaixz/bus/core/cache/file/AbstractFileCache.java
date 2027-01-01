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
package org.miaixz.bus.core.cache.file;

import java.io.File;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.io.Serializable;

import org.miaixz.bus.core.cache.Cache;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.xyz.FileKit;

/**
 * An abstract file cache to mitigate performance issues caused by frequent file reads.
 *
 * @author Kimi Liu
 */
public abstract class AbstractFileCache implements Serializable {

    @Serial
    private static final long serialVersionUID = 2535365311838L;

    /**
     * The total cache capacity in bytes.
     */
    protected final int capacity;

    /**
     * The maximum size of a file that can be cached. Files larger than this will not be cached.
     */
    protected final int maxFileSize;

    /**
     * The default timeout for cache entries in milliseconds. A value of 0 means no timeout.
     */
    protected final long timeout;

    /**
     * The underlying cache implementation. Subclasses must hold this file cache's monitor when accessing it or changing
     * byte accounting, so compound eviction and insertion remain coordinated.
     */
    protected final Cache<File, byte[]> cache;

    /**
     * Byte count used by eviction callbacks, including an insertion in progress. Keeping the projected count here
     * preserves existing subclass fullness checks. Access is guarded by this file cache's monitor.
     */
    protected int usedSize;

    /**
     * Overflow portion of the projected count above Integer.MAX_VALUE, guarded by this file cache's monitor. It is
     * folded back into usedSize after pruning and is never serialized.
     */
    protected transient int pendingSize;

    /**
     * Constructs a new file cache.
     *
     * @param capacity    The cache capacity in bytes.
     * @param maxFileSize The maximum file size in bytes.
     * @param timeout     The default timeout in milliseconds (0 for no timeout).
     */
    public AbstractFileCache(final int capacity, final int maxFileSize, final long timeout) {
        this.capacity = capacity;
        this.maxFileSize = maxFileSize;
        this.timeout = timeout;
        this.cache = initCache();
    }

    /**
     * Returns the total cache capacity.
     *
     * @return The cache capacity in bytes.
     */
    public int capacity() {
        return capacity;
    }

    /**
     * Clears the entire cache and resets the used size. A filesystem read already in progress outside the monitor may
     * subsequently repopulate the cache; this method does not cancel in-flight reads.
     */
    public synchronized void clear() {
        cache.clear();
        usedSize = 0;
    }

    /**
     * Returns the number of files currently in the cache.
     *
     * @return The number of cached files.
     */
    public synchronized int getCachedFilesCount() {
        return cache.size();
    }

    /**
     * Gets cached content or reads the file outside the cache monitor. Concurrent misses are rechecked before insertion
     * so a file is only accounted for once. Files exceeding the byte capacity or file-size limit are returned without
     * caching.
     *
     * @param path The path to the file.
     * @return The byte content of the file.
     * @throws InternalException if an I/O error occurs.
     */
    public byte[] getFileBytes(final String path) throws InternalException {
        return getFileBytes(new File(path));
    }

    /**
     * Gets the byte content of a file from the cache or reads it from the filesystem.
     *
     * @param file The file to retrieve.
     * @return The byte content of the file.
     * @throws InternalException if an I/O error occurs.
     */
    public byte[] getFileBytes(final File file) throws InternalException {
        synchronized (this) {
            final byte[] cached = cache.get(file);
            if (cached != null) {
                return cached;
            }
        }
        return readAndCache(file);
    }

    /**
     * Reads a cache miss outside the monitor, then rechecks and commits it with projected byte accounting. Keeping
     * filesystem work and insertion bookkeeping off getFileBytes's hit path also permits hot-path inlining.
     *
     * @param file the file whose cached lookup missed
     * @return the loaded bytes, or bytes inserted by a concurrent reader
     * @throws InternalException if reading the file fails
     */
    private byte[] readAndCache(final File file) throws InternalException {
        final byte[] bytes = FileKit.readBytes(file);

        if (bytes.length > capacity || (maxFileSize != 0 && bytes.length > maxFileSize)) {
            return bytes;
        }

        synchronized (this) {
            final byte[] cached = cache.get(file);
            if (cached != null) {
                return cached;
            }
            final long projectedSize = (long) usedSize + bytes.length;
            usedSize = (int) Math.min(projectedSize, Integer.MAX_VALUE);
            pendingSize = (int) (projectedSize - usedSize);
            boolean inserted = false;
            try {
                cache.put(file, bytes);
                inserted = true;
            } finally {
                // Pruning callbacks have already deducted removed entries from the projected count.
                final long committedSize = (long) usedSize + pendingSize - (inserted ? 0 : bytes.length);
                pendingSize = 0;
                usedSize = Math.toIntExact(committedSize);
            }
            return bytes;
        }
    }

    /**
     * Returns the currently used cache size.
     *
     * @return The used size in bytes.
     */
    public synchronized int getUsedSize() {
        return usedSize;
    }

    /**
     * Returns the maximum allowed file size for caching.
     *
     * @return The maximum file size in bytes.
     */
    public int maxFileSize() {
        return maxFileSize;
    }

    /**
     * Returns the default timeout for cache entries.
     *
     * @return The timeout in milliseconds.
     */
    public long timeout() {
        return this.timeout;
    }

    /**
     * Initializes the underlying cache implementation. Must be implemented by subclasses.
     *
     * @return A {@link Cache} instance for storing file data.
     */
    protected abstract Cache<File, byte[]> initCache();

    /**
     * Serializes cached entries and byte accounting while insertions and removals are excluded.
     *
     * @param output the destination object stream
     * @throws IOException if an entry or cache implementation cannot be serialized
     */
    @Serial
    private synchronized void writeObject(final ObjectOutputStream output) throws IOException {
        output.defaultWriteObject();
    }

}
