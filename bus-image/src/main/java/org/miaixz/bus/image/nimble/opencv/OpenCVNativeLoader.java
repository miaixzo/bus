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
package org.miaixz.bus.image.nimble.opencv;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.opencv.core.Core;

/**
 * Lazily loads and initializes the platform's shared OpenCV JNI library for bus-image. Tries the configured library
 * path before extracting the packaged platform resource, and guards repeated initialization.
 *
 * @author Kimi Liu
 */
public class OpenCVNativeLoader extends org.miaixz.bus.opencv.osgi.OpenCVNativeLoader {

    /**
     * Whether the native library has completed initialization in this class loader.
     */
    private static volatile boolean loaded;

    /**
     * Constructs a new {@code OpenCVNativeLoader} instance.
     */
    public OpenCVNativeLoader() {
        // No initialization required.
    }

    /**
     * Ensures that the shared native OpenCV binding is initialized for this class loader.
     *
     * @throws UnsatisfiedLinkError if no usable native binding can be loaded
     */
    public static void loader() {
        new OpenCVNativeLoader().init();
    }

    /**
     * Accepts an already loaded binding or loads it from the library path, falling back to a packaged platform
     * resource. Successful initialization is cached; repeated calls return without loading the library again.
     *
     * @throws UnsatisfiedLinkError          if library-path and packaged-resource loading fail
     * @throws UnsupportedOperationException if packaged fallback does not support the current operating system or CPU
     */
    public void init() {
        if (loaded) {
            return;
        }
        synchronized (OpenCVNativeLoader.class) {
            if (loaded) {
                return;
            }
            try {
                Core.getVersionString();
                loaded = true;
                return;
            } catch (UnsatisfiedLinkError notLoaded) {
                // Continue with the configured native library lookup when no binding is loaded yet.
            }
            try {
                System.loadLibrary(Core.NATIVE_LIBRARY_NAME);
            } catch (UnsatisfiedLinkError e) {
                try {
                    String filename = System.mapLibraryName(Core.NATIVE_LIBRARY_NAME);
                    String resource = "/lib/" + nativeResourcePrefix() + "/" + filename;
                    Path directory = Files.createTempDirectory("bus-image-opencv-");
                    directory.toFile().deleteOnExit();
                    Path library = directory.resolve(filename);
                    library.toFile().deleteOnExit();
                    try (InputStream input = Core.class.getResourceAsStream(resource)) {
                        if (input == null) {
                            throw new IOException("Missing OpenCV native resource: " + resource);
                        }
                        Files.copy(input, library);
                    }
                    System.load(library.toAbsolutePath().toString());
                } catch (IOException failure) {
                    e.addSuppressed(failure);
                    throw e;
                }
            }
            loaded = true;
            Logger.info(false, "Image", "Successfully loaded OpenCV native library.");
        }
    }

    /**
     * Resolves the native resource directory for an operating system and architecture supplied by bus-opencv.
     *
     * @return platform directory name below the native library resource root
     * @throws UnsupportedOperationException if the current operating system or architecture is not supported
     */
    private static String nativeResourcePrefix() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String cpu = switch (arch) {
            case "aarch64", "arm64" -> "aarch64";
            case "x86_64", "amd64" -> "x86_64";
            default -> throw new UnsupportedOperationException("Unsupported OpenCV architecture: " + arch);
        };
        if (os.startsWith("mac") || os.startsWith("darwin")) {
            return "macos-" + cpu;
        }
        if (os.startsWith("linux")) {
            return "linux-" + cpu;
        }
        if (os.startsWith("windows") && cpu.equals("x86_64")) {
            return "win32-x86_64";
        }
        throw new UnsupportedOperationException("Unsupported OpenCV platform: " + os + "/" + arch);
    }

}
