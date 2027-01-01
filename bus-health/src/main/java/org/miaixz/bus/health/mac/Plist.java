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
package org.miaixz.bus.health.mac;

import java.util.*;
import java.util.regex.Pattern;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.logger.Logger;

/**
 * Parses XML property lists, such as {@code system_profiler -xml}, a bundle's {@code Info.plist}, or NetBSD's
 * {@code envstat -x}, into a tree of plain values.
 * <p>
 * A dictionary becomes a {@code Map<String, Object>} that keeps its keys in document order, an array becomes a
 * {@code List<Object>}, and every other element becomes a {@code String}: a {@code <string>} exactly as written with
 * its entities decoded, its CDATA sections as written and its comments dropped, {@code <integer>}, {@code <real>} and
 * {@code <date>} trimmed, {@code <data>} as its Base64 text without whitespace, and {@code <true/>} and
 * {@code <false/>} as {@code "true"} and {@code "false"}. All of them are unmodifiable.
 * <p>
 * Line breaks are read as XML specifies: a CRLF or a lone CR becomes LF, while a character reference to CR is kept.
 * <p>
 * Parsing is all or nothing: text whose elements cannot all be read as one property list, such as an unknown or
 * unclosed element, a dictionary entry without its value, or a document cut off part way through, yields an empty map
 * rather than a partial tree.
 * <p>
 * It reads property lists; it does not validate XML. The XML declaration, the document type and the {@code <plist>}
 * element's attributes are skipped once their end is found, without checking their syntax, and an entity or character
 * reference that it cannot decode is kept as written.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public final class Plist {

    /**
     * Deeper than any real property list nests, and shallow enough that the recursion cannot exhaust the stack.
     */
    private static final int MAX_DEPTH = Normal._64;

    /**
     * Root element name.
     */
    private static final String PLIST = "plist";

    /**
     * Dictionary element name.
     */
    private static final String DICT = "dict";

    /**
     * Array element name.
     */
    private static final String ARRAY = "array";

    /**
     * Dictionary key element name.
     */
    private static final String KEY = "key";

    /**
     * Optional mark at the beginning of the document.
     */
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    /**
     * Start of an XML comment.
     */
    private static final String COMMENT_OPEN = "<!--";

    /**
     * Start of a literal text section.
     */
    private static final String CDATA_OPEN = "<![CDATA[";

    /**
     * Document type declaration prefix.
     */
    private static final String DOCTYPE = "<!DOCTYPE";

    /**
     * XML whitespace, which is narrower than Java's.
     */
    private static final Pattern XML_SPACES = Pattern.compile("[ \t\r\n]+");

    /**
     * Prevents instantiation.
     */
    private Plist() {
    }

    /**
     * Parses an XML property list.
     *
     * @param xml the property list, with or without its XML declaration, document type and {@code <plist>} element
     * @return the root value: a {@code Map<String, Object>}, a {@code List<Object>} or a {@code String}; or an empty
     *         map if the text cannot be read as a property list
     */
    public static Object parse(String xml) {
        try {
            return new Parser(xml).document();
        } catch (MalformedPlistException e) {
            Logger.trace(false, "Health", "Not a readable property list", e);
            return Collections.emptyMap();
        }
    }

    /**
     * Parses an XML property list read as lines, such as a command's output. The lines are joined with newlines, so a
     * string that spans lines keeps its line breaks.
     *
     * @param lines the lines of the property list
     * @return the root value, as {@link #parse(String)} returns it
     */
    public static Object parse(List<String> lines) {
        return parse(String.join("\n", lines));
    }

    /**
     * Gets a value as a dictionary.
     *
     * @param value a value from a parsed property list
     * @return the dictionary, or an empty map if the value is not one
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> asDict(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : Collections.emptyMap();
    }

    /**
     * Gets a value as an array.
     *
     * @param value a value from a parsed property list
     * @return the array, or an empty list if the value is not one
     */
    @SuppressWarnings("unchecked")
    public static List<Object> asArray(Object value) {
        return value instanceof List ? (List<Object>) value : Collections.emptyList();
    }

    /**
     * Gets a value as a string.
     *
     * @param value a value from a parsed property list
     * @return the string, or an empty string if the value is not one
     */
    public static String asString(Object value) {
        return value instanceof String ? (String) value : Normal.EMPTY;
    }

    /**
     * Finds the value of the first occurrence of a key, searching dictionaries and arrays at every depth in document
     * order.
     *
     * @param root a value from a parsed property list
     * @param key  the key to find
     * @return the value of the first dictionary entry with that key, or {@code null} if there is none
     */
    public static Object find(Object root, String key) {
        if (root instanceof Map) {
            for (Map.Entry<String, Object> entry : asDict(root).entrySet()) {
                if (entry.getKey().equals(key)) {
                    return entry.getValue();
                }
                Object found = find(entry.getValue(), key);
                if (found != null) {
                    return found;
                }
            }
        } else if (root instanceof List) {
            for (Object element : asArray(root)) {
                Object found = find(element, key);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * A recursive-descent parser over one document. It reads only what property lists contain: elements without mixed
     * content, comments, CDATA sections inside values, the XML declaration, and a document type without an internal
     * subset. Line breaks are normalized as XML specifies.
     */
    private static final class Parser {

        /**
         * The source document.
         */
        private final String s;

        /**
         * Offset of the next unread character.
         */
        private int pos;

        /**
         * Reads the property list from a single input string.
         *
         * @param s The source document.
         */
        Parser(String s) {
            // As XML does before parsing, so that a CR written as a character reference is all that remains
            this.s = s.replace("\r\n", "\n").replace('\r', '\n');
        }

        /**
         * Reads the root value and checks the end of the document.
         *
         * @return The parsed property list.
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        Object document() throws MalformedPlistException {
            // A byte-order mark, which a file read as UTF-8 text keeps, can only come first
            if (s.startsWith(BYTE_ORDER_MARK)) {
                pos = BYTE_ORDER_MARK.length();
            }
            skipProlog();
            boolean wrapped = lookingAtPlistElement();
            if (wrapped) {
                Tag plist = readTag();
                if (plist.selfClosing) {
                    throw new MalformedPlistException("empty plist element");
                }
            }
            Object root = value(0);
            if (wrapped) {
                skipMisc();
                expectClose(PLIST);
            }
            skipMisc();
            if (pos < s.length()) {
                throw new MalformedPlistException("text after the root value at " + pos);
            }
            return root;
        }

        /**
         * Reads one value at the specified nesting depth.
         *
         * @param depth Current nesting depth.
         * @return The decoded value.
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private Object value(int depth) throws MalformedPlistException {
            if (depth > MAX_DEPTH) {
                throw new MalformedPlistException("nested deeper than " + MAX_DEPTH);
            }
            skipMisc();
            Tag tag = readTag();
            if (tag.close) {
                throw new MalformedPlistException("unexpected </" + tag.name + "> at " + pos);
            }
            switch (tag.name) {
                case DICT:
                    return tag.selfClosing ? Collections.emptyMap() : dict(depth);

                case ARRAY:
                    return tag.selfClosing ? Collections.emptyList() : array(depth);

                case "string":
                    return tag.selfClosing ? Normal.EMPTY : text(tag.name);

                case "integer":
                case "real":
                case "date":
                    return tag.selfClosing ? Normal.EMPTY : text(tag.name).trim();

                case "data":
                    return tag.selfClosing ? Normal.EMPTY : XML_SPACES.matcher(text(tag.name)).replaceAll(Normal.EMPTY);

                case "true":
                case "false":
                    if (!tag.selfClosing && !text(tag.name).trim().isEmpty()) {
                        throw new MalformedPlistException("content in <" + tag.name + ">");
                    }
                    return tag.name;

                default:
                    throw new MalformedPlistException("unknown element <" + tag.name + ">");
            }
        }

        /**
         * Reads key and value pairs in document order.
         *
         * @param depth Current nesting depth.
         * @return An immutable dictionary.
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private Map<String, Object> dict(int depth) throws MalformedPlistException {
            Map<String, Object> map = new LinkedHashMap<>();
            while (true) {
                skipMisc();
                if (s.startsWith("</", pos)) {
                    expectClose(DICT);
                    return Collections.unmodifiableMap(map);
                }
                Tag key = readTag();
                if (key.close || !KEY.equals(key.name)) {
                    throw new MalformedPlistException("expected <key> but found <" + key.name + ">");
                }
                String name = key.selfClosing ? Normal.EMPTY : text(KEY);
                map.put(name, value(depth + 1));
            }
        }

        /**
         * Reads the ordered contents of an array.
         *
         * @param depth Current nesting depth.
         * @return An immutable list.
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private List<Object> array(int depth) throws MalformedPlistException {
            List<Object> list = new ArrayList<>();
            while (true) {
                skipMisc();
                if (s.startsWith("</", pos)) {
                    expectClose(ARRAY);
                    return Collections.unmodifiableList(list);
                }
                list.add(value(depth + 1));
            }
        }

        /**
         * Reads the text of an element whose start tag has just been read, through its end tag. Entities are decoded in
         * ordinary text, a CDATA section is taken as written, and comments and processing instructions are dropped.
         *
         * @param name The XML name.
         * @return The decoded text.
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private String text(String name) throws MalformedPlistException {
            StringBuilder sb = new StringBuilder();
            while (true) {
                int lt = s.indexOf('<', pos);
                if (lt < 0) {
                    throw new MalformedPlistException("unterminated <" + name + ">");
                }
                sb.append(decode(s.substring(pos, lt)));
                pos = lt;
                if (s.startsWith(COMMENT_OPEN, pos)) {
                    pos = skipPast("-->", pos + COMMENT_OPEN.length());
                } else if (s.startsWith("<?", pos)) {
                    pos = skipPast("?>", pos + 2);
                } else if (s.startsWith(CDATA_OPEN, pos)) {
                    int start = pos + CDATA_OPEN.length();
                    pos = skipPast("]]>", start);
                    sb.append(s, start, pos - "]]>".length());
                } else {
                    expectClose(name);
                    return sb.toString();
                }
            }
        }

        /**
         * Checks the closing tag of the current element.
         *
         * @param name The XML name.
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private void expectClose(String name) throws MalformedPlistException {
            Tag tag = readTag();
            if (!tag.close || !tag.name.equals(name)) {
                throw new MalformedPlistException(
                        "expected </" + name + "> but found <" + (tag.close ? "/" : Normal.EMPTY) + tag.name + ">");
            }
        }

        /**
         * Reads the next tag and advances past it.
         *
         * @return The parsed tag.
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private Tag readTag() throws MalformedPlistException {
            if (pos >= s.length() || s.charAt(pos) != '<') {
                throw new MalformedPlistException("expected a tag at " + pos);
            }
            int gt = endOfMarkup(pos + 1, false) - 1;
            String inner = s.substring(pos + 1, gt);
            if (inner.indexOf('<') >= 0) {
                throw new MalformedPlistException("'<' inside a tag at " + pos);
            }
            pos = gt + 1;
            boolean close = inner.startsWith("/");
            boolean selfClosing = !close && inner.endsWith("/");
            String body = inner;
            if (close) {
                body = inner.substring(1);
            } else if (selfClosing) {
                body = inner.substring(0, inner.length() - 1);
            }
            // The name comes first, and only the plist start tag has attributes after it
            String[] tokens = XML_SPACES.split(body, 2);
            if (tokens.length > 1 && !tokens[1].isEmpty() && (close || !PLIST.equals(tokens[0]))) {
                throw new MalformedPlistException("text after the name in <" + inner + "> at " + pos);
            }
            return new Tag(tokens[0], close, selfClosing);
        }

        /**
         * Checks for an optional property list wrapper.
         *
         * @return Whether a property list wrapper begins at the current offset.
         */
        private boolean lookingAtPlistElement() {
            if (!s.startsWith("<" + PLIST, pos)) {
                return false;
            }
            int end = pos + 1 + PLIST.length();
            // At the end of the text the tag is cut off, which reading it then reports
            if (end == s.length()) {
                return true;
            }
            char next = s.charAt(end);
            return next == '>' || next == '/' || isXmlSpace(next);
        }

        /**
         * Skips what may come before the root element: what {@link #skipMisc()} skips, and the document type.
         *
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private void skipProlog() throws MalformedPlistException {
            skip(true);
        }

        /**
         * Skips whitespace, comments, and processing instructions such as the XML declaration. Any other declaration,
         * including a CDATA section outside a value, is malformed.
         *
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private void skipMisc() throws MalformedPlistException {
            skip(false);
        }

        /**
         * Advances to the next element or value.
         *
         * @param prolog Whether document declarations are allowed.
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private void skip(boolean prolog) throws MalformedPlistException {
            while (true) {
                while (pos < s.length() && isXmlSpace(s.charAt(pos))) {
                    pos++;
                }
                if (s.startsWith(COMMENT_OPEN, pos)) {
                    pos = skipPast("-->", pos + COMMENT_OPEN.length());
                } else if (s.startsWith("<?", pos)) {
                    pos = skipPast("?>", pos + 2);
                } else if (prolog && isDoctype()) {
                    pos = endOfMarkup(pos + DOCTYPE.length(), true);
                } else if (s.startsWith("<!", pos)) {
                    throw new MalformedPlistException("unexpected declaration at " + pos);
                } else {
                    return;
                }
            }
        }

        /**
         * Checks for a document type declaration.
         *
         * @return Whether a document type declaration starts at the current offset.
         */
        private boolean isDoctype() {
            int end = pos + DOCTYPE.length();
            return s.startsWith(DOCTYPE, pos) && end < s.length() && isXmlSpace(s.charAt(end));
        }

        /**
         * Finds the end of a tag or the document type, past the {@code >} that closes it, skipping quoted literals.
         * Reading an internal subset of the document type is not supported, so one is malformed.
         *
         * @param from    Starting offset.
         * @param doctype Whether the markup declares a document type.
         * @return The first offset after the closing angle bracket.
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private int endOfMarkup(int from, boolean doctype) throws MalformedPlistException {
            char quote = 0;
            for (int i = from; i < s.length(); i++) {
                char c = s.charAt(i);
                if (quote != 0) {
                    if (c == quote) {
                        quote = 0;
                    }
                } else if (c == '"' || c == '\'') {
                    quote = c;
                } else if (c == '>') {
                    return i + 1;
                } else if (doctype && c == '[') {
                    throw new MalformedPlistException("internal subset in the document type at " + i);
                }
            }
            throw new MalformedPlistException("unterminated markup at " + from);
        }

        /**
         * Consumes the next required terminator.
         *
         * @param terminator Text marking the end of the section.
         * @param from       Starting offset.
         * @return The first offset after the terminator.
         * @throws MalformedPlistException If the XML is incomplete or malformed.
         */
        private int skipPast(String terminator, int from) throws MalformedPlistException {
            int end = s.indexOf(terminator, from);
            if (end < 0) {
                throw new MalformedPlistException("unterminated markup, expected " + terminator);
            }
            return end + terminator.length();
        }

        /**
         * Tests for whitespace allowed by XML.
         *
         * @param c The character to test.
         * @return Whether XML permits the character as whitespace.
         */
        private static boolean isXmlSpace(char c) {
            return c == ' ' || c == '\t' || c == '\r' || c == '\n';
        }

    }

    /**
     * Decodes the predefined XML entities and numeric character references in one pass, so that the text of an escaped
     * entity, such as an escaped ampersand followed by {@code lt;}, decodes to that entity's text rather than on to the
     * character it names. Anything else is kept as written.
     *
     * @param text the text of an element
     * @return the decoded text
     */
    static String decode(String text) {
        int amp = text.indexOf('&');
        if (amp < 0) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        int from = 0;
        while (amp >= 0) {
            sb.append(text, from, amp);
            // Stop at the next ampersand too, so no character is scanned twice and decoding stays linear
            int semi = amp + 1;
            while (semi < text.length() && text.charAt(semi) != ';' && text.charAt(semi) != '&') {
                semi++;
            }
            int codePoint = semi < text.length() && text.charAt(semi) == ';' ? entity(text.substring(amp + 1, semi))
                    : -1;
            if (codePoint < 0) {
                sb.append('&');
                from = amp + 1;
            } else {
                sb.appendCodePoint(codePoint);
                from = semi + 1;
            }
            amp = text.indexOf('&', from);
        }
        return sb.append(text, from, text.length()).toString();
    }

    /**
     * Resolves a named or numeric character reference.
     *
     * @param name The XML name.
     * @return The decoded XML code point, or -1 for an unsupported reference.
     */
    private static int entity(String name) {
        switch (name) {
            case "lt":
                return '<';

            case "gt":
                return '>';

            case "amp":
                return '&';

            case "quot":
                return '"';

            case "apos":
                return '\'';

            default:
                break;
        }
        if (name.length() < 2 || name.charAt(0) != '#') {
            return -1;
        }
        boolean hex = name.charAt(1) == 'x' || name.charAt(1) == 'X';
        int radix = hex ? 16 : 10;
        int start = hex ? 2 : 1;
        if (start == name.length()) {
            return -1;
        }
        // ASCII digits only, accumulated with a cap, so that no digit string can wrap around to a valid code point
        int value = 0;
        for (int i = start; i < name.length(); i++) {
            char c = name.charAt(i);
            int digit = c < 0x80 ? Character.digit(c, radix) : -1;
            if (digit < 0) {
                return -1;
            }
            value = value * radix + digit;
            if (value > Character.MAX_CODE_POINT) {
                return -1;
            }
        }
        return isXmlChar(value) ? value : -1;
    }

    /**
     * Whether a code point is one XML allows in a document, which excludes most control characters, surrogates, and
     * U+FFFE and U+FFFF.
     *
     * @param c The character to test.
     * @return Whether the code point is legal in XML.
     */
    private static boolean isXmlChar(int c) {
        return c == '\t' || c == '\n' || c == '\r' || (c >= 0x20 && c <= 0xD7FF) || (c >= 0xE000 && c <= 0xFFFD)
                || c >= 0x10000;
    }

    /**
     * A parsed tag and its opening or closing mode.
     */
    private static final class Tag {

        /**
         * The XML element name.
         */
        private final String name;

        /**
         * Whether the tag closes an element.
         */
        private final boolean close;

        /**
         * Whether the tag represents an empty element.
         */
        private final boolean selfClosing;

        /**
         * A parsed tag and its opening or closing mode.
         *
         * @param name        The XML name.
         * @param close       Whether the tag closes an element.
         * @param selfClosing Whether the element is empty.
         */
        Tag(String name, boolean close, boolean selfClosing) {
            this.name = name;
            this.close = close;
            this.selfClosing = selfClosing;
        }

    }

    /**
     * Thrown inside the parser when the text cannot be read as a property list. It carries no stack trace: it is caught
     * at once, and real command output reaches it whenever a command is cut off.
     */
    private static final class MalformedPlistException extends Exception {

        /**
         * Serialization identifier for parser failures.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Signals a malformed document.
         *
         * @param message Reason parsing failed.
         */
        MalformedPlistException(String message) {
            super(message, null, false, false);
        }

    }

}
