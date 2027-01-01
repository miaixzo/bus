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
package org.miaixz.bus.opencv.osgi;

import org.miaixz.bus.opencv.core.Core;

/**
 * Loads the native library identified by the Java binding. Load failures follow the existing loader reporting behavior.
 * <p>
 * init() delegates to System.loadLibrary using Core.NATIVE_LIBRARY_NAME. It reports any loading failure to standard
 * error instead of propagating it, and does not extract native resources from a JAR or provide a retry policy.
 *
 * @author Kimi Liu
 */
public class OpenCVNativeLoader implements OpenCVInterface {

    /**
     * Creates a loader instance; call init to initialize the native library.
     */
    public OpenCVNativeLoader() {
        // No initialization required.
    }

    /**
     * Attempts to load the OpenCV binding library from the platform library search path. Loading failures are caught
     * and printed to standard error; this method does not indicate success through a return value or exception.
     */
    public void init() {
        try {
            System.loadLibrary(Core.NATIVE_LIBRARY_NAME);
        } catch (Throwable e) {
            System.err.println("Cannot load OpenCV native library: " + e.getMessage());
        }
    }

}
