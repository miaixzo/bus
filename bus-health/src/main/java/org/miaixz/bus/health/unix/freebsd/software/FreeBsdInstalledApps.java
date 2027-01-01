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
package org.miaixz.bus.health.unix.freebsd.software;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.software.ApplicationInfo;

/**
 * Queries the packages installed on FreeBSD and DragonFly BSD from {@code pkg}, the package manager both use.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public final class FreeBsdInstalledApps {

    /**
     * Name, version, install time in seconds, origin, flat size in bytes, ABI, homepage and maintainer, then the
     * comment last because it is free text that may itself contain the separator.
     */
    private static final String PKG_QUERY = "pkg query %n|%v|%t|%o|%sb|%q|%w|%m|%c";

    /**
     * Private constructor for the FreeBSD application inventory.
     */
    private FreeBsdInstalledApps() {
        // No initialization required.
    }

    /**
     * Queries {@code pkg} for the installed packages. Reading the package database needs no privilege.
     *
     * @return the installed applications, or an empty list if {@code pkg} is not installed
     */
    public static List<ApplicationInfo> queryInstalledApps() {
        return parsePkgQuery(Executor.runNative(PKG_QUERY));
    }

    /**
     * Parses the output of {@code pkg query} in the format {@link #PKG_QUERY} requests. Package-private for testing.
     * <p>
     * The maintainer is the vendor, as a Debian package's maintainer is on Linux, and the install time is the
     * timestamp.
     *
     * @param lines the lines emitted by {@code pkg query}
     * @return the installed applications
     */
    static List<ApplicationInfo> parsePkgQuery(List<String> lines) {
        List<ApplicationInfo> apps = new ArrayList<>();
        for (String line : lines) {
            String[] parts = line.split("\\|", Normal._9);
            if (parts.length < Normal._9 || parts[Normal._0].isEmpty()) {
                continue;
            }
            Map<String, String> additionalInfo = new LinkedHashMap<>();
            additionalInfo.put("architecture", Parsing.getStringValueOrUnknown(parts[Normal._5]));
            additionalInfo.put("installedSize", String.valueOf(Parsing.parseLongOrDefault(parts[Normal._4], 0L)));
            additionalInfo.put("source", Parsing.getStringValueOrUnknown(parts[Normal._3]));
            // pkg prints UNKNOWN for a port that names no homepage
            additionalInfo.put("homepage", Parsing.getStringValueOrUnknown(parts[Normal._6]));
            additionalInfo.put("description", Parsing.getStringValueOrUnknown(parts[Normal._8]));
            apps.add(
                    new ApplicationInfo(parts[Normal._0], parts[Normal._1], parts[Normal._7],
                            Parsing.parseLongOrDefault(parts[Normal._2], 0L) * Normal._1000, additionalInfo));
        }
        return apps;
    }

}
