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

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.Structure.FieldOrder;
import com.sun.jna.platform.unix.Resource;

import org.miaixz.bus.core.lang.Normal;

/**
 * C library for OpenBSD. This class should be considered non-API as it may be removed if/when its code is incorporated
 * into the JNA project.
 *
 * @author Kimi Liu
 */
public interface OpenBsdLibc extends CLibrary {

    /**
     * Singleton instance of the OpenBsdLibc library.
     */
    OpenBsdLibc INSTANCE = Native.load(null, OpenBsdLibc.class);

    /**
     * High kernel: proc, limits
     */
    int CTL_KERN = 1;

    /**
     * Virtual memory sysctls.
     */
    int CTL_VM = Normal._2;

    /**
     * Generic CPU/IO
     */
    int CTL_HW = 6;

    /**
     * Machine dependent
     */
    int CTL_MACHDEP = 7;

    /**
     * VFS sysctls
     */
    int CTL_VFS = 10;

    /**
     * String: system version
     */
    int KERN_OSTYPE = 1;

    /**
     * String: system release
     */
    int KERN_OSRELEASE = 2;

    /**
     * Int: system revision
     */
    int KERN_OSREV = 3;

    /**
     * String: compile time info
     */
    int KERN_VERSION = 4;

    /**
     * Int: max vnodes
     */
    int KERN_MAXVNODES = 5;

    /**
     * Int: max processes
     */
    int KERN_MAXPROC = 6;

    /**
     * Int: max arguments to exec
     */
    int KERN_ARGMAX = 8;

    /**
     * Array: cp_time
     */
    int KERN_CPTIME = 40;

    /**
     * Array: cp_time2
     */
    int KERN_CPTIME2 = 71;

    /**
     * CPU statistics, including scheduler flags.
     */
    int KERN_CPUSTATS = Normal._85;

    /**
     * Struct uvmexp
     */
    int VM_UVMEXP = 4;

    /**
     * String: machine class
     */
    int HW_MACHINE = 1;

    /**
     * String: specific machine model
     */
    int HW_MODEL = 2;

    /**
     * Int: software page size
     */
    int HW_PAGESIZE = 7;

    /**
     * Get CPU frequency
     */
    int HW_CPUSPEED = 12;

    /**
     * CPU found (includes offline)
     */
    int HW_NCPUFOUND = 21;

    /**
     * Enable SMT/HT/CMT
     */
    int HW_SMT = 24;

    /**
     * Number of cpus being used
     */
    int HW_NCPUONLINE = 25;

    /**
     * Generic filesystem information
     */
    int VFS_GENERIC = 0;

    /**
     * Struct: buffer cache statistics given as next argument
     */
    int VFS_BCACHESTAT = 3;

    /*
     * CPU state indices
     */
    /**
     * Number of CPU states.
     */
    int CPUSTATES = 5;

    /**
     * CPU user state index.
     */
    int CP_USER = 0;

    /**
     * CPU nice state index.
     */
    int CP_NICE = 1;

    /**
     * CPU system state index.
     */
    int CP_SYS = 2;

    /**
     * CPU interrupt state index (4 on 6.4 and later).
     */
    int CP_INTR = 3;

    /**
     * CPU idle state index (5 on 6.4 and later).
     */
    int CP_IDLE = 4;

    /**
     * Size of a 64-bit unsigned integer.
     */
    int UINT64_SIZE = Native.getNativeSize(long.class);

    /**
     * Size of an integer.
     */
    int INT_SIZE = Native.getNativeSize(int.class);

    /**
     * Returns the thread ID of the calling thread. This is used in the implementation of the thread library (-lpthread)
     * and can appear in the output of commands such as {@code ps} and {@code kdump}.
     *
     * @return the thread ID of the calling thread.
     */
    int getthrid();

    /**
     * Gets a process resource limit.
     *
     * @param resource the resource identifier
     * @param rlimit   the structure receiving the soft and hard limits
     * @return {@code 0} on success or {@code -1} on failure
     */
    int getrlimit(int resource, Resource.Rlimit rlimit);

    /**
     * JNA wrapper for the bcachestats structure.
     * <p>
     * This class maps to the native OpenBSD buffer cache statistics structure.
     * </p>
     *
     * @author Kimi Liu
     */
    @FieldOrder({ "numbufs", "numbufpages", "numdirtypages", "numcleanpages", "pendingwrites", "pendingreads",
            "numwrites", "numreads", "cachehits", "busymapped", "dmapages", "highpages", "delwribufs", "kvaslots",
            "kvaslots_avail", "highflips", "highflops", "dmaflips" })
    class Bcachestats extends Structure {

        /**
         * Number of buffers allocated.
         */
        public long numbufs;

        /**
         * Number of pages in buffer cache.
         */
        public long numbufpages;

        /**
         * Number of dirty free pages.
         */
        public long numdirtypages;

        /**
         * Number of clean free pages.
         */
        public long numcleanpages;

        /**
         * Number of pending writes.
         */
        public long pendingwrites;

        /**
         * Number of pending reads.
         */
        public long pendingreads;

        /**
         * Total writes started.
         */
        public long numwrites;

        /**
         * Total reads started.
         */
        public long numreads;

        /**
         * Total reads found in cache.
         */
        public long cachehits;

        /**
         * Number of busy and mapped buffers.
         */
        public long busymapped;

        /**
         * Dma reachable pages in buffer cache.
         */
        public long dmapages;

        /**
         * Pages above dma region.
         */
        public long highpages;

        /**
         * Delayed write buffers.
         */
        public long delwribufs;

        /**
         * Kva slots total.
         */
        public long kvaslots;

        /**
         * Available kva slots.
         */
        public long kvaslots_avail;

        /**
         * Total flips to above DMA.
         */
        public long highflips;

        /**
         * Total failed flips to above DMA.
         */
        public long highflops;

        /**
         * Total flips from high to DMA.
         */
        public long dmaflips;

        /**
         * Creates a new Bcachestats instance.
         *
         * @param p the p
         */
        public Bcachestats(Pointer p) {
            super(p);
            read();
        }

    }

    /**
     * JNA wrapper for the timeval structure.
     * <p>
     * This class maps to the native OpenBSD timeval structure: {@code struct timeval { time_t tv_sec; suseconds_t
     * tv_usec; }; }
     * </p>
     *
     * @author Kimi Liu
     */
    @FieldOrder({ "tv_sec", "tv_usec" })
    class Timeval extends Structure {

        /**
         * Seconds.
         */
        public long tv_sec;

        /**
         * Microseconds.
         */
        public long tv_usec;

        /**
         * Creates a new Timeval instance.
         */
        public Timeval() {
            // No initialization required.
        }

    }

}
