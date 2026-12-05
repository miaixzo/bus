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
package org.miaixz.bus.health;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.nio.file.FileSystem;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;

import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.setting.nimble.props.Props;

/**
 * Defines global health configuration and shared health operations.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class Builder {

    /**
     * Global configuration file path, specifying health-related properties.
     */
    public static final String _HEALTH_PROPERTIES = "bus.health.properties";

    /**
     * System property for an external health configuration file.
     */
    public static final String _HEALTH_PROPERTIES_FILE = "bus.health.properties.file";

    /**
     * Environment variable for an external health configuration file.
     */
    public static final String _HEALTH_PROPERTIES_FILE_ENV = "BUS_HEALTH_PROPERTIES_FILE";

    /**
     * System architecture configuration file path.
     */
    public static final String _ARCHITECTURE_PROPERTIES = "bus.health.architecture.properties";

    /**
     * Device-tree vendor configuration file path.
     */
    public static final String _DEVICETREE_PROPERTIES = "bus.health.devicetree.properties";

    /**
     * Linux filename configuration file path.
     */
    public static final String _LINUX_FILENAME_PROPERTIES = "bus.health.linux.filename.properties";

    /**
     * macOS version configuration file path.
     */
    public static final String _MACOS_VERSIONS_PROPERTIES = "bus.health.macos.version.properties";

    /**
     * Virtual machine MAC address configuration file path.
     */
    public static final String _VM_MAC_ADDR_PROPERTIES = "bus.health.vmmacaddr.properties";

    /**
     * Virtual machine signature configuration file path.
     */
    public static final String _VM_PROPERTIES = "bus.health.vm.properties";

    /**
     * General configuration: process path.
     */
    public static final String _PROC_PATH = "bus.health.proc.path";

    /**
     * General configuration: system path.
     */
    public static final String _SYS_PATH = "bus.health.sys.path";

    /**
     * General configuration: device path.
     */
    public static final String _DEV_PATH = "bus.health.dev.path";

    /**
     * General configuration: WMI timeout.
     */
    public static final String _WMI_TIMEOUT = "bus.health.wmi.timeout";

    /**
     * General configuration: memoizer expiration time.
     */
    public static final String _MEMOIZER_EXPIRATION = "bus.health.memoizer.expiration";

    /**
     * General configuration: pseudo filesystem types.
     */
    public static final String _PSEUDO_FILESYSTEM_TYPES = "bus.health.pseudo.filesystem.types";

    /**
     * General configuration: network filesystem types.
     */
    public static final String _NETWORK_FILESYSTEM_TYPES = "bus.health.network.filesystem.types";

    /**
     * Linux configuration: whether to allow udev.
     */
    public static final String _LINUX_ALLOWUDEV = "bus.health.linux.allowudev";

    /**
     * Configuration property key: Determines whether Systemd integration is allowed on Linux.
     */
    public static final String _LINUX_ALLOWSYSTEMD = "bus.health.linux.allowsystemd";

    /**
     * Linux configuration: whether to log procfs warnings.
     */
    public static final String _LINUX_PROCFS_LOGWARNING = "bus.health.linux.procfs.logwarning";

    /**
     * Linux configuration: whether to probe NFS servers before querying filesystem statistics.
     */
    public static final String _LINUX_FILESYSTEM_CHECKNFS = "bus.health.linux.filesystem.checknfs";

    /**
     * Linux configuration: whether to log mac sysctl warnings.
     */
    public static final String _MAC_SYSCTL_LOGWARNING = "bus.health.mac.sysctl.logwarning";

    /**
     * macOS configuration: comma-separated SMC keys for Apple Silicon GPU temperature.
     */
    public static final String _MAC_SENSORS_GPUTEMPERATURE_KEYS = "bus.health.mac.sensors.gputemperature.keys";

    /**
     * macOS configuration: comma-separated SMC keys for fan speed readings.
     */
    public static final String _MAC_SENSORS_FANSPEED_KEYS = "bus.health.mac.sensors.fanspeed.keys";

    /**
     * macOS configuration: comma-separated SMC keys for CPU voltage readings.
     */
    public static final String _MAC_SENSORS_CPUVOLTAGE_KEYS = "bus.health.mac.sensors.cpuvoltage.keys";

    /**
     * macOS configuration: whether Apple Silicon current CPU frequency is sampled from IOReport.
     */
    public static final String _MAC_CPU_FREQUENCY_IOREPORT = "bus.health.mac.cpu.frequency.ioreport";

    /**
     * Linux configuration: filesystem path exclusion list.
     */
    public static final String _LINUX_FS_PATH_EXCLUDES = "bus.health.linux.filesystem.path.excludes";

    /**
     * Linux configuration: filesystem path inclusion list.
     */
    public static final String _LINUX_FS_PATH_INCLUDES = "bus.health.linux.filesystem.path.includes";

    /**
     * Linux configuration: filesystem volume exclusion list.
     */
    public static final String _LINUX_FS_VOLUME_EXCLUDES = "bus.health.linux.filesystem.volume.excludes";

    /**
     * Linux configuration: filesystem volume inclusion list.
     */
    public static final String _LINUX_FS_VOLUME_INCLUDES = "bus.health.linux.filesystem.volume.includes";

    /**
     * Linux configuration: priority of CPU temperature sensor types.
     */
    public static final String _LINUX_THERMAL_ZONE_TYPE_PRIORITY = "bus.health.linux.sensors.cputemperature.types";

    /**
     * Linux configuration: priority of hardware monitor sensor names.
     */
    public static final String _LINUX_HWMON_NAME_PRIORITY = "bus.health.linux.sensors.hwmon.names";

    /**
     * Linux configuration: optional command prefix for privileged command execution.
     */
    public static final String _LINUX_PRIVILEGED_PREFIX = "bus.health.linux.privileged.prefix";

    /**
     * Linux configuration: comma-separated allowlist for commands eligible for privileged execution.
     */
    public static final String _LINUX_PRIVILEGED_ALLOWLIST = "bus.health.linux.privileged.allowlist";

    /**
     * Linux configuration: comma-separated allowlist for files eligible for privileged reads.
     */
    public static final String _LINUX_PRIVILEGED_FILE_ALLOWLIST = "bus.health.linux.privileged.file.allowlist";

    /**
     * macOS configuration: filesystem path exclusion list.
     */
    public static final String _MAC_FS_PATH_EXCLUDES = "bus.health.mac.filesystem.path.excludes";

    /**
     * macOS configuration: filesystem path inclusion list.
     */
    public static final String _MAC_FS_PATH_INCLUDES = "bus.health.mac.filesystem.path.includes";

    /**
     * macOS configuration: filesystem volume exclusion list.
     */
    public static final String _MAC_FS_VOLUME_EXCLUDES = "bus.health.mac.filesystem.volume.excludes";

    /**
     * macOS configuration: filesystem volume inclusion list.
     */
    public static final String _MAC_FS_VOLUME_INCLUDES = "bus.health.mac.filesystem.volume.includes";

    /**
     * Unix configuration: path to the 'who' command.
     */
    public static final String _UNIX_WHOCOMMAND = "bus.health.unix.whocommand";

    /**
     * OpenBSD configuration: filesystem path exclusion list.
     */
    public static final String _UNIX_OPENBSD_FS_PATH_EXCLUDES = "bus.health.unix.openbsd.filesystem.path.excludes";

    /**
     * OpenBSD configuration: filesystem path inclusion list.
     */
    public static final String _UNIX_OPENBSD_FS_PATH_INCLUDES = "bus.health.unix.openbsd.filesystem.path.includes";

    /**
     * OpenBSD configuration: filesystem volume exclusion list.
     */
    public static final String _UNIX_OPENBSD_FS_VOLUME_EXCLUDES = "bus.health.unix.openbsd.filesystem.volume.excludes";

    /**
     * OpenBSD configuration: filesystem volume inclusion list.
     */
    public static final String _UNIX_OPENBSD_FS_VOLUME_INCLUDES = "bus.health.unix.openbsd.filesystem.volume.includes";

    /**
     * AIX configuration: filesystem path exclusion list.
     */
    public static final String _UNIX_AIX_FS_PATH_EXCLUDES = "bus.health.unix.aix.filesystem.path.excludes";

    /**
     * AIX configuration: filesystem path inclusion list.
     */
    public static final String _UNIX_AIX_FS_PATH_INCLUDES = "bus.health.unix.aix.filesystem.path.includes";

    /**
     * AIX configuration: filesystem volume exclusion list.
     */
    public static final String _UNIX_AIX_FS_VOLUME_EXCLUDES = "bus.health.unix.aix.filesystem.volume.excludes";

    /**
     * AIX configuration: filesystem volume inclusion list.
     */
    public static final String _UNIX_AIX_FS_VOLUME_INCLUDES = "bus.health.unix.aix.filesystem.volume.includes";

    /**
     * Solaris configuration: whether to allow kstat2.
     */
    public static final String _UNIX_SOLARIS_ALLOWKSTAT2 = "bus.health.unix.solaris.allowkstat2";

    /**
     * Solaris configuration: filesystem path exclusion list.
     */
    public static final String _UNIX_SOLARIS_FS_PATH_EXCLUDES = "bus.health.unix.solaris.filesystem.path.excludes";

    /**
     * Solaris configuration: filesystem path inclusion list.
     */
    public static final String _UNIX_SOLARIS_FS_PATH_INCLUDES = "bus.health.unix.solaris.filesystem.path.includes";

    /**
     * Solaris configuration: filesystem volume exclusion list.
     */
    public static final String _UNIX_SOLARIS_FS_VOLUME_EXCLUDES = "bus.health.unix.solaris.filesystem.volume.excludes";

    /**
     * Solaris configuration: filesystem volume inclusion list.
     */
    public static final String _UNIX_SOLARIS_FS_VOLUME_INCLUDES = "bus.health.unix.solaris.filesystem.volume.includes";

    /**
     * FreeBSD configuration: filesystem path exclusion list.
     */
    public static final String _UNIX_FREEBSD_FS_PATH_EXCLUDES = "bus.health.unix.freebsd.filesystem.path.excludes";

    /**
     * FreeBSD configuration: filesystem path inclusion list.
     */
    public static final String _UNIX_FREEBSD_FS_PATH_INCLUDES = "bus.health.unix.freebsd.filesystem.path.includes";

    /**
     * FreeBSD configuration: filesystem volume exclusion list.
     */
    public static final String _UNIX_FREEBSD_FS_VOLUME_EXCLUDES = "bus.health.unix.freebsd.filesystem.volume.excludes";

    /**
     * FreeBSD configuration: filesystem volume inclusion list.
     */
    public static final String _UNIX_FREEBSD_FS_VOLUME_INCLUDES = "bus.health.unix.freebsd.filesystem.volume.includes";

    /**
     * Windows configuration: event log settings.
     */
    public static final String _WINDOWS_EVENTLOG = "bus.health.windows.eventlog";

    /**
     * Windows configuration: whether to consider process state as suspended.
     */
    public static final String _WINDOWS_PROCSTATE_SUSPENDED = "bus.health.windows.procstate.suspended";

    /**
     * Windows configuration: whether to use batch command line.
     */
    public static final String _WINDOWS_COMMANDLINE_BATCH = "bus.health.windows.commandline.batch";

    /**
     * Windows configuration: HKEY performance data settings.
     */
    public static final String _WINDOWS_HKEYPERFDATA = "bus.health.windows.hkeyperfdata";

    /**
     * Windows configuration: whether to use legacy system counters.
     */
    public static final String _WINDOWS_LEGACY_SYSTEM_COUNTERS = "bus.health.windows.legacy.system.counters";

    /**
     * Windows configuration: whether to enable load average.
     */
    public static final String _WINDOWS_LOADAVERAGE = "bus.health.windows.loadaverage";

    /**
     * Windows configuration: CPU usage counter settings.
     */
    public static final String _WINDOWS_CPU_USAGE_COUNTERS = "bus.health.windows.cpu.utility";

    /**
     * Windows configuration: whether to disable performance disk counters.
     */
    public static final String _WINDOWS_PERFDISK_DISABLED = "bus.health.windows.perfdisk.disabled";

    /**
     * Windows configuration: whether to disable performance OS counters.
     */
    public static final String _WINDOWS_PERFOS_DISABLED = "bus.health.windows.perfos.disabled";

    /**
     * Windows configuration: whether to disable performance process counters.
     */
    public static final String _WINDOWS_PERFPROC_DISABLED = "bus.health.windows.perfproc.disabled";

    /**
     * Windows configuration: whether to disable all counters on performance counter failure.
     */
    public static final String _WINDOWS_PERF_DISABLE_ALL_ON_FAILURE = "bus.health.windows.perf.disable.all.on.failure";

    /**
     * Windows configuration: whether to disable Open Hardware Monitor WMI queries.
     */
    public static final String _WINDOWS_OHM_DISABLED = "bus.health.windows.ohm.disabled";

    /**
     * Windows configuration: whether to disable Libre Hardware Monitor WMI queries.
     */
    public static final String _WINDOWS_LHM_DISABLED = "bus.health.windows.lhm.disabled";

    /**
     * The optional Libre Hardware Monitor web-server address.
     */
    public static final String _WINDOWS_LHM_URL = "bus.health.windows.lhm.url";

    /**
     * Maximum runtime of an external command, in milliseconds; zero or less disables the timeout.
     */
    public static final String _COMMAND_TIMEOUT = "bus.health.command.timeout";

    /**
     * Maximum wait in milliseconds for each host or canonical name lookup.
     */
    public static final String _HOSTNAME_LOOKUP_TIMEOUT = "bus.health.os.hostname.lookup.timeout";

    /**
     * Unix epoch time, used as a default when WMI DateTime queries return no value.
     */
    public static final OffsetDateTime UNIX_EPOCH = OffsetDateTime.ofInstant(Instant.EPOCH, ZoneOffset.UTC);

    /**
     * Wildcard pattern prefix: glob
     */
    private static final String GLOB_PREFIX = "glob:";

    /**
     * Regex pattern prefix: regex
     */
    private static final String REGEX_PREFIX = "regex:";

    /**
     * Log message: Reading file
     */
    private static final String READING_LOG = "Reading file {}";

    /**
     * Log message: Content read
     */
    private static final String READ_LOG = "Read {}";

    /**
     * Configuration properties, lazily initialized.
     */
    private static volatile Properties CONFIG;

    /**
     * Constructs a new Builder instance.
     */
    public Builder() {
        // No initialization required.
    }

    /**
     * If the given pointer is an instance of the Memory class, calls its close method to free the natively allocated
     * memory.
     *
     * @param p The pointer.
     */
    public static void freeMemory(Pointer p) {
        if (p instanceof Memory) {
            ((Memory) p).close();
        }
    }

    /**
     * Tests if a user's session on a device is valid.
     *
     * @param user      The logged-in user.
     * @param device    The device the user is using.
     * @param loginTime The user's login time.
     * @return {@code true} if the session is valid; {@code false} if the user or device is empty, or if the login time
     *         is less than 0 or greater than the current time.
     */
    public static boolean isSessionValid(String user, String device, Long loginTime) {
        return !(user.isEmpty() || device.isEmpty() || loginTime < 0 || loginTime > System.currentTimeMillis());
    }

    /**
     * Loads and parses file system include/exclude lines from configuration.
     *
     * @param configPropertyName The name of the configuration property containing the lines to parse.
     * @return A list of {@link PathMatcher} for matching file store volumes and paths.
     */
    public static List<PathMatcher> loadAndParseFileSystemConfig(String configPropertyName) {
        String config = get(configPropertyName, Normal.EMPTY);
        return Parsing.parseFileSystemConfig(config);
    }

    /**
     * Reads an entire file at once. Primarily used for Linux /proc filesystem to avoid recalculating file contents when
     * iterating through reads.
     *
     * @param filename The file to read.
     * @return A list of strings representing each line of the file, or an empty list if the file cannot be read or is
     *         empty.
     */
    public static List<String> readFile(String filename) {
        return readFile(filename, true);
    }

    /**
     * Reads an entire file at once. Primarily used for Linux /proc filesystem to avoid recalculating file contents when
     * iterating through reads.
     *
     * @param filename    The file to read.
     * @param reportError Whether to log errors when reading the file.
     * @return A list of strings representing each line of the file, or an empty list if the file cannot be read or is
     *         empty.
     */
    public static List<String> readFile(String filename, boolean reportError) {
        Path path = Paths.get(filename);
        if (Files.isReadable(path)) {
            if (Logger.isDebugEnabled()) {
                Logger.debug(true, "Health", READING_LOG, filename);
            }
            try {
                return Files.readAllLines(path, Charset.UTF_8);
            } catch (IOException e) {
                if (reportError) {
                    Logger.error(false, "Health", "Error reading file {}. {}", filename, e.getClass().getSimpleName());
                } else {
                    Logger.debug(true, "Health", "Error reading file {}. {}", filename, e.getClass().getSimpleName());
                }
            }
        } else if (shouldUsePrivilegedRead(path)) {
            List<String> lines = Executor.runNative(Executor.buildPrivilegedFileCommand(filename));
            if (!lines.isEmpty()) {
                return lines;
            }
        }
        if (reportError) {
            Logger.warn(false, "Health", "File not found or not readable: {}", filename);
        }
        return Collections.emptyList();
    }

    /**
     * Reads a specified number of lines from a file. Primarily used for Linux /proc filesystem to avoid recalculating
     * file contents when iterating through reads.
     *
     * @param filename The file to read.
     * @param count    The number of lines to read.
     * @return A list of strings representing the first {@code count} lines of the file, or an empty list if the file
     *         cannot be read or is empty.
     */
    public static List<String> readLines(String filename, int count) {
        return readLines(filename, count, true);
    }

    /**
     * Reads a specified number of lines from a file. Primarily used for Linux /proc filesystem to avoid recalculating
     * file contents when iterating through reads.
     *
     * @param filename    The file to read.
     * @param count       The number of lines to read.
     * @param reportError Whether to log errors when reading the file.
     * @return A list of strings representing the first {@code count} lines of the file, or an empty list if the file
     *         cannot be read or is empty.
     */
    public static List<String> readLines(String filename, int count, boolean reportError) {
        Path file = Paths.get(filename);
        if (Files.isReadable(file)) {
            if (Logger.isDebugEnabled()) {
                Logger.debug(true, "Health", READING_LOG, filename);
            }
            try (BufferedReader reader = Files.newBufferedReader(file, Charset.UTF_8)) {
                List<String> lines = new ArrayList<>(count);
                for (int i = 0; i < count; ++i) {
                    String line = reader.readLine();
                    if (line == null) {
                        break;
                    }
                    lines.add(line);
                }
                return lines;
            } catch (IOException e) {
                if (reportError) {
                    Logger.error(false, "Health", "Error reading file {}. {}", filename, e.getClass().getSimpleName());
                } else {
                    Logger.debug(true, "Health", "Error reading file {}. {}", filename, e.getClass().getSimpleName());
                }
            }
        } else if (reportError) {
            Logger.warn(false, "Health", "File not found or not readable: {}", filename);
        }
        return Collections.emptyList();
    }

    /**
     * Reads an entire file at once. Primarily used for Linux /proc filesystem to avoid recalculating file contents when
     * iterating through reads.
     *
     * @param filename The file to read.
     * @return A byte array representing the file.
     */
    public static byte[] readAllBytes(String filename) {
        return readAllBytes(filename, true);
    }

    /**
     * Reads an entire file at once. Primarily used for Linux /proc filesystem to avoid recalculating file contents when
     * iterating through reads.
     *
     * @param filename    The file to read.
     * @param reportError Whether to log errors when reading the file.
     * @return A byte array representing the file.
     */
    public static byte[] readAllBytes(String filename, boolean reportError) {
        Path path = Paths.get(filename);
        if (Files.isReadable(path)) {
            if (Logger.isDebugEnabled()) {
                Logger.debug(true, "Health", READING_LOG, filename);
            }
            try {
                return Files.readAllBytes(path);
            } catch (IOException e) {
                if (reportError) {
                    Logger.error(false, "Health", "Error reading file {}. {}", filename, e.getClass().getSimpleName());
                } else {
                    Logger.debug(true, "Health", "Error reading file {}. {}", filename, e.getClass().getSimpleName());
                }
            }
        } else if (shouldUsePrivilegedRead(path)) {
            byte[] bytes = Executor.readBytesWithPrivilege(filename, reportError);
            if (bytes.length > 0) {
                return bytes;
            }
        }
        if (reportError) {
            Logger.warn(false, "Health", "File not found or not readable: {}", filename);
        }
        return Normal.EMPTY_BYTE_ARRAY;
    }

    /**
     * Checks whether an unreadable file may use the configured privileged read fallback.
     *
     * @param path The file path.
     * @return {@code true} when controlled privileged reading is allowed.
     */
    private static boolean shouldUsePrivilegedRead(Path path) {
        return !IdGroup.isElevated() && Files.exists(path) && !Executor.getPrivilegedPrefix().isEmpty()
                && isPrivilegedFileAllowed(path);
    }

    /**
     * Checks a file path against the configured privileged file allowlist.
     *
     * @param path The file path.
     * @return {@code true} when the path matches an allowlist entry.
     */
    private static boolean isPrivilegedFileAllowed(Path path) {
        FileSystem fileSystem = FileSystems.getDefault();
        for (String allowed : parseAllowlist(get(_LINUX_PRIVILEGED_FILE_ALLOWLIST, Normal.EMPTY))) {
            try {
                if (fileSystem.getPathMatcher(GLOB_PREFIX + allowed).matches(path)) {
                    return true;
                }
            } catch (IllegalArgumentException e) {
                Logger.debug(false, "Health", "Invalid privileged file allowlist pattern: {}", allowed);
            }
        }
        return false;
    }

    /**
     * Parses a comma-separated allowlist.
     *
     * @param value The configured allowlist.
     * @return The normalized entries.
     */
    private static Set<String> parseAllowlist(String value) {
        if (value == null || value.isBlank()) {
            return Collections.emptySet();
        }
        return Arrays.stream(value.split(Symbol.COMMA)).map(String::trim).filter(entry -> !entry.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Reads an entire file at once. Primarily used for Unix /proc binary files to avoid recalculating file contents
     * when iterating through reads.
     *
     * @param filename The file to read.
     * @return A {@link ByteBuffer} representing the file if read successfully; otherwise, {@code null}.
     */
    public static ByteBuffer readAllBytesAsBuffer(String filename) {
        byte[] bytes = readAllBytes(filename, false);
        ByteBuffer buff = ByteBuffer.allocate(bytes.length);
        buff.order(ByteOrder.nativeOrder());
        for (byte b : bytes) {
            buff.put(b);
        }
        buff.flip();
        return buff;
    }

    /**
     * Reads a file and returns the long integer value contained within it. Primarily used for Linux /sys filesystem.
     *
     * @param filename The file to read.
     * @return The value contained in the file, or 0 if no value is present.
     */
    public static long getLongFromFile(String filename) {
        return getLongFromFile(filename, 0L);
    }

    /**
     * Reads a file and returns the long integer value contained within it. Primarily used for Linux /sys filesystem.
     *
     * <p>
     * Use a default outside the real value range when callers need to distinguish an unreadable file from a genuine
     * zero counter.
     *
     * @param filename     The file to read.
     * @param defaultValue The value to return when the file cannot be read or does not contain a long value.
     * @return The value contained in the file, or {@code defaultValue} if no value is present.
     */
    public static long getLongFromFile(String filename, long defaultValue) {
        if (Logger.isDebugEnabled()) {
            Logger.debug(true, "Health", READING_LOG, filename);
        }
        List<String> read = readLines(filename, 1, false);
        if (!read.isEmpty()) {
            if (Logger.isTraceEnabled()) {
                Logger.trace(false, "Health", READ_LOG, read.get(0));
            }
            return Parsing.parseLongOrDefault(read.get(0), defaultValue);
        }
        return defaultValue;
    }

    /**
     * Reads a file and returns the unsigned long integer value (as a long) contained within it. Primarily used for
     * Linux /sys filesystem.
     *
     * @param filename The file to read.
     * @return The value contained in the file, or 0 if no value is present.
     */
    public static long getUnsignedLongFromFile(String filename) {
        if (Logger.isDebugEnabled()) {
            Logger.debug(true, "Health", READING_LOG, filename);
        }
        List<String> read = readLines(filename, 1, false);
        if (!read.isEmpty()) {
            if (Logger.isTraceEnabled()) {
                Logger.trace(false, "Health", READ_LOG, read.get(0));
            }
            return Parsing.parseUnsignedLongOrDefault(read.get(0), 0L);
        }
        return 0L;
    }

    /**
     * Reads a file and returns the integer value contained within it. Primarily used for Linux /sys filesystem.
     *
     * @param filename The file to read.
     * @return The value contained in the file, or 0 if no value is present.
     */
    public static int getIntFromFile(String filename) {
        return getIntFromFile(filename, 0);
    }

    /**
     * Reads a file and returns the integer value contained within it. Primarily used for Linux /sys filesystem.
     *
     * <p>
     * Use a default outside the real value range when callers need to distinguish an unreadable file from a genuine
     * zero counter.
     *
     * @param filename     The file to read.
     * @param defaultValue The value to return when the file cannot be read or does not contain an integer value.
     * @return The value contained in the file, or {@code defaultValue} if no value is present.
     */
    public static int getIntFromFile(String filename, int defaultValue) {
        if (Logger.isDebugEnabled()) {
            Logger.debug(true, "Health", READING_LOG, filename);
        }
        try {
            List<String> read = readLines(filename, 1, false);
            if (!read.isEmpty()) {
                if (Logger.isTraceEnabled()) {
                    Logger.trace(false, "Health", READ_LOG, read.get(0));
                }
                return Parsing.parseIntOrDefault(read.get(0), defaultValue);
            }
        } catch (NumberFormatException ex) {
            Logger.warn(
                    false,
                    "Health",
                    ex,
                    "Unable to read value: filePresent={}, exception={}",
                    filename != null,
                    ex.getClass().getSimpleName());
        }
        return defaultValue;
    }

    /**
     * Reads a file and returns the string value contained within it. Primarily used for Linux /sys filesystem.
     *
     * @param filename The file to read.
     * @return The value contained in the file, or an empty string if no value is present.
     */
    public static String getStringFromFile(String filename) {
        if (Logger.isDebugEnabled()) {
            Logger.debug(true, "Health", READING_LOG, filename);
        }
        List<String> read = readLines(filename, 1, false);
        if (!read.isEmpty()) {
            if (Logger.isTraceEnabled()) {
                Logger.trace(false, "Health", READ_LOG, read.get(0));
            }
            return read.get(0);
        }
        return Normal.EMPTY;
    }

    /**
     * Reads a file and returns a map of string key-value pairs contained within it. Primarily used for Linux
     * {@code /proc/[pid]} files to provide more detailed or accurate information than the API.
     *
     * @param filename  The file to read.
     * @param separator The character that separates keys and values in each line of the file.
     * @return A map of key-value pairs from the file, with values trimmed of whitespace. Returns an empty map if no
     *         key-value pairs can be parsed.
     */
    public static Map<String, String> getKeyValueMapFromFile(String filename, String separator) {
        Map<String, String> map = new HashMap<>();
        if (Logger.isDebugEnabled()) {
            Logger.debug(true, "Health", READING_LOG, filename);
        }
        List<String> lines = readFile(filename, false);
        for (String line : lines) {
            String[] parts = line.split(separator);
            if (parts.length == 2) {
                map.put(parts[0], parts[1].trim());
            }
        }
        return map;
    }

    /**
     * Reads the target of a symbolic link.
     *
     * @param file The file to read.
     * @return The symbolic link name, or {@code null} if the read fails.
     */
    public static String readSymlinkTarget(File file) {
        try {
            return Files.readSymbolicLink(Paths.get(file.getAbsolutePath())).toString();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Retrieves the global configuration properties, lazily loaded.
     *
     * @return The configuration properties.
     */
    private static Properties getConfig() {
        Properties config = CONFIG;
        if (config == null) {
            synchronized (Builder.class) {
                config = CONFIG;
                if (config == null) {
                    config = new Properties();
                    try {
                        Logger.debug(
                                true,
                                "Health",
                                "Health configuration loading started: resource={}",
                                _HEALTH_PROPERTIES);
                        config = readProperties(_HEALTH_PROPERTIES);
                        loadExternalConfig(config);
                        Logger.info(
                                false,
                                "Health",
                                "Health configuration loaded: resource={}, propertyCount={}",
                                _HEALTH_PROPERTIES,
                                config.size());
                    } catch (Exception e) {
                        Logger.error(
                                false,
                                "Health",
                                "Health configuration load failed: resource={}, exception={}",
                                _HEALTH_PROPERTIES,
                                e.getClass().getSimpleName(),
                                e);
                    }
                    CONFIG = config;
                }
            }
        }
        return config;
    }

    /**
     * Loads external, environment, and system property overrides into the configuration.
     *
     * @param config The configuration properties to update.
     */
    static void loadExternalConfig(Properties config) {
        String externalFile = System.getProperty(_HEALTH_PROPERTIES_FILE);
        if (externalFile == null || externalFile.isEmpty()) {
            externalFile = System.getenv(_HEALTH_PROPERTIES_FILE_ENV);
        }
        if (externalFile != null && !externalFile.isEmpty()) {
            try (InputStream is = new FileInputStream(externalFile)) {
                config.load(is);
            } catch (FileNotFoundException e) {
                Logger.debug(false, "Health", "External health configuration file not found: path={}", externalFile);
            } catch (IOException e) {
                Logger.debug(
                        false,
                        "Health",
                        "External health configuration load failed: path={}, exception={}",
                        externalFile,
                        e.getClass().getSimpleName(),
                        e);
            }
        }
        System.getenv().forEach((key, value) -> {
            if (key.startsWith("BUS_HEALTH_") && !_HEALTH_PROPERTIES_FILE_ENV.equals(key)) {
                config.setProperty(envKeyToProperty(key), value);
            }
        });
        System.getProperties().forEach((key, value) -> {
            String propertyKey = key.toString();
            if (propertyKey.startsWith("bus.health.") && !_HEALTH_PROPERTIES_FILE.equals(propertyKey)) {
                config.setProperty(propertyKey, value.toString());
            }
        });
    }

    /**
     * Converts an environment variable name to a configuration property key.
     *
     * @param envKey The environment variable name.
     * @return The corresponding configuration property key.
     */
    static String envKeyToProperty(String envKey) {
        return StringKit.toLowerCase(envKey).replace(Symbol.C_UNDERLINE, Symbol.C_DOT);
    }

    /**
     * Retrieves the property value associated with the specified key.
     *
     * @param key The property key.
     * @return The property value if it exists; otherwise, {@code null}.
     */
    public static String get(String key) {
        return getConfig().getProperty(key);
    }

    /**
     * Retrieves the string property value associated with the specified key.
     *
     * @param key The property key.
     * @param def The default value.
     * @return The property value, or the default value if not found.
     */
    public static String get(String key, String def) {
        return getConfig().getProperty(key, def);
    }

    /**
     * Retrieves the integer property value associated with the specified key.
     *
     * @param key The property key.
     * @param def The default value.
     * @return The property value, or the default value if not found.
     */
    public static int get(String key, int def) {
        String value = getConfig().getProperty(key);
        return value == null ? def : Parsing.parseIntOrDefault(value, def);
    }

    /**
     * Retrieves the double property value associated with the specified key.
     *
     * @param key The property key.
     * @param def The default value.
     * @return The property value, or the default value if not found.
     */
    public static double get(String key, double def) {
        String value = getConfig().getProperty(key);
        return value == null ? def : Parsing.parseDoubleOrDefault(value, def);
    }

    /**
     * Retrieves the boolean property value associated with the specified key.
     *
     * @param key The property key.
     * @param def The default value.
     * @return The property value, or the default value if not found.
     */
    public static boolean get(String key, boolean def) {
        String value = getConfig().getProperty(key);
        return value == null ? def : Boolean.parseBoolean(value);
    }

    /**
     * Sets the specified property, overriding any existing value. If the given value is {@code null}, the property is
     * removed.
     *
     * @param key The property key.
     * @param val The new value.
     */
    public static void set(String key, Object val) {
        if (val == null) {
            getConfig().remove(key);
        } else {
            getConfig().setProperty(key, val.toString());
        }
    }

    /**
     * Resets the specified property to its default value.
     *
     * @param key The property key.
     */
    public static void remove(String key) {
        getConfig().remove(key);
    }

    /**
     * Clears the configuration.
     */
    public static void clear() {
        getConfig().clear();
    }

    /**
     * Loads the given {@link java.util.Properties} into the global configuration.
     *
     * @param properties The new properties to load.
     */
    public static void load(Properties properties) {
        if (properties == null || properties.isEmpty()) {
            return;
        }
        getConfig().putAll(properties);
        Logger.debug(false, "Health", "Health configuration merged: propertyCount={}", properties.size());
    }

    /**
     * Reads a configuration file from the classpath and returns its properties.
     *
     * @param fileName The name of the file.
     * @return A {@link java.util.Properties} object containing the properties.
     */
    public static Properties readProperties(String fileName) {
        return new Props(Normal.META_INF + "/health/" + fileName);
    }

}
