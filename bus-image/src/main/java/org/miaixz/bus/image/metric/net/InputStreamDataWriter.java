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

import org.miaixz.bus.image.metric.DataWriter;

/**
 * Copies an existing encoded dataset stream into DIMSE presentation data.
 *
 * @author Kimi Liu
 */
public class InputStreamDataWriter implements DataWriter {

    /**
     * The in value.
     */
    private final InputStream in;

    /**
     * Creates a new instance.
     *
     * @param in the in.
     */
    public InputStreamDataWriter(InputStream in) {
        if (in == null)
            throw new NullPointerException();
        this.in = in;
    }

    /**
     * Writes the to.
     *
     * @param out   the out.
     * @param tsuid the tsuid.
     * @throws IOException if the operation cannot be completed.
     */
    @Override
    public void writeTo(PDVOutputStream out, String tsuid) throws IOException {
        out.copyFrom(in);
        in.close();
    }

}
