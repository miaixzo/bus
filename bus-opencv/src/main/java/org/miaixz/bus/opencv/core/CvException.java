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
package org.miaixz.bus.opencv.core;

import org.miaixz.bus.core.lang.Symbol;

/**
 * Runtime exception raised when a native OpenCV operation reports an error.
 * <p>
 * JNI exception handlers use this unchecked exception to report native OpenCV failures. Its message contains the native
 * diagnostic; constructing the exception itself does not require a loaded native library.
 *
 * @author Kimi Liu
 */
public class CvException extends RuntimeException {

    /** Serialization version identifying this exception's persisted form. */
    private static final long serialVersionUID = 2538650000001L;

    /**
     * Creates an exception containing the native error message.
     *
     * @param msg message describing the native failure
     */
    public CvException(String msg) {
        super(msg);
    }

    /**
     * Returns a textual representation of this object.
     *
     * @return the exception message prefixed with CvException
     */
    @Override
    public String toString() {
        return "CvException [" + super.toString() + Symbol.BRACKET_RIGHT;
    }

}
