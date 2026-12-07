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
package org.miaixz.bus.image.galaxy.data;

import java.time.temporal.Temporal;
import java.util.Date;
import java.util.TimeZone;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.image.Builder;

/**
 * An enumeration of DICOM string-based value types, implementing the {@link ValueType} interface. This enum defines
 * various string types such as ASCII, STRING, TEXT, UR, DA, DT, TM, PN, DS, and IS, each with its own specific handling
 * and delimiters.
 *
 * @author Kimi Liu
 */
public enum StringValueType implements ValueType {

    /**
     * Represents ASCII text, where multiple values are separated by the backslash character. This applies to VRs like
     * AE, CS, SH, LO, UC, UI, etc., when not affected by Specific Character Set.
     */
    ASCII(Symbol.BACKSLASH, null),

    /**
     * Represents string types that are sensitive to the Specific Character Set (0008,0005). Multiple values are
     * separated by the backslash character.
     */
    STRING(Symbol.BACKSLASH, null) {

        /**
         * Returns whether this value type uses the specific character set.
         *
         * @return {@code true} if the specific character set applies
         */
        @Override
        public boolean useSpecificCharacterSet() {
            return true;
        }

        /**
         * Returns the effective character set for the given character set.
         *
         * @param cs the specific character set
         * @return the effective character set
         */
        @Override
        protected SpecificCharacterSet cs(SpecificCharacterSet cs) {
            return cs;
        }

    },

    /**
     * Represents long text blocks that are sensitive to the Specific Character Set. Unlike other string types, it does
     * not use the backslash as a value separator. Corresponds to the LT (Long Text) VR.
     */
    TEXT("\t\n\f\r", null) {

        /**
         * Returns whether this value type uses the specific character set.
         *
         * @return {@code true} if the specific character set applies
         */
        @Override
        public boolean useSpecificCharacterSet() {
            return true;
        }

        /**
         * Returns the effective character set for the given character set.
         *
         * @param cs the specific character set
         * @return the effective character set
         */
        @Override
        protected SpecificCharacterSet cs(SpecificCharacterSet cs) {
            return cs;
        }

        /**
         * Splits the string into individual values and trims each of them.
         *
         * @param s  the string value
         * @param cs the specific character set
         * @return the split values
         */
        @Override
        protected Object splitAndTrim(String s, SpecificCharacterSet cs) {
            return cs.toText(Builder.trimTrailing(s));
        }

        /**
         * Converts the string into a multi-valued object.
         *
         * @param s the string value
         * @return the multi-valued object
         */
        @Override
        protected Object toMultiValue(String s) {
            return s;
        }

    },

    /**
     * Represents Uniform Resource Identifier (URI) values. It is a single value with trailing spaces being
     * insignificant. Corresponds to the UR VR.
     */
    UR(null, null) {

        /**
         * Splits the string into individual values and trims each of them.
         *
         * @param s  the string value
         * @param cs the specific character set
         * @return the split values
         */
        @Override
        protected Object splitAndTrim(String s, SpecificCharacterSet cs) {
            return Builder.trimTrailing(s);
        }

        /**
         * Converts the string into a multi-valued object.
         *
         * @param s the string value
         * @return the multi-valued object
         */
        @Override
        protected Object toMultiValue(String s) {
            return s;
        }

    },

    /**
     * Represents Date (DA) values. Multiple values are separated by the backslash character.
     */
    DA(Symbol.BACKSLASH, TemporalType.DA),

    /**
     * Represents Date Time (DT) values. Multiple values are separated by the backslash character.
     */
    DT(Symbol.BACKSLASH, TemporalType.DT),

    /**
     * Represents Time (TM) values. Multiple values are separated by the backslash character.
     */
    TM(Symbol.BACKSLASH, TemporalType.TM),

    /**
     * Represents Person Name (PN) values, which have a complex component structure. Sensitive to the Specific Character
     * Set. Delimiters are '^', '=', and '\'.
     */
    PN("^=\\", null) {

        /**
         * Returns whether this value type uses the specific character set.
         *
         * @return {@code true} if the specific character set applies
         */
        @Override
        public boolean useSpecificCharacterSet() {
            return true;
        }

        /**
         * Returns the effective character set for the given character set.
         *
         * @param cs the specific character set
         * @return the effective character set
         */
        @Override
        protected SpecificCharacterSet cs(SpecificCharacterSet cs) {
            return cs;
        }

    },

    /**
     * Represents Decimal String (DS) values, stored internally as doubles. Multiple values are separated by the
     * backslash character.
     */
    DS(Symbol.BACKSLASH, null) {

        /**
         * Encodes the value into a byte array.
         *
         * @param val the value
         * @param cs  the specific character set
         * @return the encoded bytes
         */
        @Override
        public byte[] toBytes(Object val, SpecificCharacterSet cs) {
            if (val instanceof double[])
                val = toStrings((double[]) val);
            return super.toBytes(val, cs);
        }

        /**
         * Returns the string value at the given index, or the default when unavailable.
         *
         * @param val        the value
         * @param bigEndian  whether the bytes are big-endian
         * @param valueIndex the value index
         * @param defVal     the default value
         * @return the string value
         */
        @Override
        public String toString(Object val, boolean bigEndian, int valueIndex, String defVal) {
            if (val instanceof double[] ds) {
                return (valueIndex < ds.length && !Double.isNaN(ds[valueIndex])) ? Builder.formatDS(ds[valueIndex])
                        : defVal;
            }
            return super.toString(val, bigEndian, valueIndex, defVal);
        }

        /**
         * Decodes the value into its textual representation.
         *
         * @param val       the value
         * @param bigEndian whether the bytes are big-endian
         * @param cs        the specific character set
         * @return the decoded textual value
         */
        @Override
        public Object toStrings(Object val, boolean bigEndian, SpecificCharacterSet cs) {
            return (val instanceof double[]) ? toStrings((double[]) val) : super.toStrings(val, bigEndian, cs);
        }

        /**
         * Converts an array of doubles to a string or an array of strings.
         *
         * @param ds The array of doubles.
         * @return A single String if the array has one element, or a String array otherwise.
         */
        private Object toStrings(double[] ds) {
            if (ds.length == 1)
                return Builder.formatDS(ds[0]);
            String[] ss = new String[ds.length];
            for (int i = 0; i < ds.length; i++)
                ss[i] = !Double.isNaN(ds[i]) ? Builder.formatDS(ds[i]) : Normal.EMPTY;
            return ss;
        }

        /**
         * Returns the float value at the given index, or the default when unavailable.
         *
         * @param val        the value
         * @param bigEndian  whether the bytes are big-endian
         * @param valueIndex the value index
         * @param defVal     the default value
         * @return the float value
         */
        @Override
        public float toFloat(Object val, boolean bigEndian, int valueIndex, float defVal) {
            double[] ds = (double[]) val;
            return valueIndex < ds.length && !Double.isNaN(ds[valueIndex]) ? (float) ds[valueIndex] : defVal;
        }

        /**
         * Decodes the value into a float array.
         *
         * @param val       the value
         * @param bigEndian whether the bytes are big-endian
         * @return the float array
         */
        @Override
        public float[] toFloats(Object val, boolean bigEndian) {
            double[] ds = (double[]) val;
            float[] fs = new float[ds.length];
            for (int i = 0; i < fs.length; i++)
                fs[i] = (float) ds[i];
            return fs;
        }

        /**
         * Returns the double value at the given index, or the default when unavailable.
         *
         * @param val        the value
         * @param bigEndian  whether the bytes are big-endian
         * @param valueIndex the value index
         * @param defVal     the default value
         * @return the double value
         */
        @Override
        public double toDouble(Object val, boolean bigEndian, int valueIndex, double defVal) {
            double[] ds = (double[]) val;
            return valueIndex < ds.length && !Double.isNaN(ds[valueIndex]) ? ds[valueIndex] : defVal;
        }

        /**
         * Decodes the value into a double array.
         *
         * @param val       the value
         * @param bigEndian whether the bytes are big-endian
         * @return the double array
         */
        @Override
        public double[] toDoubles(Object val, boolean bigEndian) {
            return (double[]) val;
        }

        /**
         * Combines the given float array into a single value object.
         *
         * @param fs        the float array
         * @param bigEndian whether the bytes are big-endian
         * @return the combined value
         */
        @Override
        public Object toValue(float[] fs, boolean bigEndian) {
            if (fs == null || fs.length == 0)
                return Value.NULL;
            if (fs.length == 1)
                return Builder.formatDS(fs[0]);
            String[] ss = new String[fs.length];
            for (int i = 0; i < fs.length; i++)
                ss[i] = Builder.formatDS(fs[i]);
            return ss;
        }

        /**
         * Combines the given double array into a single value object.
         *
         * @param ds        the double array
         * @param bigEndian whether the bytes are big-endian
         * @return the combined value
         */
        @Override
        public Object toValue(double[] ds, boolean bigEndian) {
            if (ds == null || ds.length == 0)
                return Value.NULL;
            return ds;
        }

        /**
         * Appends the textual form of the value to the buffer.
         *
         * @param val       the value
         * @param bigEndian whether the bytes are big-endian
         * @param cs        the specific character set
         * @param maxChars  the maximum number of characters
         * @param sb        the buffer receiving the text
         * @return whether the value fits within the given limit
         */
        @Override
        public boolean prompt(Object val, boolean bigEndian, SpecificCharacterSet cs, int maxChars, StringBuilder sb) {
            if (val instanceof double[])
                val = toStrings((double[]) val);
            return super.prompt(val, bigEndian, cs, maxChars, sb);
        }

    },

    /**
     * Represents Integer String (IS) values, stored internally as longs. Multiple values are separated by the backslash
     * character.
     */
    IS(Symbol.BACKSLASH, null) {

        /**
         * Returns whether this value type is represented as an integer.
         *
         * @return {@code true} if the value type is integral
         */
        @Override
        public boolean isIntValue() {
            return true;
        }

        /**
         * Encodes the value into a byte array.
         *
         * @param val the value
         * @param cs  the specific character set
         * @return the encoded bytes
         */
        @Override
        public byte[] toBytes(Object val, SpecificCharacterSet cs) {
            if (val instanceof long[])
                val = toStrings((long[]) val);
            return super.toBytes(val, cs);
        }

        /**
         * Returns the string value at the given index, or the default when unavailable.
         *
         * @param val        the value
         * @param bigEndian  whether the bytes are big-endian
         * @param valueIndex the value index
         * @param defVal     the default value
         * @return the string value
         */
        @Override
        public String toString(Object val, boolean bigEndian, int valueIndex, String defVal) {
            if (val instanceof long[] ls) {
                return (valueIndex < ls.length && ls[valueIndex] != Integer.MIN_VALUE) ? Long.toString(ls[valueIndex])
                        : defVal;
            }
            return super.toString(val, bigEndian, valueIndex, defVal);
        }

        /**
         * Decodes the value into its textual representation.
         *
         * @param val       the value
         * @param bigEndian whether the bytes are big-endian
         * @param cs        the specific character set
         * @return the decoded textual value
         */
        @Override
        public Object toStrings(Object val, boolean bigEndian, SpecificCharacterSet cs) {
            return (val instanceof long[]) ? toStrings((long[]) val) : super.toStrings(val, bigEndian, cs);
        }

        /**
         * Converts an array of longs to a string or an array of strings.
         *
         * @param ls The array of longs.
         * @return A single String if the array has one element, or a String array otherwise.
         */
        private Object toStrings(long[] ls) {
            if (ls.length == 1)
                return Long.toString(ls[0]);
            String[] ss = new String[ls.length];
            for (int i = 0; i < ls.length; i++)
                ss[i] = ls[i] != Integer.MIN_VALUE ? Long.toString(ls[i]) : Normal.EMPTY;
            return ss;
        }

        /**
         * Returns the integer value at the given index, or the default when unavailable.
         *
         * @param val        the value
         * @param bigEndian  whether the bytes are big-endian
         * @param valueIndex the value index
         * @param defVal     the default value
         * @return the integer value
         */
        @Override
        public int toInt(Object val, boolean bigEndian, int valueIndex, int defVal) {
            return (int) toLong(val, bigEndian, valueIndex, defVal);
        }

        /**
         * Decodes the value into an int array.
         *
         * @param val       the value
         * @param bigEndian whether the bytes are big-endian
         * @return the int array
         */
        @Override
        public int[] toInts(Object val, boolean bigEndian) {
            return longsToInts((long[]) val);
        }

        /**
         * Combines the given int array into a single value object.
         *
         * @param is        the int array
         * @param bigEndian whether the bytes are big-endian
         * @return the combined value
         */
        @Override
        public Object toValue(int[] is, boolean bigEndian) {
            if (is == null || is.length == 0)
                return Value.NULL;
            return intsToLong(is);
        }

        /**
         * Returns the long value at the given index, or the default when unavailable.
         *
         * @param val        the value
         * @param bigEndian  whether the bytes are big-endian
         * @param valueIndex the value index
         * @param defVal     the default value
         * @return the long value
         */
        @Override
        public long toLong(Object val, boolean bigEndian, int valueIndex, long defVal) {
            long[] is = (long[]) val;
            return valueIndex < is.length && is[valueIndex] != Integer.MIN_VALUE ? is[valueIndex] : defVal;
        }

        /**
         * Decodes the value into a long array.
         *
         * @param val       the value
         * @param bigEndian whether the bytes are big-endian
         * @return the long array
         */
        @Override
        public long[] toLongs(Object val, boolean bigEndian) {
            return (long[]) val;
        }

        /**
         * Combines the given long array into a single value object.
         *
         * @param ls        the long array
         * @param bigEndian whether the bytes are big-endian
         * @return the combined value
         */
        @Override
        public Object toValue(long[] ls, boolean bigEndian) {
            if (ls == null || ls.length == 0)
                return Value.NULL;
            return ls;
        }

        /**
         * Appends the textual form of the value to the buffer.
         *
         * @param val       the value
         * @param bigEndian whether the bytes are big-endian
         * @param cs        the specific character set
         * @param maxChars  the maximum number of characters
         * @param sb        the buffer receiving the text
         * @return whether the value fits within the given limit
         */
        @Override
        public boolean prompt(Object val, boolean bigEndian, SpecificCharacterSet cs, int maxChars, StringBuilder sb) {
            if (val instanceof long[])
                val = toStrings((long[]) val);
            return super.prompt(val, bigEndian, cs, maxChars, sb);
        }

    };

    /**
     * The delimiter characters for splitting multi-valued strings.
     */
    final String delimiters;

    /**
     * The associated temporal type for date/time VRs.
     */
    final TemporalType temporalType;

    /**
     * Constructs a string value type.
     *
     * @param delimiters   The delimiter string.
     * @param temporalType The associated temporal type, or null.
     */
    StringValueType(String delimiters, TemporalType temporalType) {
        this.delimiters = delimiters;
        this.temporalType = temporalType;
    }

    /**
     * Appends a trimmed string to a StringBuilder, respecting a maximum character limit.
     *
     * @param s        The string to append.
     * @param maxChars The maximum number of characters to add.
     * @param sb       The StringBuilder to append to.
     * @return {@code true} if the limit was not exceeded, {@code false} otherwise.
     */
    static boolean prompt(String s, int maxChars, StringBuilder sb) {
        int maxLength = sb.length() + maxChars;
        sb.append(s.trim());
        if (sb.length() > maxLength) {
            sb.setLength(maxLength + 1);
            return false;
        }
        return true;
    }

    /**
     * Appends an array of strings to a StringBuilder, separated by backslashes, respecting a maximum character limit.
     *
     * @param ss       The array of strings to append.
     * @param maxChars The maximum number of characters to add.
     * @param sb       The StringBuilder to append to.
     * @return {@code true} if the limit was not exceeded, {@code false} otherwise.
     */
    static boolean prompt(String[] ss, int maxChars, StringBuilder sb) {
        int maxLength = sb.length() + maxChars;
        for (String s : ss) {
            if (s != null)
                sb.append(s);
            if (sb.length() > maxLength) {
                sb.setLength(maxLength + 1);
                return false;
            }
            sb.append(Symbol.C_BACKSLASH);
        }
        sb.setLength(sb.length() - 1);
        return true;
    }

    /**
     * Converts a long array to an int array. This is faster than using streams.
     *
     * @param in The input long array.
     * @return The converted int array.
     */
    public static int[] longsToInts(long[] in) {
        int[] out = new int[in.length];
        for (int i = 0; i < in.length; i++)
            out[i] = (int) in[i];
        return out;
    }

    /**
     * Converts an int array to a long array. This is faster than using streams.
     *
     * @param in The input int array.
     * @return The converted long array.
     */
    public static long[] intsToLong(int[] in) {
        long[] out = new long[in.length];
        for (int i = 0; i < in.length; i++)
            out[i] = in[i];
        return out;
    }

    /**
     * Determines whether string value.
     *
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean isStringValue() {
        return true;
    }

    /**
     * Determines whether int value.
     *
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean isIntValue() {
        return false;
    }

    /**
     * Determines whether temporal type.
     *
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean isTemporalType() {
        return temporalType != null;
    }

    /**
     * Executes the num endian bytes operation.
     *
     * @return the operation result.
     */
    @Override
    public int numEndianBytes() {
        return 1;
    }

    /**
     * Converts this value to ggle endian.
     *
     * @param b        the b.
     * @param preserve the preserve.
     * @return the operation result.
     */
    @Override
    public byte[] toggleEndian(byte[] b, boolean preserve) {
        return b;
    }

    /**
     * Executes the use specific character set operation.
     *
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean useSpecificCharacterSet() {
        return false;
    }

    /**
     * Returns the appropriate character set for encoding/decoding.
     *
     * @param cs The currently configured Specific Character Set.
     * @return The character set to use (either ASCII or the provided one).
     */
    protected SpecificCharacterSet cs(SpecificCharacterSet cs) {
        return SpecificCharacterSet.ASCII;
    }

    /**
     * Converts this value to bytes.
     *
     * @param val the val.
     * @param cs  the cs.
     * @return the operation result.
     */
    @Override
    public byte[] toBytes(Object val, SpecificCharacterSet cs) {
        if (val instanceof byte[])
            return (byte[]) val;
        if (val instanceof String)
            return cs(cs).encode((String) val, delimiters);
        if (val instanceof String[])
            return cs(cs).encode(Builder.concat((String[]) val, Symbol.C_BACKSLASH), delimiters);
        throw new UnsupportedOperationException();
    }

    /**
     * Returns the string representation.
     *
     * @param val        the val.
     * @param bigEndian  the big endian.
     * @param valueIndex the value index.
     * @param defVal     the def val.
     * @return the string representation.
     */
    @Override
    public String toString(Object val, boolean bigEndian, int valueIndex, String defVal) {
        if (val instanceof String)
            return (String) (valueIndex == 0 ? val : defVal);
        if (val instanceof String[] ss) {
            return (valueIndex < ss.length && ss[valueIndex] != null && !ss[valueIndex].isEmpty()) ? ss[valueIndex]
                    : defVal;
        }
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to strings.
     *
     * @param val       the val.
     * @param bigEndian the big endian.
     * @param cs        the cs.
     * @return the operation result.
     */
    @Override
    public Object toStrings(Object val, boolean bigEndian, SpecificCharacterSet cs) {
        if (val instanceof byte[]) {
            return splitAndTrim(cs(cs).decode((byte[]) val, delimiters), cs);
        }
        if (val instanceof String || val instanceof String[])
            return val;
        throw new UnsupportedOperationException();
    }

    /**
     * Splits and trims a string according to the type's delimiter rules.
     *
     * @param s  The string to process.
     * @param cs The specific character set.
     * @return A trimmed String or a String array.
     */
    protected Object splitAndTrim(String s, SpecificCharacterSet cs) {
        return Builder.splitAndTrim(s, Symbol.C_BACKSLASH);
    }

    /**
     * Converts this value to int.
     *
     * @param val        the val.
     * @param bigEndian  the big endian.
     * @param valueIndex the value index.
     * @param defVal     the def val.
     * @return the operation result.
     */
    @Override
    public int toInt(Object val, boolean bigEndian, int valueIndex, int defVal) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to ints.
     *
     * @param val       the val.
     * @param bigEndian the big endian.
     * @return the operation result.
     */
    @Override
    public int[] toInts(Object val, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to long.
     *
     * @param val        the val.
     * @param bigEndian  the big endian.
     * @param valueIndex the value index.
     * @param defVal     the def val.
     * @return the operation result.
     */
    @Override
    public long toLong(Object val, boolean bigEndian, int valueIndex, long defVal) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to longs.
     *
     * @param val       the val.
     * @param bigEndian the big endian.
     * @return the operation result.
     */
    @Override
    public long[] toLongs(Object val, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to float.
     *
     * @param val        the val.
     * @param bigEndian  the big endian.
     * @param valueIndex the value index.
     * @param defVal     the def val.
     * @return the operation result.
     */
    @Override
    public float toFloat(Object val, boolean bigEndian, int valueIndex, float defVal) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to floats.
     *
     * @param val       the val.
     * @param bigEndian the big endian.
     * @return the operation result.
     */
    @Override
    public float[] toFloats(Object val, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to double.
     *
     * @param val        the val.
     * @param bigEndian  the big endian.
     * @param valueIndex the value index.
     * @param defVal     the def val.
     * @return the operation result.
     */
    @Override
    public double toDouble(Object val, boolean bigEndian, int valueIndex, double defVal) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to doubles.
     *
     * @param val       the val.
     * @param bigEndian the big endian.
     * @return the operation result.
     */
    @Override
    public double[] toDoubles(Object val, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to temporal.
     *
     * @param val        the val.
     * @param valueIndex the value index.
     * @param precision  the precision.
     * @return the operation result.
     */
    @Override
    public Temporal toTemporal(Object val, int valueIndex, DatePrecision precision) {
        if (temporalType == null)
            throw new UnsupportedOperationException();
        if (val instanceof String) {
            return valueIndex == 0 ? temporalType.parseTemporal((String) val, precision) : null;
        }
        if (val instanceof String[]) {
            String[] ss = (String[]) val;
            return (valueIndex < ss.length && ss[valueIndex] != null)
                    ? temporalType.parseTemporal(ss[valueIndex], precision)
                    : null;
        }
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to date.
     *
     * @param val        the val.
     * @param tz         the tz.
     * @param valueIndex the value index.
     * @param ceil       the ceil.
     * @param defVal     the def val.
     * @param precision  the precision.
     * @return the operation result.
     */
    @Override
    public Date toDate(Object val, TimeZone tz, int valueIndex, boolean ceil, Date defVal, DatePrecision precision) {
        if (temporalType == null)
            throw new UnsupportedOperationException();
        if (val instanceof String) {
            return valueIndex == 0 ? temporalType.parse(tz, (String) val, ceil, precision) : defVal;
        }
        if (val instanceof String[] ss) {
            return (valueIndex < ss.length && ss[valueIndex] != null)
                    ? temporalType.parse(tz, ss[valueIndex], ceil, precision)
                    : defVal;
        }
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to date.
     *
     * @param val       the val.
     * @param tz        the tz.
     * @param ceil      the ceil.
     * @param precision the precision.
     * @return the operation result.
     */
    @Override
    public Date[] toDate(Object val, TimeZone tz, boolean ceil, DatePrecision precision) {
        if (temporalType == null)
            throw new UnsupportedOperationException();
        if (val instanceof String) {
            precision.precisions = new DatePrecision[1];
            return new Date[] {
                    temporalType.parse(tz, (String) val, ceil, precision.precisions[0] = new DatePrecision()) };
        }
        if (val instanceof String[] ss) {
            Date[] is = new Date[ss.length];
            precision.precisions = new DatePrecision[ss.length];
            for (int i = 0; i < is.length; i++) {
                if (ss[i] != null) {
                    is[i] = temporalType.parse(tz, ss[i], ceil, precision.precisions[i] = new DatePrecision());
                }
            }
            return is;
        }
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to value.
     *
     * @param b the b.
     * @return the operation result.
     */
    @Override
    public Object toValue(byte[] b) {
        return b != null && b.length > 0 ? b : Value.NULL;
    }

    /**
     * Converts this value to value.
     *
     * @param s         the s.
     * @param bigEndian the big endian.
     * @return the operation result.
     */
    @Override
    public Object toValue(String s, boolean bigEndian) {
        if (s == null || s.isEmpty())
            return Value.NULL;
        return toMultiValue(s);
    }

    /**
     * Converts a string into a multi-valued object (String array) based on delimiters.
     *
     * @param s The input string.
     * @return A String or String array object.
     */
    protected Object toMultiValue(String s) {
        return Builder.splitAndTrim(s, Symbol.C_BACKSLASH);
    }

    /**
     * Converts this value to value.
     *
     * @param ss        the ss.
     * @param bigEndian the big endian.
     * @return the operation result.
     */
    @Override
    public Object toValue(String[] ss, boolean bigEndian) {
        if (ss == null || ss.length == 0)
            return Value.NULL;
        if (ss.length == 1)
            return toValue(ss[0], bigEndian);
        return ss;
    }

    /**
     * Converts this value to value.
     *
     * @param is        the is.
     * @param bigEndian the big endian.
     * @return the operation result.
     */
    @Override
    public Object toValue(int[] is, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to value.
     *
     * @param ls        the ls.
     * @param bigEndian the big endian.
     * @return the operation result.
     */
    @Override
    public Object toValue(long[] ls, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to value.
     *
     * @param fs        the fs.
     * @param bigEndian the big endian.
     * @return the operation result.
     */
    @Override
    public Object toValue(float[] fs, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to value.
     *
     * @param ds        the ds.
     * @param bigEndian the big endian.
     * @return the operation result.
     */
    @Override
    public Object toValue(double[] ds, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts this value to value.
     *
     * @param ds        the ds.
     * @param tz        the tz.
     * @param precision the precision.
     * @return the operation result.
     */
    @Override
    public Object toValue(Date[] ds, TimeZone tz, DatePrecision precision) {
        if (temporalType == null)
            throw new UnsupportedOperationException();
        if (ds == null || ds.length == 0)
            return Value.NULL;
        if (ds.length == 1)
            return temporalType.format(tz, ds[0], precision);
        String[] ss = new String[ds.length];
        for (int i = 0; i < ss.length; i++) {
            ss[i] = temporalType.format(tz, ds[i], precision);
        }
        return ss;
    }

    /**
     * Executes the prompt operation.
     *
     * @param val       the val.
     * @param bigEndian the big endian.
     * @param cs        the cs.
     * @param maxChars  the max chars.
     * @param sb        the sb.
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean prompt(Object val, boolean bigEndian, SpecificCharacterSet cs, int maxChars, StringBuilder sb) {
        if (val instanceof byte[])
            return prompt(cs(cs).decode((byte[]) val, delimiters), maxChars, sb);
        if (val instanceof String)
            return prompt((String) val, maxChars, sb);
        if (val instanceof String[])
            return prompt((String[]) val, maxChars, sb);
        return prompt(val.toString(), maxChars, sb);
    }

    /**
     * Executes the vm of operation.
     *
     * @param val the val.
     * @return the operation result.
     */
    @Override
    public int vmOf(Object val) {
        if (val instanceof String)
            return 1;
        if (val instanceof String[] ss) {
            return ss.length;
        }
        throw new UnsupportedOperationException();
    }

}
