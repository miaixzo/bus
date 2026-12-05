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
package org.miaixz.bus.health.windows.software;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.COM.WbemcliUtil.WmiResult;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Psapi;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinNT;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.jna.ByRef;
import org.miaixz.bus.health.builtin.jna.Struct;
import org.miaixz.bus.health.builtin.software.OSFileStore;
import org.miaixz.bus.health.builtin.software.common.AbstractFileSystem;
import org.miaixz.bus.health.windows.WmiKit;
import org.miaixz.bus.health.windows.driver.wmi.Win32LogicalDisk;
import org.miaixz.bus.health.windows.driver.wmi.Win32LogicalDisk.LogicalDiskProperty;
import org.miaixz.bus.logger.Logger;

/**
 * The Windows File System contains {@link OSFileStore}s which are a storage pool, device, partition, volume, concrete
 * file system or other implementation specific means of file storage. In Windows, these are represented by a drive
 * letter, e.g., "A:\" and "C:\"
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class WindowsFileSystem extends AbstractFileSystem {

    /**
     * The MAX_WINDOWS_HANDLES constant.
     */
    static final long MAX_WINDOWS_HANDLES;

    /**
     * The BUFSIZE constant.
     */
    private static final int BUFSIZE = 255;

    /**
     * The SEM_FAILCRITICALERRORS constant.
     */
    private static final int SEM_FAILCRITICALERRORS = 0x0001;

    /**
     * The FILE_CASE_SENSITIVE_SEARCH constant.
     */
    private static final int FILE_CASE_SENSITIVE_SEARCH = 0x00000001;

    /**
     * The FILE_CASE_PRESERVED_NAMES constant.
     */
    private static final int FILE_CASE_PRESERVED_NAMES = 0x00000002;

    /**
     * The FILE_FILE_COMPRESSION constant.
     */
    private static final int FILE_FILE_COMPRESSION = 0x00000010;

    /**
     * The FILE_DAX_VOLUME constant.
     */
    private static final int FILE_DAX_VOLUME = 0x20000000;

    /**
     * The FILE_NAMED_STREAMS constant.
     */
    private static final int FILE_NAMED_STREAMS = 0x00040000;

    /**
     * The FILE_PERSISTENT_ACLS constant.
     */
    private static final int FILE_PERSISTENT_ACLS = 0x00000008;

    /**
     * The FILE_READ_ONLY_VOLUME constant.
     */
    private static final int FILE_READ_ONLY_VOLUME = 0x00080000;

    /**
     * The FILE_SEQUENTIAL_WRITE_ONCE constant.
     */
    private static final int FILE_SEQUENTIAL_WRITE_ONCE = 0x00100000;

    /**
     * The FILE_SUPPORTS_ENCRYPTION constant.
     */
    private static final int FILE_SUPPORTS_ENCRYPTION = 0x00020000;

    /**
     * The FILE_SUPPORTS_OBJECT_IDS constant.
     */
    private static final int FILE_SUPPORTS_OBJECT_IDS = 0x00010000;

    /**
     * The FILE_SUPPORTS_REPARSE_POINTS constant.
     */
    private static final int FILE_SUPPORTS_REPARSE_POINTS = 0x00000080;

    /**
     * The FILE_SUPPORTS_SPARSE_FILES constant.
     */
    private static final int FILE_SUPPORTS_SPARSE_FILES = 0x00000040;

    /**
     * The FILE_SUPPORTS_TRANSACTIONS constant.
     */
    private static final int FILE_SUPPORTS_TRANSACTIONS = 0x00200000;

    /**
     * The FILE_SUPPORTS_USN_JOURNAL constant.
     */
    private static final int FILE_SUPPORTS_USN_JOURNAL = 0x02000000;

    /**
     * The FILE_UNICODE_ON_DISK constant.
     */
    private static final int FILE_UNICODE_ON_DISK = 0x00000004;

    /**
     * The FILE_VOLUME_IS_COMPRESSED constant.
     */
    private static final int FILE_VOLUME_IS_COMPRESSED = 0x00008000;

    /**
     * The FILE_VOLUME_QUOTAS constant.
     */
    private static final int FILE_VOLUME_QUOTAS = 0x00000020;

    /**
     * The OPTIONS_MAP constant.
     */
    private static final Map<Integer, String> OPTIONS_MAP = new LinkedHashMap<>();

    static {
        OPTIONS_MAP.put(FILE_CASE_PRESERVED_NAMES, "casepn");
        OPTIONS_MAP.put(FILE_CASE_SENSITIVE_SEARCH, "casess");
        OPTIONS_MAP.put(FILE_FILE_COMPRESSION, "fcomp");
        OPTIONS_MAP.put(FILE_DAX_VOLUME, "dax");
        OPTIONS_MAP.put(FILE_NAMED_STREAMS, "streams");
        OPTIONS_MAP.put(FILE_PERSISTENT_ACLS, "acls");
        OPTIONS_MAP.put(FILE_SEQUENTIAL_WRITE_ONCE, "wronce");
        OPTIONS_MAP.put(FILE_SUPPORTS_ENCRYPTION, "efs");
        OPTIONS_MAP.put(FILE_SUPPORTS_OBJECT_IDS, "oids");
        OPTIONS_MAP.put(FILE_SUPPORTS_REPARSE_POINTS, "reparse");
        OPTIONS_MAP.put(FILE_SUPPORTS_SPARSE_FILES, "sparse");
        OPTIONS_MAP.put(FILE_SUPPORTS_TRANSACTIONS, "trans");
        OPTIONS_MAP.put(FILE_SUPPORTS_USN_JOURNAL, "journaled");
        OPTIONS_MAP.put(FILE_UNICODE_ON_DISK, "unicode");
        OPTIONS_MAP.put(FILE_VOLUME_IS_COMPRESSED, "vcomp");
        OPTIONS_MAP.put(FILE_VOLUME_QUOTAS, "quota");
    }

    static {
        // Determine whether 32-bit or 64-bit handle limit, although both are
        // essentially infinite for practical purposes. See
        // https://blogs.technet.microsoft.com/markrussinovich/2009/09/29/pushing-the-limits-of-windows-handles/
        if (System.getenv("ProgramFiles(x86)") == null) {
            MAX_WINDOWS_HANDLES = 16_777_216L - 32_768L;
        } else {
            MAX_WINDOWS_HANDLES = 16_777_216L - 65_536L;
        }
    }

    /**
     * <p>
     * Constructor for WindowsFileSystem.
     * </p>
     */
    public WindowsFileSystem() {
        // Set error mode to fail rather than prompt for FLoppy/CD-Rom
        Kernel32.INSTANCE.SetErrorMode(SEM_FAILCRITICALERRORS);
    }

    /**
     * Package private method for getting all mounted local drives.
     *
     * @param volumeToMatch an optional string to filter match, null otherwise
     * @return A list of {@link OSFileStore} objects representing all local mounted volumes
     */
    static ArrayList<OSFileStore> getLocalVolumes(String volumeToMatch) {
        ArrayList<OSFileStore> fs;
        String volume;
        String strFsType;
        String strName;
        String strMount;
        WinNT.HANDLE hVol;
        WinNT.LARGE_INTEGER userFreeBytes;
        WinNT.LARGE_INTEGER totalBytes;
        WinNT.LARGE_INTEGER systemFreeBytes;
        char[] aVolume;
        char[] fstype;
        char[] name;
        char[] mount;

        fs = new ArrayList<>();
        aVolume = new char[BUFSIZE];

        hVol = Kernel32.INSTANCE.FindFirstVolume(aVolume, BUFSIZE);
        if (WinBase.INVALID_HANDLE_VALUE.equals(hVol)) {
            return fs;
        }
        try (ByRef.CloseableIntByReference pFlags = new ByRef.CloseableIntByReference()) {
            do {
                fstype = new char[16];
                name = new char[BUFSIZE];
                mount = new char[BUFSIZE];

                userFreeBytes = new WinNT.LARGE_INTEGER(0L);
                totalBytes = new WinNT.LARGE_INTEGER(0L);
                systemFreeBytes = new WinNT.LARGE_INTEGER(0L);

                volume = Native.toString(aVolume);
                if (!Kernel32.INSTANCE.GetVolumeInformation(volume, name, BUFSIZE, null, null, pFlags, fstype, 16)) {
                    continue;
                }
                final int flags = pFlags.getValue();
                if (!Kernel32.INSTANCE.GetVolumePathNamesForVolumeName(volume, mount, BUFSIZE, null)) {
                    continue;
                }

                strMount = Native.toString(mount);
                if (!strMount.isEmpty() && (volumeToMatch == null || volumeToMatch.equals(volume))) {
                    strName = Native.toString(name);
                    strFsType = Native.toString(fstype);

                    StringBuilder options = new StringBuilder((FILE_READ_ONLY_VOLUME & flags) == 0 ? "rw" : "ro");
                    String moreOptions = OPTIONS_MAP.entrySet().stream().filter(e -> (e.getKey() & flags) > 0)
                            .map(Map.Entry::getValue).collect(Collectors.joining(Symbol.COMMA));
                    if (!moreOptions.isEmpty()) {
                        options.append(Symbol.C_COMMA).append(moreOptions);
                    }
                    if (!Kernel32.INSTANCE.GetDiskFreeSpaceEx(volume, userFreeBytes, totalBytes, systemFreeBytes)) {
                        continue;
                    }
                    // Parse uuid from volume name
                    String uuid = Parsing.parseUuidOrDefault(volume, Normal.EMPTY);

                    fs.add(
                            new WindowsOSFileStore(String.format(Locale.ROOT, "%s (%s)", strName, strMount), volume,
                                    strName, strMount, options.toString(), uuid, true, Normal.EMPTY,
                                    getDriveType(strMount), strFsType, systemFreeBytes.getValue(),
                                    userFreeBytes.getValue(), totalBytes.getValue(), 0, 0));
                }
            } while (Kernel32.INSTANCE.FindNextVolume(hVol, aVolume, BUFSIZE));
            return fs;
        } finally {
            Kernel32.INSTANCE.FindVolumeClose(hVol);
        }
    }

    /**
     * Package private method for getting logical drives listed in WMI.
     *
     * @param nameToMatch an optional string to filter match, null otherwise
     * @param localOnly   Whether to only search local drives
     * @return A list of {@link OSFileStore} objects representing all network mounted volumes
     */
    static List<OSFileStore> getWmiVolumes(String nameToMatch, boolean localOnly) {
        long free;
        long total;
        List<OSFileStore> fs = new ArrayList<>();
        WmiResult<LogicalDiskProperty> drives = Win32LogicalDisk.queryLogicalDisk(nameToMatch, localOnly);
        for (int i = 0; i < drives.getResultCount(); i++) {
            free = WmiKit.getUint64(drives, LogicalDiskProperty.FREESPACE, i);
            total = WmiKit.getUint64(drives, LogicalDiskProperty.SIZE, i);
            String description = WmiKit.getString(drives, LogicalDiskProperty.DESCRIPTION, i);
            String name = WmiKit.getString(drives, LogicalDiskProperty.NAME, i);
            String label = WmiKit.getString(drives, LogicalDiskProperty.VOLUMENAME, i);
            String options = WmiKit.getUint16(drives, LogicalDiskProperty.ACCESS, i) == 1 ? "ro" : "rw";
            int type = WmiKit.getUint32(drives, LogicalDiskProperty.DRIVETYPE, i);
            String volume;
            if (type != 4) {
                char[] chrVolume = new char[BUFSIZE];
                Kernel32.INSTANCE.GetVolumeNameForVolumeMountPoint(name + Symbol.BACKSLASH, chrVolume, BUFSIZE);
                volume = Native.toString(chrVolume);
            } else {
                volume = WmiKit.getString(drives, LogicalDiskProperty.PROVIDERNAME, i);
                String[] split = volume.split(Pattern.quote(Symbol.BACKSLASH));
                if (split.length > 1 && !split[split.length - 1].isEmpty()) {
                    description = split[split.length - 1];
                }
            }
            int driveType = Kernel32.INSTANCE.GetDriveType(name);
            boolean local = driveType == 2 || driveType == 3 || driveType == 6;
            fs.add(
                    new WindowsOSFileStore(String.format(Locale.ROOT, "%s (%s)", description, name), volume, label,
                            name + Symbol.BACKSLASH, options, Normal.EMPTY, local, Normal.EMPTY, getDriveType(name),
                            WmiKit.getString(drives, LogicalDiskProperty.FILESYSTEM, i), free, free, total, 0, 0));
        }
        return fs;
    }

    /**
     * Private method for getting mounted drive type.
     *
     * @param drive Mounted drive
     * @return A drive type description
     */
    private static String getDriveType(String drive) {
        switch (Kernel32.INSTANCE.GetDriveType(drive)) {
            case 2:
                return "Removable drive";

            case 3:
                return "Fixed drive";

            case 4:
                return "Network drive";

            case 5:
                return "CD-ROM";

            case 6:
                return "RAM drive";

            default:
                return "Unknown drive type";
        }
    }

    /**
     * Returns the file stores.
     *
     * @param localOnly the local only
     * @return the get file stores result
     */
    @Override
    public List<OSFileStore> getFileStores(boolean localOnly) {
        // Create list to hold results
        ArrayList<OSFileStore> result;

        // Begin with all the local volumes
        result = getLocalVolumes(null);

        // Build a map of existing mount point to OSFileStore
        Map<String, OSFileStore> volumeMap = new HashMap<>();
        for (OSFileStore volume : result) {
            volumeMap.put(volume.getMount(), volume);
        }

        // Iterate through volumes in WMI and update description (if it exists)
        // or add new if it doesn't (expected for network drives)
        for (OSFileStore wmiVolume : getWmiVolumes(null, localOnly)) {
            if (volumeMap.containsKey(wmiVolume.getMount())) {
                // If the volume is already in our list, update the name field
                // using WMI's more verbose name and update label if needed
                OSFileStore volume = volumeMap.get(wmiVolume.getMount());
                result.remove(volume);
                result.add(
                        new WindowsOSFileStore(wmiVolume.getName(), volume.getVolume(),
                                volume.getLabel().isEmpty() ? wmiVolume.getLabel() : volume.getLabel(),
                                volume.getMount(), volume.getOptions(), volume.getUUID(), volume.isLocal(),
                                Normal.EMPTY, volume.getDescription(), volume.getType(), volume.getFreeSpace(),
                                volume.getUsableSpace(), volume.getTotalSpace(), 0, 0));
            } else if (!localOnly) {
                // Otherwise add the new volume in its entirety
                result.add(wmiVolume);
            }
        }
        return result;
    }

    /**
     * Returns the open file descriptors.
     *
     * @return the get open file descriptors result
     */
    @Override
    public long getOpenFileDescriptors() {
        try (Struct.CloseablePerformanceInformation info = new Struct.CloseablePerformanceInformation()) {
            if (!Psapi.INSTANCE.GetPerformanceInfo(info, info.size())) {
                Logger.error(
                        false,
                        "Health",
                        "Failed to get Performance Info. Error code: {}",
                        Kernel32.INSTANCE.GetLastError());
                return 0L;
            }
            return Integer.toUnsignedLong(info.HandleCount.intValue());
        }
    }

    /**
     * Returns the max file descriptors.
     *
     * @return the get max file descriptors result
     */
    @Override
    public long getMaxFileDescriptors() {
        return MAX_WINDOWS_HANDLES;
    }

    /**
     * Returns the max file descriptors per process.
     *
     * @return the get max file descriptors per process result
     */
    @Override
    public long getMaxFileDescriptorsPerProcess() {
        return MAX_WINDOWS_HANDLES;
    }

}
