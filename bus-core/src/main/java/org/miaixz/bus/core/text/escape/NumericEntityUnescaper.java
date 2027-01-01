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
package org.miaixz.bus.core.text.escape;

import java.io.Serial;

import org.miaixz.bus.core.text.replacer.StringReplacer;
import org.miaixz.bus.core.xyz.CharKit;

/**
 * Unescaper for numeric entities, such as {@code &#123;} or {@code &#xABC;}. This class handles both decimal and
 * hexadecimal numeric character references.
 *
 * @author Kimi Liu
 */
public class NumericEntityUnescaper extends StringReplacer {

    @Serial
    private static final long serialVersionUID = 2538193556136L;

    /**
     * Constructs a new NumericEntityUnescaper instance.
     */
    public NumericEntityUnescaper() {
        // No initialization required.
    }

    /**
     * Replaces a numeric entity with its Unicode character, combining adjacent high/low surrogate entities. Lone
     * surrogates and invalid code points remain unchanged.
     *
     * @param text The text to be unescaped.
     * @param pos  The current position in the text.
     * @param out  The {@link StringBuilder} to which the unescaped character is appended.
     * @return The number of characters consumed from the input text if a numeric entity was found and unescaped,
     *         otherwise 0.
     */
    @Override
    protected int replace(final CharSequence text, final int pos, final StringBuilder out) {
        final long entity = parseEntity(text, pos);
        if (entity == 0) {
            return 0;
        }

        int entityValue = (int) (entity >>> 32);
        int consumed = (int) entity;
        if (entityValue >= Character.MIN_HIGH_SURROGATE && entityValue <= Character.MAX_HIGH_SURROGATE) {

            final long lowEntity = parseEntity(text, pos + consumed);
            final int lowValue = (int) (lowEntity >>> 32);
            if (lowEntity != 0 && lowValue >= Character.MIN_LOW_SURROGATE && lowValue <= Character.MAX_LOW_SURROGATE) {
                entityValue = Character.toCodePoint((char) entityValue, (char) lowValue);
                consumed += (int) lowEntity;
            }
        }

        if (!Character.isValidCodePoint(entityValue)
                || (entityValue >= Character.MIN_SURROGATE && entityValue <= Character.MAX_SURROGATE)) {

            return 0;
        }
        out.appendCodePoint(entityValue);
        return consumed;
    }

    /**
     * Parses a semicolon-terminated decimal or hexadecimal character reference.
     *
     * @param text the source text
     * @param pos  the start offset
     * @return the numeric value in the upper 32 bits and consumed count in the lower 32 bits; zero for malformed input.
     *         Packing the result avoids allocating a temporary array for each character reference.
     */
    private static long parseEntity(final CharSequence text, final int pos) {
        final int len = text.length();

        if (pos >= len - 2 || text.charAt(pos) != '&' || text.charAt(pos + 1) != '#') {
            return 0;
        }

        int start = pos + 2;
        boolean isHex = false;
        final char firstChar = text.charAt(start);
        if (firstChar == 'x' || firstChar == 'X') {
            start++;
            isHex = true;
        }

        if (start == len) {
            return 0;
        }

        int end = start;
        while (end < len && CharKit.isHexChar(text.charAt(end))) {
            end++;
        }
        if (end == len || text.charAt(end) != ';') {
            return 0;
        }

        final int entityValue;
        try {
            entityValue = Integer.parseInt(text.subSequence(start, end).toString(), isHex ? 16 : 10);
        } catch (final NumberFormatException nfe) {
            return 0;
        }
        return ((long) entityValue << 32) | (end - pos + 1L);
    }

}
