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

import java.io.UnsupportedEncodingException;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.*;
import java.util.Arrays;
import java.util.Collection;
import java.util.StringTokenizer;

import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.image.Builder;
import org.miaixz.bus.image.galaxy.SafeBuffer;
import org.miaixz.bus.logger.Logger;

/**
 * Encodes and decodes DICOM text using the declared character-set identifiers and configured Java charset mappings.
 * Supports the default repertoire, UTF-8 and ISO 2022 code extension, including delimiter-aware character-set
 * switching.
 *
 * @author Kimi Liu
 */
public class SpecificCharacterSet {

    /**
     * Provides DICOM processing details.
     */
    public static final SpecificCharacterSet ASCII = new SpecificCharacterSet(new Codec[] { Codec.ISO_646 });

    /**
     * The DICOM UTF-8 character set.
     */
    public static final SpecificCharacterSet UTF8 = new SpecificCharacterSet(new Codec[] { Codec.UTF_8 }, "ISO_IR 192");

    /**
     * Encodes the related value.
     */
    private static final ThreadLocal<SoftReference<Encoder>> cachedEncoder1 = new ThreadLocal<>();

    /**
     * Encodes the related value.
     */
    private static final ThreadLocal<SoftReference<Encoder>> cachedEncoder2 = new ThreadLocal<>();

    /**
     * Provides DICOM processing details.
     */
    private static SpecificCharacterSet DEFAULT = ASCII;

    /**
     * Decodes the related value.
     */
    protected final Codec[] codecs;

    /**
     * Provides DICOM processing details.
     */
    protected final String[] dicomCodes;

    /**
     * Creates a new instance.
     *
     * @param codecs the codecs.
     * @param codes  the codes.
     */
    public SpecificCharacterSet(Codec[] codecs, String... codes) {
        this.codecs = codecs;
        this.dicomCodes = codes;
    }

    /**
     * Gets the related value.
     *
     * @return the result.
     */
    public static SpecificCharacterSet getDefaultCharacterSet() {
        return DEFAULT;
    }

    /**
     * Sets the related value.
     *
     * @param code the code.
     * @throws IllegalArgumentException if the operation cannot be completed.
     */
    public static void setDefaultCharacterSet(String code) {
        SpecificCharacterSet cs = code != null ? valueOf(code) : ASCII;
        if (!cs.containsASCII())
            throw new IllegalArgumentException("Default Character Set must contain ASCII - " + code);
        DEFAULT = cs;
    }

    /**
     * Provides DICOM processing details.
     * <p>
     * Provides DICOM processing details.
     * (Latin-9)，{@code SpecificCharacterSet.setCharsetNameMapping("ISO_IR 100", "windows-1252")} Windows-1252 Provides
     * DICOM processing details. Provides DICOM processing details.
     *
     * @param code        the code.
     * @param charsetName the charset name.
     * @throws IllegalCharsetNameException if the operation cannot be completed.
     * @throws IllegalArgumentException    if the operation cannot be completed.
     * @throws UnsupportedCharsetException if the operation cannot be completed.
     */
    public static void setCharsetNameMapping(String code, String charsetName) {
        Codec.forCode(code, false).setCharsetName(checkCharsetName(charsetName));
    }

    /**
     * Resets DICOM specific character set mappings to the default DICOM PS 3.3 C.12-2 table.
     */
    public static void resetCharsetNameMappings() {
        Codec.resetCharsetNames();
    }

    /**
     * Determines whether the condition is met.
     *
     * @param code the code.
     * @return the result.
     */
    public static String checkSpecificCharacterSet(String code) {
        Codec.forCode(code, false);
        return code;
    }

    /**
     * Determines whether the condition is met.
     *
     * @param charsetName the charset name.
     * @return the result.
     * @throws UnsupportedCharsetException if the operation cannot be completed.
     */
    public static String checkCharsetName(String charsetName) {
        if (!java.nio.charset.Charset.isSupported(charsetName))
            throw new UnsupportedCharsetException(charsetName);
        return charsetName;
    }

    /**
     * Provides DICOM processing details.
     *
     * @param codes the codes.
     * @return the result.
     */
    public static SpecificCharacterSet valueOf(String... codes) {
        if (codes == null || codes.length == 0)
            return DEFAULT;
        boolean iso2022 = codes.length > 1;
        Codec defCodec = SpecificCharacterSet.DEFAULT.codecs[0];
        if (iso2022) {
            codes = checkISO2022(codes);
            if (defCodec == Codec.UTF_8) {
                defCodec = Codec.ISO_646;
            }
        }
        Codec[] infos = new Codec[codes.length];
        for (int i = 0; i < codes.length; i++) {
            infos[i] = Codec.forCode(codes[i], true, defCodec);
        }
        return iso2022 ? new ISO2022(infos, codes) : new SpecificCharacterSet(infos, codes);
    }

    /**
     * Provides DICOM processing details.
     *
     * @param codes the codes.
     * @return true if the condition is met; otherwise false.
     */
    public static boolean trimISO2022(String[] codes) {
        if (codes != null && codes.length == 1 && codes[0].startsWith("ISO 2022")) {
            switch (codes[0]) {
                case "ISO 2022 IR 6":
                    codes[0] = Normal.EMPTY;
                    return true;

                case "ISO 2022 IR 100":
                    codes[0] = "ISO_IR 100";
                    return true;

                case "ISO 2022 IR 101":
                    codes[0] = "ISO_IR 101";
                    return true;

                case "ISO 2022 IR 109":
                    codes[0] = "ISO_IR 109";
                    return true;

                case "ISO 2022 IR 110":
                    codes[0] = "ISO_IR 110";
                    return true;

                case "ISO 2022 IR 144":
                    codes[0] = "ISO_IR 144";
                    return true;

                case "ISO 2022 IR 127":
                    codes[0] = "ISO_IR 127";
                    return true;

                case "ISO 2022 IR 126":
                    codes[0] = "ISO_IR 126";
                    return true;

                case "ISO 2022 IR 138":
                    codes[0] = "ISO_IR 138";
                    return true;

                case "ISO 2022 IR 148":
                    codes[0] = "ISO_IR 148";
                    return true;

                case "ISO 2022 IR 13":
                    codes[0] = "ISO_IR 13";
                    return true;

                case "ISO 2022 IR 166":
                    codes[0] = "ISO_IR 166";
                    return true;
            }
        }
        return false;
    }

    /**
     * Determines whether the condition is met.
     *
     * @param codes the codes.
     * @return the result.
     */
    private static String[] checkISO2022(String[] codes) {
        String[] results = codes;
        for (int i = 0; i < codes.length; i++) {
            String code = codes[i];
            if (code != null && !code.isEmpty() && !code.startsWith("ISO 2022")) {
                switch (code) {
                    case "ISO_IR 100":
                    case "ISO_IR 101":
                    case "ISO_IR 109":
                    case "ISO_IR 110":
                    case "ISO_IR 144":
                    case "ISO_IR 127":
                    case "ISO_IR 126":
                    case "ISO_IR 138":
                    case "ISO_IR 148":
                    case "ISO_IR 13":
                    case "ISO_IR 166":
                        if (results == codes)
                            results = codes.clone();
                        results[i] = "ISO 2022 " + code.substring(4);
                        continue;
                }
                Logger.info(
                        false,
                        "Image",
                        "Invalid Specific Character Set: source={}, fallback={}",
                        Builder.concat(codes, Symbol.C_BACKSLASH),
                        Builder.maskNull(codes[0], Normal.EMPTY));
                return new String[] { codes[0] };
            }
        }
        if (codes != results) {
            Logger.info(
                    false,
                    "Image",
                    "Invalid Specific Character Set: source={}, fallback={}",
                    Builder.concat(codes, Symbol.C_BACKSLASH),
                    Builder.concat(results, Symbol.C_BACKSLASH));
        }
        return ensureFirstContainsASCII(results);
    }

    /**
     * Provides DICOM processing details.
     *
     * @param codes the codes.
     * @return the result.
     */
    private static String[] ensureFirstContainsASCII(String[] codes) {
        for (int i = 0; i < codes.length; i++) {
            if (Codec.forCode(codes[i]).containsASCII()) {
                if (i == 0)
                    return codes;
                String[] clone = codes.clone();
                clone[0] = codes[i];
                clone[i] = codes[0];
                Logger.info(
                        false,
                        "Image",
                        "Invalid Specific Character Set: source={}, fallback={}",
                        Builder.concat(codes, Symbol.C_BACKSLASH),
                        Builder.concat(clone, Symbol.C_BACKSLASH));
                return clone;
            }
        }
        String[] withASCII = new String[1 + codes.length];
        withASCII[0] = Normal.EMPTY;
        System.arraycopy(codes, 0, withASCII, 1, codes.length);
        Logger.info(
                false,
                "Image",
                "Invalid Specific Character Set: source={}, fallback={}",
                Builder.concat(codes, Symbol.C_BACKSLASH),
                Builder.concat(withASCII, Symbol.C_BACKSLASH));
        return withASCII;
    }

    /**
     * Gets the related value.
     *
     * @param tl    the tl.
     * @param codec the codec.
     * @return the result.
     */
    private static Encoder encoder(ThreadLocal<SoftReference<Encoder>> tl, Codec codec) {
        SoftReference<Encoder> sr;
        Encoder enc;
        if ((sr = tl.get()) == null || (enc = sr.get()) == null || enc.codec != codec)
            tl.set(new SoftReference<>(enc = new Encoder(codec)));
        return enc;
    }

    /**
     * Gets the related value.
     *
     * @return the result.
     */
    public String[] toCodes() {
        return dicomCodes;
    }

    /**
     * Encodes the related value.
     *
     * @param val        the val.
     * @param delimiters the delimiters.
     * @return the result.
     */
    public byte[] encode(String val, String delimiters) {
        return codecs[0].encode(val);
    }

    /**
     * Decodes the related value.
     *
     * @param val        the val.
     * @param delimiters the delimiters.
     * @return the result.
     */
    public String decode(byte[] val, String delimiters) {
        return codecs[0].decode(val, 0, val.length);
    }

    /**
     * Determines whether the condition is met.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isUTF8() {
        return codecs[0].equals(Codec.UTF_8);
    }

    /**
     * Determines whether the condition is met.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean isASCII() {
        return codecs[0].equals(Codec.ISO_646);
    }

    /**
     * Determines whether the condition is met.
     *
     * @return true if the condition is met; otherwise false.
     */
    public boolean containsASCII() {
        return codecs[0].containsASCII();
    }

    /**
     * Determines whether the condition is met.
     *
     * @param other the other.
     * @return true if the condition is met; otherwise false.
     */
    public boolean contains(SpecificCharacterSet other) {
        return Arrays.equals(codecs, other.codecs) || (other.isASCII() || other == ASCII) && containsASCII();
    }

    /**
     * Determines whether every supplied character set contains this character set.
     *
     * @param others the character sets to check
     * @return true if every supplied character set contains this character set
     */
    public boolean containedByAll(Collection<SpecificCharacterSet> others) {
        for (SpecificCharacterSet other : others) {
            if (!other.contains(this))
                return false;
        }
        return true;
    }

    /**
     * Finds a common character set, falling back to UTF-8 for incompatible character sets.
     *
     * @param cs1 the first character set
     * @param cs2 the second character set
     * @return the common character set
     */
    public static SpecificCharacterSet common(SpecificCharacterSet cs1, SpecificCharacterSet cs2) {
        return cs1.contains(cs2) ? cs1 : cs2.contains(cs1) ? cs2 : UTF8;
    }

    /**
     * Finds a common character set for the supplied character sets.
     *
     * @param cs     the initial character set
     * @param others the other character sets
     * @return the common character set
     */
    public static SpecificCharacterSet common(SpecificCharacterSet cs, Collection<SpecificCharacterSet> others) {
        for (SpecificCharacterSet other : others)
            cs = common(cs, other);
        return cs;
    }

    /**
     * Provides DICOM processing details.
     *
     * @param s the s.
     * @return the result.
     */
    public String toText(String s) {
        return codecs[0].toText(s);
    }

    /**
     * Compares this instance with another object for equality.
     *
     * @param other the other.
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean equals(Object other) {
        if (other == null) {
            return false;
        }
        if (getClass() != other.getClass()) {
            return false;
        }
        final SpecificCharacterSet othercs = (SpecificCharacterSet) other;
        return Arrays.equals(this.codecs, othercs.codecs);
    }

    /**
     * Returns the hash code.
     *
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public int hashCode() {
        return Arrays.hashCode(this.codecs);
    }

    /**
     * Returns the string representation.
     *
     * @return the character set and its DICOM codes
     */
    @Override
    public String toString() {
        return "SpecificCharacterSet" + Arrays.toString(dicomCodes);
    }

    /**
     * Codec enumeration defining various character sets supported in DICOM
     *
     * @author Kimi Liu
     */
    private enum Codec {

        /**
         * ISO 646 (ASCII) Character Set
         */
        ISO_646(true, 0x2842, 0, 1),

        /**
         * ISO 8859-1 (Latin-1) Character Set
         */
        ISO_8859_1(true, 0x2842, 0x2d41, 1),

        /**
         * ISO 8859-2 (Latin-2) Character Set
         */
        ISO_8859_2(true, 0x2842, 0x2d42, 1),

        /**
         * ISO 8859-3 (Latin-3) Character Set
         */
        ISO_8859_3(true, 0x2842, 0x2d43, 1),

        /**
         * ISO 8859-4 (Latin-4) Character Set
         */
        ISO_8859_4(true, 0x2842, 0x2d44, 1),

        /**
         * ISO 8859-5 (Cyrillic) Character Set
         */
        ISO_8859_5(true, 0x2842, 0x2d4c, 1),

        /**
         * ISO 8859-6 (Arabic) Character Set
         */
        ISO_8859_6(true, 0x2842, 0x2d47, 1),

        /**
         * ISO 8859-7 (Greek) Character Set
         */
        ISO_8859_7(true, 0x2842, 0x2d46, 1),

        /**
         * ISO 8859-8 (Hebrew) Character Set
         */
        ISO_8859_8(true, 0x2842, 0x2d48, 1),

        /**
         * ISO 8859-9 (Latin-5) Character Set
         */
        ISO_8859_9(true, 0x2842, 0x2d4d, 1),

        /**
         * JIS X 0201 Character Set
         */
        JIS_X_201(true, 0x284a, 0x2949, 1) {

            /**
             * Decodes the given text.
             *
             * @param s the string value
             * @return the decoded text
             */
            @Override
            public String toText(String s) {
                return s.replace(Symbol.C_BACKSLASH, Symbol.C_CNY);
            }

        },

        /**
         * TIS-620 (Thai) Character Set
         */
        TIS_620(true, 0x2842, 0x2d54, 1),

        /**
         * JIS X 0208 Character Set
         */
        JIS_X_208(false, 0x2442, 0, 1),

        /**
         * JIS X 0212 Character Set
         */
        JIS_X_212(false, 0x242844, 0, 2),

        /**
         * KS X 1001 (Korean) Character Set
         */
        KS_X_1001(false, 0, 0x242943, -1),

        /**
         * GB2312 (Simplified Chinese) Character Set
         */
        GB2312(false, 0, 0x242941, -1),

        /**
         * UTF-8 Character Set
         */
        UTF_8(true, 0, 0, -1),

        /**
         * GB18030 Character Set
         */
        GB18030(false, 0, 0, -1);

        /**
         * Character Set Name Array
         */
        private static final String[] charsetNames = resetCharsetNames(new String[18]);

        /**
         * Whether Contains ASCII Flag
         */
        private final boolean containsASCII;

        /**
         * Escape Sequence 0
         */
        private final int escSeq0;

        /**
         * Escape Sequence 1
         */
        private final int escSeq1;

        /**
         * Bytes Per Character
         */
        private final int bytesPerChar;

        /**
         * Creates a new instance.
         *
         * @param containsASCII the contains ascii.
         * @param escSeq0       the esc seq0.
         * @param escSeq1       the esc seq1.
         * @param bytesPerChar  the bytes per char.
         */
        Codec(boolean containsASCII, int escSeq0, int escSeq1, int bytesPerChar) {
            this.containsASCII = containsASCII;
            this.escSeq0 = escSeq0;
            this.escSeq1 = escSeq1;
            this.bytesPerChar = bytesPerChar;
        }

        /**
         * Resets the related value.
         */
        private static void resetCharsetNames() {
            resetCharsetNames(charsetNames);
        }

        /**
         * Resets the related value.
         *
         * @param charsetNames the charset names.
         * @return the result.
         */
        private static String[] resetCharsetNames(String[] charsetNames) {
            charsetNames[0] = Charset.DEFAULT_US_ASCII;
            charsetNames[1] = Charset.DEFAULT_ISO_8859_1;
            charsetNames[2] = "ISO-8859-2";
            charsetNames[3] = "ISO-8859-3";
            charsetNames[4] = "ISO-8859-4";
            charsetNames[5] = "ISO-8859-5";
            charsetNames[6] = "ISO-8859-6";
            charsetNames[7] = "ISO-8859-7";
            charsetNames[8] = "ISO-8859-8";
            charsetNames[9] = "ISO-8859-9";
            charsetNames[10] = "JIS_X0201";
            charsetNames[11] = "TIS-620";
            charsetNames[12] = "x-JIS0208";
            charsetNames[13] = "JIS_X0212-1990";
            charsetNames[14] = "EUC-KR";
            charsetNames[15] = Charset.DEFAULT_GB_2312;
            charsetNames[16] = Charset.DEFAULT_UTF_8;
            charsetNames[17] = Charset.DEFAULT_GB_18030;
            return charsetNames;
        }

        /**
         * Gets the related value.
         *
         * @param code the code.
         * @return the result.
         */
        public static Codec forCode(String code) {
            return forCode(code, true);
        }

        /**
         * Gets the related value.
         *
         * @param code    the code.
         * @param lenient the lenient.
         * @return the result.
         */
        private static Codec forCode(String code, boolean lenient) {
            return forCode(code, lenient, SpecificCharacterSet.DEFAULT.codecs[0]);
        }

        /**
         * Gets the related value.
         *
         * @param code     the code.
         * @param lenient  the lenient.
         * @param defCodec the def codec.
         * @return the result.
         */
        private static Codec forCode(String code, boolean lenient, Codec defCodec) {
            switch (code != null ? code : Normal.EMPTY) {
                case Normal.EMPTY:
                case "ISO 2022 IR 6":
                    return defCodec;

                case "ISO_IR 100":
                case "ISO 2022 IR 100":
                    return Codec.ISO_8859_1;

                case "ISO_IR 101":
                case "ISO 2022 IR 101":
                    return Codec.ISO_8859_2;

                case "ISO_IR 109":
                case "ISO 2022 IR 109":
                    return Codec.ISO_8859_3;

                case "ISO_IR 110":
                case "ISO 2022 IR 110":
                    return Codec.ISO_8859_4;

                case "ISO_IR 144":
                case "ISO 2022 IR 144":
                    return Codec.ISO_8859_5;

                case "ISO_IR 127":
                case "ISO 2022 IR 127":
                    return Codec.ISO_8859_6;

                case "ISO_IR 126":
                case "ISO 2022 IR 126":
                    return Codec.ISO_8859_7;

                case "ISO_IR 138":
                case "ISO 2022 IR 138":
                    return Codec.ISO_8859_8;

                case "ISO_IR 148":
                case "ISO 2022 IR 148":
                    return Codec.ISO_8859_9;

                case "ISO_IR 13":
                case "ISO 2022 IR 13":
                    return Codec.JIS_X_201;

                case "ISO_IR 166":
                case "ISO 2022 IR 166":
                    return Codec.TIS_620;

                case "ISO 2022 IR 87":
                    return Codec.JIS_X_208;

                case "ISO 2022 IR 159":
                    return Codec.JIS_X_212;

                case "ISO 2022 IR 149":
                    return Codec.KS_X_1001;

                case "ISO 2022 IR 58":
                    return Codec.GB2312;

                case "ISO_IR 192":
                    return Codec.UTF_8;

                case Charset.DEFAULT_GB_18030:
                case Charset.DEFAULT_GBK:
                    return Codec.GB18030;
            }
            if (!lenient)
                throw new IllegalArgumentException("No such Specific Character Set Code: " + code);
            return defCodec;
        }

        /**
         * Encodes the related value.
         *
         * @param val the val.
         * @return the result.
         */
        public byte[] encode(String val) {
            try {
                return val.getBytes(charsetName());
            } catch (UnsupportedEncodingException e) {
                throw new AssertionError(e);
            }
        }

        /**
         * Gets the related value.
         *
         * @return the result.
         */
        private String charsetName() {
            return charsetNames[ordinal()];
        }

        /**
         * Sets the related value.
         *
         * @param charsetName the charset name.
         */
        private void setCharsetName(String charsetName) {
            charsetNames[ordinal()] = charsetName;
        }

        /**
         * Decodes the related value.
         *
         * @param b   the b.
         * @param off the off.
         * @param len the len.
         * @return the result.
         */
        public String decode(byte[] b, int off, int len) {
            try {
                return new String(b, off, len, charsetName());
            } catch (UnsupportedEncodingException e) {
                throw new AssertionError(e);
            }
        }

        /**
         * Determines whether the condition is met.
         *
         * @return true if the condition is met; otherwise false.
         */
        public boolean containsASCII() {
            return containsASCII;
        }

        /**
         * Gets the related value.
         *
         * @return the result.
         */
        public int getEscSeq0() {
            return escSeq0;
        }

        /**
         * Gets the related value.
         *
         * @return the result.
         */
        public int getEscSeq1() {
            return escSeq1;
        }

        /**
         * Gets the related value.
         *
         * @return the result.
         */
        public int getBytesPerChar() {
            return bytesPerChar;
        }

        /**
         * Provides DICOM processing details.
         *
         * @param s the s.
         * @return the result.
         */
        public String toText(String s) {
            return s;
        }

    }

    /**
     * G0/G1 Character Set Range Enumeration
     *
     * @author Kimi Liu
     */
    private enum G0G1 {
        /**
         * G0 Only
         */
        G0,
        /**
         * G1 Only
         */
        G1,
        /**
         * G0 and G1
         */
        Both

    }

    /**
     * Encoder class for encoding characters into bytes
     *
     * @author Kimi Liu
     */
    private static final class Encoder {

        /**
         * Codec
         */
        final Codec codec;

        /**
         * Character Set Encoder
         */
        final CharsetEncoder encoder;

        /**
         * Creates a new instance.
         *
         * @param codec the codec.
         */
        public Encoder(Codec codec) {
            this.codec = codec;
            this.encoder = java.nio.charset.Charset.forName(codec.charsetName()).newEncoder();
        }

        /**
         * Adds the related value.
         *
         * @param bb  the bb.
         * @param seq the seq.
         */
        private static void escSeq(ByteBuffer bb, int seq) {
            if (seq == 0)
                return;
            bb.put((byte) 0x1b);
            int b1 = seq >> 16;
            if (b1 != 0)
                bb.put((byte) b1);
            bb.put((byte) (seq >> 8));
            bb.put((byte) seq);
        }

        /**
         * Encodes the related value.
         *
         * @param cb          the cb.
         * @param bb          the bb.
         * @param escSeq      the esc seq.
         * @param useRange    the use range.
         * @param errorAction the error action.
         * @return true if the condition is met; otherwise false.
         */
        public boolean encode(CharBuffer cb, ByteBuffer bb, int escSeq, G0G1 useRange, CodingErrorAction errorAction) {
            encoder.onMalformedInput(errorAction).onUnmappableCharacter(errorAction).reset();
            int cbmark = cb.position();
            int bbmark = bb.position();
            try {
                escSeq(bb, escSeq);
                int graphicCharStart = bb.position();
                CoderResult cr = encoder.encode(cb, bb, true);
                if (!cr.isUnderflow())
                    cr.throwException();
                cr = encoder.flush(bb);
                if (!cr.isUnderflow())
                    cr.throwException();
                if (useRange == G0G1.G0) {
                    for (int i = graphicCharStart, end = bb.position(); i < end; ++i) {
                        if (0 > bb.get(i)) {
                            throw new CharacterCodingException();
                        }
                    }
                } else if (useRange == G0G1.G1) {
                    for (int i = graphicCharStart, end = bb.position(); i < end; ++i) {
                        if (0 <= bb.get(i)) {
                            throw new CharacterCodingException();
                        }
                    }
                }
                // if useRange == G0G1.Both, then do nothing
            } catch (CharacterCodingException x) {
                SafeBuffer.position(cb, cbmark);
                SafeBuffer.position(bb, bbmark);
                return false;
            }
            return true;
        }

        /**
         * Gets the related value.
         *
         * @return the result.
         */
        public byte[] replacement() {
            return encoder.replacement();
        }

    }

    /**
     * DICOM ISO 2022 codec that switches character repertoires through escape sequences and resets at delimiters.
     *
     * @author Kimi Liu
     */
    private static final class ISO2022 extends SpecificCharacterSet {

        /**
         * Creates a new instance.
         *
         * @param charsetInfos the charset infos.
         * @param codes        the codes.
         */
        private ISO2022(Codec[] charsetInfos, String... codes) {
            super(charsetInfos, codes);
        }

        /**
         * Executes the encode operation.
         *
         * @param val        the val.
         * @param delimiters the delimiters.
         * @return the operation result.
         */
        @Override
        public byte[] encode(String val, String delimiters) {
            int strlen = val.length();
            CharBuffer cb = CharBuffer.wrap(val.toCharArray());
            Encoder enc1 = encoder(cachedEncoder1, codecs[0]);
            byte[] buf = new byte[strlen];
            ByteBuffer bb = ByteBuffer.wrap(buf);
            // Try to encode the entire string value using the character set specified by value1 of (0008,0005) specific
            // character set
            if (!enc1.encode(cb, bb, 0, G0G1.Both, CodingErrorAction.REPORT)) {
                // Split the entire string value according to VR-specific delimiters
                // And try to encode each component separately
                Encoder[] encs = new Encoder[codecs.length];
                encs[0] = enc1;
                encs[1] = encoder(cachedEncoder2, codecs[1]);
                StringTokenizer comps = new StringTokenizer(val, delimiters, true);
                buf = new byte[(2 + 4) * strlen];
                bb = ByteBuffer.wrap(buf);
                int[] cur = { 0, 0 };
                while (comps.hasMoreTokens()) {
                    String comp = comps.nextToken();
                    if (comp.length() == 1 && delimiters.indexOf(comp.charAt(0)) >= 0) { // If it is a delimiter
                        activateInitialCharacterSet(bb, cur);
                        bb.put((byte) comp.charAt(0));
                        continue;
                    }
                    cb = CharBuffer.wrap(comp.toCharArray());
                    encodeComponent(encs, cb, bb, cur);
                }
                activateInitialCharacterSet(bb, cur);
            }
            return Arrays.copyOf(buf, bb.position());
        }

        /**
         * Encodes the related value.
         *
         * @param encs the encs.
         * @param cb   the cb.
         * @param bb   the bb.
         * @param cur  the cur.
         */
        private void encodeComponent(Encoder[] encs, CharBuffer cb, ByteBuffer bb, int[] cur) {
            // Try to encode component using G1's current active character set
            if (codecs[cur[1]].getEscSeq1() != 0 && encs[cur[1]].encode(cb, bb, 0, G0G1.G1, CodingErrorAction.REPORT))
                return;
            // Try to encode component using G0's current active character set, if different from G1
            if ((codecs[cur[1]].getEscSeq1() == 0 || codecs[cur[1]].getEscSeq0() != codecs[cur[0]].getEscSeq0())
                    && encs[cur[0]].encode(cb, bb, 0, G0G1.G0, CodingErrorAction.REPORT))
                return;
            int next = encs.length;
            while (--next >= 0) {
                if (encs[next] == null)
                    encs[next] = new Encoder(codecs[next]);
                if (codecs[next].getEscSeq1() != 0) {
                    if (encs[next].encode(cb, bb, codecs[next].getEscSeq1(), G0G1.G1, CodingErrorAction.REPORT)) {
                        cur[1] = next;
                        break;
                    }
                }
                if (codecs[next].getEscSeq0() != 0) {
                    if (encs[next].encode(cb, bb, codecs[next].getEscSeq0(), G0G1.G0, CodingErrorAction.REPORT)) {
                        cur[0] = next;
                        break;
                    }
                }
            }
            if (next < 0) {
                if (cb.length() > 1) {
                    for (int i = 0; i < cb.length(); i++) {
                        encodeComponent(encs, cb.subSequence(i, i + 1), bb, cur);
                    }
                } else {
                    // Unable to encode characters using any specified character set,
                    // Use G0's current character set to encode it, using character set decoder's default replacement
                    // Replace characters that cannot be encoded
                    bb.put(encs[cur[0]].replacement());
                }
            }
        }

        /**
         * Provides DICOM processing details.
         *
         * @param bb  the bb.
         * @param cur the cur.
         */
        private void activateInitialCharacterSet(ByteBuffer bb, int[] cur) {
            if (cur[0] != 0) {
                Encoder.escSeq(bb, codecs[0].getEscSeq0());
                cur[0] = 0;
            }
            if (cur[1] != 0) {
                Encoder.escSeq(bb, codecs[0].getEscSeq1());
                cur[1] = 0;
            }
        }

        /**
         * Executes the decode operation.
         *
         * @param b          the b.
         * @param delimiters the delimiters.
         * @return the operation result.
         */
        @Override
        public String decode(byte[] b, String delimiters) {
            Codec[] codec = { codecs[0], codecs[0] };
            int g = 0;
            int off = 0;
            int cur = 0;
            StringBuilder sb = new StringBuilder(b.length);
            while (cur < b.length) {
                if (b[cur] == 0x1b && cur + 2 < b.length) { // ESC
                    if (off < cur) {
                        sb.append(codec[g].decode(b, off, cur - off));
                    }
                    int esc0 = cur++;
                    int esc1 = cur++;
                    int esc2 = cur++;
                    switch (((b[esc1] & 255) << 8) + (b[esc2] & 255)) {
                        case 0x2428:
                            if (cur < b.length && b[cur++] == 0x44) {
                                codec[0] = Codec.JIS_X_212;
                            } else { // Decode invalid ESC sequence as characters
                                sb.append(codec[0].decode(b, esc0, cur - esc0));
                            }
                            break;

                        case 0x2429:
                            switch (cur < b.length ? b[cur++] : -1) {
                                case 0x41:
                                    switchCodec(codec, 1, Codec.GB2312);
                                    break;

                                case 0x43:
                                    switchCodec(codec, 1, Codec.KS_X_1001);
                                    break;

                                default: // DICOMESCDICOM
                                    sb.append(codec[0].decode(b, esc0, cur - esc0));
                            }
                            break;

                        case 0x2442:
                            codec[0] = Codec.JIS_X_208;
                            break;

                        case 0x2842:
                            switchCodec(codec, 0, Codec.ISO_646);
                            break;

                        case 0x284a:
                            codec[0] = Codec.JIS_X_201;
                            if (codec[1].getEscSeq1() == 0)
                                codec[1] = codec[0];
                            break;

                        case 0x2949:
                            codec[1] = Codec.JIS_X_201;
                            break;

                        case 0x2d41:
                            switchCodec(codec, 1, Codec.ISO_8859_1);
                            break;

                        case 0x2d42:
                            switchCodec(codec, 1, Codec.ISO_8859_2);
                            break;

                        case 0x2d43:
                            switchCodec(codec, 1, Codec.ISO_8859_3);
                            break;

                        case 0x2d44:
                            switchCodec(codec, 1, Codec.ISO_8859_4);
                            break;

                        case 0x2d46:
                            switchCodec(codec, 1, Codec.ISO_8859_7);
                            break;

                        case 0x2d47:
                            switchCodec(codec, 1, Codec.ISO_8859_6);
                            break;

                        case 0x2d48:
                            switchCodec(codec, 1, Codec.ISO_8859_8);
                            break;

                        case 0x2d4c:
                            switchCodec(codec, 1, Codec.ISO_8859_5);
                            break;

                        case 0x2d4d:
                            switchCodec(codec, 1, Codec.ISO_8859_9);
                            break;

                        case 0x2d54:
                            switchCodec(codec, 1, Codec.TIS_620);
                            break;

                        default: // DICOMESCDICOM
                            sb.append(codec[0].decode(b, esc0, cur - esc0));
                    }
                    off = cur;
                } else {
                    if (codec[0] != codec[1] && g == (b[cur] < 0 ? 0 : 1)) {
                        if (off < cur) {
                            sb.append(codec[g].decode(b, off, cur - off));
                        }
                        off = cur;
                        g = 1 - g;
                    }
                    if (g == 0 && codec[g].containsASCII & delimiters.indexOf(b[cur]) >= 0)
                        codec[0] = codec[1] = codecs[0];
                    int bytesPerChar = codec[g].getBytesPerChar();
                    cur += bytesPerChar > 0 ? bytesPerChar : b[cur] < 0 ? 2 : 1;
                }
            }
            if (off < cur) {
                sb.append(codec[g].decode(b, off, Math.min(cur, b.length) - off));
            }
            return sb.toString();
        }

        /**
         * Decodes the related value.
         *
         * @param codecs the codecs.
         * @param i      the i.
         * @param codec  the codec.
         */
        private void switchCodec(Codec[] codecs, int i, Codec codec) {
            codecs[i] = codec;
            if (codecs[0].getEscSeq0() == codecs[1].getEscSeq0())
                codecs[0] = codecs[1];
        }

    }

}
