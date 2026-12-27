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
package org.miaixz.bus.fabric.network.dns.dnssec;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.miaixz.bus.core.lang.exception.ProtocolException;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.crypto.Holder;
import org.miaixz.bus.fabric.network.dns.cache.DnsValidationCache;
import org.miaixz.bus.fabric.network.dns.cache.DnsValidationCache.Kind;
import org.miaixz.bus.fabric.network.dns.dnssec.DnsDnssecValidator.SignatureFields;
import org.miaixz.bus.fabric.network.dns.message.*;
import org.miaixz.bus.fabric.network.dns.record.DnsRecord;
import org.miaixz.bus.fabric.network.dns.record.DnsRecordType;
import org.miaixz.bus.fabric.network.dns.zone.DnsTrustAnchor;

/**
 * DNSSEC chain validator from configured trust anchors to a decoded response RRSet.
 *
 * @author Kimi Liu
 */
public class DnsDnssecChainValidator {

    /**
     * DS fixed RDATA byte length.
     */
    private static final int DS_FIXED_BYTES = 4;

    /**
     * DNSKEY secure-entry-point flag bit.
     */
    private static final int DNSKEY_SEP_FLAG = 1;

    /**
     * DNSKEY zone-key flag bit.
     */
    private static final int DNSKEY_ZONE_FLAG = 0x0100;

    /**
     * DNSKEY protocol value required by DNSSEC.
     */
    private static final int DNSKEY_PROTOCOL = 3;

    /**
     * Clock used for signature time validation.
     */
    private final Clock clock;

    /**
     * Configured trust anchors.
     */
    private final List<DnsTrustAnchor> trustAnchors;

    /**
     * Shared DNSSEC validation cache.
     */
    private final DnsValidationCache validationCache;

    /**
     * NSEC negative-proof validator.
     */
    private final DnsNsecProofValidator nsecProofValidator;

    /**
     * NSEC3 negative-proof validator.
     */
    private final DnsNsec3ProofValidator nsec3ProofValidator;

    /**
     * Creates a chain validator.
     *
     * @param clock           clock used for signature time validation
     * @param trustAnchors    configured trust anchors
     * @param validationCache shared validation cache
     */
    public DnsDnssecChainValidator(final Clock clock, final List<DnsTrustAnchor> trustAnchors,
            final DnsValidationCache validationCache) {
        if (clock == null) {
            throw new ValidateException("DNSSEC chain validator clock must not be null");
        }
        if (trustAnchors == null) {
            throw new ValidateException("DNSSEC chain validator trust anchors must not be null");
        }
        if (validationCache == null) {
            throw new ValidateException("DNSSEC chain validator cache must not be null");
        }
        for (final DnsTrustAnchor trustAnchor : trustAnchors) {
            if (trustAnchor == null) {
                throw new ValidateException("DNSSEC chain validator trust anchors must not contain null");
            }
        }
        this.clock = clock;
        this.trustAnchors = List.copyOf(trustAnchors);
        this.validationCache = validationCache;
        this.nsecProofValidator = new DnsNsecProofValidator(validationCache);
        this.nsec3ProofValidator = new DnsNsec3ProofValidator(validationCache);
    }

    /**
     * Creates an authenticated response.
     *
     * @param query   original query
     * @param decoded decoded response
     * @return authenticated DNS response
     */
    private static DnsResponse authenticated(final DnsQuery query, final DnsDecodedResponse decoded) {
        return new DnsResponse(query, decoded.responseCode(), false, true, decoded.truncated(), decoded.answers(),
                decoded.authorities(), decoded.additionals(), true, null);
    }

    /**
     * Returns whether decoded sections contain DNSSEC material.
     *
     * @param decoded decoded response
     * @return true when DNSSEC records or AD are present
     */
    private static boolean containsDnssecMaterial(final DnsDecodedResponse decoded) {
        return containsDnssecMaterial(decoded.answers()) || containsDnssecMaterial(decoded.authorities())
                || containsDnssecMaterial(decoded.additionals()) || decoded.authenticData();
    }

    /**
     * Returns whether records contain DNSSEC material.
     *
     * @param records records to scan
     * @return true when DNSSEC material exists
     */
    private static boolean containsDnssecMaterial(final List<DnsRecord> records) {
        for (final DnsRecord record : records) {
            if (dnssecType(record.typeCode())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether a type code is DNSSEC material.
     *
     * @param typeCode record type code
     * @return true when the type is DNSSEC related
     */
    private static boolean dnssecType(final int typeCode) {
        return typeCode == DnsRecordType.RRSIG.code() || typeCode == DnsRecordType.DNSKEY.code()
                || typeCode == DnsRecordType.DS.code() || typeCode == DnsRecordType.NSEC.code()
                || typeCode == DnsRecordType.NSEC3.code() || typeCode == DnsRecordType.NSEC3PARAM.code();
    }

    /**
     * Returns all response records.
     *
     * @param decoded decoded response
     * @return response records
     */
    private static List<DnsRecord> records(final DnsDecodedResponse decoded) {
        final ArrayList<DnsRecord> records = new ArrayList<>();
        records.addAll(decoded.answers());
        records.addAll(decoded.authorities());
        records.addAll(decoded.additionals());
        return List.copyOf(records);
    }

    /**
     * Filters records by type.
     *
     * @param records source records
     * @param type    desired type
     * @return records of the desired type
     */
    private static List<DnsRecord> recordsOfType(final List<DnsRecord> records, final DnsRecordType type) {
        final ArrayList<DnsRecord> result = new ArrayList<>();
        for (final DnsRecord record : records) {
            if (record.typeCode() == type.code()) {
                result.add(record);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns whether all DNSSEC algorithms in records are enabled.
     *
     * @param records response records
     * @return true when every algorithm is supported
     */
    private static boolean algorithmsEnabled(final List<DnsRecord> records) {
        for (final DnsRecord record : records) {
            final int algorithm = algorithm(record);
            if (algorithm >= 0 && !DnsDnssecValidator.algorithmEnabled(algorithm)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Extracts DNSSEC algorithm from one record.
     *
     * @param record DNSSEC record
     * @return algorithm code, or {@code -1}
     */
    private static int algorithm(final DnsRecord record) {
        final byte[] data = record.wireData();
        if (record.typeCode() == DnsRecordType.RRSIG.code()) {
            return data.length < 3 ? -1 : DnsCodec.readUnsignedByte(data, 2);
        }
        if (record.typeCode() == DnsRecordType.DNSKEY.code()) {
            return data.length < DnsDnssecValidator.DNSKEY_FIXED_BYTES ? -1 : DnsCodec.readUnsignedByte(data, 3);
        }
        if (record.typeCode() == DnsRecordType.DS.code()) {
            return data.length < DS_FIXED_BYTES ? -1 : DnsCodec.readUnsignedByte(data, 2);
        }
        return -1;
    }

    /**
     * Returns whether every signature is currently valid.
     *
     * @param records records to inspect
     * @param now     current instant
     * @return true when all signatures are inside their windows
     */
    private static boolean signaturesCurrent(final List<DnsRecord> records, final Instant now) {
        for (final DnsRecord record : records) {
            if (record.typeCode() == DnsRecordType.RRSIG.code() && !signatureCurrent(record, now)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns whether one RRSIG is currently valid.
     *
     * @param record RRSIG record
     * @param now    current instant
     * @return true when current
     */
    private static boolean signatureCurrent(final DnsRecord record, final Instant now) {
        final byte[] data = record.wireData();
        if (data.length < DnsDnssecValidator.RRSIG_FIXED_BYTES) {
            throw new ProtocolException("DNSSEC RRSIG RDATA is truncated");
        }
        final long expiration = DnsCodec.readUnsignedInt(data, DnsDnssecValidator.RRSIG_EXPIRATION_OFFSET);
        final long inception = DnsCodec.readUnsignedInt(data, DnsDnssecValidator.RRSIG_INCEPTION_OFFSET);
        final long epoch = now.getEpochSecond();
        return inception <= epoch && epoch <= expiration;
    }

    /**
     * Returns whether a DNSKEY trust anchor matches a carried DNSKEY.
     *
     * @param trustAnchor DNSKEY trust anchor
     * @param dnskeys     DNSKEY records
     * @return true when matched
     */
    private static boolean dnskeyAnchorMatches(final DnsTrustAnchor trustAnchor, final List<DnsRecord> dnskeys) {
        for (final DnsRecord dnskey : dnskeys) {
            if (dnskey.name().equals(trustAnchor.name()) && dnskey.typeCode() == DnsRecordType.DNSKEY.code()
                    && Arrays.equals(dnskey.wireData(), trustAnchor.data().wireData())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether a DS trust anchor matches a carried DS record.
     *
     * @param trustAnchor DS trust anchor
     * @param dsRecords   DS records
     * @return true when matched
     */
    private static boolean dsAnchorMatches(final DnsTrustAnchor trustAnchor, final List<DnsRecord> dsRecords) {
        for (final DnsRecord ds : dsRecords) {
            if (ds.name().equals(trustAnchor.name()) && Arrays.equals(ds.wireData(), trustAnchor.data().wireData())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether a DNSKEY validates against a DS trust anchor.
     *
     * @param trustAnchor DS trust anchor
     * @param dnskeys     DNSKEY records
     * @return true when matched
     */
    private static boolean dnskeyMatchesDsAnchor(final DnsTrustAnchor trustAnchor, final List<DnsRecord> dnskeys) {
        for (final DnsRecord dnskey : dnskeys) {
            if (dnskeyMatchesDs(
                    dnskey,
                    trustAnchor.name(),
                    trustAnchor.algorithm(),
                    trustAnchor.keyTag(),
                    trustAnchor.digestType(),
                    trustAnchor.data().wireData())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether carried DS records validate carried DNSKEY records.
     *
     * @param dnskeys   DNSKEY records
     * @param dsRecords DS records
     * @return true when no DS is present or every DS can match a DNSKEY
     */
    private static boolean dsDigestValid(final List<DnsRecord> dnskeys, final List<DnsRecord> dsRecords) {
        for (final DnsRecord ds : dsRecords) {
            if (!dsMatchesAnyKey(ds, dnskeys)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns whether one DS record matches any DNSKEY.
     *
     * @param ds      DS record
     * @param dnskeys DNSKEY records
     * @return true when matched
     */
    private static boolean dsMatchesAnyKey(final DnsRecord ds, final List<DnsRecord> dnskeys) {
        final byte[] data = ds.wireData();
        if (data.length <= DS_FIXED_BYTES) {
            return false;
        }
        for (final DnsRecord dnskey : dnskeys) {
            if (dnskeyMatchesDs(
                    dnskey,
                    ds.name(),
                    DnsCodec.readUnsignedByte(data, 2),
                    DnsCodec.readUnsignedShort(data, 0),
                    DnsCodec.readUnsignedByte(data, 3),
                    data)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether one DNSKEY matches one DS value.
     *
     * @param dnskey     DNSKEY record
     * @param owner      DS owner
     * @param algorithm  DNSSEC algorithm
     * @param keyTag     DNSKEY key tag
     * @param digestType DS digest type
     * @param dsRdata    DS RDATA bytes
     * @return true when matched
     */
    private static boolean dnskeyMatchesDs(
            final DnsRecord dnskey,
            final String owner,
            final int algorithm,
            final int keyTag,
            final int digestType,
            final byte[] dsRdata) {
        final byte[] keyData = dnskey.wireData();
        return dnskey.typeCode() == DnsRecordType.DNSKEY.code() && dnskey.name().equals(owner)
                && keyData.length > DnsDnssecValidator.DNSKEY_FIXED_BYTES && DnsCodec.readUnsignedByte(keyData, 3) == algorithm
                && DnsSigningKey.keyTag(keyData) == keyTag
                && MessageDigest.isEqual(
                        dsDigest(dnskey, digestType),
                        Arrays.copyOfRange(dsRdata, DS_FIXED_BYTES, dsRdata.length));
    }

    /**
     * Returns whether every RRSIG has a corresponding DNSKEY by key tag.
     *
     * @param records records containing RRSIGs
     * @param dnskeys DNSKEY records
     * @return true when signing keys are present
     */
    private static boolean signingKeysAvailable(final List<DnsRecord> records, final List<DnsRecord> dnskeys) {
        for (final DnsRecord signature : records) {
            if (signature.typeCode() == DnsRecordType.RRSIG.code() && !signingKeyAvailable(signature, dnskeys)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns whether one RRSIG has a matching DNSKEY.
     *
     * @param signature RRSIG record
     * @param dnskeys   DNSKEY records
     * @return true when a matching DNSKEY exists
     */
    private static boolean signingKeyAvailable(final DnsRecord signature, final List<DnsRecord> dnskeys) {
        final int keyTag = keyTag(signature);
        final int algorithm = algorithm(signature);
        for (final DnsRecord dnskey : dnskeys) {
            final byte[] data = dnskey.wireData();
            if (data.length > DnsDnssecValidator.DNSKEY_FIXED_BYTES && (dnskeyFlags(dnskey) & DNSKEY_ZONE_FLAG) != 0
                    && DnsCodec.readUnsignedByte(data, 3) == algorithm && DnsSigningKey.keyTag(data) == keyTag) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether every carried RRSIG cryptographically validates against the available DNSKEY records.
     *
     * @param records all response records
     * @param dnskeys available DNSKEY records
     * @return true when every RRSIG verifies
     */
    private static boolean cryptographicSignaturesValid(final List<DnsRecord> records, final List<DnsRecord> dnskeys) {
        for (final DnsRecord signature : records) {
            if (signature.typeCode() == DnsRecordType.RRSIG.code()
                    && !cryptographicSignatureValid(signature, records, dnskeys)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns whether one RRSIG validates over its covered RRSet.
     *
     * @param signature RRSIG record
     * @param records   all response records
     * @param dnskeys   available DNSKEY records
     * @return true when a matching DNSKEY verifies the signature
     */
    private static boolean cryptographicSignatureValid(
            final DnsRecord signature,
            final List<DnsRecord> records,
            final List<DnsRecord> dnskeys) {
        final SignatureFields fields = SignatureFields.from(signature);
        final List<DnsRecord> rrset = rrset(signature.name(), signature.recordClass(), fields.typeCovered, records);
        if (rrset.isEmpty()) {
            return false;
        }
        for (final DnsRecord dnskey : dnskeys) {
            if (dnskeyMatches(dnskey, fields) && DnsDnssecValidator.verifySignature(fields, dnskey, rrset)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the RRSet covered by an RRSIG.
     *
     * @param owner    covered owner name
     * @param rrClass  covered record class
     * @param typeCode covered type code
     * @param records  all response records
     * @return covered RRSet records
     */
    private static List<DnsRecord> rrset(
            final String owner,
            final int rrClass,
            final int typeCode,
            final List<DnsRecord> records) {
        final ArrayList<DnsRecord> result = new ArrayList<>();
        for (final DnsRecord record : records) {
            if (record.name().equals(owner) && record.recordClass() == rrClass && record.typeCode() == typeCode) {
                result.add(record);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns whether a DNSKEY matches parsed RRSIG fields.
     *
     * @param key    DNSKEY record
     * @param fields parsed RRSIG fields
     * @return true when owner, protocol, algorithm, and key tag match
     */
    private static boolean dnskeyMatches(final DnsRecord key, final SignatureFields fields) {
        final byte[] data = key.wireData();
        return key.typeCode() == DnsRecordType.DNSKEY.code() && data.length > DnsDnssecValidator.DNSKEY_FIXED_BYTES
                && key.name().equals(fields.signerName) && DnsCodec.readUnsignedByte(data, 2) == DNSKEY_PROTOCOL
                && DnsCodec.readUnsignedByte(data, 3) == fields.algorithm
                && DnsSigningKey.keyTag(data) == fields.keyTag;
    }

    /**
     * Finds the nearest RRSIG expiration among records.
     *
     * @param records records to inspect
     * @return nearest expiration, or {@code null}
     */
    private static Instant nearestRrsigExpiration(final List<DnsRecord> records) {
        Instant nearest = null;
        for (final DnsRecord record : records) {
            if (record.typeCode() == DnsRecordType.RRSIG.code() && record.wireData().length >= 12) {
                final Instant expiration = Instant
                        .ofEpochSecond(DnsCodec.readUnsignedInt(record.wireData(), DnsDnssecValidator.RRSIG_EXPIRATION_OFFSET));
                nearest = nearest == null || expiration.isBefore(nearest) ? expiration : nearest;
            }
        }
        return nearest;
    }

    /**
     * Computes a DS digest for one DNSKEY.
     *
     * @param dnskey     DNSKEY record
     * @param digestType DS digest type
     * @return digest bytes
     */
    private static byte[] dsDigest(final DnsRecord dnskey, final int digestType) {
        try {
            final MessageDigest digest = Holder.getMessageDigest(DnsDnssecValidator.dsDigestAlgorithm(digestType));
            digest.update(DnsName.wire(dnskey.name()));
            digest.update(dnskey.wireData());
            return digest.digest();
        } catch (final GeneralSecurityException e) {
            throw new ProtocolException("Unsupported DNSSEC DS digest type: " + digestType, e);
        }
    }

    /**
     * Reads the DNSKEY flags field.
     *
     * @param dnskey DNSKEY record
     * @return DNSKEY flags
     */
    private static int dnskeyFlags(final DnsRecord dnskey) {
        final byte[] data = dnskey.wireData();
        if (data.length < DnsDnssecValidator.DNSKEY_FIXED_BYTES) {
            throw new ProtocolException("DNSSEC DNSKEY RDATA is truncated");
        }
        return DnsCodec.readUnsignedShort(data, 0);
    }

    /**
     * Reads the key tag from one RRSIG.
     *
     * @param signature RRSIG record
     * @return key tag
     */
    private static int keyTag(final DnsRecord signature) {
        final byte[] data = signature.wireData();
        if (data.length < DnsDnssecValidator.RRSIG_FIXED_BYTES) {
            throw new ProtocolException("DNSSEC RRSIG RDATA is truncated");
        }
        return DnsCodec.readUnsignedShort(data, DnsDnssecValidator.RRSIG_KEY_TAG_OFFSET);
    }

    /**
     * Validates a decoded DNSSEC response against the configured chain policy.
     *
     * @param query   original query
     * @param decoded decoded response
     * @return DNS response with AD set only for secure validated data
     */
    public DnsResponse validate(final DnsQuery query, final DnsDecodedResponse decoded) {
        if (query == null) {
            throw new ValidateException("DNSSEC chain query must not be null");
        }
        if (decoded == null) {
            throw new ValidateException("DNSSEC chain response must not be null");
        }
        if (query.checkingDisabled() || !query.dnssecOk() || !containsDnssecMaterial(decoded)) {
            return decoded.toResponse(query);
        }
        final Instant now = Instant.now(clock);
        try {
            if (validationCache.containsResponse(decoded, now)) {
                return authenticated(query, decoded);
            }
            if (nsecProofValidator.negativeResponse(decoded) && !provesNegative(decoded, now)) {
                return DnsResponse.empty(query, DnsResponseCode.SERVFAIL, false);
            }
            if (!secure(decoded, now)) {
                return insecure(query, decoded, now);
            }
            validationCache.putResponseSuccess(decoded, now);
            cacheSectionResults(decoded, now);
            return authenticated(query, decoded);
        } catch (final RuntimeException e) {
            return DnsResponse.empty(query, DnsResponseCode.SERVFAIL, false);
        }
    }

    /**
     * Returns whether a response is secure under the current trust anchors.
     *
     * @param decoded decoded response
     * @param now     current instant
     * @return true when the response is secure
     */
    private boolean secure(final DnsDecodedResponse decoded, final Instant now) {
        final List<DnsRecord> records = records(decoded);
        final List<DnsRecord> dnskeys = recordsOfType(records, DnsRecordType.DNSKEY);
        final List<DnsRecord> dsRecords = recordsOfType(records, DnsRecordType.DS);
        return !trustAnchors.isEmpty() && algorithmsEnabled(records) && signaturesCurrent(records, now)
                && DnsDnssecValidator.answersCovered(decoded.answers()) && trustAnchorMatches(dnskeys, dsRecords)
                && dsDigestValid(dnskeys, dsRecords) && signingKeysAvailable(records, dnskeys)
                && cryptographicSignaturesValid(records, dnskeys);
    }

    /**
     * Caches section-level validation successes.
     *
     * @param decoded decoded response
     * @param now     current instant
     */
    private void cacheSectionResults(final DnsDecodedResponse decoded, final Instant now) {
        cacheKind(Kind.RRSET, decoded.question().name(), decoded.question().typeCode(), decoded.answers(), now);
        cacheKind(
                Kind.DNSKEY,
                DnsName.ROOT,
                DnsRecordType.DNSKEY.code(),
                recordsOfType(records(decoded), DnsRecordType.DNSKEY),
                now);
        cacheKind(
                Kind.DS,
                DnsName.ROOT,
                DnsRecordType.DS.code(),
                recordsOfType(records(decoded), DnsRecordType.DS),
                now);
    }

    /**
     * Caches one validation-result kind.
     *
     * @param kind    validation cache kind
     * @param owner   owner name
     * @param type    record type code
     * @param records validated records
     * @param now     current instant
     */
    private void cacheKind(
            final Kind kind,
            final String owner,
            final int type,
            final List<DnsRecord> records,
            final Instant now) {
        if (!records.isEmpty()) {
            validationCache.putSuccess(kind, owner, type, records, nearestRrsigExpiration(records), now);
        }
    }

    /**
     * Creates the deterministic validation failure response.
     *
     * @param query   original query
     * @param decoded decoded response
     * @param now     current instant
     * @return SERVFAIL or insecure response
     */
    private DnsResponse insecure(final DnsQuery query, final DnsDecodedResponse decoded, final Instant now) {
        if (provesInsecureDelegation(decoded, now)) {
            return decoded.toResponse(query);
        }
        return DnsResponse.empty(query, DnsResponseCode.SERVFAIL, false);
    }

    /**
     * Returns whether NSEC or NSEC3 records prove a negative response.
     *
     * @param decoded decoded response
     * @param now     current instant
     * @return true when negative proof validates
     */
    private boolean provesNegative(final DnsDecodedResponse decoded, final Instant now) {
        return provesNsecNegative(decoded, now) || provesNsec3Negative(decoded, now);
    }

    /**
     * Returns whether NSEC or NSEC3 records prove insecure delegation.
     *
     * @param decoded decoded response
     * @param now     current instant
     * @return true when insecure delegation proof validates
     */
    private boolean provesInsecureDelegation(final DnsDecodedResponse decoded, final Instant now) {
        return provesNsecInsecureDelegation(decoded, now) || provesNsec3InsecureDelegation(decoded, now);
    }

    /**
     * Returns whether NSEC records prove a negative response.
     *
     * @param decoded decoded response
     * @param now     current instant
     * @return true when NSEC proof validates
     */
    private boolean provesNsecNegative(final DnsDecodedResponse decoded, final Instant now) {
        try {
            return nsecProofValidator.provesNegative(decoded, now);
        } catch (final RuntimeException e) {
            return false;
        }
    }

    /**
     * Returns whether NSEC3 records prove a negative response.
     *
     * @param decoded decoded response
     * @param now     current instant
     * @return true when NSEC3 proof validates
     */
    private boolean provesNsec3Negative(final DnsDecodedResponse decoded, final Instant now) {
        try {
            return nsec3ProofValidator.provesNegative(decoded, now);
        } catch (final RuntimeException e) {
            return false;
        }
    }

    /**
     * Returns whether NSEC records prove insecure delegation.
     *
     * @param decoded decoded response
     * @param now     current instant
     * @return true when NSEC proof validates
     */
    private boolean provesNsecInsecureDelegation(final DnsDecodedResponse decoded, final Instant now) {
        try {
            return nsecProofValidator.provesInsecureDelegation(decoded, now);
        } catch (final RuntimeException e) {
            return false;
        }
    }

    /**
     * Returns whether NSEC3 records prove insecure delegation.
     *
     * @param decoded decoded response
     * @param now     current instant
     * @return true when NSEC3 proof validates
     */
    private boolean provesNsec3InsecureDelegation(final DnsDecodedResponse decoded, final Instant now) {
        try {
            return nsec3ProofValidator.provesInsecureDelegation(decoded, now);
        } catch (final RuntimeException e) {
            return false;
        }
    }

    /**
     * Returns whether configured anchors match response-carried chain material.
     *
     * @param dnskeys   DNSKEY records
     * @param dsRecords DS records
     * @return true when at least one trust anchor matches
     */
    private boolean trustAnchorMatches(final List<DnsRecord> dnskeys, final List<DnsRecord> dsRecords) {
        for (final DnsTrustAnchor trustAnchor : trustAnchors) {
            if (trustAnchor.type() == DnsRecordType.DNSKEY && dnskeyAnchorMatches(trustAnchor, dnskeys)) {
                return true;
            }
            if (trustAnchor.type() == DnsRecordType.DS
                    && (dsAnchorMatches(trustAnchor, dsRecords) || dnskeyMatchesDsAnchor(trustAnchor, dnskeys))) {
                return true;
            }
        }
        return false;
    }

}
