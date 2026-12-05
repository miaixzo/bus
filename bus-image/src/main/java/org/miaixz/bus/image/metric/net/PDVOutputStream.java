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
package org.miaixz.bus.image.metric.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Output stream for DIMSE presentation-data values, with helpers for copying encoded input data.
 *
 * @author Kimi Liu
 */
public abstract class PDVOutputStream extends OutputStream {

    /**
     * Constructs a new {@code PDVOutputStream} instance.
     */
    public PDVOutputStream() {
        // No initialization required.
    }

    /**
     * Copies the from.
     *
     * @param in     the in.
     * @param length the length.
     * @throws IOException if the operation cannot be completed.
     */
    public abstract void copyFrom(InputStream in, int length) throws IOException;

    /**
     * Copies the from.
     *
     * @param in the in.
     * @throws IOException if the operation cannot be completed.
     */
    public abstract void copyFrom(InputStream in) throws IOException;

}
