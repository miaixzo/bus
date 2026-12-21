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
package org.miaixz.bus.health.unix.solaris.software;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.builtin.software.ApplicationInfo;

/**
 * Queries the packages installed on Solaris and illumos from the Image Packaging System, {@code pkg}.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public final class SolarisInstalledApps {

    /**
     * A {@code pkg list -Hv} line: the FMRI {@code pkg://publisher/name@version:timestamp}, then the state flags, as in
     * {@code pkg://solaris/archiver/gnu-tar@1.35-11.4.95.0.1.227.0:20260810T173115Z       i--}.
     */
    private static final Pattern FMRI = Pattern
            .compile("pkg://([^/]++)/([^@\\s]++)@([^:\\s]++):(\\d{8}T\\d{6}Z)\\s++(\\S++)");
    /**
     * The FMRI's timestamp, in ISO 8601 basic format and UTC.
     */
    private static final DateTimeFormatter FMRI_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssX", Locale.ROOT);

    /**
     * Private constructor for the Solaris application inventory.
     */
    private SolarisInstalledApps() {
        // No initialization required.
    }

    /**
     * Queries {@code pkg list} for the installed packages, which needs no privilege.
     *
     * @return the installed applications
     */
    public static List<ApplicationInfo> queryInstalledApps() {
        return parsePkgList(Executor.runNative("pkg list -Hv"));
    }

    /**
     * Parses the output of {@code pkg list -Hv}. Package-private for testing.
     * <p>
     * The publisher, such as {@code solaris} or {@code openindiana.org}, is the vendor. {@code pkg list} does not show
     * when a package was installed, and {@code pkg info}, which does, would cost a further command for every package,
     * so the timestamp is the one in the FMRI, which is when that version of the package was published.
     *
     * @param lines the lines emitted by {@code pkg list -Hv}
     * @return the installed applications
     */
    static List<ApplicationInfo> parsePkgList(List<String> lines) {
        List<ApplicationInfo> apps = new ArrayList<>();
        for (String line : lines) {
            Matcher m = FMRI.matcher(line.trim());
            if (!m.matches()) {
                continue;
            }
            Map<String, String> additionalInfo = new LinkedHashMap<>();
            additionalInfo.put("fmri", line.trim().split("\\s+", 2)[0]);
            additionalInfo.put("state", m.group(Normal._5));
            apps.add(
                    new ApplicationInfo(m.group(Normal._2), m.group(Normal._3), m.group(Normal._1),
                            parseFmriTime(m.group(Normal._4)), additionalInfo));
        }
        return apps;
    }

    /**
     * Parses a package publication timestamp.
     *
     * @param timestamp the FMRI timestamp
     * @return epoch milliseconds, or zero when malformed
     */
    private static long parseFmriTime(String timestamp) {
        try {
            return OffsetDateTime.parse(timestamp, FMRI_TIME).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            return 0L;
        }
    }

}
