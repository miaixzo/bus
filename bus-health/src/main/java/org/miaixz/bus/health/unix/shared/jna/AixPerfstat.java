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
package org.miaixz.bus.health.unix.shared.jna;

import java.util.Map;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.unix.aix.Perfstat;

import org.miaixz.bus.core.lang.Normal;

/**
 * Pointer-based bindings for bulk {@code libperfstat} queries. JNA supplies the record layouts through
 * {@link Perfstat}.
 *
 * @author Kimi Liu
 */
public interface AixPerfstat extends Library {

    /**
     * The native AIX performance statistics library.
     */
    AixPerfstat INSTANCE = load();

    /**
     * Loads the matching AIX archive member using the same flags as JNA's {@link Perfstat}.
     *
     * @return the AIX library binding
     */
    private static AixPerfstat load() {
        // RTLD_MEMBER | RTLD_GLOBAL | RTLD_LAZY
        Map<String, Object> options = Map.of(OPTION_OPEN_FLAGS, (Normal._1 << Normal._18) | Normal._65536 | Normal._4);
        try {
            return Native.load("/usr/lib/libperfstat.a(shr_64.o)", AixPerfstat.class, options);
        } catch (UnsatisfiedLinkError e) {
            return Native.load("/usr/lib/libperfstat.a(shr.o)", AixPerfstat.class, options);
        }
    }

    /**
     * Reads CPU records or counts them if both pointers are null and count is zero.
     *
     * @param name   the first record's native identifier
     * @param buffer the output buffer
     * @param size   the size of one record
     * @param count  the number of records that fit
     * @return the number of records, or -1 on error
     */
    int perfstat_cpu(Pointer name, Pointer buffer, int size, int count);

    /**
     * Reads process records or counts them if both pointers are null and count is zero.
     *
     * @param name   the first record's native identifier
     * @param buffer the output buffer
     * @param size   the size of one record
     * @param count  the number of records that fit
     * @return the number of records, or -1 on error
     */
    int perfstat_process(Pointer name, Pointer buffer, int size, int count);

    /**
     * Reads disk records or counts them if both pointers are null and count is zero.
     *
     * @param name   the first record's native identifier
     * @param buffer the output buffer
     * @param size   the size of one record
     * @param count  the number of records that fit
     * @return the number of records, or -1 on error
     */
    int perfstat_disk(Pointer name, Pointer buffer, int size, int count);

    /**
     * Reads network interface records or counts them if both pointers are null and count is zero.
     *
     * @param name   the first record's native identifier
     * @param buffer the output buffer
     * @param size   the size of one record
     * @param count  the number of records that fit
     * @return the number of records, or -1 on error
     */
    int perfstat_netinterface(Pointer name, Pointer buffer, int size, int count);

    /**
     * Reads protocol records or counts them if both pointers are null and count is zero.
     *
     * @param name   the first record's native identifier
     * @param buffer the output buffer
     * @param size   the size of one record
     * @param count  the number of records that fit
     * @return the number of records, or -1 on error
     */
    int perfstat_protocol(Pointer name, Pointer buffer, int size, int count);

}
