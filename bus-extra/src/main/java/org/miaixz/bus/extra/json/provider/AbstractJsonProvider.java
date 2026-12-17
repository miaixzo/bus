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
package org.miaixz.bus.extra.json.provider;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.miaixz.bus.core.center.function.PredicateX;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.xyz.MapKit;
import org.miaixz.bus.extra.json.JsonProvider;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Enforces the provider-independent boundary for immutable RFC 8259 JSON values.
 * <p>
 * This base class validates caller input, performs strict UTF-8 decoding, rejects empty documents, and prevents a
 * concrete engine from returning Java {@code null}. It validates JSON syntax before delegating tree mapping to each
 * provider and contains no provider selection or global factory state.
 * </p>
 *
 * @author Kimi Liu
 */
public abstract class AbstractJsonProvider implements JsonProvider {

    /**
     * Creates the provider-independent JSON boundary for a concrete engine implementation.
     */
    public AbstractJsonProvider() {
        // No initialization required.
    }

    /**
     * Strictly decodes one non-empty UTF-8 JSON document and ignores an optional leading UTF-8 byte-order mark.
     *
     * @param json complete JSON bytes
     * @return decoded document retaining its original lexical representation
     * @throws IllegalArgumentException if {@code json} is {@code null}
     * @throws InternalException        if the bytes are invalid UTF-8 or contain only whitespace
     */
    private static String document(final byte[] json) {
        Assert.notNull(json, "JSON document must not be null");
        final String decoded;
        try {
            decoded = Charset.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(json)).toString();
        } catch (CharacterCodingException cause) {
            throw new InternalException("JSON document is not valid UTF-8", cause);
        }
        final String document = decoded.startsWith("\uFEFF") ? decoded.substring(1) : decoded;
        if (document.isBlank()) {
            throw new InternalException("JSON document must contain one RFC 8259 value");
        }
        return document;
    }

    /**
     * Converts one provider-neutral JSON object through the single strict record-binding contract.
     * <p>
     * The inherited implementation applies record-derived schema validation and provider-neutral property selection.
     * Overrides must preserve both requirements.
     * </p>
     *
     * @param value JSON object whose members must match the target record
     * @param type  public record class to instantiate
     * @param <T>   target record type
     * @return non-null decoded record
     */
    @Override
    public <T extends Record> T toRecord(final JsonValue.ObjectValue value, final Class<T> type) {
        return JsonProvider.super.toRecord(value, type);
    }

    /**
     * Converts one public record through the single strict provider-neutral object-binding contract.
     * <p>
     * The inherited implementation applies the schema associated with the record's actual runtime class. Overrides must
     * preserve that schema contract.
     * </p>
     *
     * @param record public record to encode
     * @param <T>    source record type
     * @return immutable provider-neutral JSON object
     */
    @Override
    public <T extends Record> JsonValue.ObjectValue toObject(final T record) {
        return JsonProvider.super.toObject(record);
    }

    /**
     * Serializes an immutable JSON value through the concrete engine and encodes the document as UTF-8.
     *
     * @param value provider-neutral JSON value
     * @return newly allocated UTF-8 JSON document
     * @throws IllegalArgumentException if the value is {@code null}
     * @throws InternalException        if the concrete engine returns no document
     */
    @Override
    public byte[] writeValue(final JsonValue value) {
        Assert.notNull(value, "JSON value must not be null");
        final String document = encodeValue(value);
        if (document == null) {
            throw new InternalException("JSON provider returned no serialized document: " + type());
        }
        return document.getBytes(Charset.UTF_8);
    }

    /**
     * Strictly decodes one UTF-8 document and delegates tree conversion to the concrete engine.
     *
     * @param json complete UTF-8 JSON document
     * @return immutable provider-neutral JSON value, including {@link JsonValue.NullValue} for JSON {@code null}
     * @throws IllegalArgumentException if the input byte array is {@code null}
     * @throws InternalException        if the bytes are not valid UTF-8, the document is empty, or the engine returns
     *                                  no value
     */
    @Override
    public JsonValue readValue(final byte[] json) {
        return readValue(json, Integer.MAX_VALUE, false);
    }

    /**
     * Strictly decodes one UTF-8 document after applying provider-independent depth and duplicate-name guards.
     *
     * @param json                 complete UTF-8 JSON document
     * @param maximumDepth         positive maximum object/array nesting depth
     * @param rejectDuplicateNames whether duplicate object member names are rejected
     * @return immutable provider-neutral JSON value
     * @throws IllegalArgumentException if the byte array is {@code null} or the depth is not positive
     * @throws InternalException        if UTF-8, structural guard, engine parsing, or result validation fails
     */
    @Override
    public JsonValue readValue(final byte[] json, final int maximumDepth, final boolean rejectDuplicateNames) {
        if (maximumDepth <= 0) {
            throw new IllegalArgumentException("JSON maximum depth must be positive");
        }
        final String document = document(json);
        final JsonValue value = decodeDocument(document, maximumDepth, rejectDuplicateNames);
        if (value == null) {
            throw new InternalException("JSON provider returned no provider-neutral value: " + type());
        }
        return value;
    }

    /**
     * Validates a complete UTF-8 document with unique member names and retains only selected root members. Nested
     * values outside the selection are checked without constructing their object or array trees.
     *
     * @param json         original JSON bytes
     * @param maximumDepth maximum container nesting
     * @param select       predicate on decoded top-level member names
     * @return selected members in document order, empty for a non-object root
     */
    public static Map<String, JsonValue> readMembers(byte[] json, int maximumDepth, PredicateX<String> select) {
        Assert.notNull(select, "JSON member selection is required");
        Assert.isTrue(maximumDepth > 0, "JSON maximum depth must be positive");
        var guard = new DocumentGuard(document(json), maximumDepth, true);
        Map<String, JsonValue> members = MapKit.newHashMap(true);
        guard.selection = select;
        guard.selectedMembers = members;
        guard.scan(false);
        return members;
    }

    /**
     * Decodes a document with the caller's structural policy. Engine adapters may use the shared exact decoder when
     * their native numeric representation cannot retain an original decimal.
     *
     * @param document             complete UTF-8-decoded document
     * @param maximumDepth         maximum container nesting
     * @param rejectDuplicateNames whether to reject duplicate members
     * @return decoded JSON value
     */
    protected JsonValue decodeDocument(String document, int maximumDepth, boolean rejectDuplicateNames) {
        new DocumentGuard(document, maximumDepth, rejectDuplicateNames).scan(false);
        return decodeValue(document);
    }

    /**
     * Builds a value tree directly from verified JSON tokens, preserving each number's exact decimal and scale.
     *
     * @param document             complete UTF-8-decoded document
     * @param maximumDepth         maximum container nesting
     * @param rejectDuplicateNames whether to reject duplicate members
     * @return exact JSON value
     */
    protected static JsonValue decodeExactDocument(String document, int maximumDepth, boolean rejectDuplicateNames) {
        return new DocumentGuard(document, maximumDepth, rejectDuplicateNames).scan(true);
    }

    /**
     * Decodes one exact value at the current position of a character-based binding adapter.
     *
     * @param document     complete JSON document
     * @param offset       zero-based start of the value
     * @param maximumDepth maximum nesting of this value
     * @return exact value
     */
    protected static JsonValue decodeExactValue(String document, int offset, int maximumDepth) {
        DocumentGuard guard = new DocumentGuard(document, maximumDepth, false);
        guard.index = offset;
        return guard.value(0, true);
    }

    /**
     * Extracts one top-level member's original value bytes through the shared structural guard.
     * <p>
     * The shared guard validates the complete document before returning the exact original value slice.
     * </p>
     *
     * @param json                 complete UTF-8 JSON object
     * @param member               exact decoded top-level member name
     * @param maximumDepth         positive maximum object/array nesting depth
     * @param rejectDuplicateNames whether duplicate object member names are rejected
     * @return newly allocated original member-value bytes
     * @throws IllegalArgumentException if an argument is invalid
     * @throws InternalException        if UTF-8, structure, syntax, root type, or member selection is invalid
     */
    @Override
    public byte[] extractValue(
            final byte[] json,
            final String member,
            final int maximumDepth,
            final boolean rejectDuplicateNames) {
        Assert.notNull(member, "JSON member name must not be null");
        if (maximumDepth <= 0) {
            throw new IllegalArgumentException("JSON maximum depth must be positive");
        }
        final String document = document(json);
        final String value = new DocumentGuard(document, maximumDepth, rejectDuplicateNames).extract(member);
        return value.getBytes(Charset.UTF_8);
    }

    /**
     * Converts a complete JSON document into the provider-neutral immutable value model.
     *
     * @param document non-empty Java string decoded strictly from UTF-8
     * @return provider-neutral JSON value; never Java {@code null}
     * @throws InternalException if syntax is invalid, trailing content exists, or conversion would lose information
     */
    protected abstract JsonValue decodeValue(String document);

    /**
     * Converts a provider-neutral JSON value into one complete RFC 8259 document.
     *
     * @param value non-null immutable JSON value
     * @return serialized JSON document; never {@code null}
     * @throws InternalException if the concrete engine cannot represent or serialize the value without loss
     */
    protected abstract String encodeValue(JsonValue value);

    /**
     * Performs provider-independent structural depth and duplicate-member validation before engine parsing.
     * <p>
     * This guard recognizes RFC 8259 strings, containers, and value boundaries only. The selected JSON engine remains
     * the authority for complete number, literal, whitespace, and trailing-content syntax.
     * </p>
     *
     * @author Kimi Liu
     */
    private static final class DocumentGuard {

        /**
         * Complete RFC 8259 scalar tokens other than quoted strings.
         */
        private static final Pattern SCALAR = Pattern
                .compile("true|false|null|-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?");

        /**
         * Complete decoded JSON document.
         */
        private final String document;

        /**
         * Maximum permitted object/array nesting depth.
         */
        private final int maximumDepth;

        /**
         * Whether duplicate member names are rejected.
         */
        private final boolean rejectDuplicateNames;

        /**
         * Root members to retain while validating a partial read.
         */
        private PredicateX<String> selection;

        /**
         * Destination for selected root values, absent during ordinary validation and extraction.
         */
        private Map<String, JsonValue> selectedMembers;

        /**
         * Optional exact top-level member selected for raw-value extraction.
         */
        private String selectedMember;

        /**
         * Inclusive UTF-16 start of the selected member value.
         */
        private int selectedStart = -1;

        /**
         * Exclusive UTF-16 end of the selected member value.
         */
        private int selectedEnd = -1;

        /**
         * Current UTF-16 character index.
         */
        private int index;

        /**
         * Creates one single-use structural guard.
         *
         * @param document             complete decoded JSON document
         * @param maximumDepth         positive maximum nesting depth
         * @param rejectDuplicateNames duplicate-member policy
         */
        private DocumentGuard(final String document, final int maximumDepth, final boolean rejectDuplicateNames) {
            this.document = document;
            this.maximumDepth = maximumDepth;
            this.rejectDuplicateNames = rejectDuplicateNames;
        }

        /**
         * Validates one complete JSON value and optionally builds its exact tree.
         *
         * @param materialize whether to build a tree during validation
         * @return the tree when requested, otherwise null
         * @throws InternalException if nesting, duplicate names, or structural boundaries are invalid
         */
        private JsonValue scan(boolean materialize) {
            whitespace();
            JsonValue result = value(0, materialize);
            whitespace();
            if (index != document.length()) {
                throw invalid("JSON document contains trailing structural content");
            }
            return result;
        }

        /**
         * Validates the complete object and returns one exact top-level member value slice.
         *
         * @param member exact decoded member name
         * @return original lexical member value without surrounding whitespace
         * @throws InternalException if the root is not an object or the member is absent or duplicated
         */
        private String extract(final String member) {
            selectedMember = member;
            whitespace();
            if (index >= document.length() || document.charAt(index) != Symbol.C_BRACE_LEFT) {
                throw invalid("JSON raw member extraction requires an object root");
            }
            scan(false);
            if (selectedStart < 0) {
                throw invalid("JSON top-level member is absent");
            }
            return document.substring(selectedStart, selectedEnd);
        }

        /**
         * Scans one JSON value at the current position.
         *
         * @param depth       current containing-object/array depth
         * @param materialize whether to build a tree
         * @return the scanned value when requested
         */
        private JsonValue value(final int depth, boolean materialize) {
            whitespace();
            if (index >= document.length()) {
                throw invalid("JSON document ends before a value");
            }
            final char token = document.charAt(index);
            if (token == Symbol.C_BRACE_LEFT) {
                return object(depth + 1, materialize);
            } else if (token == Symbol.C_BRACKET_LEFT) {
                return array(depth + 1, materialize);
            } else if (token == Symbol.C_DOUBLE_QUOTES) {
                String text = string();
                return materialize ? new JsonValue.StringValue(text) : null;
            }
            return scalar(materialize);
        }

        /**
         * Scans one object and detects duplicate decoded member names.
         *
         * @param depth       object nesting depth
         * @param materialize whether to build a tree
         * @return the scanned object when requested
         */
        private JsonValue.ObjectValue object(final int depth, boolean materialize) {
            requireDepth(depth);
            index++;
            whitespace();
            final Set<String> names = rejectDuplicateNames ? new HashSet<>() : null;
            Map<String, JsonValue> members = materialize ? new LinkedHashMap<>() : null;
            if (consume(Symbol.C_BRACE_RIGHT)) {
                return materialize ? new JsonValue.ObjectValue(members) : null;
            }
            while (true) {
                whitespace();
                if (index >= document.length() || document.charAt(index) != Symbol.C_DOUBLE_QUOTES) {
                    throw invalid("JSON object member name must be a string");
                }
                final String name = string();
                if (names != null && !names.add(name)) {
                    throw invalid("JSON object contains a duplicate member name");
                }
                whitespace();
                require(Symbol.C_COLON);
                whitespace();
                final int valueStart = index;
                boolean selected = depth == 1 && selection != null && selection.test(name);
                JsonValue member = value(depth, materialize || selected);
                if (selected) {
                    selectedMembers.put(name, member);
                }
                if (materialize) {
                    members.put(name, member);
                }
                final int valueEnd = index;
                if (depth == 1 && name.equals(selectedMember)) {
                    if (selectedStart >= 0) {
                        throw invalid("JSON selected top-level member is duplicated");
                    }
                    selectedStart = valueStart;
                    selectedEnd = valueEnd;
                }
                whitespace();
                if (consume(Symbol.C_BRACE_RIGHT)) {
                    return materialize ? new JsonValue.ObjectValue(members) : null;
                }
                require(Symbol.C_COMMA);
            }
        }

        /**
         * Scans one array while enforcing container depth.
         *
         * @param depth       array nesting depth
         * @param materialize whether to build a tree
         * @return the scanned array when requested
         */
        private JsonValue.ArrayValue array(final int depth, boolean materialize) {
            requireDepth(depth);
            index++;
            whitespace();
            List<JsonValue> items = materialize ? new ArrayList<>() : null;
            if (consume(Symbol.C_BRACKET_RIGHT)) {
                return materialize ? new JsonValue.ArrayValue(items) : null;
            }
            while (true) {
                JsonValue item = value(depth, materialize);
                if (materialize) {
                    items.add(item);
                }
                whitespace();
                if (consume(Symbol.C_BRACKET_RIGHT)) {
                    return materialize ? new JsonValue.ArrayValue(items) : null;
                }
                require(Symbol.C_COMMA);
            }
        }

        /**
         * Decodes one JSON string sufficiently to compare member-name identity.
         *
         * @return decoded Java string
         */
        private String string() {
            require(Symbol.C_DOUBLE_QUOTES);
            final StringBuilder value = new StringBuilder();
            while (index < document.length()) {
                final char character = document.charAt(index++);
                if (character == Symbol.C_DOUBLE_QUOTES) {
                    if (value.codePoints()
                            .anyMatch(point -> point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE)) {
                        throw invalid("JSON string contains an unpaired surrogate");
                    }
                    return value.toString();
                }
                if (character < 0x20) {
                    throw invalid("JSON string contains an unescaped control character");
                }
                if (character != Symbol.C_BACKSLASH) {
                    value.append(character);
                    continue;
                }
                if (index >= document.length()) {
                    throw invalid("JSON string ends after an escape marker");
                }
                final char escaped = document.charAt(index++);
                switch (escaped) {
                    case Symbol.C_DOUBLE_QUOTES, Symbol.C_BACKSLASH, Symbol.C_SLASH -> value.append(escaped);
                    case 'b' -> value.append('\b');
                    case 'f' -> value.append('\f');
                    case 'n' -> value.append(Symbol.C_LF);
                    case 'r' -> value.append(Symbol.C_CR);
                    case 't' -> value.append(Symbol.C_TAB);
                    case 'u' -> value.append(unicode());
                    default -> throw invalid("JSON string contains an invalid escape");
                }
            }
            throw invalid("JSON string is not terminated");
        }

        /**
         * Decodes exactly four hexadecimal digits after a Unicode escape marker.
         *
         * @return decoded UTF-16 code unit
         */
        private char unicode() {
            if (document.length() - index < 4) {
                throw invalid("JSON Unicode escape is incomplete");
            }
            int value = 0;
            for (int offset = 0; offset < 4; offset++) {
                final char character = document.charAt(index++);
                final int digit = character <= 0x7f ? Character.digit(character, 16) : -1;
                if (digit < 0) {
                    throw invalid("JSON Unicode escape contains a non-hexadecimal digit");
                }
                value = value * 16 + digit;
            }
            return (char) value;
        }

        /**
         * Validates one complete numeric or literal token before its structural delimiter.
         *
         * @param materialize whether to build a value
         * @return the exact scalar when requested
         */
        private JsonValue scalar(boolean materialize) {
            final int start = index;
            while (index < document.length()) {
                final char character = document.charAt(index);
                if (character == Symbol.C_COMMA || character == Symbol.C_BRACKET_RIGHT
                        || character == Symbol.C_BRACE_RIGHT || Character.isWhitespace(character)) {
                    break;
                }
                index++;
            }
            if (!SCALAR.matcher(document).region(start, index).matches()) {
                throw invalid("JSON scalar value is invalid");
            }
            if (!materialize) {
                return null;
            }
            return switch (document.charAt(start)) {
                case 'n' -> JsonValue.NullValue.instance();
                case 't' -> new JsonValue.BooleanValue(true);
                case 'f' -> new JsonValue.BooleanValue(false);
                default -> {
                    try {
                        yield new JsonValue.NumberValue(new BigDecimal(document.substring(start, index)));
                    } catch (NumberFormatException failure) {
                        throw invalid("JSON number exceeds decimal bounds");
                    }
                }
            };
        }

        /**
         * Skips RFC 8259 whitespace characters.
         */
        private void whitespace() {
            while (index < document.length()) {
                final char character = document.charAt(index);
                if (character != Symbol.C_SPACE && character != Symbol.C_TAB && character != Symbol.C_CR
                        && character != Symbol.C_LF) {
                    return;
                }
                index++;
            }
        }

        /**
         * Consumes one expected delimiter when present.
         *
         * @param expected expected delimiter
         * @return whether the delimiter was present
         */
        private boolean consume(final char expected) {
            if (index < document.length() && document.charAt(index) == expected) {
                index++;
                return true;
            }
            return false;
        }

        /**
         * Requires and consumes one structural delimiter.
         *
         * @param expected required delimiter
         */
        private void require(final char expected) {
            if (!consume(expected)) {
                throw invalid("JSON structural delimiter is missing");
            }
        }

        /**
         * Requires a container depth within the configured limit.
         *
         * @param depth current container depth
         */
        private void requireDepth(final int depth) {
            if (depth > maximumDepth) {
                throw invalid("JSON document exceeds the maximum nesting depth");
            }
        }

        /**
         * Creates a provider-neutral structural parsing failure at the current position.
         *
         * @param message safe failure description
         * @return JSON structural failure
         */
        private InternalException invalid(final String message) {
            return new InternalException(message + " at character " + index);
        }

    }

}
