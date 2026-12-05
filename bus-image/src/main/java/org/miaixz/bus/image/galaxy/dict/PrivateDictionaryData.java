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
package org.miaixz.bus.image.galaxy.dict;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.miaixz.bus.image.galaxy.data.VR;

/**
 * Validated immutable lookup arrays for one private creator, including any merged source dictionaries.
 * <p>
 * Tags use signed integer ordering consistently in generation and binary search. Their original 32-bit patterns and
 * reverse aliases are preserved. Arrays are never exposed to callers.
 *
 * @author Kimi Liu
 */
final class PrivateDictionaryData {

    /**
     * Maximum UTF-8 byte count for one string or entry count for one lookup array accepted from the resource.
     */
    private static final int MAX_ITEMS = 1 << 20;
    /**
     * Whether repeating overlay groups require group normalization instead of private-block normalization.
     */
    private final boolean repeatingGroups;
    /**
     * Sorted canonical tag bit patterns.
     */
    private final int[] tags;
    /**
     * Value representations parallel to tags.
     */
    private final VR[] vrs;
    /**
     * Keywords parallel to tags.
     */
    private final String[] keywords;
    /**
     * Sorted case-sensitive keyword and alias names.
     */
    private final String[] aliases;
    /**
     * Original unbound tag values parallel to aliases.
     */
    private final int[] aliasTags;

    /**
     * Decodes a complete creator block and rejects malformed or ambiguous lookup tables.
     *
     * @param block serialized creator data
     * @throws IOException if a count, rule, string, VR, ordering or reverse reference is invalid
     */
    PrivateDictionaryData(byte[] block) throws IOException {
        try (var input = new DataInputStream(new ByteArrayInputStream(block))) {
            int rule = input.readInt();
            if (rule != 0 && rule != 1)
                throw new IOException("Unknown private tag rule: " + rule);
            repeatingGroups = rule == 1;
            int sources = readCount(input);
            if (sources == 0)
                throw new IOException("Missing private dictionary provenance");
            for (int i = 0; i < sources; i++) {
                if (readString(input).isEmpty())
                    throw new IOException("Empty source dictionary identifier");
            }
            int count = readCount(input);
            if (count > input.available() / 10)
                throw new IOException("Invalid private tag count");
            tags = new int[count];
            vrs = new VR[count];
            keywords = new String[count];
            for (int i = 0; i < count; i++) {
                int tag = input.readInt();
                if (normalize(tag) != tag || (i != 0 && Integer.compare(tags[i - 1], tag) >= 0))
                    throw new IOException("Unsorted or noncanonical private tag");
                tags[i] = tag;
                vrs[i] = VR.valueOf(input.readUnsignedShort());
                if (vrs[i] == null)
                    throw new IOException("Invalid private value representation");
                keywords[i] = readString(input);
            }
            count = readCount(input);
            if (count > input.available() / 8)
                throw new IOException("Invalid private alias count");
            aliases = new String[count];
            aliasTags = new int[count];
            for (int i = 0; i < count; i++) {
                String name = readString(input);
                if (name.isEmpty() || (i != 0 && aliases[i - 1].compareTo(name) >= 0))
                    throw new IOException("Unsorted or empty private alias");
                aliases[i] = name;
                aliasTags[i] = input.readInt();
                if (Arrays.binarySearch(tags, normalize(aliasTags[i])) < 0)
                    throw new IOException("Private alias references an absent tag");
            }
            if (input.read() != -1)
                throw new IOException("Trailing private dictionary data");
        }
    }

    /**
     * Reads a bounded nonnegative count.
     *
     * @param input source stream
     * @return a validated count
     * @throws IOException if the count is truncated or outside the accepted range
     */
    static int readCount(DataInputStream input) throws IOException {
        int count = input.readInt();
        if (count < 0 || count > MAX_ITEMS)
            throw new IOException("Invalid private dictionary count: " + count);
        return count;
    }

    /**
     * Reads a length-prefixed strict UTF-8 string, independently of platform encodings.
     *
     * @param input source stream backed by a bounded byte array
     * @return the decoded string
     * @throws IOException if the length, contents or UTF-8 encoding is invalid
     */
    static String readString(DataInputStream input) throws IOException {
        int length = readCount(input);
        if (length > input.available())
            throw new IOException("Truncated private dictionary string");
        byte[] bytes = input.readNBytes(length);
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }

    /**
     * Removes the variable private block or repeating-group bits using the source dictionary's rule.
     *
     * @param tag encoded DICOM tag
     * @return the canonical lookup key
     */
    private int normalize(int tag) {
        int group = tag & 0xFFE00000;
        return tag & (repeatingGroups && (group == 0x60000000 || group == 0x70000000) ? 0xFFE0FFFF : 0xFFFF00FF);
    }

    /**
     * Finds a tag's value representation.
     *
     * @param tag encoded DICOM tag
     * @return its VR or UN when absent
     */
    VR vrOf(int tag) {
        int index = Arrays.binarySearch(tags, normalize(tag));
        return index < 0 ? VR.UN : vrs[index];
    }

    /**
     * Finds a tag's keyword.
     *
     * @param tag encoded DICOM tag
     * @return its keyword or an empty string when absent
     */
    String keywordOf(int tag) {
        int index = Arrays.binarySearch(tags, normalize(tag));
        return index < 0 ? "" : keywords[index];
    }

    /**
     * Finds the original tag associated with a case-sensitive keyword or alias.
     *
     * @param keyword keyword or alias, possibly null
     * @return the original tag bit pattern or -1 when absent
     */
    int tagForKeyword(String keyword) {
        int index = keyword == null ? -1 : Arrays.binarySearch(aliases, keyword);
        return index < 0 ? -1 : aliasTags[index];
    }

}
