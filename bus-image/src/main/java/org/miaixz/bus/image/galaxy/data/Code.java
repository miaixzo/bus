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

import java.io.Serial;
import java.io.Serializable;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Objects;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.image.Tag;

/**
 * DICOM coded concept containing a code value, coding scheme, meaning and optional context-group qualifiers.
 *
 * @author Kimi Liu
 */
public class Code implements Serializable {

    @Serial
    private static final long serialVersionUID = 2556198555881L;

    /**
     * The no code meaning value.
     */
    private static final String NO_CODE_MEANING = "<none>";

    /**
     * The key value.
     */
    private transient final Key key = new Key();

    /**
     * The code value value.
     */
    private String codeValue;

    /**
     * The coding scheme designator value.
     */
    private String codingSchemeDesignator;

    /**
     * The coding scheme version value.
     */
    private String codingSchemeVersion;

    /**
     * The code meaning value.
     */
    private String codeMeaning;

    /**
     * The context group extension flag value.
     */
    private String contextGroupExtensionFlag;

    /**
     * The context group extension creator UID value.
     */
    private String contextGroupExtensionCreatorUID;

    /**
     * The context identifier value.
     */
    private String contextIdentifier;

    /**
     * The context UID value.
     */
    private String contextUID;

    /**
     * Creates a new instance.
     *
     * @param codeValue              the code value.
     * @param codingSchemeDesignator the coding scheme designator.
     * @param codingSchemeVersion    the coding scheme version.
     * @param codeMeaning            the code meaning.
     */
    public Code(String codeValue, String codingSchemeDesignator, String codingSchemeVersion, String codeMeaning) {
        if (codeValue == null)
            throw new NullPointerException("Missing Code Value");
        if (isURN(codeValue)) {
            if (codingSchemeDesignator != null || codingSchemeVersion != null)
                throw new IllegalArgumentException("URN Code Value with Coding Scheme Designator");
        } else {
            if (codingSchemeDesignator == null)
                throw new NullPointerException("Missing Coding Scheme Designator");
        }
        if (codeMeaning == null)
            throw new NullPointerException("Missing Code Meaning");
        this.codeValue = codeValue;
        this.codingSchemeDesignator = codingSchemeDesignator;
        this.codingSchemeVersion = nullifyDCM01(codingSchemeDesignator, codingSchemeVersion);
        this.codeMeaning = codeMeaning;
    }

    /**
     * Creates a new instance.
     *
     * @param s the s.
     */
    public Code(String s) {
        int len = s.length();
        if (len < 9 || s.charAt(0) != Symbol.C_PARENTHESE_LEFT || s.charAt(len - 2) != Symbol.C_DOUBLE_QUOTES
                || s.charAt(len - 1) != Symbol.C_PARENTHESE_RIGHT)
            throw new IllegalArgumentException(s);

        int endVal = s.indexOf(Symbol.C_COMMA);
        int endScheme = s.indexOf(Symbol.C_COMMA, endVal + 1);
        int startMeaning = s.indexOf(Symbol.C_DOUBLE_QUOTES, endScheme + 1) + 1;
        this.codeValue = trimsubstring(s, 1, endVal, false);
        if (isURN(codeValue)) {
            trimsubstring(s, endVal + 1, endScheme, true);
        } else {
            this.codingSchemeDesignator = trimsubstring(s, endVal + 1, endScheme, false);
            if (codingSchemeDesignator.endsWith(Symbol.BRACKET_RIGHT)) {
                int endVersion = s.lastIndexOf(Symbol.C_BRACKET_RIGHT, endScheme - 1);
                endScheme = s.lastIndexOf(Symbol.C_BRACKET_LEFT, endVersion - 1);
                this.codingSchemeDesignator = trimsubstring(s, endVal + 1, endScheme, false);
                this.codingSchemeVersion = nullifyDCM01(
                        codingSchemeDesignator,
                        trimsubstring(s, endScheme + 1, endVersion, false));
            }
        }
        this.codeMeaning = trimsubstring(s, startMeaning, len - 2, false);
    }

    /**
     * Creates a new instance.
     *
     * @param item the item.
     */
    public Code(Attributes item) {
        this(codeValueOf(item), item.getString(Tag.CodingSchemeDesignator, null),
                item.getString(Tag.CodingSchemeVersion, null), item.getString(Tag.CodeMeaning, NO_CODE_MEANING));
        this.contextGroupExtensionFlag = item.getString(Tag.ContextGroupExtensionFlag, null);
        this.contextGroupExtensionCreatorUID = item.getString(Tag.ContextGroupExtensionCreatorUID, null);
        this.contextIdentifier = item.getString(Tag.ContextIdentifier, null);
        this.contextUID = item.getString(Tag.ContextUID, null);
    }

    /**
     * Creates a new instance.
     */
    protected Code() {
        // No initialization required.
    } // needed for JPA

    /**
     * Executes the nullify dcm01 operation.
     *
     * @param codingSchemeDesignator the coding scheme designator.
     * @param codingSchemeVersion    the coding scheme version.
     * @return the operation result.
     */
    private static String nullifyDCM01(String codingSchemeDesignator, String codingSchemeVersion) {
        return "01".equals(codingSchemeVersion) && "DCM".equals(codingSchemeDesignator) ? null : codingSchemeVersion;
    }

    /**
     * Executes the trimsubstring operation.
     *
     * @param s     the s.
     * @param start the start.
     * @param end   the end.
     * @param empty the empty.
     * @return the operation result.
     */
    private static String trimsubstring(String s, int start, int end, boolean empty) {
        try {
            String trim = s.substring(start, end).trim();
            if (trim.isEmpty() == empty)
                return trim;
        } catch (StringIndexOutOfBoundsException e) {
        }
        throw new IllegalArgumentException(s);
    }

    /**
     * Executes the code value of operation.
     *
     * @param item the item.
     * @return the operation result.
     */
    private static String codeValueOf(Attributes item) {
        String codeValue;
        return (codeValue = item.getString(Tag.CodeValue)) != null ? codeValue
                : (codeValue = item.getString(Tag.LongCodeValue)) != null ? codeValue
                        : item.getString(Tag.URNCodeValue);
    }

    /**
     * Determines whether urn.
     *
     * @param codeValue the code value.
     * @return true if the condition is met; otherwise false.
     */
    private static boolean isURN(String codeValue) {
        if (codeValue.indexOf(Symbol.C_COLON) > 0)
            try {
                if (!codeValue.startsWith("urn:"))
                    new URL(codeValue);
                return true;
            } catch (MalformedURLException e) {
            }
        return false;
    }

    /**
     * Gets the code value.
     *
     * @return the code value.
     */
    public String getCodeValue() {
        return codeValue;
    }

    /**
     * Gets the existing code value.
     *
     * @return the existing code value.
     */
    public String getExistingCodeValue() {
        return codeValue;
    }

    /**
     * Gets the coding scheme designator.
     *
     * @return the coding scheme designator.
     */
    public String getCodingSchemeDesignator() {
        return codingSchemeDesignator;
    }

    /**
     * Gets the coding scheme version.
     *
     * @return the coding scheme version.
     */
    public String getCodingSchemeVersion() {
        return codingSchemeVersion;
    }

    /**
     * Gets the code meaning.
     *
     * @return the code meaning.
     */
    public String getCodeMeaning() {
        return codeMeaning;
    }

    /**
     * Gets the context group extension flag.
     *
     * @return the context group extension flag.
     */
    public String getContextGroupExtensionFlag() {
        return contextGroupExtensionFlag;
    }

    /**
     * Sets the context group extension flag.
     *
     * @param contextGroupExtensionFlag the context group extension flag.
     */
    public void setContextGroupExtensionFlag(String contextGroupExtensionFlag) {
        this.contextGroupExtensionFlag = contextGroupExtensionFlag;
    }

    /**
     * Gets the context group extension creator UID.
     *
     * @return the context group extension creator UID.
     */
    public String getContextGroupExtensionCreatorUID() {
        return contextGroupExtensionCreatorUID;
    }

    /**
     * Sets the context group extension creator UID.
     *
     * @param contextGroupExtensionCreatorUID the context group extension creator UID.
     */
    public void setContextGroupExtensionCreatorUID(String contextGroupExtensionCreatorUID) {
        this.contextGroupExtensionCreatorUID = contextGroupExtensionCreatorUID;
    }

    /**
     * Gets the context identifier.
     *
     * @return the context identifier.
     */
    public String getContextIdentifier() {
        return contextIdentifier;
    }

    /**
     * Sets the context identifier.
     *
     * @param contextIdentifier the context identifier.
     */
    public void setContextIdentifier(String contextIdentifier) {
        this.contextIdentifier = contextIdentifier;
    }

    /**
     * Gets the context UID.
     *
     * @return the context UID.
     */
    public String getContextUID() {
        return contextUID;
    }

    /**
     * Sets the context UID.
     *
     * @param contextUID the context UID.
     */
    public void setContextUID(String contextUID) {
        this.contextUID = contextUID;
    }

    /**
     * Returns the hash code.
     *
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public int hashCode() {
        return codeValue.hashCode();
    }

    /**
     * Compares this instance with another object for equality.
     *
     * @param o the o.
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean equals(Object o) {
        if (o == this)
            return true;
        if (!(o instanceof Code other))
            return false;
        return equalsIgnoreMeaning(other) && Objects.equals(codeMeaning, other.getCodeMeaning());
    }

    /**
     * Executes the equals ignore meaning operation.
     *
     * @param other the other.
     * @return true if the condition is met; otherwise false.
     */
    public boolean equalsIgnoreMeaning(Code other) {
        if (other == this)
            return true;
        return Objects.equals(codeValue, other.getCodeValue())
                && Objects.equals(codingSchemeDesignator, other.getCodingSchemeDesignator())
                && Objects.equals(codingSchemeVersion, other.getCodingSchemeVersion());
    }

    /**
     * Returns the string representation.
     *
     * @return the string representation.
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(Symbol.C_PARENTHESE_LEFT).append(codeValue).append(Symbol.COMMA).append(Symbol.SPACE);
        if (codingSchemeDesignator != null) {
            sb.append(codingSchemeDesignator);
            if (codingSchemeVersion != null)
                sb.append(Symbol.SPACE).append(Symbol.C_BRACKET_LEFT).append(codingSchemeVersion)
                        .append(Symbol.C_BRACKET_RIGHT);
        }
        sb.append(Symbol.COMMA).append(Symbol.SPACE).append(Symbol.C_DOUBLE_QUOTES).append(codeMeaning)
                .append(Symbol.C_DOUBLE_QUOTES).append(Symbol.C_PARENTHESE_RIGHT);
        return sb.toString();
    }

    /**
     * Converts this value to item.
     *
     * @return the operation result.
     */
    public Attributes toItem() {
        Attributes codeItem = new Attributes(codingSchemeVersion != null ? 4 : 3);
        if (codingSchemeDesignator == null) {
            codeItem.setString(Tag.URNCodeValue, VR.UR, codeValue);
        } else {
            if (codeValue.length() > 16) {
                codeItem.setString(Tag.LongCodeValue, VR.UC, codeValue);
            } else {
                codeItem.setString(Tag.CodeValue, VR.SH, codeValue);
            }
            codeItem.setString(Tag.CodingSchemeDesignator, VR.SH, codingSchemeDesignator);
            if (codingSchemeVersion != null) {
                codeItem.setString(Tag.CodingSchemeVersion, VR.SH, codingSchemeVersion);
            }
        }
        codeItem.setString(Tag.CodeMeaning, VR.LO, codeMeaning);
        if (contextGroupExtensionFlag != null) {
            codeItem.setString(Tag.ContextGroupExtensionFlag, VR.CS, contextGroupExtensionFlag);
        }
        if (contextGroupExtensionCreatorUID != null) {
            codeItem.setString(Tag.ContextGroupExtensionCreatorUID, VR.UI, contextGroupExtensionCreatorUID);
        }
        if (contextIdentifier != null) {
            codeItem.setString(Tag.ContextIdentifier, VR.CS, contextIdentifier);
        }
        if (contextUID != null) {
            codeItem.setString(Tag.ContextUID, VR.UI, contextUID);
        }
        return codeItem;
    }

    /**
     * Executes the key operation.
     *
     * @return the operation result.
     */
    public Key key() {
        return key;
    }

    /**
     * Equality and hash-code view of the enclosing code for use as a collection key.
     *
     * @author Kimi Liu
     */
    public class Key {

        /**
         * Creates a new instance.
         */
        public Key() {
            // No initialization required.
        }

        /**
         * Returns the hash code.
         *
         * @return true if the condition is met; otherwise false.
         */
        @Override
        public int hashCode() {
            return codeValue.hashCode();
        }

        /**
         * Compares this instance with another object for equality.
         *
         * @param o the o.
         * @return true if the condition is met; otherwise false.
         */
        @Override
        public boolean equals(Object o) {
            if (o == this)
                return true;
            if (!(o instanceof Key other))
                return false;

            return equalsIgnoreMeaning(other.outer());
        }

        /**
         * Executes the outer operation.
         *
         * @return the operation result.
         */
        private Code outer() {
            return Code.this;
        }

    }

}
