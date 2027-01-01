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
package org.miaixz.bus.health.builtin.jna;

import com.sun.jna.platform.linux.LibC.Sysinfo;
import com.sun.jna.platform.mac.SystemB.*;
import com.sun.jna.platform.win32.IPHlpAPI.MIB_IFROW;
import com.sun.jna.platform.win32.IPHlpAPI.MIB_IF_ROW2;
import com.sun.jna.platform.win32.IPHlpAPI.MIB_TCPSTATS;
import com.sun.jna.platform.win32.IPHlpAPI.MIB_UDPSTATS;
import com.sun.jna.platform.win32.Pdh.PDH_RAW_COUNTER;
import com.sun.jna.platform.win32.Psapi.PERFORMANCE_INFORMATION;
import com.sun.jna.platform.win32.SetupApi.SP_DEVICE_INTERFACE_DATA;
import com.sun.jna.platform.win32.SetupApi.SP_DEVINFO_DATA;
import com.sun.jna.platform.win32.WinBase.SYSTEM_INFO;

import org.miaixz.bus.health.Builder;

/**
 * Wrapper classes for JNA clases which extend {@link com.sun.jna.Structure} intended for use in try-with-resources
 * blocks.
 *
 * @author Kimi Liu
 */
public interface Struct {

    /**
     * Wraps the JNA structure for Linux system information with explicit native-buffer cleanup.
     */
    class CloseableSysinfo extends Sysinfo implements AutoCloseable {

        /**
         * Creates a new CloseableSysinfo instance.
         */
        public CloseableSysinfo() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /*
     * macOS
     */

    /**
     * Wraps the JNA structure for macOS host CPU tick counters with explicit native-buffer cleanup.
     */
    class CloseableHostCpuLoadInfo extends HostCpuLoadInfo implements AutoCloseable {

        /**
         * Creates a new CloseableHostCpuLoadInfo instance.
         */
        public CloseableHostCpuLoadInfo() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for macOS process task information with explicit native-buffer cleanup.
     */
    class CloseableProcTaskInfo extends ProcTaskInfo implements AutoCloseable {

        /**
         * Creates a new CloseableProcTaskInfo instance.
         */
        public CloseableProcTaskInfo() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for macOS process and task information with explicit native-buffer cleanup.
     */
    class CloseableProcTaskAllInfo extends ProcTaskAllInfo implements AutoCloseable {

        /**
         * Creates a new CloseableProcTaskAllInfo instance.
         */
        public CloseableProcTaskAllInfo() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for version 2 macOS process resource usage with explicit native-buffer cleanup.
     */
    class CloseableRUsageInfoV2 extends RUsageInfoV2 implements AutoCloseable {

        /**
         * Creates a new CloseableRUsageInfoV2 instance.
         */
        public CloseableRUsageInfoV2() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for a native seconds-and-microseconds timestamp with explicit native-buffer cleanup.
     */
    class CloseableTimeval extends Timeval implements AutoCloseable {

        /**
         * Creates a new CloseableTimeval instance.
         */
        public CloseableTimeval() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for macOS virtual-memory counters with explicit native-buffer cleanup.
     */
    class CloseableVMStatistics extends VMStatistics implements AutoCloseable {

        /**
         * Creates a new CloseableVMStatistics instance.
         */
        public CloseableVMStatistics() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for macOS process vnode path information with explicit native-buffer cleanup.
     */
    class CloseableVnodePathInfo extends VnodePathInfo implements AutoCloseable {

        /**
         * Creates a new CloseableVnodePathInfo instance.
         */
        public CloseableVnodePathInfo() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for macOS swap usage with explicit native-buffer cleanup.
     */
    class CloseableXswUsage extends XswUsage implements AutoCloseable {

        /**
         * Creates a new CloseableXswUsage instance.
         */
        public CloseableXswUsage() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /*
     * Windows
     */

    /**
     * Wraps the JNA structure for legacy Windows network interface counters with explicit native-buffer cleanup.
     */
    class CloseableMibIfRow extends MIB_IFROW implements AutoCloseable {

        /**
         * Creates a new CloseableMibIfRow instance.
         */
        public CloseableMibIfRow() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps Windows network interface information and counters in a closeable JNA structure.
     */
    class CloseableMibIfRow2 extends MIB_IF_ROW2 implements AutoCloseable {

        /**
         * Creates a new CloseableMibIfRow2 instance.
         */
        public CloseableMibIfRow2() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for Windows TCP counters with explicit native-buffer cleanup.
     */
    class CloseableMibTcpStats extends MIB_TCPSTATS implements AutoCloseable {

        /**
         * Creates a new CloseableMibTcpStats instance.
         */
        public CloseableMibTcpStats() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for Windows UDP counters with explicit native-buffer cleanup.
     */
    class CloseableMibUdpStats extends MIB_UDPSTATS implements AutoCloseable {

        /**
         * Creates a new CloseableMibUdpStats instance.
         */
        public CloseableMibUdpStats() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for a Windows PDH raw counter sample with explicit native-buffer cleanup.
     */
    class CloseablePdhRawCounter extends PDH_RAW_COUNTER implements AutoCloseable {

        /**
         * Creates a new CloseablePdhRawCounter instance.
         */
        public CloseablePdhRawCounter() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for Windows memory and performance information with explicit native-buffer cleanup.
     */
    class CloseablePerformanceInformation extends PERFORMANCE_INFORMATION implements AutoCloseable {

        /**
         * Creates a new CloseablePerformanceInformation instance.
         */
        public CloseablePerformanceInformation() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for Windows SetupAPI device interface information with explicit native-buffer cleanup.
     */
    class CloseableSpDeviceInterfaceData extends SP_DEVICE_INTERFACE_DATA implements AutoCloseable {

        /**
         * Creates a new CloseableSpDeviceInterfaceData instance.
         */
        public CloseableSpDeviceInterfaceData() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for Windows SetupAPI device instance information with explicit native-buffer cleanup.
     */
    class CloseableSpDevinfoData extends SP_DEVINFO_DATA implements AutoCloseable {

        /**
         * Creates a new CloseableSpDevinfoData instance.
         */
        public CloseableSpDevinfoData() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

    /**
     * Wraps the JNA structure for Windows processor and address-space information with explicit native-buffer cleanup.
     */
    class CloseableSystemInfo extends SYSTEM_INFO implements AutoCloseable {

        /**
         * Creates a new CloseableSystemInfo instance.
         */
        public CloseableSystemInfo() {
            // No initialization required.
        }

        /**
         * Closes this resource.
         */
        @Override
        public void close() {
            Builder.freeMemory(getPointer());
        }

    }

}
