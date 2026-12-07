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
package org.miaixz.bus.crypto.builtin;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Date;

import lombok.Getter;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.CertIOException;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.crypto.Keeper;
import org.miaixz.bus.logger.Logger;

/**
 * Certificate related toolkit. This class provides utilities for handling and building X.509 certificates.
 *
 * @author Kimi Liu
 */
@Getter
@Setter
@SuperBuilder
public class Certificate implements Serializable {

    @Serial
    private static final long serialVersionUID = 2539212362986L;

    /**
     * The serial number of the certificate.
     */
    private String serial;

    /**
     * The file name associated with the certificate.
     */
    private String fileName;

    /**
     * The version of the certificate.
     */
    private String version;

    /**
     * The password for the P12 certificate.
     */
    private String password;

    /**
     * The public key of the certificate.
     */
    private String publicKey;

    /**
     * The Common Name (CN) of the certificate issuer.
     */
    private String issuerCN;

    /**
     * The Organization (O) of the certificate issuer.
     */
    private String issuerO;

    /**
     * The issuer of this certificate.
     */
    private Principal issuer;

    /**
     * The subject of this certificate.
     */
    private Principal subject;

    /**
     * The Common Name (CN) of the certificate subject.
     */
    private String subjectCN;

    /**
     * The Organization (O) of the certificate subject.
     */
    private String subjectO;

    /**
     * The date from which the certificate is valid.
     */
    private Date notBefore;

    /**
     * The date until which the certificate is valid.
     */
    private Date notAfter;

    /**
     * The X.509 certificate itself.
     */
    private X509Certificate self;

    /**
     * Constructs a new {@code Certificate} instance.
     */
    public Certificate() {
        // No initialization required.
    }

    /**
     * Builds and signs an X.509 certificate, typically for a Certificate Authority (CA). This method generates a
     * self-signed certificate or a certificate signed by a CA if issuer and subject are different. Requires the
     * optional Bouncy Castle PKIX dependency at runtime.
     *
     * @return The generated {@link X509Certificate}.
     * @throws InternalException if any cryptographic operation or certificate building fails.
     */
    public X509Certificate build() {
        return CertificateGenerator.build(this);
    }

    /**
     * Loads the optional PKIX classes only when generating a certificate.
     */
    private static class CertificateGenerator {

        /**
         * Builds the self-signed X.509 certificate from the supplied certificate definition.
         *
         * @param certificate the certificate definition to encode
         * @return the generated X.509 certificate
         */
        private static X509Certificate build(final Certificate certificate) {
            X500NameBuilder issuer = new X500NameBuilder(BCStyle.INSTANCE);
            issuer.addRDN(BCStyle.CN, certificate.issuerCN);
            issuer.addRDN(BCStyle.O, certificate.issuerO);

            X500NameBuilder subject = new X500NameBuilder(BCStyle.INSTANCE);
            subject.addRDN(BCStyle.CN, certificate.subjectCN);
            subject.addRDN(BCStyle.O, certificate.subjectO);

            KeyPair keyPair = Keeper.generateKeyPair("RSA");
            PublicKey publicKey = keyPair.getPublic();
            PrivateKey privateKey = keyPair.getPrivate();
            SubjectKeyIdentifier subjectKeyIdentifier = new SubjectKeyIdentifier(publicKey.getEncoded());
            KeyUsage usage = new KeyUsage(KeyUsage.keyCertSign | KeyUsage.digitalSignature | KeyUsage.keyEncipherment
                    | KeyUsage.dataEncipherment | KeyUsage.cRLSign);
            ASN1EncodableVector purposes = new ASN1EncodableVector();
            purposes.add(KeyPurposeId.id_kp_serverAuth);
            purposes.add(KeyPurposeId.id_kp_clientAuth);
            purposes.add(KeyPurposeId.anyExtendedKeyUsage);

            X509v3CertificateBuilder certBuilder = new JcaX509v3CertificateBuilder(issuer.build(),
                    BigInteger.valueOf(Long.parseLong(certificate.serial)), certificate.notBefore, certificate.notAfter,
                    subject.build(), publicKey);
            try {
                certBuilder.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
                certBuilder.addExtension(Extension.subjectKeyIdentifier, false, subjectKeyIdentifier);
                certBuilder.addExtension(Extension.keyUsage, false, usage);
                certBuilder.addExtension(Extension.extendedKeyUsage, false, new DERSequence(purposes));
                return new JcaX509CertificateConverter().getCertificate(
                        certBuilder.build(new JcaContentSignerBuilder("SHA256WithRSAEncryption").build(privateKey)));
            } catch (CertIOException | OperatorCreationException | CertificateException e) {
                Logger.warn(
                        false,
                        "Crypto",
                        e,
                        "Crypto operation failed: provider={}, recoverable={}, exception={}",
                        "Certificate",
                        false,
                        e.getClass().getSimpleName());
                throw new InternalException(e);
            }
        }

    }

}
