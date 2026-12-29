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
package org.miaixz.bus.shade.safety;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import org.apache.commons.compress.archivers.jar.JarArchiveEntry;
import org.apache.commons.compress.archivers.jar.JarArchiveOutputStream;

import org.miaixz.bus.core.io.file.FileType;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.crypto.Holder;

/**
 * Supplies the plaintext bootstrap classes shared by JVM and Native archive writers. Build-time indexing avoids class
 * path enumeration and keeps application classes out of the launcher.
 *
 * @author Kimi Liu
 */
public class Injector {

    /**
     * Resource names captured from the resolved dependencies and the compiled launcher.
     */
    private static final String INDEX = "META-INF/bus-shade-launcher.idx";

    /**
     * Names encountered before the manifest may still belong to a non-executable library.
     */
    private final Set<String> early = new HashSet<>();

    /**
     * Creates a collision tracker for one archive.
     */
    public Injector() {
        // No initialization required.
    }

    /**
     * Rejects a late executable manifest if a launcher class has already been written as application data.
     *
     * @param output    archive being written
     * @param mainClass resolved entry point
     * @throws IOException if a required launcher class is absent or has already been emitted
     */
    public void finish(final JarArchiveOutputStream output, final String mainClass) throws IOException {
        if (!early.isEmpty()) {
            throw new IOException("Executable manifest must precede launcher class " + early.iterator().next());
        }
        final String entry = mainClass.replace(Symbol.C_DOT, Symbol.C_SLASH) + FileType.CLASS;
        if (entry.startsWith(Builder.XJAR_SRC_DIR) && !Inventory.NAMES.contains(entry)) {
            throw new IOException("Missing archive entry point " + entry);
        }
        inject(output);
    }

    /**
     * Writes the indexed bootstrap classes once in stable order.
     *
     * @param output archive being written
     * @throws IOException if a resource is missing or cannot be copied
     */
    public static void inject(final JarArchiveOutputStream output) throws IOException {
        for (final String name : Inventory.NAMES) {
            try (InputStream stream = open(name)) {
                output.putArchiveEntry(new JarArchiveEntry(name));
                Builder.transfer(stream, output);
                output.closeArchiveEntry();
            }
        }
    }

    /**
     * Checks a root entry before encryption. Matching launcher bytes are emitted once during injection. Ordinary
     * libraries without a main class keep their original filtering and encryption rules.
     *
     * @param name     archive entry name
     * @param manifest manifest read so far, if present
     * @param input    current entry stream
     * @return whether the launcher will supply the entry
     * @throws IOException if the application and launcher require different class bytes
     */
    public boolean reserve(final String name, final Manifest manifest, final InputStream input) throws IOException {
        if (!name.endsWith(FileType.CLASS) || !Inventory.NAMES.contains(name)) {
            return false;
        }
        if (manifest == null) {
            early.add(name);
            return false;
        }
        if (manifest.getMainAttributes().getValue(Attributes.Name.MAIN_CLASS) == null) {
            return false;
        }
        try (InputStream resource = open(name)) {
            final byte[] expected = resource.readAllBytes();
            if (!Arrays.equals(expected, input.readNBytes(expected.length + 1))) {
                throw new IOException("Conflicting archive launcher class " + name);
            }
        }
        return true;
    }

    /**
     * Opens a resource from the launcher class loader.
     *
     * @param name absolute class path name without a leading slash
     * @return resource stream owned by the caller
     * @throws IOException if the resource was omitted during packaging
     */
    private static InputStream open(final String name) throws IOException {
        final InputStream stream = Injector.class.getClassLoader().getResourceAsStream(name);
        if (stream == null) {
            throw new IOException("Missing archive launcher resource " + name);
        }
        return stream;
    }

    /**
     * Defers reading the bootstrap index until an archive needs it.
     *
     * @author Kimi Liu
     */
    private static final class Inventory {

        /**
         * Validated resource paths ordered independently of the source file system.
         */
        private static final Set<String> NAMES = new TreeSet<>();

        static {
            final String factory = Holder.class.getName().replace(Symbol.C_DOT, Symbol.C_SLASH) + FileType.CLASS;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(open(INDEX), StandardCharsets.UTF_8))) {
                String name;
                while ((name = reader.readLine()) != null) {
                    if (!name.endsWith(FileType.CLASS) || name.contains("..") || !NAMES.add(name)
                            || !(factory.equals(name)
                                    || Arrays.stream(Builder.XJAR_INJECT_PACKAGES).anyMatch(name::startsWith))) {
                        throw new IOException("Invalid launcher resource " + name);
                    }
                }
                if (!NAMES.contains(factory)) {
                    throw new IOException("Incomplete archive launcher index");
                }
            } catch (final IOException failure) {
                throw new ExceptionInInitializerError(failure);
            }
        }

    }

}
