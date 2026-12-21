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
package org.miaixz.bus.health.unix.openbsd.software;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToLongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.software.ApplicationInfo;

/**
 * Queries the packages installed on OpenBSD from {@code pkg_info}.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public final class OpenBsdInstalledApps {

    /**
     * OpenBSD's package database: one directory per installed package, named for it.
     */
    private static final String OPENBSD_PKG_DB = "/var/db/pkg";

    /**
     * A {@code pkg_info} line: the full package name, then its comment after one or more spaces.
     */
    private static final Pattern PKG_INFO_LINE = Pattern.compile("(\\S++)\\s++(.*+)");
    /**
     * OpenBSD's rule from packages-specs(7): the version starts at the first dash followed by a digit, and may carry a
     * flavor after it, as in {@code vim-9.1.1-no_x11}.
     */
    private static final Pattern OPENBSD_NAME = Pattern.compile("([^-]++(?:-(?!\\d)[^-]*+)*+)-(\\d.*+)");

    /**
     * Private constructor for the OpenBSD application inventory.
     */
    private OpenBsdInstalledApps() {
        // No initialization required.
    }

    /**
     * Queries {@code pkg_info} for the installed packages. Neither the command nor the package database needs
     * privilege.
     *
     * @return the installed applications
     */
    public static List<ApplicationInfo> queryInstalledApps() {
        return parsePkgInfo(Executor.runNative("pkg_info"), pkg -> new File(OPENBSD_PKG_DB, pkg).lastModified());
    }

    /**
     * Parses the output of {@code pkg_info}. Package-private for testing.
     * <p>
     * OpenBSD versions may include a flavor after a further dash. The package database directory modification time is
     * used as the installation timestamp.
     *
     * @param lines       the lines emitted by {@code pkg_info}
     * @param installTime the modification time in milliseconds of a package's database directory, or 0 if it has none
     * @return the installed applications
     */
    static List<ApplicationInfo> parsePkgInfo(List<String> lines, ToLongFunction<String> installTime) {
        List<ApplicationInfo> apps = new ArrayList<>();
        for (String line : lines) {
            Matcher m = PKG_INFO_LINE.matcher(line.trim());
            if (!m.matches()) {
                continue;
            }
            String pkg = m.group(Normal._1);
            String name = pkg;
            String version = "";
            Matcher n = OPENBSD_NAME.matcher(pkg);
            if (n.matches()) {
                name = n.group(Normal._1);
                version = n.group(Normal._2);
            }
            Map<String, String> additionalInfo = new LinkedHashMap<>();
            additionalInfo.put("description", Parsing.getStringValueOrUnknown(m.group(Normal._2).trim()));
            apps.add(new ApplicationInfo(name, version, "", installTime.applyAsLong(pkg), additionalInfo));
        }
        return apps;
    }

}
