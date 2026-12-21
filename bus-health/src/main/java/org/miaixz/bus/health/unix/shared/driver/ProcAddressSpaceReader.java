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
package org.miaixz.bus.health.unix.shared.driver;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.sun.jna.Memory;
import com.sun.jna.NativeLong;
import com.sun.jna.platform.unix.LibCAPI.size_t;
import com.sun.jna.platform.unix.LibCAPI.ssize_t;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.NotThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.health.unix.shared.jna.CLibrary;
import org.miaixz.bus.logger.Logger;

/**
 * Reads pointer-sized values and null-terminated strings from a process address space.
 * <p>
 * Each instance owns one file descriptor and one reusable page buffer, so callers must confine an instance to one
 * thread and close it when finished.
 *
 * @author Kimi Liu
 */
@NotThreadSafe
public class ProcAddressSpaceReader implements AutoCloseable {

    /**
     * The libc binding used for address-space reads.
     */
    private final CLibrary libc;

    /**
     * The open address-space file descriptor.
     */
    private final int fd;

    /**
     * The memory page size in bytes.
     */
    private final long pageSize;

    /**
     * The reusable page buffer.
     */
    private final Memory buffer;

    /**
     * The reusable page buffer size.
     */
    private final size_t bufSize;

    /**
     * The start address currently represented by the buffer.
     */
    private long bufStart;

    /**
     * The bytes filled by the most recent native read.
     */
    private long validBytes;

    /**
     * The maximum number of argument and environment string bytes still to decode.
     */
    private int stringBudget;

    /**
     * Creates a new address-space reader.
     *
     * @param libc     the C library binding
     * @param fd       the open address-space file descriptor
     * @param pageSize the memory page size in bytes
     */
    public ProcAddressSpaceReader(CLibrary libc, int fd, long pageSize) {
        this(libc, fd, pageSize, (int) Normal.MEBI * Normal._16);
    }

    /**
     * Creates a reader with a platform-specific string budget.
     *
     * @param libc     the C library binding
     * @param fd       the open address-space file descriptor
     * @param pageSize the memory page size in bytes
     * @param argBytes the largest permitted argument area
     */
    private ProcAddressSpaceReader(CLibrary libc, int fd, long pageSize, int argBytes) {
        this.libc = libc;
        this.fd = fd;
        this.pageSize = pageSize;
        this.buffer = new Memory(pageSize * Normal._2);
        this.bufSize = new size_t(this.buffer.size());
        this.stringBudget = argBytes;
    }

    /**
     * Opens the process address space for reading.
     *
     * @param libc     the C library binding
     * @param pid      the process id
     * @param pageSize the memory page size in bytes
     * @return a reader, or {@code null} if the address space cannot be opened
     */
    public static ProcAddressSpaceReader open(CLibrary libc, int pid, long pageSize) {
        return open(libc, pid, pageSize, (int) Normal.MEBI * Normal._16);
    }

    /**
     * Opens the process address space with a bound on the amount of decoded string data.
     *
     * @param libc     the C library binding
     * @param pid      the process ID
     * @param pageSize the memory page size
     * @param argBytes the maximum size of the argument area
     * @return the reader, or {@code null} if the address space cannot be opened
     */
    public static ProcAddressSpaceReader open(CLibrary libc, int pid, long pageSize, int argBytes) {
        String procas = "/proc/" + pid + "/as";
        int fd = libc.open(procas, 0);
        if (fd < 0) {
            Logger.trace(false, "Health", "No permission to read file: {} ", procas);
            return null;
        }
        try {
            return new ProcAddressSpaceReader(libc, fd, pageSize, argBytes);
        } catch (RuntimeException | Error e) {
            libc.close(fd);
            throw e;
        }
    }

    /**
     * Decodes a pointer-sized value from a buffer.
     *
     * @param buffer    the buffer to read from
     * @param offset    the offset within the buffer
     * @param increment the pointer size in bytes
     * @return the decoded pointer value
     */
    private static long decodePointer(Memory buffer, long offset, long increment) {
        return increment == Normal._8 ? buffer.getLong(offset) : Integer.toUnsignedLong(buffer.getInt(offset));
    }

    /**
     * Reads a pointer-sized value at the requested address.
     *
     * @param addr      the address to read
     * @param increment the pointer size in bytes
     * @return the pointer value, or {@code 0} if the page cannot be read
     */
    public long readPointer(long addr, long increment) {
        if (!ensureBuffered(addr, increment == Normal._8 ? Normal._8 : Normal._4)) {
            return 0L;
        }
        return decodePointer(this.buffer, addr - this.bufStart, increment);
    }

    /**
     * Reads a null-terminated string at the requested address.
     *
     * @param addr the address to read
     * @return the string, or an empty string if the page cannot be read
     */
    public String readString(long addr) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        long next = addr;
        while (stringBudget > Normal._0 && ensureBuffered(next, Normal._1)) {
            long start = next - bufStart;
            long end = Math.min(validBytes, start + stringBudget);
            long offset = start;
            while (offset < end) {
                byte value = buffer.getByte(offset);
                if (value == Normal._0) {
                    break;
                }
                bytes.write(value);
                offset++;
            }
            stringBudget -= (int) (offset - start);
            if (offset < end) {
                stringBudget--;
                break;
            }
            next = bufStart + offset;
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }

    /**
     * Reads argument and environment strings from their respective pointer arrays.
     *
     * @param argc      the argument count
     * @param argv      the argument pointer table
     * @param envp      the environment pointer table
     * @param increment the target process pointer size
     * @return the argument list and environment map
     */
    public Pair<List<String>, Map<String, String>> readArgsEnv(int argc, long argv, long envp, long increment) {
        List<String> args = readStrings(argv, argc, increment);
        Map<String, String> env = new LinkedHashMap<>();
        for (String entry : readStrings(envp, stringBudget, increment)) {
            int equal = entry.indexOf(Symbol.C_EQUAL);
            if (equal > Normal._0) {
                env.put(entry.substring(Normal._0, equal), entry.substring(equal + Normal._1));
            }
        }
        return Pair.of(args, env);
    }

    /**
     * Reads pointers in batches so strings can span pages without allocating a full pointer table.
     *
     * @param table     the start of the pointer table
     * @param limit     the largest number of pointers to read
     * @param increment the target process pointer size
     * @return the nonempty strings before the first null pointer
     */
    private List<String> readStrings(long table, int limit, long increment) {
        List<String> strings = new ArrayList<>();
        if (table == Normal._0 || limit <= Normal._0) {
            return strings;
        }
        long[] pointers = new long[Math.min(limit, Normal._256)];
        for (int from = Normal._0; from < limit && stringBudget > Normal._0;) {
            int count = Math.min(pointers.length, limit - from);
            int read = Normal._0;
            while (read < count) {
                long pointer = readPointer(table + (from + read) * increment, increment);
                if (pointer == Normal._0) {
                    break;
                }
                pointers[read++] = pointer;
            }
            for (int i = Normal._0; i < read && stringBudget > Normal._0; i++) {
                String value = readString(pointers[i]);
                if (!value.isEmpty()) {
                    strings.add(value);
                }
            }
            if (read < count) {
                break;
            }
            from += count;
        }
        return strings;
    }

    /**
     * Ensures that the requested bytes were filled by a native read.
     *
     * @param addr   the first address to access
     * @param needed the number of bytes needed
     * @return whether the bytes are available
     */
    private boolean ensureBuffered(long addr, int needed) {
        long offset = addr - bufStart;
        if (addr >= bufStart && offset >= Normal._0 && offset <= validBytes - needed) {
            return true;
        }
        this.validBytes = Normal._0;
        long newStart = Math.floorDiv(addr, this.pageSize) * this.pageSize;
        ssize_t result = this.libc.pread(this.fd, this.buffer, this.bufSize, new NativeLong(newStart));
        if (result.longValue() < addr - newStart + needed) {
            Logger.debug(false, "Health", "Failed to read page from address space: {} bytes read", result.longValue());
            return false;
        }
        this.bufStart = newStart;
        this.validBytes = Math.min(result.longValue(), buffer.size());
        return true;
    }

    /**
     * Closes the address-space file descriptor and releases the page buffer.
     */
    @Override
    public void close() {
        this.libc.close(this.fd);
        this.buffer.close();
    }

}
