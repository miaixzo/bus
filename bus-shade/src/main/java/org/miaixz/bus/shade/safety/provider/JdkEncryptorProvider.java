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
package org.miaixz.bus.shade.safety.provider;

import java.io.*;
import java.security.GeneralSecurityException;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.spec.SecretKeySpec;

import org.miaixz.bus.crypto.Holder;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.shade.safety.Builder;
import org.miaixz.bus.shade.safety.algorithm.Key;

/**
 * An {@link EncryptorProvider} implementation that uses the built-in JDK cryptographic algorithms.
 *
 * @author Kimi Liu
 */
public class JdkEncryptorProvider implements EncryptorProvider {

    /**
     * Cryptographic transformation used to create encrypting ciphers.
     */
    private final String algorithm;

    /**
     * Constructs a {@code JdkEncryptorProvider} with the specified algorithm.
     *
     * @param algorithm The name of the encryption algorithm to use (e.g., "AES").
     */
    public JdkEncryptorProvider(String algorithm) {
        this.algorithm = algorithm;
    }

    /**
     * Encrypts a source file and writes the result to a destination file.
     *
     * @param key  The encryption key.
     * @param src  The source file to encrypt.
     * @param dest The destination file to write the encrypted content to.
     * @throws IOException If an I/O error occurs during encryption.
     */
    @Override
    public void encrypt(Key key, File src, File dest) throws IOException {
        Logger.debug(
                true,
                "Shade",
                "JDK encrypt file started: algorithm={}, sourceFile={}, targetFile={}",
                algorithm,
                src == null ? null : src.getName(),
                dest == null ? null : dest.getName());
        if (!dest.getParentFile().exists() && !dest.getParentFile().mkdirs()) {
            throw new IOException("could not make directory: " + dest.getParentFile());
        }
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dest)) {
            encrypt(key, in, out);
        }
        Logger.debug(
                false,
                "Shade",
                "JDK encrypt file finished: algorithm={}, sourceFile={}, targetFile={}",
                algorithm,
                src == null ? null : src.getName(),
                dest == null ? null : dest.getName());
    }

    /**
     * Encrypts an input stream and writes the result to an output stream.
     *
     * @param key The encryption key.
     * @param in  The input stream containing the plaintext data.
     * @param out The output stream to write the encrypted data to.
     * @throws IOException If an I/O error occurs during encryption.
     */
    @Override
    public void encrypt(Key key, InputStream in, OutputStream out) throws IOException {
        CipherInputStream cis = null;
        try {
            Cipher cipher = cipher(key);
            cis = new CipherInputStream(in, cipher);
            Builder.transfer(cis, out);
        } catch (Exception e) {
            Logger.warn(
                    false,
                    "Shade",
                    e,
                    "JDK encrypt stream failed: algorithm={}, operation={}, exception={}",
                    algorithm,
                    "streamToStream",
                    e.getClass().getSimpleName());
            throw new IOException(e);
        } finally {
            Builder.close(cis);
        }
    }

    /**
     * Wraps an input stream with an encrypting input stream.
     *
     * @param key The encryption key.
     * @param in  The input stream to wrap.
     * @return A new input stream that encrypts the data from the original stream.
     * @throws IOException If an I/O error occurs.
     */
    @Override
    public InputStream encrypt(Key key, InputStream in) throws IOException {
        try {
            Cipher cipher = cipher(key);
            return new CipherInputStream(in, cipher);
        } catch (Exception e) {
            Logger.warn(
                    false,
                    "Shade",
                    e,
                    "JDK encrypt input wrapper failed: algorithm={}, operation={}, exception={}",
                    algorithm,
                    "inputWrapper",
                    e.getClass().getSimpleName());
            throw new IOException(e);
        }
    }

    /**
     * Wraps an output stream with an encrypting output stream.
     *
     * @param key The encryption key.
     * @param out The output stream to wrap.
     * @return A new output stream that encrypts data before writing it to the original stream.
     * @throws IOException If an I/O error occurs.
     */
    @Override
    public OutputStream encrypt(Key key, OutputStream out) throws IOException {
        try {
            Cipher cipher = cipher(key);
            return new CipherOutputStream(out, cipher);
        } catch (Exception e) {
            Logger.warn(
                    false,
                    "Shade",
                    e,
                    "JDK encrypt output wrapper failed: algorithm={}, operation={}, exception={}",
                    algorithm,
                    "outputWrapper",
                    e.getClass().getSimpleName());
            throw new IOException(e);
        }
    }

    /**
     * Initializes a fresh encryption engine for a single stream.
     *
     * @param key archive key
     * @return the initialized cipher
     * @throws GeneralSecurityException if the algorithm or key cannot be used
     */
    private Cipher cipher(Key key) throws GeneralSecurityException {
        Cipher cipher = Holder.getCipher(algorithm);
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key.getEncryptKey(), algorithm));
        return cipher;
    }

}
