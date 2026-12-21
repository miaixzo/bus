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
package org.miaixz.bus.health.unix.aix.driver;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Pair;
import org.miaixz.bus.core.lang.tuple.Triplet;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.unix.shared.driver.ProcAddressSpaceReader;
import org.miaixz.bus.health.unix.shared.jna.AixLibc;
import org.miaixz.bus.logger.Logger;

/**
 * Queries /proc/psinfo
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class PsInfo {

    /**
     * The LIBC constant.
     */
    private static final AixLibc LIBC = AixLibc.INSTANCE;

    /**
     * AIX has multiple page size units, but for purposes of "pages" in perfstat, the docs specify 4KB pages so we
     * hardcode this.
     */
    private static final long PAGE_SIZE = Normal._4096;

    /**
     * The maximum AIX exec argument area, in bytes, at the largest permitted ncargs setting.
     */
    private static final int MAX_ARG_BYTES = Normal._4096 * Normal._4096;

    /**
     * Creates a new PsInfo instance.
     */
    public PsInfo() {
        // No initialization required.
    }

    /**
     * Reads /proc/pid/psinfo and returns data in a structure.
     *
     * @param pid The process ID
     * @return A structure containing information for the requested process, or {@code null} if unavailable
     */
    public static AixLibc.AixPsInfo queryPsInfo(int pid) {
        String path = String.format(Locale.ROOT, "/proc/%d/psinfo", pid);
        ByteBuffer buff = Builder.readAllBytesAsBuffer(path);
        if (buff.remaining() == 0) {
            Logger.debug(false, "Health", "psinfo file empty or unreadable for pid {} ({})", pid, path);
            return null;
        }
        int size = buff.remaining();
        try {
            return new AixLibc.AixPsInfo(buff);
        } catch (RuntimeException e) {
            Logger.warn(false, "Health", e, "Failed to parse psinfo for pid {} (file size {} bytes)", pid, size);
            return null;
        }
    }

    /**
     * Reads /proc/pid/lwp/tid/lwpsinfo and returns data in a structure.
     *
     * @param pid The process ID
     * @param tid The thread ID (lwpid)
     * @return A structure containing information for the requested thread, or {@code null} if unavailable
     */
    public static AixLibc.AixLwpsInfo queryLwpsInfo(int pid, int tid) {
        String path = String.format(Locale.ROOT, "/proc/%d/lwp/%d/lwpsinfo", pid, tid);
        ByteBuffer buff = Builder.readAllBytesAsBuffer(path);
        if (buff.remaining() == 0) {
            Logger.debug(false, "Health", "lwpsinfo file empty or unreadable for pid {} tid {} ({})", pid, tid, path);
            return null;
        }
        try {
            return new AixLibc.AixLwpsInfo(buff);
        } catch (RuntimeException e) {
            Logger.debug(false, "Health", "Failed to parse lwpsinfo for pid {} tid {}: {}", pid, tid, e.toString());
            return null;
        }
    }

    /**
     * Reads the pr_argc, pr_argv, and pr_envp fields from /proc/pid/psinfo
     *
     * @param pid    The process ID
     * @param psinfo A populated {@link AixLibc.AixPsInfo} structure containing the offset pointers for these fields, or
     *               {@code null} if unavailable
     * @return A triplet containing the argc, argv, and envp values, or null if unable to read
     */
    public static Triplet<Integer, Long, Long> queryArgsEnvAddrs(int pid, AixLibc.AixPsInfo psinfo) {
        if (psinfo != null) {
            int argc = psinfo.pr_argc;
            if (argc >= Normal._0 && argc <= MAX_ARG_BYTES) {
                long argv = psinfo.pr_argv;
                long envp = psinfo.pr_envp;
                return Triplet.of(argc, argv, envp);
            }
            Logger.trace(false, "Health", "Failed argc sanity check: argc={}", argc);
            return null;
        }
        Logger.trace(false, "Health", "Failed to read psinfo file for pid: {} ", pid);
        return null;
    }

    /**
     * Read the argument and environment strings from process address space
     *
     * @param pid    the process id
     * @param psinfo A populated {@link AixLibc.AixPsInfo} structure containing the offset pointers for these fields, or
     *               {@code null} if unavailable
     * @return A pair containing a list of the arguments and a map of environment variables
     */
    public static Pair<List<String>, Map<String, String>> queryArgsEnv(int pid, AixLibc.AixPsInfo psinfo) {
        // Get the arg count and list of env vars
        Triplet<Integer, Long, Long> addrs = queryArgsEnvAddrs(pid, psinfo);
        if (addrs == null) {
            return Pair.of(List.of(), Map.of());
        }
        // We need to determine if the process is 32-bit or 64-bit data model.
        long increment;
        try {
            byte[] status = Files.readAllBytes(Paths.get("/proc/" + pid + "/status"));
            increment = status.length > Normal._17 && status[Normal._17] == Normal._1 ? Normal._8 : Normal._4;
        } catch (IOException e) {
            return Pair.of(List.of(), Map.of());
        }
        try (ProcAddressSpaceReader reader = ProcAddressSpaceReader.open(LIBC, pid, PAGE_SIZE, MAX_ARG_BYTES)) {
            if (reader != null) {
                // AIX stores an extra level of indirection for argv and envp.
                return reader.readArgsEnv(
                        addrs.getLeft(),
                        reader.readPointer(addrs.getMiddle(), increment),
                        reader.readPointer(addrs.getRight(), increment),
                        increment);
            }
        }
        return Pair.of(List.of(), Map.of());
    }

}
