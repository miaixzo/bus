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
package org.miaixz.bus.core;

import java.io.IOException;
import java.io.Serial;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.miaixz.bus.core.lang.*;
import org.miaixz.bus.core.xyz.CharKit;
import org.miaixz.bus.core.xyz.CompareKit;

/**
 * Represents a version string, providing functionality to parse, compare, and manage version numbers. This class is
 * inspired by {@code java.lang.module.ModuleDescriptor.Version} and is designed to handle complex version strings that
 * may include pre-release identifiers and build metadata, loosely following semantic versioning principles.
 * <p>
 * Version components are parsed into three main parts:
 * <ol>
 * <li>A sequence of numbers and strings for the main version (e.g., {@code [8, 3, 0]} for '8.3.0').</li>
 * <li>A pre-release part (e.g., {@code ['alpha', 1]} for '-alpha.1').</li>
 * <li>A build metadata part (e.g., {@code ['build', 123]} for '+build.123').</li>
 * </ol>
 * Comparison logic prioritizes the main version sequence, followed by the pre-release identifiers, and finally the
 * build metadata.
 *
 * @author Kimi Liu
 */
public class Version implements Comparable<Version>, Serializable {

    @Serial
    private static final long serialVersionUID = 2535292800001L;

    /**
     * The current version of the bus-core library.
     */
    public static final String _VERSION = resolveCurrentVersion();

    /**
     * The original, unparsed version string.
     */
    private final String version;

    /**
     * A list of numeric or string components representing the main version number.
     */
    private final List<Object> sequence;

    /**
     * A list of numeric or string components representing the pre-release identifier.
     */
    private final List<Object> pre;

    /**
     * A list of numeric or string components representing the build metadata.
     */
    private final List<Object> build;

    /**
     * Cached comparison-consistent hash, excluded from serialized state so older streams remain compatible.
     */
    private transient int cachedHash;

    /**
     * Publishes the cached hash to other threads and distinguishes an uncomputed hash from a computed zero.
     */
    private transient volatile boolean hashComputed;

    /**
     * Constructs a {@code Version} object by parsing a version string. The format is defined as
     * {@code tok+ ( '-' tok+)? ( '+' tok+)?}, where tokens are separated by '.' or '-'. Numeric parts are compared by
     * value, while string parts are compared lexicographically.
     *
     * @param v The version string to parse. Must not be null.
     */
    public Version(final String v) {
        Assert.notNull(v, "Null version string");
        final int n = v.length();
        if (n == 0) {
            this.version = v;
            this.sequence = Collections.emptyList();
            this.pre = Collections.emptyList();
            this.build = Collections.emptyList();
            return;
        }
        this.version = v;
        this.sequence = new ArrayList<>(4);
        this.pre = new ArrayList<>(2);
        this.build = new ArrayList<>(2);

        int i = 0;
        char c = v.charAt(i);

        final List<Object> sequence = this.sequence;
        final List<Object> pre = this.pre;
        final List<Object> build = this.build;

        // Parse main version
        i = takeNumber(v, i, sequence);

        while (i < n) {
            c = v.charAt(i);
            if (c == Symbol.C_DOT) {
                i++;
                continue;
            }
            if (c == Symbol.C_MINUS || c == Symbol.C_PLUS) {
                i++;
                break;
            }
            if (CharKit.isNumber(c)) {
                i = takeNumber(v, i, sequence);
            } else {
                i = takeString(v, i, sequence);
            }
        }

        if (c == Symbol.C_MINUS && i >= n) {
            return;
        }

        // Parse pre-release version
        while (i < n) {
            c = v.charAt(i);
            if (c >= Symbol.C_ZERO && c <= Symbol.C_NINE)
                i = takeNumber(v, i, pre);
            else
                i = takeString(v, i, pre);
            if (i >= n) {
                break;
            }
            c = v.charAt(i);
            if (c == Symbol.C_DOT || c == Symbol.C_MINUS) {
                i++;
                continue;
            }
            if (c == Symbol.C_PLUS) {
                i++;
                break;
            }
        }

        if (c == Symbol.C_PLUS && i >= n) {
            return;
        }

        // Parse build version
        while (i < n) {
            c = v.charAt(i);
            if (c >= Symbol.C_ZERO && c <= Symbol.C_NINE) {
                i = takeNumber(v, i, build);
            } else {
                i = takeString(v, i, build);
            }
            if (i >= n) {
                break;
            }
            c = v.charAt(i);
            if (c == Symbol.C_DOT || c == Symbol.C_MINUS || c == Symbol.C_PLUS) {
                i++;
            }
        }
    }

    /**
     * Compares this version to another. The comparison is performed by comparing the main version sequences, then the
     * pre-release identifiers, and finally the build metadata. A version with a pre-release identifier is considered
     * older than one without.
     *
     * @param that The other {@code Version} to compare to.
     * @return A negative integer, zero, or a positive integer as this version is less than, equal to, or greater than
     *         the specified version.
     */
    @Override
    public int compareTo(final Version that) {
        int c = compareTokens(this.sequence, that.sequence);
        if (c != 0) {
            return c;
        }
        if (this.pre.isEmpty()) {
            if (!that.pre.isEmpty()) {
                return +1;
            }
        } else {
            if (that.pre.isEmpty()) {
                return -1;
            }
        }
        c = compareTokens(this.pre, that.pre);
        if (c != 0) {
            return c;
        }
        return compareTokens(this.build, that.build);
    }

    /**
     * Checks if this version is equal to another object. Two versions are considered equal if their {@code compareTo}
     * method returns 0.
     *
     * @param ob The object to compare with.
     * @return {@code true} if the objects are equal, {@code false} otherwise.
     */
    @Override
    public boolean equals(final Object ob) {
        if (!(ob instanceof Version)) {
            return false;
        }
        return compareTo((Version) ob) == 0;
    }

    /**
     * Returns a lazily cached hash of the comparison tokens, ignoring trailing numeric zero tokens. The first call
     * computes the hash; later calls do not traverse or allocate token strings. Deserialization resets the cache.
     * Concurrent initial calls may compute the same deterministic hash more than once; the volatile completion flag
     * publishes the cached value, including zero, without locking subsequent reads.
     *
     * @return The hash code for this version.
     */
    @Override
    public int hashCode() {
        if (!hashComputed) {
            cachedHash = 31 * (31 * tokenHash(sequence) + tokenHash(pre)) + tokenHash(build);
            hashComputed = true;
        }
        return cachedHash;
    }

    /**
     * Returns the original string representation of this version.
     *
     * @return The original version string.
     */
    @Override
    public String toString() {
        return version;
    }

    /**
     * Returns the complete version string of the current library.
     *
     * @return The current library version string.
     */
    public static String all() {
        return _VERSION;
    }

    /**
     * Parses a version string into a {@code Version} object.
     *
     * @param v The version string to parse.
     * @return The resulting {@code Version} object.
     * @throws IllegalArgumentException if {@code v} is {@code null}, empty, or cannot be parsed.
     */
    public static Version of(final String v) {
        return new Version(v);
    }

    /**
     * Normalizes a version candidate.
     *
     * @param value The version candidate.
     * @return The normalized version, or {@code null} when blank.
     */
    private static String clean(final String value) {
        if (value == null) {
            return null;
        }
        String version = value.trim();
        return version.isEmpty() ? null : version;
    }

    /**
     * Compares two lists of version tokens (Integer, Long or String values).
     *
     * @param ts1 The first list of tokens.
     * @param ts2 The second list of tokens.
     * @return A negative integer, zero, or a positive integer as the first list is less than, equal to, or greater than
     *         the second.
     */
    private int compareTokens(final List<Object> ts1, final List<Object> ts2) {
        final int n = Math.min(ts1.size(), ts2.size());
        for (int i = 0; i < n; i++) {
            final Object o1 = ts1.get(i);
            final Object o2 = ts2.get(i);
            if (o1 instanceof Number && o2 instanceof Number) {
                final int c = Long.compare(((Number) o1).longValue(), ((Number) o2).longValue());
                if (c == 0) {
                    continue;
                }
                return c;
            }
            if (o1 instanceof String && o2 instanceof String) {
                final int c = CompareKit.compare(o1, o2, null);
                if (c == 0) {
                    continue;
                }
                return c;
            }
            // Types differ, so support number to string form
            final int c = o1.toString().compareTo(o2.toString());
            if (c == 0) {
                continue;
            }
            return c;
        }
        final List<Object> rest = ts1.size() > ts2.size() ? ts1 : ts2;
        final int e = rest.size();
        for (int i = n; i < e; i++) {
            final Object o = rest.get(i);
            if (o instanceof Number && ((Number) o).longValue() == 0) {
                continue;
            }
            return ts1.size() - ts2.size();
        }
        return 0;
    }

    /**
     * Reads the version from the nearest local repository {@code VERSION} file.
     *
     * @return The local version, or {@code null} when unavailable.
     */
    private static String readLocalVersionFile() {
        String userDir = Keys.get(Keys.USER_DIR);
        if (userDir == null) {
            return null;
        }
        Path current = Path.of(userDir).toAbsolutePath();
        while (current != null) {
            Path versionFile = current.resolve("VERSION");
            if (Files.isRegularFile(versionFile)) {
                try {
                    return clean(Files.readString(versionFile, Charset.UTF_8));
                } catch (IOException e) {
                    return null;
                }
            }
            current = current.getParent();
        }
        return null;
    }

    /**
     * Resolves the current library version from the package implementation version written into {@code MANIFEST.MF}.
     * Local fallbacks only support source-tree execution where no packaged manifest exists.
     *
     * @return The resolved version string.
     */
    private static String resolveCurrentVersion() {
        String version = clean(Version.class.getPackage().getImplementationVersion());
        if (version != null) {
            return version;
        }
        version = clean(Keys.get(Keys.VERSION));
        if (version != null) {
            return version;
        }
        version = readLocalVersionFile();
        if (version != null) {
            return version;
        }
        return Normal.UNKNOWN;
    }

    /**
     * Parses a numeric segment, retaining Integer values where possible and Long values for larger segments. Values
     * beyond the long range saturate at Long.MAX_VALUE rather than wrapping.
     *
     * @param s   The string to parse.
     * @param i   The starting index.
     * @param acc The list to which the parsed number is added.
     * @return The index of the first character not consumed.
     */
    private static int takeNumber(final String s, int i, final List<Object> acc) {
        char c = s.charAt(i);
        long d = (c - Symbol.C_ZERO);
        final int n = s.length();
        while (++i < n) {
            c = s.charAt(i);
            if (CharKit.isNumber(c)) {
                final int digit = c - Symbol.C_ZERO;
                d = d > (Long.MAX_VALUE - digit) / 10 ? Long.MAX_VALUE : d * 10 + digit;
                continue;
            }
            break;
        }
        if (d <= Integer.MAX_VALUE) {
            acc.add((int) d);
        } else {
            acc.add(d);
        }
        return i;
    }

    /**
     * Parses a sequence of non-digit, non-separator characters from the string and adds it to the list. The sequence
     * ends at the next '.', '-', '+', or digit.
     *
     * @param s   The string to parse.
     * @param i   The starting index.
     * @param acc The list to which the parsed string is added.
     * @return The index of the first character not consumed.
     */
    private static int takeString(final String s, int i, final List<Object> acc) {
        final int b = i;
        final int n = s.length();
        while (++i < n) {
            final char c = s.charAt(i);
            if (c != Symbol.C_DOT && c != Symbol.C_MINUS && c != Symbol.C_PLUS
                    && !(c >= Symbol.C_ZERO && c <= Symbol.C_NINE)) {
                continue;
            }
            break;
        }
        acc.add(s.substring(b, i));
        return i;
    }

    /**
     * Hashes comparison tokens after removing insignificant trailing numeric zeros.
     *
     * @param tokens The version component tokens.
     * @return A hash consistent with token comparison.
     */
    private static int tokenHash(final List<Object> tokens) {
        int size = tokens.size();
        while (size > 0 && tokens.get(size - 1) instanceof Number && ((Number) tokens.get(size - 1)).longValue() == 0) {
            size--;
        }
        int hash = 1;
        for (int i = 0; i < size; i++) {
            hash = 31 * hash + tokens.get(i).toString().hashCode();
        }
        return hash;
    }

}
