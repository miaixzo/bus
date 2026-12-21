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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Fields;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Executor;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.health.builtin.software.ApplicationInfo;
import org.miaixz.bus.logger.Logger;

/**
 * The mac installed apps class.
 *
 * @author Kimi Liu
 */
public class MacInstalledApps {

    /**
     * The opening XML string tag.
     */
    private static final String TAG_STRING_OPEN = "<string>";

    /**
     * The closing XML string tag.
     */
    private static final String TAG_STRING_CLOSE = "</string>";

    /**
     * The opening XML array tag.
     */
    private static final String TAG_ARRAY_OPEN = "<array>";

    /**
     * The closing XML array tag.
     */
    private static final String TAG_ARRAY_CLOSE = "</array>";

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
            List<Map<String, String>> plistValues = parseItems(String.join(Normal.EMPTY, output));

            if (!plistValues.isEmpty()) {
                Set<ApplicationInfo> appInfoSet = new LinkedHashSet<>();

                for (Map<String, String> dictValues : plistValues) {
                    try {
                        String vendor = resolveVendor(
                                Parsing.getStringValueOrUnknown(dictValues.get("obtained_from")),
                                Parsing.getStringValueOrUnknown(dictValues.get("signed_by")));

                        String version = dictValues.get("version");

                        String lastModified = dictValues.get("lastModified");
                        long lastModifiedEpoch = Parsing.parseDateToEpoch(lastModified, Fields.UTC);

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
                                String xml = String.join(Normal.EMPTY, output);
                                String getInfoString = readStringValue(xml, "CFBundleGetInfoString");
                                if (getInfoString != null && !getInfoString.isEmpty()) {
                                    additionalInfo.put("Get Info String", getInfoString);
                                }
                                if (version == null || version.isEmpty()) {
                                    version = readStringValue(xml, "CFBundleVersion");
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

    /**
     * Parses the items.
     *
     * @param xml the xml
     * @return the parse items result
     */
    static List<Map<String, String>> parseItems(String xml) {
        if (xml == null) {
            return Collections.emptyList();
        }

        Matcher m = Pattern.compile("<key>\\s*_items\\s*</key>").matcher(xml);
        if (!m.find()) {
            return Collections.emptyList();
        }

        int arrayOpen = xml.indexOf(TAG_ARRAY_OPEN, m.end());
        if (arrayOpen < 0) {
            return Collections.emptyList();
        }

        String arrayBody = extractBalancedInner(xml, arrayOpen, TAG_ARRAY_OPEN, TAG_ARRAY_CLOSE);
        if (arrayBody == null) {
            return Collections.emptyList();
        }

        return Collections.unmodifiableList(
                extractTopLevelBlocks(arrayBody, "<dict>", "</dict>").stream().map(MacInstalledApps::parseDict)
                        .collect(Collectors.toList()));
    }

    /**
     * Parses the dict.
     *
     * @param dictInner the dict inner
     * @return the parse dict result
     */
    static Map<String, String> parseDict(String dictInner) {
        Map<String, String> map = new LinkedHashMap<>();
        int pos = 0;
        while (true) {
            int kStart = dictInner.indexOf("<key>", pos);
            if (kStart < 0) {
                break;
            }
            int kEnd = dictInner.indexOf("</key>", kStart + 5);
            if (kEnd < 0) {
                break;
            }

            String key = unescape(dictInner.substring(kStart + 5, kEnd).trim());
            int vOpen = dictInner.indexOf(Symbol.C_LT, kEnd + 6);
            if (vOpen < 0) {
                break;
            }

            String val;
            if (startsWith(dictInner, vOpen, TAG_STRING_OPEN)) {
                int close = dictInner.indexOf(TAG_STRING_CLOSE, vOpen);
                if (close < 0) {
                    break;
                }
                val = unescape(dictInner.substring(vOpen + TAG_STRING_OPEN.length(), close));
                pos = close + TAG_STRING_CLOSE.length();
            } else if (startsWith(dictInner, vOpen, "<date>")) {
                int close = dictInner.indexOf("</date>", vOpen);
                if (close < 0) {
                    break;
                }
                val = dictInner.substring(vOpen + "<date>".length(), close).trim();
                pos = close + "</date>".length();
            } else if (startsWith(dictInner, vOpen, TAG_ARRAY_OPEN)) {
                pos = balancedEnd(dictInner, vOpen, TAG_ARRAY_OPEN, TAG_ARRAY_CLOSE);
                if (pos < 0) {
                    break;
                }
                val = Parsing.getStringValueOrEmpty(
                        parseStringArray(
                                dictInner.substring(vOpen + TAG_ARRAY_OPEN.length(), pos - TAG_ARRAY_CLOSE.length())));
            } else if (startsWith(dictInner, vOpen, "<dict>")) {
                pos = balancedEnd(dictInner, vOpen, "<dict>", "</dict>");
                if (pos < 0) {
                    break;
                }
                continue;
            } else {
                // other irrelevant tags: go to next tag
                pos = vOpen + 1;
                continue;
            }

            map.put(key, val);
        }
        return map;
    }

    /**
     * Parses the string array.
     *
     * @param arrayInner the array inner
     * @return the parse string array result
     */
    static String parseStringArray(String arrayInner) {
        int lt = arrayInner.indexOf(Symbol.C_LT);
        if (lt >= 0) {
            if (startsWith(arrayInner, lt, TAG_STRING_OPEN)) {
                String inner = extractSimpleInner(arrayInner, lt, TAG_STRING_OPEN, TAG_STRING_CLOSE);
                return unescape(inner);
            }
        }
        return null;
    }

    /**
     * Returns the starts with result.
     *
     * @param s   the s
     * @param pos the pos
     * @param tag the tag
     * @return the starts with result
     */
    private static boolean startsWith(String s, int pos, String tag) {
        int end = pos + tag.length();
        return end <= s.length() && s.regionMatches(false, pos, tag, 0, tag.length());
    }

    /**
     * Returns the extract simple inner result.
     *
     * @param s        the s
     * @param openPos  the open pos
     * @param openTag  the open tag
     * @param closeTag the close tag
     * @return the extract simple inner result
     */
    private static String extractSimpleInner(String s, int openPos, String openTag, String closeTag) {
        int start = s.indexOf(openTag, openPos);
        if (start < 0) {
            return Normal.EMPTY;
        }
        int end = s.indexOf(closeTag, start + openTag.length());
        if (end < 0) {
            return Normal.EMPTY;
        }
        return s.substring(start + openTag.length(), end);
    }

    /**
     * Returns the extract balanced inner result.
     *
     * @param s        the s
     * @param openPos  the open pos
     * @param openTag  the open tag
     * @param closeTag the close tag
     * @return the extract balanced inner result
     */
    private static String extractBalancedInner(String s, int openPos, String openTag, String closeTag) {
        int end = balancedEnd(s, openPos, openTag, closeTag);
        return end < 0 ? null : s.substring(openPos + openTag.length(), end - closeTag.length());
    }

    /**
     * Finds the end of a block, accounting for nested occurrences of the same tag.
     *
     * @param s        the text to scan
     * @param openPos  the start of the opening tag
     * @param openTag  the opening tag
     * @param closeTag the closing tag
     * @return the index just past the matching closing tag, or {@code -1}
     */
    private static int balancedEnd(String s, int openPos, String openTag, String closeTag) {
        int pos = openPos;
        if (!startsWith(s, pos, openTag)) {
            return -1;
        }
        pos += openTag.length();
        int depth = 1;
        while (pos < s.length()) {
            int nextOpen = s.indexOf(openTag, pos);
            int nextClose = s.indexOf(closeTag, pos);
            if (nextClose == -1) {
                return -1;
            }
            if (nextOpen != -1 && nextOpen < nextClose) {
                depth++;
                pos = nextOpen + openTag.length();
            } else {
                depth--;
                pos = nextClose + closeTag.length();
                if (depth == 0) {
                    return pos;
                }
            }
        }
        return -1;
    }

    /**
     * Returns the extract top level blocks result.
     *
     * @param containerInner the container inner
     * @param openTag        the open tag
     * @param closeTag       the close tag
     * @return the extract top level blocks result
     */
    private static List<String> extractTopLevelBlocks(String containerInner, String openTag, String closeTag) {
        List<String> blocks = new ArrayList<>();
        int pos = 0;
        while (true) {
            int open = containerInner.indexOf(openTag, pos);
            if (open < 0) {
                break;
            }
            int end = balancedEnd(containerInner, open, openTag, closeTag);
            if (end < 0) {
                break;
            }
            blocks.add(containerInner.substring(open + openTag.length(), end - closeTag.length()));
            pos = end;
        }
        return blocks;
    }

    /**
     * Returns the unescape result.
     *
     * @param s the s
     * @return the unescape result
     */
    static String unescape(String s) {
        return s.replace("&lt;", Symbol.LT).replace("&gt;", Symbol.GT).replace("&quot;", Symbol.DOUBLE_QUOTES)
                .replace("&apos;", Symbol.SINGLE_QUOTE).replace("&amp;", Symbol.AND);
    }

    /**
     * Reads the string value.
     *
     * @param xml     the xml
     * @param keyName the key name
     * @return the read string value result
     */
    private static String readStringValue(String xml, String keyName) {
        int i = xml.indexOf("<key>" + keyName + "</key>");
        if (i > 0) {
            i = xml.indexOf(TAG_STRING_OPEN, i);
            if (i > 0) {
                i += TAG_STRING_OPEN.length();
                int e = xml.indexOf(TAG_STRING_CLOSE, i);
                if (e > 0) {
                    return xml.substring(i, e);
                }
            }
        }
        return null;
    }

}
