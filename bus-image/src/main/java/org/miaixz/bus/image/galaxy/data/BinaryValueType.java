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

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.ByteKit;
import org.miaixz.bus.image.Builder;
import org.miaixz.bus.image.Tag;

/**
 * Enumerates binary value types used in DICOM, providing methods for converting between byte arrays and various
 * primitive types. Each enum constant represents a specific binary data format (e.g., BYTE, SHORT, INT, FLOAT, DOUBLE,
 * TAG, LONG, ULONG) and defines how to handle endianness, conversion to/from strings, and conversion to/from primitive
 * arrays.
 *
 * @author Kimi Liu
 */
enum BinaryValueType implements ValueType {

    /**
     * Represents a single byte value.
     */
    BYTE(1, 1) {

        /**
         * Returns the byte array with the byte order of each value reversed.
         *
         * @param b        the byte array whose byte order is reversed
         * @param preserve whether the byte order is preserved
         * @return the byte array with reversed byte order
         */
        @Override
        public byte[] toggleEndian(byte[] b, boolean preserve) {
            return b;
        }

        /**
         * Decodes the value as a signed integer.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded integer
         */
        @Override
        protected int toInt(byte[] b, int off, boolean bigEndian) {
            return b[off];
        }

        /**
         * Encodes the given integer into the destination byte array.
         *
         * @param i         the integer value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(int i, byte[] b, int off, boolean bigEndian) {
            b[off] = (byte) i;
            return b;
        }

    },
    /**
     * Represents a 2-byte signed short integer value.
     */
    SHORT(2, 2) {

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
         * Returns the byte array with the byte order of each value reversed.
         *
         * @param b        the byte array whose byte order is reversed
         * @param preserve whether the byte order is preserved
         * @return the byte array with reversed byte order
         */
        @Override
        public byte[] toggleEndian(byte[] b, boolean preserve) {
            return ByteKit.swapShorts(preserve ? b.clone() : b, 0, b.length);
        }

        /**
         * Decodes the value as a signed integer.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded integer
         */
        @Override
        protected int toInt(byte[] b, int off, boolean bigEndian) {
            return ByteKit.bytesToShort(b, off, bigEndian);
        }

        /**
         * Decodes the value as a signed long.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded long
         */
        @Override
        protected long toLong(byte[] b, int off, boolean bigEndian) {
            return toInt(b, off, bigEndian);
        }

        /**
         * Encodes the given integer into the destination byte array.
         *
         * @param i         the integer value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(int i, byte[] b, int off, boolean bigEndian) {
            return ByteKit.shortToBytes(i, b, off, bigEndian);
        }

        /**
         * Encodes the given long into the destination byte array.
         *
         * @param l         the long value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(long l, byte[] b, int off, boolean bigEndian) {
            return toBytes((int) l, b, off, bigEndian);
        }

    },
    /**
     * Represents a 2-byte unsigned short integer value.
     */
    USHORT(2, 2) {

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
         * Returns the byte array with the byte order of each value reversed.
         *
         * @param b        the byte array whose byte order is reversed
         * @param preserve whether the byte order is preserved
         * @return the byte array with reversed byte order
         */
        @Override
        public byte[] toggleEndian(byte[] b, boolean preserve) {
            return ByteKit.swapShorts(preserve ? b.clone() : b, 0, b.length);
        }

        /**
         * Decodes the value as a signed integer.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded integer
         */
        @Override
        protected int toInt(byte[] b, int off, boolean bigEndian) {
            return ByteKit.bytesToUShort(b, off, bigEndian);
        }

        /**
         * Decodes the value as a signed long.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded long
         */
        @Override
        protected long toLong(byte[] b, int off, boolean bigEndian) {
            return toInt(b, off, bigEndian);
        }

        /**
         * Encodes the given integer into the destination byte array.
         *
         * @param i         the integer value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(int i, byte[] b, int off, boolean bigEndian) {
            return ByteKit.shortToBytes(i, b, off, bigEndian);
        }

        /**
         * Encodes the given long into the destination byte array.
         *
         * @param l         the long value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(long l, byte[] b, int off, boolean bigEndian) {
            return toBytes((int) l, b, off, bigEndian);
        }

    },
    /**
     * Represents a 4-byte signed integer value.
     */
    INT(4, 4) {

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
         * Returns the byte array with the byte order of each value reversed.
         *
         * @param b        the byte array whose byte order is reversed
         * @param preserve whether the byte order is preserved
         * @return the byte array with reversed byte order
         */
        @Override
        public byte[] toggleEndian(byte[] b, boolean preserve) {
            return ByteKit.swapInts(preserve ? b.clone() : b, 0, b.length);
        }

        /**
         * Decodes the value as a signed integer.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded integer
         */
        @Override
        protected int toInt(byte[] b, int off, boolean bigEndian) {
            return ByteKit.bytesToInt(b, off, bigEndian);
        }

        /**
         * Decodes the value as a signed long.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded long
         */
        @Override
        protected long toLong(byte[] b, int off, boolean bigEndian) {
            return toInt(b, off, bigEndian);
        }

        /**
         * Encodes the given integer into the destination byte array.
         *
         * @param i         the integer value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(int i, byte[] b, int off, boolean bigEndian) {
            return ByteKit.intToBytes(i, b, off, bigEndian);
        }

        /**
         * Encodes the given long into the destination byte array.
         *
         * @param l         the long value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(long l, byte[] b, int off, boolean bigEndian) {
            return toBytes((int) l, b, off, bigEndian);
        }

    },
    /**
     * Represents a 4-byte unsigned integer value.
     */
    UINT(4, 4) {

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
         * Returns the byte array with the byte order of each value reversed.
         *
         * @param b        the byte array whose byte order is reversed
         * @param preserve whether the byte order is preserved
         * @return the byte array with reversed byte order
         */
        @Override
        public byte[] toggleEndian(byte[] b, boolean preserve) {
            return ByteKit.swapInts(preserve ? b.clone() : b, 0, b.length);
        }

        /**
         * Decodes the value as a signed integer.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded integer
         */
        @Override
        protected int toInt(byte[] b, int off, boolean bigEndian) {
            return ByteKit.bytesToInt(b, off, bigEndian);
        }

        /**
         * Decodes the value as a signed long.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded long
         */
        @Override
        protected long toLong(byte[] b, int off, boolean bigEndian) {
            return toInt(b, off, bigEndian);
        }

        /**
         * Encodes the given integer into the destination byte array.
         *
         * @param i         the integer value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(int i, byte[] b, int off, boolean bigEndian) {
            return ByteKit.intToBytes(i, b, off, bigEndian);
        }

        /**
         * Encodes the given long into the destination byte array.
         *
         * @param l         the long value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(long l, byte[] b, int off, boolean bigEndian) {
            return toBytes((int) l, b, off, bigEndian);
        }

        /**
         * Decodes the byte array into a string.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded string
         */
        @Override
        protected String toString(byte[] b, int off, boolean bigEndian) {
            return Integer.toUnsignedString(toInt(b, off, bigEndian));
        }

    },
    /**
     * Represents a DICOM tag, which is a 4-byte value (group and element numbers).
     */
    TAG(4, 2) {

        /**
         * Returns the byte array with the byte order of each value reversed.
         *
         * @param b        the byte array whose byte order is reversed
         * @param preserve whether the byte order is preserved
         * @return the byte array with reversed byte order
         */
        @Override
        public byte[] toggleEndian(byte[] b, boolean preserve) {
            return ByteKit.swapShorts(preserve ? b.clone() : b, 0, b.length);
        }

        /**
         * Decodes the byte array into a string.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded string
         */
        @Override
        protected String toString(byte[] b, int off, boolean bigEndian) {
            return Tag.toHexString(toInt(b, off, bigEndian));
        }

        /**
         * Decodes the value as a signed integer.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded integer
         */
        @Override
        protected int toInt(byte[] b, int off, boolean bigEndian) {
            return ByteKit.bytesToTag(b, off, bigEndian);
        }

        /**
         * Encodes the given string into the destination byte array.
         *
         * @param s         the string value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(String s, byte[] b, int off, boolean bigEndian) {
            return toBytes(Integer.parseInt(s, 16), b, off, bigEndian);
        }

        /**
         * Encodes the given integer into the destination byte array.
         *
         * @param i         the integer value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(int i, byte[] b, int off, boolean bigEndian) {
            return ByteKit.tagToBytes(i, b, off, bigEndian);
        }

    },
    /**
     * Represents an 8-byte signed long integer value.
     */
    LONG(8, 8) {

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
         * Returns the byte array with the byte order of each value reversed.
         *
         * @param b        the byte array whose byte order is reversed
         * @param preserve whether the byte order is preserved
         * @return the byte array with reversed byte order
         */
        @Override
        public byte[] toggleEndian(byte[] b, boolean preserve) {
            return ByteKit.swapLongs(preserve ? b.clone() : b, 0, b.length);
        }

        /**
         * Decodes the value as a signed integer.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded integer
         */
        @Override
        protected int toInt(byte[] b, int off, boolean bigEndian) {
            return (int) toLong(b, off, bigEndian);
        }

        /**
         * Decodes the value as a signed long.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded long
         */
        @Override
        protected long toLong(byte[] b, int off, boolean bigEndian) {
            return ByteKit.bytesToLong(b, off, bigEndian);
        }

        /**
         * Encodes the given integer into the destination byte array.
         *
         * @param i         the integer value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(int i, byte[] b, int off, boolean bigEndian) {
            return toBytes((long) i, b, off, bigEndian);
        }

        /**
         * Encodes the given long into the destination byte array.
         *
         * @param l         the long value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(long l, byte[] b, int off, boolean bigEndian) {
            return ByteKit.longToBytes(l, b, off, bigEndian);
        }

    },
    /**
     * Represents an 8-byte unsigned long integer value.
     */
    ULONG(8, 8) {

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
         * Returns the byte array with the byte order of each value reversed.
         *
         * @param b        the byte array whose byte order is reversed
         * @param preserve whether the byte order is preserved
         * @return the byte array with reversed byte order
         */
        @Override
        public byte[] toggleEndian(byte[] b, boolean preserve) {
            return ByteKit.swapLongs(preserve ? b.clone() : b, 0, b.length);
        }

        /**
         * Decodes the value as a signed integer.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded integer
         */
        @Override
        protected int toInt(byte[] b, int off, boolean bigEndian) {
            return (int) toLong(b, off, bigEndian);
        }

        /**
         * Decodes the value as a signed long.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded long
         */
        @Override
        protected long toLong(byte[] b, int off, boolean bigEndian) {
            return ByteKit.bytesToLong(b, off, bigEndian);
        }

        /**
         * Encodes the given string into the destination byte array.
         *
         * @param s         the string value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(String s, byte[] b, int off, boolean bigEndian) {
            return toBytes(Builder.parseUV(s), b, off, bigEndian);
        }

        /**
         * Encodes the given integer into the destination byte array.
         *
         * @param i         the integer value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(int i, byte[] b, int off, boolean bigEndian) {
            return toBytes((long) i, b, off, bigEndian);
        }

        /**
         * Encodes the given long into the destination byte array.
         *
         * @param l         the long value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(long l, byte[] b, int off, boolean bigEndian) {
            return ByteKit.longToBytes(l, b, off, bigEndian);
        }

        /**
         * Decodes the byte array into a string.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded string
         */
        @Override
        protected String toString(byte[] b, int off, boolean bigEndian) {
            return Long.toUnsignedString(toLong(b, off, bigEndian));
        }

    },
    /**
     * Represents a 4-byte single-precision floating-point value.
     */
    FLOAT(4, 4) {

        /**
         * Returns the byte array with the byte order of each value reversed.
         *
         * @param b        the byte array whose byte order is reversed
         * @param preserve whether the byte order is preserved
         * @return the byte array with reversed byte order
         */
        @Override
        public byte[] toggleEndian(byte[] b, boolean preserve) {
            return ByteKit.swapInts(preserve ? b.clone() : b, 0, b.length);
        }

        /**
         * Decodes the byte array into a string.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded string
         */
        @Override
        protected String toString(byte[] b, int off, boolean bigEndian) {
            return Builder.formatDS(ByteKit.bytesToFloat(b, off, bigEndian));
        }

        /**
         * Decodes the value as a float.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded float
         */
        @Override
        protected float toFloat(byte[] b, int off, boolean bigEndian) {
            return ByteKit.bytesToFloat(b, off, bigEndian);
        }

        /**
         * Decodes the value as a double.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded double
         */
        @Override
        protected double toDouble(byte[] b, int off, boolean bigEndian) {
            return ByteKit.bytesToFloat(b, off, bigEndian);
        }

        /**
         * Encodes the given string into the destination byte array.
         *
         * @param s         the string value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(String s, byte[] b, int off, boolean bigEndian) {
            return toBytes(Float.parseFloat(s), b, off, bigEndian);
        }

        /**
         * Encodes the given float into the destination byte array.
         *
         * @param f         the float value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(float f, byte[] b, int off, boolean bigEndian) {
            return ByteKit.floatToBytes(f, b, off, bigEndian);
        }

        /**
         * Encodes the given double into the destination byte array.
         *
         * @param d         the double value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(double d, byte[] b, int off, boolean bigEndian) {
            return ByteKit.floatToBytes((float) d, b, off, bigEndian);
        }

    },
    /**
     * Represents an 8-byte double-precision floating-point value.
     */
    DOUBLE(8, 8) {

        /**
         * Returns the byte array with the byte order of each value reversed.
         *
         * @param b        the byte array whose byte order is reversed
         * @param preserve whether the byte order is preserved
         * @return the byte array with reversed byte order
         */
        @Override
        public byte[] toggleEndian(byte[] b, boolean preserve) {
            return ByteKit.swapLongs(preserve ? b.clone() : b, 0, b.length);
        }

        /**
         * Decodes the byte array into a string.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded string
         */
        @Override
        protected String toString(byte[] b, int off, boolean bigEndian) {
            return Builder.formatDS(ByteKit.bytesToDouble(b, off, bigEndian));
        }

        /**
         * Decodes the value as a float.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded float
         */
        @Override
        protected float toFloat(byte[] b, int off, boolean bigEndian) {
            return (float) ByteKit.bytesToDouble(b, off, bigEndian);
        }

        /**
         * Decodes the value as a double.
         *
         * @param b         the byte array to decode
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the decoded double
         */
        @Override
        protected double toDouble(byte[] b, int off, boolean bigEndian) {
            return ByteKit.bytesToDouble(b, off, bigEndian);
        }

        /**
         * Encodes the given string into the destination byte array.
         *
         * @param s         the string value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(String s, byte[] b, int off, boolean bigEndian) {
            return toBytes(Double.parseDouble(s), b, off, bigEndian);
        }

        /**
         * Encodes the given float into the destination byte array.
         *
         * @param f         the float value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(float f, byte[] b, int off, boolean bigEndian) {
            return ByteKit.doubleToBytes(f, b, off, bigEndian);
        }

        /**
         * Encodes the given double into the destination byte array.
         *
         * @param d         the double value
         * @param b         the destination byte array
         * @param off       the offset into the byte array
         * @param bigEndian whether the bytes are big-endian
         * @return the destination byte array
         */
        @Override
        protected byte[] toBytes(double d, byte[] b, int off, boolean bigEndian) {
            return ByteKit.doubleToBytes(d, b, off, bigEndian);
        }

    };

    /**
     * The number of bytes this value type occupies.
     */
    final int numBytes;

    /**
     * The number of bytes involved in endian swapping for this value type.
     */
    final int numEndianBytes;

    /**
     * Constructs a {@code BinaryValueType} with the specified number of bytes and endian-swapping bytes.
     *
     * @param numBytes       The number of bytes this value type occupies.
     * @param numEndianBytes The number of bytes involved in endian swapping.
     */
    BinaryValueType(int numBytes, int numEndianBytes) {
        this.numBytes = numBytes;
        this.numEndianBytes = numEndianBytes;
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
     * Determines whether string value.
     *
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean isStringValue() {
        return false;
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
     * Determines whether temporal type.
     *
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean isTemporalType() {
        return false;
    }

    /**
     * Executes the num endian bytes operation.
     *
     * @return the operation result.
     */
    @Override
    public int numEndianBytes() {
        return numEndianBytes;
    }

    /**
     * Converts a byte array segment to its string representation.
     *
     * @param b         The byte array.
     * @param off       The offset in the byte array.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @return The string representation.
     */
    protected String toString(byte[] b, int off, boolean bigEndian) {
        return Long.toString(toLong(b, off, bigEndian));
    }

    /**
     * Converts a byte array segment to an integer.
     *
     * @param b         The byte array.
     * @param off       The offset in the byte array.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @return The integer value.
     * @throws UnsupportedOperationException if this operation is not supported by the specific enum constant.
     */
    protected int toInt(byte[] b, int off, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts a byte array segment to a long.
     *
     * @param b         The byte array.
     * @param off       The offset in the byte array.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @return The long value.
     * @throws UnsupportedOperationException if this operation is not supported by the specific enum constant.
     */
    protected long toLong(byte[] b, int off, boolean bigEndian) {
        return toInt(b, off, bigEndian);
    }

    /**
     * Converts a byte array segment to a float.
     *
     * @param b         The byte array.
     * @param off       The offset in the byte array.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @return The float value.
     * @throws UnsupportedOperationException if this operation is not supported by the specific enum constant.
     */
    protected float toFloat(byte[] b, int off, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts a byte array segment to a double.
     *
     * @param b         The byte array.
     * @param off       The offset in the byte array.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @return The double value.
     * @throws UnsupportedOperationException if this operation is not supported by the specific enum constant.
     */
    protected double toDouble(byte[] b, int off, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts a string to a byte array segment.
     *
     * @param s         The string to convert.
     * @param b         The target byte array.
     * @param off       The offset in the byte array.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @return The modified byte array.
     * @throws UnsupportedOperationException if this operation is not supported by the specific enum constant.
     */
    protected byte[] toBytes(String s, byte[] b, int off, boolean bigEndian) {
        return toBytes(Builder.parseIS(s), b, off, bigEndian);
    }

    /**
     * Converts an integer to a byte array segment.
     *
     * @param i         The integer to convert.
     * @param b         The target byte array.
     * @param off       The offset in the byte array.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @return The modified byte array.
     * @throws UnsupportedOperationException if this operation is not supported by the specific enum constant.
     */
    protected byte[] toBytes(int i, byte[] b, int off, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts a long to a byte array segment.
     *
     * @param l         The long to convert.
     * @param b         The target byte array.
     * @param off       The offset in the byte array.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @return The modified byte array.
     * @throws UnsupportedOperationException if this operation is not supported by the specific enum constant.
     */
    protected byte[] toBytes(long l, byte[] b, int off, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts a float to a byte array segment.
     *
     * @param f         The float to convert.
     * @param b         The target byte array.
     * @param off       The offset in the byte array.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @return The modified byte array.
     * @throws UnsupportedOperationException if this operation is not supported by the specific enum constant.
     */
    protected byte[] toBytes(float f, byte[] b, int off, boolean bigEndian) {
        throw new UnsupportedOperationException();
    }

    /**
     * Converts a double to a byte array segment.
     *
     * @param d         The double to convert.
     * @param b         The target byte array.
     * @param off       The offset in the byte array.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @return The modified byte array.
     * @throws UnsupportedOperationException if this operation is not supported by the specific enum constant.
     */
    protected byte[] toBytes(double d, byte[] b, int off, boolean bigEndian) {
        throw new UnsupportedOperationException();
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
        if (!(val instanceof byte[] b))
            throw new UnsupportedOperationException();

        int len = b.length;
        int off = valueIndex * numBytes;
        return off + numBytes <= len ? toString(b, off, bigEndian) : defVal;
    }

    /**
     * Checks if the given length is a multiple of the number of bytes for this value type.
     *
     * @param len The length to check.
     * @throws IllegalArgumentException if the length is not a multiple of {@code numBytes}.
     */
    private void checkLength(int len) {
        if (len % numBytes != 0)
            throw new IllegalArgumentException("length: " + len);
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
        if (!(val instanceof byte[] b))
            throw new UnsupportedOperationException();

        int len = b.length;
        checkLength(len);
        if (len == numBytes)
            return toString(b, 0, bigEndian);

        String[] ss = new String[len / numBytes];
        for (int i = 0, off = 0; i < ss.length; i++, off += numBytes)
            ss[i] = toString(b, off, bigEndian);
        return ss;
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
        if (!(val instanceof byte[] b))
            throw new UnsupportedOperationException();

        int len = b.length;
        int off = valueIndex * numBytes;
        return off + numBytes <= len ? toInt(b, off, bigEndian) : defVal;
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
        if (!(val instanceof byte[] b))
            throw new UnsupportedOperationException();

        int len = b.length;
        checkLength(len);
        int[] is = new int[len / numBytes];
        for (int i = 0, off = 0; i < is.length; i++, off += numBytes)
            is[i] = toInt(b, off, bigEndian);
        return is;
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
        if (!(val instanceof byte[] b))
            throw new UnsupportedOperationException();

        int len = b.length;
        int off = valueIndex * numBytes;
        return off + numBytes <= len ? toLong(b, off, bigEndian) : defVal;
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
        if (!(val instanceof byte[] b))
            throw new UnsupportedOperationException();

        int len = b.length;
        checkLength(len);
        long[] ls = new long[len / numBytes];
        for (int i = 0, off = 0; i < ls.length; i++, off += numBytes)
            ls[i] = toLong(b, off, bigEndian);
        return ls;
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
        if (!(val instanceof byte[] b))
            throw new UnsupportedOperationException();

        int len = b.length;
        int off = valueIndex * numBytes;
        return off + numBytes <= len ? toFloat(b, off, bigEndian) : defVal;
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
        if (!(val instanceof byte[] b))
            throw new UnsupportedOperationException();

        int len = b.length;
        checkLength(len);
        float[] fs = new float[len / numBytes];
        for (int i = 0, off = 0; i < fs.length; i++, off += numBytes)
            fs[i] = toFloat(b, off, bigEndian);
        return fs;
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
        if (!(val instanceof byte[] b))
            throw new UnsupportedOperationException();

        int len = b.length;
        int off = valueIndex * numBytes;
        return off + numBytes <= len ? toDouble(b, off, bigEndian) : defVal;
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
        if (!(val instanceof byte[] b))
            throw new UnsupportedOperationException();

        int len = b.length;
        checkLength(len);
        double[] ds = new double[len / numBytes];
        for (int i = 0, off = 0; i < ds.length; i++, off += numBytes)
            ds[i] = toDouble(b, off, bigEndian);
        return ds;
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

        return toBytes(s, new byte[numBytes], 0, bigEndian);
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

        byte[] b = new byte[ss.length * numBytes];
        for (int i = 0, off = 0; i < ss.length; i++, off += numBytes)
            toBytes(ss[i], b, off, bigEndian);

        return b;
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
        if (is == null || is.length == 0)
            return Value.NULL;

        byte[] b = new byte[is.length * numBytes];
        for (int i = 0, off = 0; i < is.length; i++, off += numBytes)
            toBytes(is[i], b, off, bigEndian);

        return b;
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
        if (ls == null || ls.length == 0)
            return Value.NULL;

        byte[] b = new byte[ls.length * numBytes];
        for (int i = 0, off = 0; i < ls.length; i++, off += numBytes)
            toBytes(ls[i], b, off, bigEndian);

        return b;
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
        if (fs == null || fs.length == 0)
            return Value.NULL;

        byte[] b = new byte[fs.length * numBytes];
        for (int i = 0, off = 0; i < fs.length; i++, off += numBytes)
            toBytes(fs[i], b, off, bigEndian);

        return b;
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
        if (ds == null || ds.length == 0)
            return Value.NULL;

        byte[] b = new byte[ds.length * numBytes];
        for (int i = 0, off = 0; i < ds.length; i++, off += numBytes)
            toBytes(ds[i], b, off, bigEndian);

        return b;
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
        throw new UnsupportedOperationException();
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
            return prompt((byte[]) val, bigEndian, maxChars, sb);

        return StringValueType.prompt(val.toString(), maxChars, sb);
    }

    /**
     * Appends the string representation of the byte array to the StringBuilder, respecting maxChars.
     *
     * @param b         The byte array to prompt.
     * @param bigEndian {@code true} if big-endian, {@code false} if little-endian.
     * @param maxChars  The maximum number of characters to append.
     * @param sb        The StringBuilder to append to.
     * @return {@code true} if the entire value was appended, {@code false} if truncated.
     */
    private boolean prompt(byte[] b, boolean bigEndian, int maxChars, StringBuilder sb) {
        int maxLength = sb.length() + maxChars;
        for (int i = b.length / numBytes, off = 0; i-- > 0; off += numBytes) {
            sb.append(toString(b, off, bigEndian));
            if (sb.length() > maxLength) {
                sb.setLength(maxLength + 1);
                return false;
            }
            if (i > 0)
                sb.append(Symbol.C_BACKSLASH);
        }
        return true;
    }

    /**
     * Executes the vm of operation.
     *
     * @param val the val.
     * @return the operation result.
     */
    @Override
    public int vmOf(Object val) {
        if (val instanceof byte[]) {
            return ((byte[]) val).length / numBytes;
        }
        throw new UnsupportedOperationException();
    }

}
