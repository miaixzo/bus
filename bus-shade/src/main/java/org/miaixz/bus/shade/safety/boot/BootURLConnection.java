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
package org.miaixz.bus.shade.safety.boot;

import java.net.MalformedURLException;

import org.miaixz.bus.shade.safety.algorithm.Key;
import org.miaixz.bus.shade.safety.boot.jar.JarURLConnection;
import org.miaixz.bus.shade.safety.provider.DecryptorProvider;
import org.miaixz.bus.shade.safety.provider.EncryptorProvider;

/**
 * A custom {@link JarURLConnection} that intercepts input and output streams to provide on-the-fly decryption and
 * encryption of JAR entries. This is used in conjunction with {@link BootURLHandler} to handle encrypted resources
 * within Spring Boot JARs.
 *
 * @author Kimi Liu
 */
public class BootURLConnection extends JarURLConnection {

    /**
     * Constructs a new {@code BootURLConnection}.
     *
     * @param jarURLConnection  The underlying {@link java.net.JarURLConnection} to delegate to.
     * @param decryptorProvider The provider responsible for decrypting input streams.
     * @param encryptorProvider The provider responsible for encrypting output streams.
     * @param key               The cryptographic key used for encryption and decryption.
     * @throws MalformedURLException If the URL of the underlying connection is malformed.
     */
    public BootURLConnection(java.net.JarURLConnection jarURLConnection, DecryptorProvider decryptorProvider,
            EncryptorProvider encryptorProvider, Key key) throws MalformedURLException {
        super(jarURLConnection, decryptorProvider, encryptorProvider, key);
    }

}
