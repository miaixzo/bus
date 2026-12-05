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

import org.miaixz.bus.image.galaxy.data.Attributes;

/**
 * Input stream for DIMSE presentation-data values, with dataset decoding and bounded copy helpers.
 *
 * @author Kimi Liu
 */
public abstract class PDVInputStream extends InputStream {

    /**
     * Constructs a new {@code PDVInputStream} instance.
     */
    public PDVInputStream() {
        // No initialization required.
    }

    /**
     * Reads the dataset.
     *
     * @param tsuid the tsuid.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    public abstract Attributes readDataset(String tsuid) throws IOException;

    /**
     * Copies the to.
     *
     * @param out    the out.
     * @param length the length.
     * @throws IOException if the operation cannot be completed.
     */
    public abstract void copyTo(OutputStream out, int length) throws IOException;

    /**
     * Copies the to.
     *
     * @param out the out.
     * @throws IOException if the operation cannot be completed.
     */
    public abstract void copyTo(OutputStream out) throws IOException;

    /**
     * Executes the skip all operation.
     *
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    public abstract long skipAll() throws IOException;

}
