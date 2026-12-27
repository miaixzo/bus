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
/**
 * Module: {@code bus.crypto}
 *
 * <p>
 * Provides cryptographic primitives and a consistent interface to common security algorithms.
 *
 * <p>
 * Includes symmetric and asymmetric encryption, message digests, message authentication codes, signatures, key
 * handling, and cipher adapters for the Java Cryptography Extension and Bouncy Castle.
 *
 * @author Kimi Liu
 */
module bus.crypto {

    requires java.xml;
    requires java.xml.crypto;

    requires bus.core;
    requires bus.errors;
    requires bus.logger;

    requires org.bouncycastle.provider;

    requires static lombok;
    requires static org.bouncycastle.pkix;

    exports org.miaixz.bus.crypto;
    exports org.miaixz.bus.crypto.builtin;
    exports org.miaixz.bus.crypto.builtin.asymmetric;
    exports org.miaixz.bus.crypto.builtin.digest;
    exports org.miaixz.bus.crypto.builtin.digest.mac;
    exports org.miaixz.bus.crypto.builtin.symmetric;
    exports org.miaixz.bus.crypto.center;
    exports org.miaixz.bus.crypto.cipher;
    exports org.miaixz.bus.crypto.nimble;

}
