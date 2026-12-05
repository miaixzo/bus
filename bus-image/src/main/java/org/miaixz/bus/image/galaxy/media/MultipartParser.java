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
package org.miaixz.bus.image.galaxy.media;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

import org.miaixz.bus.core.lang.Symbol;

/**
 * Parses MIME multipart boundaries and presents each body part to a handler.
 *
 * @author Kimi Liu
 */
public class MultipartParser {

    /**
     * The boundary value.
     */
    private final String boundary;

    /**
     * Creates a new instance.
     *
     * @param boundary the boundary.
     */
    public MultipartParser(String boundary) {
        this.boundary = boundary;
    }

    /**
     * Executes the parse operation.
     *
     * @param in      the in.
     * @param handler the handler.
     * @throws IOException if the operation cannot be completed.
     */
    public void parse(InputStream in, Handler handler) throws IOException {
        byte[] crlf2dashBoundary = ("\r\n--" + boundary).getBytes();
        skipPreamble(in, crlf2dashBoundary);
        for (int i = 1;; i++) {
            int ch1 = in.read();
            int ch2 = in.read();
            if ((ch1 | ch2) < 0)
                throw new EOFException();

            if (ch1 == Symbol.C_MINUS && ch2 == Symbol.C_MINUS)
                break;

            if (ch1 != Symbol.C_CR || ch2 != Symbol.C_LF)
                throw new IOException("missing CR/LF after boundary");

            MultipartInputStream mis = new MultipartInputStream(in, crlf2dashBoundary);
            handler.bodyPart(i, mis);
            mis.skipAll();
        }
    }

    /**
     * Skips the preamble before the first body part.
     *
     * @param in                the in.
     * @param crlf2dashBoundary the CRLF boundary.
     * @throws IOException if the operation cannot be completed.
     */
    private void skipPreamble(InputStream in, byte[] crlf2dashBoundary) throws IOException {
        byte[] b = new byte[crlf2dashBoundary.length];
        MultipartInputStream.readFully(in, b, 0, b.length - 2);
        if (!is2DashBoundary(b, crlf2dashBoundary)) {
            MultipartInputStream.readFully(in, b, b.length - 2, 2);
            new MultipartInputStream(in, crlf2dashBoundary, b).skipAll();
        }
    }

    /**
     * Determines whether the bytes match the boundary without the leading CRLF.
     *
     * @param b                 the bytes.
     * @param crlf2dashBoundary the CRLF boundary.
     * @return true if the condition is met; otherwise false.
     */
    private static boolean is2DashBoundary(byte[] b, byte[] crlf2dashBoundary) {
        for (int i = 0, j = 2; j < crlf2dashBoundary.length;)
            if (b[i++] != crlf2dashBoundary[j++])
                return false;
        return true;
    }

    /**
     * Consumes a numbered MIME body part through its boundary-limited input stream.
     *
     * @author Kimi Liu
     */
    public interface Handler {

        /**
         * Executes the body part operation.
         *
         * @param partNumber the part number.
         * @param in         the in.
         * @throws IOException if the operation cannot be completed.
         */
        void bodyPart(int partNumber, MultipartInputStream in) throws IOException;

    }

}
