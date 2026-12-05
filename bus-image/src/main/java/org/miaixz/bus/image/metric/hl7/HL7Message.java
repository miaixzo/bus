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
package org.miaixz.bus.image.metric.hl7;

import java.io.Serial;
import java.io.UnsupportedEncodingException;
import java.text.ParsePosition;
import java.util.ArrayList;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;

/**
 * An ordered collection of HL7 segments with message parsing, encoding and acknowledgment-building helpers.
 *
 * @author Kimi Liu
 */
public class HL7Message extends ArrayList<HL7Segment> {

    @Serial
    private static final long serialVersionUID = 2556263053531L;

    /**
     * Creates a new instance.
     */
    public HL7Message() {
        // No initialization required.
    }

    /**
     * Creates a new instance.
     *
     * @param initialCapacity the initial capacity.
     */
    public HL7Message(int initialCapacity) {
        super(initialCapacity);
    }

    /**
     * Executes the parse operation.
     *
     * @param b          the b.
     * @param defCharset the def charset.
     * @return the operation result.
     */
    public static HL7Message parse(byte[] b, String defCharset) {
        return parse(b, b.length, defCharset);
    }

    /**
     * Executes the parse operation.
     *
     * @param b          the b.
     * @param size       the size.
     * @param defCharset the def charset.
     * @return the operation result.
     */
    public static HL7Message parse(byte[] b, int size, String defCharset) {
        ParsePosition pos = new ParsePosition(0);
        HL7Message msg = new HL7Message();
        HL7Segment seg = HL7Segment.parseMSH(b, size, pos);
        char fieldSeparator = seg.getFieldSeparator();
        String encodingCharacters = seg.getEncodingCharacters();
        String charsetName = HL7Charset.toCharsetName(seg.getField(17, defCharset));
        msg.add(seg);
        while ((seg = HL7Segment.parse(b, size, pos, fieldSeparator, encodingCharacters, charsetName)) != null)
            msg.add(seg);
        msg.trimToSize();
        return msg;
    }

    /**
     * Executes the make ack operation.
     *
     * @param msh     the msh.
     * @param ackCode the ack code.
     * @param text    the text.
     * @return the operation result.
     */
    public static HL7Message makeACK(HL7Segment msh, String ackCode, String text) {
        int size = msh.size();
        HL7Segment ackmsh = HL7Segment.makeMSH(size, msh.getFieldSeparator(), msh.getEncodingCharacters());
        ackmsh.setField(2, msh.getField(4, null));
        ackmsh.setField(3, msh.getField(5, null));
        ackmsh.setField(4, msh.getField(2, null));
        ackmsh.setField(5, msh.getField(3, null));
        ackmsh.setField(8, "ACK^" + eventType(msh) + "^ACK");
        for (int i = 10; i < size; i++)
            ackmsh.setField(i, msh.getField(i, null));
        HL7Segment msa = new HL7Segment(4, msh.getFieldSeparator(), msh.getEncodingCharacters());
        msa.setField(0, "MSA");
        msa.setField(1, ackCode);
        msa.setField(2, msh.getMessageControlID());
        msa.setField(3, text != null && text.length() > 80 ? text.substring(0, 80) : text);
        HL7Message ack = new HL7Message(2);
        ack.add(ackmsh);
        ack.add(msa);
        return ack;
    }

    /**
     * Executes the event type operation.
     *
     * @param msh the msh.
     * @return the operation result.
     */
    public static String eventType(HL7Segment msh) {
        String messageType = msh.getMessageType();
        return messageType == null || messageType.equals(Normal.EMPTY) ? messageType : messageType.substring(4, 7);
    }

    /**
     * Executes the make pix query operation.
     *
     * @param pid     the pid.
     * @param domains the domains.
     * @return the operation result.
     */
    public static HL7Message makePixQuery(String pid, String... domains) {
        HL7Segment msh = HL7Segment.makeMSH();
        msh.setField(8, "QBP^Q23^QBP_Q21");
        HL7Segment qpd = new HL7Segment(5);
        qpd.setField(0, "QPD");
        qpd.setField(1, "IHE PIX Query");
        qpd.setField(2, "QRY" + msh.getField(9, Normal.EMPTY));
        qpd.setField(3, pid);
        qpd.setField(4, HL7Segment.concat(domains, Symbol.C_TILDE));
        HL7Segment rcp = new HL7Segment(8);
        rcp.setField(0, "RCP");
        rcp.setField(1, "I");
        HL7Message qbp = new HL7Message(3);
        qbp.add(msh);
        qbp.add(qpd);
        qbp.add(rcp);
        return qbp;
    }

    /**
     * Executes the make pdq query operation.
     *
     * @param queryParams the query params.
     * @param domains     the domains.
     * @return the operation result.
     */
    public static HL7Message makePdqQuery(String[] queryParams, String... domains) {
        HL7Segment msh = HL7Segment.makeMSH();
        msh.setField(8, "QBP^Q22^QBP_Q21");
        HL7Segment qpd = new HL7Segment(5);
        qpd.setField(0, "QPD");
        qpd.setField(1, "IHE PDQ Query");
        qpd.setField(2, "QRY" + msh.getField(9, Normal.EMPTY));
        qpd.setField(3, HL7Segment.concat(queryParams, Symbol.C_TILDE));
        qpd.setField(4, HL7Segment.concat(domains, Symbol.C_TILDE));
        HL7Segment rcp = new HL7Segment(8);
        rcp.setField(0, "RCP");
        rcp.setField(1, "I");
        HL7Message qbp = new HL7Message(3);
        qbp.add(msh);
        qbp.add(qpd);
        qbp.add(rcp);
        return qbp;
    }

    /**
     * Executes the make ack operation.
     *
     * @param msh the msh.
     * @param e   the e.
     * @return the operation result.
     */
    public static HL7Message makeACK(HL7Segment msh, HL7Exception e) {
        HL7Message ack = makeACK(msh, e.getAcknowledgmentCode(), e.getErrorMessage());
        HL7Segment err = e.getErrorSegment();
        if (err != null)
            ack.add(err);
        return ack;
    }

    /**
     * Gets the segment.
     *
     * @param name the name.
     * @return the segment.
     */
    public HL7Segment getSegment(String name) {
        for (HL7Segment seg : this)
            if (name.equals(seg.getField(0, null)))
                return seg;
        return null;
    }

    /**
     * Returns the string representation.
     *
     * @return the string representation.
     */
    @Override
    public String toString() {
        return toString(Symbol.C_CR);
    }

    /**
     * Returns the string representation.
     *
     * @param segdelim the segdelim.
     * @return the string representation.
     */
    public String toString(char segdelim) {
        int len = size();
        for (HL7Segment seg : this) {
            int segSize = seg.size();
            len += segSize - 1;
            for (int i = 0; i < segSize; i++) {
                String s = seg.getField(i, null);
                if (s != null)
                    len += s.length();
            }
        }
        char[] cs = new char[len];
        int off = 0;
        for (HL7Segment seg : this) {
            char delim = seg.getFieldSeparator();
            int segSize = seg.size();
            for (int i = 0; i < segSize; i++) {
                String s = seg.getField(i, null);
                if (s != null) {
                    int l = s.length();
                    s.getChars(0, l, cs, off);
                    off += l;
                }
                cs[off++] = delim;
            }
            cs[off - 1] = segdelim;
        }
        return new String(cs);
    }

    /**
     * Gets the bytes.
     *
     * @param defCharset the def charset.
     * @return the bytes.
     */
    public byte[] getBytes(String defCharset) {
        try {
            return toString().getBytes(HL7Charset.toCharsetName(get(0).getField(17, defCharset)));
        } catch (UnsupportedEncodingException e) {
            throw new RuntimeException(e);
        }
    }

}
