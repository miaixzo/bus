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
package org.miaixz.bus.health.mac.software;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.*;

import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.software.ApplicationInfo;
import org.miaixz.bus.health.mac.Plist;
import org.miaixz.bus.logger.Logger;

/**
 * The mac installed apps class.
 *
 * @author Kimi Liu
 */
public class MacInstalledApps {

    /**
     * Creates a new MacInstalledApps instance.
     */
    public MacInstalledApps() {
        // No initialization required.
    }

    /**
     * Queries the installed apps.
     *
     * @return the query installed apps result
     */
    public static List<ApplicationInfo> queryInstalledApps() {
        List<String> output = Executor.runNative("system_profiler -xml SPApplicationsDataType");

        try {
            List<Map<String, String>> plistValues = parseItems(Plist.parse(output));

            if (!plistValues.isEmpty()) {
                Set<ApplicationInfo> appInfoSet = new LinkedHashSet<>();

                for (Map<String, String> dictValues : plistValues) {
                    try {
                        String vendor = resolveVendor(
                                Parsing.getStringValueOrUnknown(dictValues.get("obtained_from")),
                                Parsing.getStringValueOrUnknown(dictValues.get("signed_by")));

                        String version = dictValues.get("version");

                        String lastModified = dictValues.get("lastModified");
                        long lastModifiedEpoch = Parsing.parseDateToEpoch(lastModified, "yyyy-MM-dd'T'HH:mm:ssX");

                        Map<String, String> additionalInfo = new LinkedHashMap<>();
                        additionalInfo.put("Kind", Parsing.getStringValueOrUnknown(dictValues.get("arch_kind")));
                        String location = Parsing.getStringValueOrUnknown(dictValues.get("path"));
                        additionalInfo.put("Location", location);
                        if (!Normal.UNKNOWN.equals(location)) {
                            File appPlistFile = new File(location, "/Contents/Info.plist");
                            if (appPlistFile.exists()) {
                                if ("bplist00".equals(new String(readFirstBytes(appPlistFile), Charset.UTF_8))) {
                                    // convert binary plist to xml
                                    output = Executor.runNative(
                                            new String[] { "plutil", "-convert", "xml1", "-o", Symbol.MINUS,
                                                    appPlistFile.getAbsolutePath() });
                                } else {
                                    output = Builder.readFile(appPlistFile.getAbsolutePath());
                                }
                                Object xml = Plist.parse(output);
                                String getInfoString = Plist.asString(Plist.find(xml, "CFBundleGetInfoString"));
                                if (getInfoString != null && !getInfoString.isEmpty()) {
                                    additionalInfo.put("Get Info String", getInfoString);
                                }
                                if (version == null || version.isEmpty()) {
                                    version = Plist.asString(Plist.find(xml, "CFBundleVersion"));
                                }
                            }
                        }

                        if (version == null || version.isEmpty()) {
                            version = Normal.UNKNOWN;
                        }

                        appInfoSet.add(
                                new ApplicationInfo(dictValues.get("_name"), version, vendor, lastModifiedEpoch,
                                        additionalInfo));
                    } catch (Exception e) {
                        Logger.trace(
                                false,
                                "Health",
                                "Unable to parse dict values: " + e.getClass().getSimpleName() + " - " + dictValues,
                                e);
                    }
                }

                return new ArrayList<>(appInfoSet);
            }
        } catch (Exception e) {
            Logger.trace(false, "Health", "Unable to read installed apps: " + e.getClass().getSimpleName(), e);
        }
        return Collections.emptyList();
    }

    /**
     * Reads the application dictionaries in the first profiler item array.
     *
     * @param plist The parsed property list.
     * @return Application fields in the order reported.
     */
    static List<Map<String, String>> parseItems(Object plist) {
        List<Map<String, String>> items = new ArrayList<>();
        for (Object item : Plist.asArray(Plist.find(plist, "_items"))) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : Plist.asDict(item).entrySet()) {
                Object value = entry.getValue();
                if (value instanceof String) {
                    values.put(entry.getKey(), (String) value);
                } else if (value instanceof List) {
                    List<Object> array = Plist.asArray(value);
                    values.put(entry.getKey(), array.isEmpty() ? Normal.EMPTY : Plist.asString(array.get(0)));
                }
            }
            items.add(Collections.unmodifiableMap(values));
        }
        return Collections.unmodifiableList(items);
    }

    /**
     * Resolves the vendor from the application source and signer.
     *
     * @param obtainedFrom the obtained-from value
     * @param signedBy     the signed-by value
     * @return the resolved vendor
     */
    static String resolveVendor(String obtainedFrom, String signedBy) {
        if ("apple".equals(obtainedFrom)) {
            obtainedFrom = "Apple";
        } else if ("mac_app_store".equals(obtainedFrom)) {
            obtainedFrom = "App Store";
        }
        if ("identified_developer".equals(obtainedFrom)) {
            if (signedBy.startsWith("Developer ID Application: ")) {
                return signedBy.substring(26);
            }
            return signedBy;
        } else if (Normal.UNKNOWN.equals(obtainedFrom) && !Normal.UNKNOWN.equals(signedBy)) {
            return signedBy;
        }
        return obtainedFrom;
    }

    /**
     * Reads the first bytes.
     *
     * @param file the file
     * @return the read first bytes result
     * @throws IOException if the io exception condition occurs
     */
    private static byte[] readFirstBytes(File file) throws IOException {
        byte[] buffer = new byte[8];
        try (FileInputStream fis = new FileInputStream(file)) {
            int bytesRead = fis.read(buffer);
            if (bytesRead < buffer.length) {
                byte[] result = new byte[Math.max(0, bytesRead)];
                System.arraycopy(buffer, 0, result, 0, result.length);
                return result;
            }
            return buffer;
        }
    }

}
