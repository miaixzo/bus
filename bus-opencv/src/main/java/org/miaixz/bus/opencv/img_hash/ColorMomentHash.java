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
package org.miaixz.bus.opencv.img_hash;

/**
 * An image hash algorithm based on color moments.
 * <p>
 * Use create() to obtain a native algorithm instance, then the inherited compute() and compare() methods to generate or
 * compare hashes. Hash parameters and comparison metrics are algorithm-specific; Algorithm registers the native binding
 * handle for cleanup.
 *
 * @author Kimi Liu
 */
public class ColorMomentHash extends ImgHashBase {

    /**
     * Wraps an existing native ColorMomentHash handle and registers it for cleanup.
     *
     * @param addr native binding handle to retain; the caller must supply a handle of the exact native wrapper type
     */
    protected ColorMomentHash(long addr) {
        super(addr);
    }

    /**
     * Creates a Java wrapper for an existing native handle. This bridge is intended for binding and subclass
     * integration; the address must identify the native handle expected by this wrapper.
     *
     * @param addr native binding handle to retain; the caller must supply a handle of the exact native wrapper type
     * @return a new Java wrapper that retains the supplied native binding handle for cleanup
     */
    public static ColorMomentHash __fromPtr__(long addr) {
        return new ColorMomentHash(addr);
    }

    /**
     * Creates a native ColorMomentHash image-hash algorithm.
     *
     * @return a new {@code ColorMomentHash} wrapper configured with the selected options
     */
    public static ColorMomentHash create() {
        return ColorMomentHash.__fromPtr__(create_0());
    }

    /**
     * Native implementation of {@link org.miaixz.bus.opencv.img_hash.ColorMomentHash#create()}.
     *
     * @return native binding handle for a new {@code ColorMomentHash} wrapper configured with the selected options
     */
    private static native long create_0();

    /**
     * Deletes the native {@code ColorMomentHash} binding handle. This compatibility declaration is retained in addition
     * to cleanup inherited from Algorithm.
     *
     * @param nativeObj native binding handle of the matching algorithm type
     */
    private static native void delete(long nativeObj);

}
