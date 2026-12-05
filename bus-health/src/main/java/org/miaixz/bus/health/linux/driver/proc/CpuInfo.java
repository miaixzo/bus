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
package org.miaixz.bus.health.linux.driver.proc;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.miaixz.bus.core.center.regex.Pattern;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.core.lang.tuple.Tuple;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.linux.ProcPath;

/**
 * Reads CPU info from {@code /proc/cpuinfo}
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class CpuInfo {

    /**
     * Constructs a new CpuInfo instance.
     */
    public CpuInfo() {
        // No initialization required.
    }

    /**
     * Gets the CPU manufacturer from {@code /proc/cpuinfo}
     *
     * @return The manufacturer if known, null otherwise
     */
    public static String queryCpuManufacturer() {
        return queryCpuManufacturer(Builder.readFile(ProcPath.CPUINFO));
    }

    /**
     * Parse the CPU manufacturer from {@code /proc/cpuinfo} lines.
     *
     * @param cpuInfo lines from {@code /proc/cpuinfo}
     * @return The manufacturer if known, null otherwise
     */
    static String queryCpuManufacturer(List<String> cpuInfo) {
        for (String line : cpuInfo) {
            if (line.startsWith("CPU implementer")) {
                String key = String.format(Locale.ROOT, "hw_impl.0x%02x", Parsing.parseLastInt(line, Normal._0));
                return Builder.readProperties(Builder._ARCHITECTURE_PROPERTIES).getProperty(key);
            }
        }
        return null;
    }

    /**
     * Gets the board manufacturer, model, version, and serial number from {@code /proc/cpuinfo}
     *
     * @return A tuple of strings for manufacturer, model, version, and serial number. Each one may be null if unknown.
     */
    public static Tuple queryBoardInfo() {
        return queryBoardInfo(Builder.readFile(ProcPath.CPUINFO));
    }

    /**
     * Parse board info from {@code /proc/cpuinfo} lines.
     *
     * @param cpuInfo lines from {@code /proc/cpuinfo}
     * @return A tuple of strings for manufacturer, model, version, and serial number.
     */
    static Tuple queryBoardInfo(List<String> cpuInfo) {
        String pcManufacturer = null;
        String pcModel = null;
        String pcVersion = null;
        String pcSerialNumber = null;

        for (String line : cpuInfo) {
            String[] splitLine = Pattern.SPACES_COLON_SPACE_PATTERN.split(line);
            if (splitLine.length < 2) {
                continue;
            }
            switch (splitLine[0]) {
                case "Hardware":
                    pcModel = splitLine[1];
                    break;

                case "Revision":
                    pcVersion = splitLine[1];
                    pcManufacturer = queryBoardManufacturer(pcVersion);
                    break;

                case "Serial":
                    pcSerialNumber = splitLine[1];
                    break;

                default:
                    // Do nothing
            }
        }
        return new Tuple(pcManufacturer, pcModel, pcVersion, pcSerialNumber);
    }

    /**
     * Queries the board manufacturer.
     *
     * @param revision the hexadecimal board revision
     * @return the manufacturer, or {@code null} if the revision does not encode one
     */
    private static String queryBoardManufacturer(String revision) {
        long code = Parsing.hexStringToLong(revision, Normal._0);
        if ((code & 0x80_0000L) == Normal._0) {
            return null;
        }
        switch ((int) (code >> Normal._16) & 0xF) {
            case Normal._0:
                return "Sony UK";

            case Normal._1:
                return "Egoman";

            case Normal._2:
            case Normal._4:
                return "Embest";

            case Normal._3:
                return "Sony Japan";

            case Normal._5:
                return "Stadium";

            default:
                return null;
        }
    }

    /**
     * Queries the feature flags.
     *
     * @return the query feature flags result
     */
    public static List<String> queryFeatureFlags() {
        return queryFeatureFlags(Builder.readFile(ProcPath.CPUINFO));
    }

    /**
     * Parse feature flag lines from {@code /proc/cpuinfo}.
     *
     * @param cpuInfo lines from {@code /proc/cpuinfo}
     * @return deduplicated lines starting with "flags" or "features"
     */
    static List<String> queryFeatureFlags(List<String> cpuInfo) {
        return cpuInfo.stream().filter(f -> {
            String s = StringKit.toLowerCase(f);
            return s.startsWith("flags") || s.startsWith("features") || s.startsWith("isa");
        }).distinct().collect(Collectors.toList());
    }

}
