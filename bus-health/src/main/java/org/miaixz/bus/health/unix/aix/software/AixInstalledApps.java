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
package org.miaixz.bus.health.unix.aix.software;

import java.util.*;
import java.util.regex.Pattern;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.software.ApplicationInfo;

/**
 * Queries installed applications on AIX operating systems.
 * <p>
 * This class provides methods to retrieve information about installed software by executing the AIX-specific
 * {@code lslpp} command and parsing its output.
 * </p>
 *
 * @author Kimi Liu
 */
public class AixInstalledApps {

    /**
     * A four-digit YYWW build date.
     */
    private static final Pattern YYWW_DATE = Pattern.compile("\\d{4}");

    /**
     * Constructs a new AixInstalledApps instance.
     */
    public AixInstalledApps() {
        // No initialization required.
    }

    /**
     * Queries the installed apps.
     *
     * @return the query installed apps result
     */
    public static List<ApplicationInfo> queryInstalledApps() {
        // https://www.ibm.com/docs/en/aix/7.1.0?topic=l-lslpp-command
        List<String> output = Executor.runNative("lslpp -Lc");
        return parseAixAppInfo(output);
    }

    /**
     * Parses the aix app info.
     *
     * @param lines the lines
     * @return the parse aix app info result
     */
    private static List<ApplicationInfo> parseAixAppInfo(List<String> lines) {
        Set<ApplicationInfo> appInfoSet = new LinkedHashSet<>();
        String architecture = System.getProperty("os.arch");
        boolean isFirstLine = true;
        for (String line : lines) {
            if (isFirstLine) {
                isFirstLine = false;
                continue; // Skip the first line as it consists column names
            }
            // Sample output: (1) devices.chrp.IBM.lhca:devices.chrp.IBM.lhca.rte:7.1.5.30: : :C:F:Infiniband Logical
            // HCA Runtime Environment: : : : : : :0:0:/:1837 (2) bash:bash-5.0.18-1:5.0.18-1: : :C:R:The GNU Bourne
            // Again shell (bash) version 5.0.18: :/bin/rpm -e bash: : : : :0: :(none):Fri Sep 18 15:53:11 2020
            // Split by the colon character and keep empty fields.
            // Preserve the colons in the final RPM timestamp.
            String[] parts = line.split(Symbol.COLON, 18);
            if (parts.length < 18) {
                continue;
            }
            String name = Parsing.getStringValueOrUnknown(parts[0]);
            if (name.equals(Normal.UNKNOWN)) {
                continue;
            }
            String version = Parsing.getStringValueOrUnknown(parts[2]);
            String vendor = Normal.UNKNOWN; // lslpp command does not provide vendor info, hence, assigning as
            // unknown
            // Build Date is of two formats YYWW and EEE MMM ppd HH:mm:ss yyyy
            String buildDate = Parsing.getStringValueOrUnknown(parts[17].trim());
            long timestamp = 0;
            if (!buildDate.equals(Normal.UNKNOWN)) {
                if (YYWW_DATE.matcher(buildDate).matches()) {
                    // Use the Monday of the ISO build week.
                    String isoWeekString = "20" + buildDate.substring(0, 2) + "-W" + buildDate.substring(2) + "-1";
                    timestamp = Parsing.parseIsoWeekDateToEpoch(isoWeekString);
                } else {
                    timestamp = Parsing.parseDateToEpoch(buildDate, "EEE MMM ppd HH:mm:ss yyyy");
                }
            }
            String description = Parsing.getStringValueOrUnknown(parts[7].trim());
            String installPath = Parsing.getStringValueOrUnknown(parts[16].trim());
            Map<String, String> additionalInfo = new LinkedHashMap<>();
            additionalInfo.put("architecture", architecture);
            additionalInfo.put("description", description);
            additionalInfo.put("installPath", installPath);
            ApplicationInfo app = new ApplicationInfo(name, version, vendor, timestamp, additionalInfo);
            appInfoSet.add(app);
        }

        return new ArrayList<>(appInfoSet);
    }

}
