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
package org.miaixz.bus.auth.guard;

import java.io.ByteArrayOutputStream;
import java.io.Serial;
import java.nio.ByteBuffer;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.ECKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.miaixz.bus.auth.guard.inbound.InboundDecision;
import org.miaixz.bus.auth.shared.jose.JoseHeader;
import org.miaixz.bus.auth.shared.jose.JwaAlgorithm;
import org.miaixz.bus.auth.shared.jose.JwsService;
import org.miaixz.bus.core.center.function.FunctionX;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.codec.binary.Base64;
import org.miaixz.bus.core.lang.Algorithm;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.xyz.DateKit;
import org.miaixz.bus.crypto.Builder;
import org.miaixz.bus.extra.json.JsonKit;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Defines the exact downstream request and authorization facts covered by a signed decision. The receiver verifies the
 * service identity and signed decision, then atomically consumes the decision before releasing a verified value.
 */
public final class ForwardDecision {

    /**
     * Request attribute reserved for a verified and consumed decision.
     */
    public static final String ATTRIBUTE = "org.miaixz.bus.auth.guard.ForwardDecision";

    /**
     * Exact lowercase hexadecimal encoding of a SHA-256 digest.
     */
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{" + Normal._64 + Symbol.BRACE_RIGHT);

    /**
     * Digest of an absent query or absent request body.
     */
    private static final String EMPTY_DIGEST = Builder.sha256Hex(Normal.EMPTY_BYTE_ARRAY);

    /**
     * Cryptographic profile shared by the signing and verification operations.
     */
    private static final JwsService JWS = new JwsService(new AlgorithmGuard(), Set.of(JwaAlgorithm.ES256.name()));

    /**
     * Exact curve required by ES256.
     */
    private static final ECParameterSpec P256 = p256();

    /**
     * Keeps construction in the typed signing and verification operations.
     */
    private ForwardDecision() {
    }

    /**
     * Identifies the payload digest contract for an enrolled endpoint.
     */
    public enum Payload {

        /**
         * Digest of the final JSON or empty HTTP body.
         */
        HTTP_BODY_V1("http-body-v1"),

        /**
         * Digest of canonical multipart fields.
         */
        MULTIPART_PARTS_V1("multipart-parts-v1");

        /**
         * Exact versioned wire name.
         */
        private final String wire;

        /**
         * Associates a constant with its versioned wire name.
         *
         * @param wire exact wire identifier
         */
        Payload(String wire) {
            this.wire = wire;
        }

        /**
         * Returns the exact versioned wire name.
         *
         * @return declared wire name
         */
        public String wire() {
            return wire;
        }

        /**
         * Resolves an enrolled payload contract.
         *
         * @param value exact wire identifier
         * @return recognized contract
         */
        public static Payload of(String value) {
            for (Payload candidate : values()) {
                if (candidate.wire.equals(value)) {
                    return candidate;
                }
            }
            throw new IllegalArgumentException("Unsupported forward decision payload");
        }

    }

    /**
     * Authorized data domain, kept separate from the subject's home tenant.
     */
    public enum Domain {

        /**
         * Tenant-owned data.
         */
        TENANT,

        /**
         * Platform-owned data with no tenant owner.
         */
        PLATFORM

    }

    /**
     * Authenticated request subject.
     *
     * @param tenantId  subject's home tenant
     * @param userId    authenticated user
     * @param sessionId verified session
     * @param spaceId   workspace, when applicable
     */
    public record Subject(String tenantId, String userId, String sessionId, String spaceId) {

        /**
         * Requires the complete authenticated session identity.
         */
        public Subject {
            requireText(tenantId);
            requireText(userId);
            requireText(sessionId);
            optionalText(spaceId);
        }

    }

    /**
     * Exact API registration selected by the issuer.
     *
     * @param id      immutable registered asset identifier
     * @param owner   registered owner identifier
     * @param method  registered business operation
     * @param version registered API version
     * @param scope   required permission
     */
    public record Asset(String id, String owner, String method, String version, String scope) {

        /**
         * Rejects incomplete asset coordinates.
         */
        public Asset {
            requireText(id);
            requireText(owner);
            requireText(method);
            requireText(version);
            requireText(scope);
        }

    }

    /**
     * Resource selection authorized by the issuer and enforced by the destination handler.
     *
     * @param domain         approved data domain
     * @param tenantId       owned tenant, absent for platform data
     * @param resourceId     specific authorized resource, when applicable
     * @param range          explicit authorized selection when a resource identifier is absent
     * @param edition        authorized revision, when applicable
     * @param applicationIds approved application identifiers
     */
    public record Target(Domain domain, String tenantId, String resourceId, String range, String edition,
            Set<String> applicationIds) {

        /**
         * Requires an explicit resource or range and an unambiguous owner.
         */
        public Target {
            Objects.requireNonNull(domain, "Forward decision domain is required");
            optionalText(tenantId);
            optionalText(resourceId);
            optionalText(range);
            optionalText(edition);
            if ((domain == Domain.TENANT) != (tenantId != null) || (resourceId == null) == (range == null)) {
                throw new IllegalArgumentException("Invalid forward decision target");
            }
            applicationIds = Set.copyOf(applicationIds);
            applicationIds.forEach(ForwardDecision::requireText);
        }

    }

    /**
     * Immutable digests of the final prepared request.
     *
     * @param method      exact uppercase HTTP method
     * @param path        application-relative path
     * @param pathDigest  digest of the final raw path including the deployment prefix
     * @param queryDigest digest of the raw query
     * @param bodyDigest  digest under the selected payload contract
     * @param mediaType   normalized media type, empty for GET
     * @param payload     selected payload contract
     */
    public record Request(String method, String path, String pathDigest, String queryDigest, String bodyDigest,
            String mediaType, Payload payload) {

        /**
         * Validates a bounded wire request prepared by the gateway.
         */
        public Request {
            validateRoute(method, path, pathDigest, queryDigest, mediaType, payload);
            requireDigest(bodyDigest);
            if (Http.Method.GET.value().equals(method) && !EMPTY_DIGEST.equals(bodyDigest)) {
                throw new IllegalArgumentException("A forward decision GET cannot carry a body");
            }
        }

        /**
         * Encodes accepted coordinates without any original query or body data.
         *
         * @return provider-neutral request fields
         */
        public JsonValue.ObjectValue wire() {
            return JsonKit.toObject(
                    Map.of(
                            "method",
                            method,
                            "path",
                            path,
                            "pathDigest",
                            pathDigest,
                            "queryDigest",
                            queryDigest,
                            "bodyDigest",
                            bodyDigest,
                            "mediaType",
                            mediaType,
                            "payload",
                            payload.wire()));
        }

        /**
         * Reads exactly the declared request fields.
         *
         * @param value incoming request claims
         * @return validated immutable request description
         */
        public static Request fromWire(JsonValue value) {
            var fields = object(
                    value,
                    "method",
                    "path",
                    "pathDigest",
                    "queryDigest",
                    "bodyDigest",
                    "mediaType",
                    "payload");
            return new Request(string(fields.get("method")), string(fields.get("path")),
                    string(fields.get("pathDigest")), string(fields.get("queryDigest")),
                    string(fields.get("bodyDigest")), string(fields.get("mediaType")),
                    Payload.of(string(fields.get("payload"))));
        }

    }

    /**
     * Resolved transport coordinates before the receiver reads the request body.
     *
     * @param method      exact uppercase HTTP method
     * @param path        application-relative path
     * @param pathDigest  digest of the final raw path including the deployment prefix
     * @param queryDigest digest of the raw query
     * @param mediaType   normalized media type, empty for GET
     * @param payload     locally enrolled payload contract
     */
    public record RequestRoute(String method, String path, String pathDigest, String queryDigest, String mediaType,
            Payload payload) {

        /**
         * Validates a route against the fixed proof wire contract.
         */
        public RequestRoute {
            validateRoute(method, path, pathDigest, queryDigest, mediaType, payload);
        }

        /**
         * Captures the exact path and query without decoding or reordering request coordinates.
         *
         * @param method      exact uppercase HTTP method
         * @param rawPath     raw absolute path on the wire
         * @param contextPath trusted deployment path prefix, or empty for the root deployment
         * @param rawQuery    unchanged raw query, or null
         * @param contentType actual or prepared media type
         * @param payload     locally enrolled payload contract
         * @return coordinates bound to this request
         */
        public static RequestRoute of(
                String method,
                String rawPath,
                String contextPath,
                String rawQuery,
                String contentType,
                Payload payload) {
            requirePath(rawPath);
            Objects.requireNonNull(contextPath, "Forward decision context path is required");
            if (!contextPath.isEmpty()) {
                requirePath(contextPath);
                if (contextPath.endsWith(Symbol.SLASH) || !rawPath.startsWith(contextPath + Symbol.SLASH)) {
                    throw new IllegalArgumentException("Forward decision context path does not match");
                }
            }
            if (rawQuery != null && (!Charset.UTF_8.newEncoder().canEncode(rawQuery)
                    || rawQuery.codePoints().anyMatch(Character::isISOControl))) {
                throw new IllegalArgumentException("Invalid forward decision query");
            }
            return new RequestRoute(method, rawPath.substring(contextPath.length()), Builder.sha256Hex(rawPath),
                    rawQuery == null ? EMPTY_DIGEST : Builder.sha256Hex(rawQuery),
                    normalizeMediaType(contentType, payload), payload);
        }

        /**
         * Attaches the digest of the exact prepared HTTP body bytes.
         *
         * @param body bytes that will be sent unchanged
         * @return verified request coordinates for the signing callback
         */
        public Request withBody(byte[] body) {
            if (payload != Payload.HTTP_BODY_V1) {
                throw new IllegalArgumentException("Multipart requires a canonical fields digest");
            }
            return withDigest(digest(body));
        }

        /**
         * Attaches the digest computed under this route's declared payload contract.
         *
         * @param bodyDigest lowercase SHA-256 digest
         * @return complete request coordinates
         */
        public Request withDigest(String bodyDigest) {
            return new Request(method, path, pathDigest, queryDigest, bodyDigest, mediaType, payload);
        }

        /**
         * Compares the signed request headers and coordinates before accessing the body.
         *
         * @param signed signed request description
         * @return whether all transport coordinates match
         */
        private boolean matches(Request signed) {
            return method.equals(signed.method()) && path.equals(signed.path())
                    && pathDigest.equals(signed.pathDigest()) && queryDigest.equals(signed.queryDigest())
                    && mediaType.equals(signed.mediaType()) && payload == signed.payload();
        }

    }

    /**
     * Content metadata and digest for one prepared multipart field.
     *
     * @param name      exact multipart field name
     * @param file      whether this field carries a file
     * @param filename  visible filename for the file field, otherwise absent
     * @param mediaType media type seen by the request part reader, when declared
     * @param length    actual content length in bytes
     * @param digest    digest of the exact part contents
     */
    public record Part(String name, boolean file, String filename, String mediaType, long length, String digest) {

        /**
         * Rejects ambiguous field coordinates and normalizes a declared part media type.
         */
        public Part {
            requireText(name);
            if (file != (filename != null) || length < Normal._0) {
                throw new IllegalArgumentException("Invalid forward decision multipart field");
            }
            if (file) {
                requireText(filename);
                if (filename.contains(Symbol.SLASH) || filename.contains(Symbol.BACKSLASH)) {
                    throw new IllegalArgumentException("Invalid forward decision filename");
                }
            }
            mediaType = normalizePartType(mediaType);
            requireDigest(digest);
        }

    }

    /**
     * All facts that the issuer commits to in one decision.
     *
     * @param issuer           locally trusted signing service code
     * @param audience         exact destination service code
     * @param gateway          authenticated gateway that can deliver this decision
     * @param issuedAt         time of issuance in epoch milliseconds
     * @param notBefore        earliest usable time in epoch milliseconds
     * @param expiresAt        expiry in epoch milliseconds
     * @param nonce            unique identifier for this decision
     * @param subject          authenticated user
     * @param asset            exact registered operation
     * @param target           approved data scope and resource coordinates
     * @param request          actual downstream request digests
     * @param credentialDigest digest of the Bearer token value without its scheme prefix
     */
    public record Claims(String issuer, String audience, String gateway, long issuedAt, long notBefore, long expiresAt,
            String nonce, Subject subject, Asset asset, Target target, Request request, String credentialDigest) {

        /**
         * Rejects malformed time windows and incomplete authorization claims.
         */
        public Claims {
            requireText(issuer);
            requireText(audience);
            requireText(gateway);
            requireText(nonce);
            requireDigest(credentialDigest);
            Objects.requireNonNull(subject, "Forward decision subject is required");
            Objects.requireNonNull(asset, "Forward decision asset is required");
            Objects.requireNonNull(target, "Forward decision target is required");
            Objects.requireNonNull(request, "Forward decision request is required");
            if (issuedAt <= Normal._0 || notBefore < issuedAt || expiresAt <= notBefore) {
                throw new IllegalArgumentException("Invalid forward decision time window");
            }
        }

    }

    /**
     * Signs a complete decision with the issuer's ES256 private key.
     *
     * @param claims checked authorization and request facts
     * @param type   locally configured protected JOSE type
     * @param kid    locally configured signing key identifier
     * @param key    issuer-owned P-256 private key
     * @return compact proof suitable for the internal HTTP header
     */
    public static String sign(Claims claims, String type, String kid, PrivateKey key) {
        requireText(type);
        requireText(kid);
        requireP256(key);
        var header = JoseHeader.protectedOnly(
                JsonKit.toObject(
                        Map.of(
                                JoseHeader.ALGORITHM,
                                JwaAlgorithm.ES256.name(),
                                JoseHeader.TYPE,
                                type,
                                JoseHeader.KEY_ID,
                                kid)));
        byte[] payload = JsonKit.writeValue(encode(claims));
        var signature = JWS.sign(header, payload, key);
        String compact = JWS.compact(new JwsService.Jws(payload, List.of(signature)));
        if (compact.length() > Normal._8192) {
            throw new IllegalArgumentException("Forward decision exceeds the header size limit");
        }
        return compact;
    }

    /**
     * Digests bytes under the HTTP body contract.
     *
     * @param bytes exact bytes sent on the wire
     * @return lowercase SHA-256 digest
     */
    public static String digest(byte[] bytes) {
        return Builder.sha256Hex(Objects.requireNonNull(bytes, "Forward decision bytes are required"));
    }

    /**
     * Digests the Bearer value when binding it to an issued decision.
     *
     * @param bearer exact Bearer token without the scheme prefix
     * @return lowercase SHA-256 digest
     */
    public static String credentialDigest(String bearer) {
        requireText(bearer);
        return Builder.sha256Hex(bearer);
    }

    /**
     * Digests multipart fields after their lengths and hashes are known. The caller supplies the fields required by its
     * route policy.
     *
     * @param parts multipart properties with distinct field names
     * @return lowercase SHA-256 digest of the length-prefixed fields in field-name order
     */
    public static String multipartDigest(List<Part> parts) {
        if (parts.isEmpty()) {
            throw new IllegalArgumentException("Forward decision multipart fields are required");
        }
        var byName = new TreeMap<String, Part>();
        for (Part part : parts) {
            if (byName.putIfAbsent(part.name(), part) != null) {
                throw new IllegalArgumentException("Duplicate forward decision multipart field");
            }
        }
        var encoded = new ByteArrayOutputStream();
        writeField(encoded, Payload.MULTIPART_PARTS_V1.wire());
        encoded.writeBytes(ByteBuffer.allocate(Integer.BYTES).putInt(byName.size()).array());
        byName.values().forEach(part -> writePart(encoded, part));
        return Builder.sha256Hex(encoded.toByteArray());
    }

    /**
     * Receiver-owned trust and clock limits.
     *
     * @param type            locally configured protected JOSE type
     * @param issuer          exact trusted signer
     * @param audience        local service identity
     * @param gateway         permitted delivery gateway identity
     * @param maxTtlMillis    maximum signed lifetime
     * @param clockSkewMillis tolerated clock deviation
     */
    public record Policy(String type, String issuer, String audience, String gateway, long maxTtlMillis,
            long clockSkewMillis) {

        /**
         * Validates the complete locally configured trust policy.
         */
        public Policy {
            requireText(type);
            requireText(issuer);
            requireText(audience);
            requireText(gateway);
            if (maxTtlMillis <= Normal._0 || clockSkewMillis < Normal._0) {
                throw new IllegalArgumentException("Invalid forward decision clock policy");
            }
        }

    }

    /**
     * Resolves a verification key from already trusted deployment configuration.
     */
    @FunctionalInterface
    public interface KeyLookup {

        /**
         * Looks up one exact key identifier in the local allowlist.
         *
         * @param kid protected key identifier
         * @return public key, or null for an unknown identifier
         */
        PublicKey resolve(String kid);

    }

    /**
     * Stores decisions in a shared atomic consume record.
     */
    @FunctionalInterface
    public interface NonceStore {

        /**
         * Commits a previously unused nonce.
         *
         * @param digest            hash of issuer, audience, and nonce
         * @param retainUntilMillis exclusive expiry of this record in epoch milliseconds
         * @return true only after commit, or false if the nonce was already consumed
         */
        boolean consume(String digest, long retainUntilMillis);

    }

    /**
     * Verifies one decision using local keys and a shared nonce store.
     */
    public static final class Verifier {

        /**
         * Fixed local signer and delivery policy.
         */
        private final Policy policy;

        /**
         * Local key allowlist adapter.
         */
        private final KeyLookup keys;

        /**
         * Shared atomic decision consumption adapter.
         */
        private final NonceStore nonces;

        /**
         * Installs the explicit trust sources used by this verifier.
         *
         * @param policy immutable local policy
         * @param keys   local verification key lookup
         * @param nonces shared atomic nonce store
         */
        public Verifier(Policy policy, KeyLookup keys, NonceStore nonces) {
            this.policy = Objects.requireNonNull(policy, "Forward decision policy is required");
            this.keys = Objects.requireNonNull(keys, "Forward decision keys are required");
            this.nonces = Objects.requireNonNull(nonces, "Forward decision nonce store is required");
        }

        /**
         * Validates the signer, caller, and actual request before atomically consuming the decision.
         *
         * @param inbound          result of service authentication
         * @param headers          case-insensitive multivalue HTTP header lookup
         * @param route            locally enrolled actual transport coordinates
         * @param actualBodyDigest digest supplier invoked only after validation of signed header and route claims
         * @return the only trusted context value accepted by downstream handlers
         * @throws Rejected if authentication, binding, freshness, or nonce consumption fails
         */
        public Verified verify(
                InboundDecision inbound,
                FunctionX<String, List<String>> headers,
                RequestRoute route,
                SupplierX<String> actualBodyDigest) {
            if (inbound == null || inbound.status() != InboundDecision.Status.ACCEPTED || inbound.verified() == null
                    || !policy.gateway().equals(inbound.verified().subject())
                    || !policy.audience().equals(inbound.verified().audience())) {
                throw new Rejected(Status.INVALID);
            }
            String compact = unique(headers.apply(Http.Auth.FORWARD_PROOF_HEADER));
            String credential = Http.Auth
                    .bearerToken(Map.of(Http.Header.AUTHORIZATION, unique(headers.apply(Http.Header.AUTHORIZATION))));
            if (credential == null || credential.codePoints().anyMatch(Character::isWhitespace)
                    || compact.length() > Normal._8192) {
                throw new Rejected(Status.INVALID);
            }
            Claims claims = signed(compact);
            if (!policy.issuer().equals(claims.issuer()) || !policy.audience().equals(claims.audience())
                    || !policy.gateway().equals(claims.gateway()) || !route.matches(claims.request())
                    || inbound.verified().asset() != null && !inbound.verified().asset().equals(claims.asset().id())
                    || !sameDigest(claims.credentialDigest(), credentialDigest(credential))) {
                throw new Rejected(Status.INVALID);
            }
            retainUntil(claims, DateKit.current());
            if (!sameDigest(claims.request().bodyDigest(), actualBodyDigest.get())) {
                throw new Rejected(Status.INVALID);
            }
            long retention = retainUntil(claims, DateKit.current());
            boolean consumed;
            try {
                consumed = nonces.consume(nonceDigest(claims), retention);
            } catch (RuntimeException failure) {
                throw new Rejected(Status.UNAVAILABLE);
            }
            if (!consumed) {
                throw new Rejected(Status.REPLAYED);
            }
            if (DateKit.current() >= retention) {
                throw new Rejected(Status.INVALID);
            }
            return new Verified(claims);
        }

        /**
         * Verifies the compact JWS before interpreting its claims.
         *
         * @param compact header value
         * @return authenticated claims
         */
        private Claims signed(String compact) {
            JwsService.Jws parsed;
            JoseHeader header;
            String kid;
            try {
                parsed = JWS.parseCompact(compact, Set.of());
                int protectedEnd = compact.indexOf(Symbol.C_DOT);
                String protectedSegment = compact.substring(Normal._0, protectedEnd);
                byte[] protectedBytes = Base64.decode(protectedSegment);
                if (!protectedSegment.equals(Base64.encodeUrlSafe(protectedBytes))
                        || !compact.equals(JWS.compact(parsed))) {
                    throw new Rejected(Status.INVALID);
                }
                object(
                        JsonKit.readValue(protectedBytes, Normal._8, true),
                        JoseHeader.ALGORITHM,
                        JoseHeader.TYPE,
                        JoseHeader.KEY_ID);
                header = parsed.signatures().getFirst().header();
                kid = header.keyId().orElse(null);
                requireText(kid);
                if (!JwaAlgorithm.ES256.name().equals(header.algorithm())
                        || !policy.type().equals(header.type().orElse(null))) {
                    throw new Rejected(Status.INVALID);
                }
            } catch (RuntimeException failure) {
                throw new Rejected(Status.INVALID);
            }
            PublicKey key;
            try {
                key = keys.resolve(kid);
            } catch (RuntimeException failure) {
                throw new Rejected(Status.UNAVAILABLE);
            }
            if (key == null) {
                throw new Rejected(Status.INVALID);
            }
            try {
                requireP256(key);
                byte[] payload = parsed.payload();
                JWS.verify(parsed.signatures().getFirst(), payload, key, Set.of());
                return decode(JsonKit.readValue(payload, Normal._8, true));
            } catch (RuntimeException failure) {
                throw new Rejected(Status.INVALID);
            }
        }

        /**
         * Validates freshness and computes the earliest safe deletion time.
         *
         * @param claims verified decision
         * @param now    current epoch milliseconds
         * @return exclusive retention deadline
         */
        private long retainUntil(Claims claims, long now) {
            try {
                long latest = Math.addExact(now, policy.clockSkewMillis());
                long retainUntil = Math.addExact(claims.expiresAt(), policy.clockSkewMillis());
                if (claims.expiresAt() - claims.issuedAt() > policy.maxTtlMillis() || claims.notBefore() > latest
                        || now >= retainUntil) {
                    throw new Rejected(Status.INVALID);
                }
                return retainUntil;
            } catch (ArithmeticException failure) {
                throw new Rejected(Status.INVALID);
            }
        }

    }

    /**
     * Read-only downstream authorization context issued after nonce consumption.
     */
    public static final class Verified {

        /**
         * Authenticated facts for this request.
         */
        private final Claims claims;

        /**
         * Creates the context only after a successful consume transaction.
         *
         * @param claims validated signed claims
         */
        private Verified(Claims claims) {
            this.claims = claims;
        }

        /**
         * Returns the authenticated subject.
         *
         * @return trusted session identity
         */
        public Subject subject() {
            return claims.subject();
        }

        /**
         * Returns the selected registered operation.
         *
         * @return trusted asset coordinates
         */
        public Asset asset() {
            return claims.asset();
        }

        /**
         * Returns the authorized data scope.
         *
         * @return trusted resource coordinates
         */
        public Target target() {
            return claims.target();
        }

        /**
         * Returns the verified downstream request.
         *
         * @return bound request coordinates
         */
        public Request request() {
            return claims.request();
        }

    }

    /**
     * Failure classification for transport adapters.
     */
    public enum Status {

        /**
         * Missing, expired, or mismatched proof.
         */
        INVALID,

        /**
         * Valid decision already consumed.
         */
        REPLAYED,

        /**
         * Local trust or nonce infrastructure was unavailable.
         */
        UNAVAILABLE

    }

    /**
     * Reports the safe failure category without capturing credentials or claim contents.
     */
    public static final class Rejected extends RuntimeException {

        /**
         * Serialization version.
         */
        @Serial
        private static final long serialVersionUID = Normal._1;

        /**
         * Failure classification.
         */
        private final Status status;

        /**
         * Creates a categorized rejection.
         *
         * @param status failure classification
         */
        private Rejected(Status status) {
            super("Forward decision rejected");
            this.status = status;
        }

        /**
         * Returns the transport-neutral reason for rejection.
         *
         * @return failure classification
         */
        public Status status() {
            return status;
        }

    }

    /**
     * Reads the JCA parameters of the exact ES256 curve.
     *
     * @return P-256 curve parameters
     */
    private static ECParameterSpec p256() {
        try {
            AlgorithmParameters parameters = AlgorithmParameters.getInstance(Algorithm.EC.getValue());
            parameters.init(new ECGenParameterSpec("secp256r1"));
            return parameters.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Forward decision P-256 parameters are unavailable", failure);
        }
    }

    /**
     * Rejects keys with parameters other than P-256.
     *
     * @param key local signing or verification key
     */
    private static void requireP256(Key key) {
        if (!(key instanceof ECKey ec) || ec.getParams() == null) {
            throw new IllegalArgumentException("Forward decision requires an EC key");
        }
        ECParameterSpec actual = ec.getParams();
        if (!P256.getCurve().equals(actual.getCurve()) || !P256.getGenerator().equals(actual.getGenerator())
                || !P256.getOrder().equals(actual.getOrder()) || P256.getCofactor() != actual.getCofactor()) {
            throw new IllegalArgumentException("Forward decision requires a P-256 key");
        }
    }

    /**
     * Encodes decision wire fields without reflective record serialization.
     *
     * @param claims facts established by the issuer
     * @return signed JSON object
     */
    private static JsonValue.ObjectValue encode(Claims claims) {
        Subject subject = claims.subject();
        Asset asset = claims.asset();
        Target target = claims.target();
        return JsonKit.toObject(
                Map.ofEntries(
                        Map.entry("version", Normal._1),
                        Map.entry("issuer", claims.issuer()),
                        Map.entry("audience", claims.audience()),
                        Map.entry("gateway", claims.gateway()),
                        Map.entry("issuedAt", claims.issuedAt()),
                        Map.entry("notBefore", claims.notBefore()),
                        Map.entry("expiresAt", claims.expiresAt()),
                        Map.entry("nonce", claims.nonce()),
                        Map.entry(
                                "subject",
                                Map.of(
                                        "tenantId",
                                        subject.tenantId(),
                                        "userId",
                                        subject.userId(),
                                        "sessionId",
                                        subject.sessionId(),
                                        "spaceId",
                                        JsonKit.toValue(subject.spaceId()))),
                        Map.entry(
                                "asset",
                                Map.of(
                                        "id",
                                        asset.id(),
                                        "owner",
                                        asset.owner(),
                                        "method",
                                        asset.method(),
                                        "version",
                                        asset.version(),
                                        "scope",
                                        asset.scope())),
                        Map.entry(
                                "target",
                                Map.of(
                                        "domain",
                                        target.domain().name(),
                                        "tenantId",
                                        JsonKit.toValue(target.tenantId()),
                                        "resourceId",
                                        JsonKit.toValue(target.resourceId()),
                                        "range",
                                        JsonKit.toValue(target.range()),
                                        "edition",
                                        JsonKit.toValue(target.edition()),
                                        "applicationIds",
                                        target.applicationIds().stream().sorted().toList())),
                        Map.entry("request", claims.request().wire()),
                        Map.entry("credentialDigest", claims.credentialDigest())));
    }

    /**
     * Decodes the exact signed claims contract without accepting extension fields.
     *
     * @param value authenticated JSON claims
     * @return scoped decision claims
     */
    private static Claims decode(JsonValue value) {
        var fields = object(
                value,
                "version",
                "issuer",
                "audience",
                "gateway",
                "issuedAt",
                "notBefore",
                "expiresAt",
                "nonce",
                "subject",
                "asset",
                "target",
                "request",
                "credentialDigest");
        if (number(fields.get("version")) != Normal._1) {
            throw new IllegalArgumentException("Unsupported forward decision version");
        }
        var subject = object(fields.get("subject"), "tenantId", "userId", "sessionId", "spaceId");
        var asset = object(fields.get("asset"), "id", "owner", "method", "version", "scope");
        var target = object(
                fields.get("target"),
                "domain",
                "tenantId",
                "resourceId",
                "range",
                "edition",
                "applicationIds");
        return new Claims(string(fields.get("issuer")), string(fields.get("audience")), string(fields.get("gateway")),
                number(fields.get("issuedAt")), number(fields.get("notBefore")), number(fields.get("expiresAt")),
                string(fields.get("nonce")),
                new Subject(string(subject.get("tenantId")), string(subject.get("userId")),
                        string(subject.get("sessionId")), nullable(subject.get("spaceId"))),
                new Asset(string(asset.get("id")), string(asset.get("owner")), string(asset.get("method")),
                        string(asset.get("version")), string(asset.get("scope"))),
                new Target(Domain.valueOf(string(target.get("domain"))), nullable(target.get("tenantId")),
                        nullable(target.get("resourceId")), nullable(target.get("range")),
                        nullable(target.get("edition")), strings(target.get("applicationIds"))),
                Request.fromWire(fields.get("request")), string(fields.get("credentialDigest")));
    }

    /**
     * Returns exactly the requested known fields from an object.
     *
     * @param value JSON value
     * @param names complete expected vocabulary
     * @return members of the matching object
     */
    private static Map<String, JsonValue> object(JsonValue value, String... names) {
        if (value instanceof JsonValue.ObjectValue object && object.values().keySet().equals(Set.of(names))) {
            return object.values();
        }
        throw new IllegalArgumentException("Invalid forward decision fields");
    }

    /**
     * Reads one string value without coercion.
     *
     * @param value JSON value
     * @return exact string
     */
    private static String string(JsonValue value) {
        if (value instanceof JsonValue.StringValue text) {
            return text.value();
        }
        throw new IllegalArgumentException("Invalid forward decision string");
    }

    /**
     * Reads a string or JSON null.
     *
     * @param value JSON value
     * @return exact string or null
     */
    private static String nullable(JsonValue value) {
        return value instanceof JsonValue.NullValue ? null : string(value);
    }

    /**
     * Reads a bounded integral numeric claim without coercion.
     *
     * @param value JSON value
     * @return exact long value
     */
    private static long number(JsonValue value) {
        if (value instanceof JsonValue.NumberValue number) {
            return number.value().longValueExact();
        }
        throw new IllegalArgumentException("Invalid forward decision number");
    }

    /**
     * Reads an application allowlist with unique identifiers.
     *
     * @param value JSON array of identifiers
     * @return deduplicated identifier set
     */
    private static Set<String> strings(JsonValue value) {
        if (!(value instanceof JsonValue.ArrayValue array)) {
            throw new IllegalArgumentException("Invalid forward decision application list");
        }
        Set<String> items = new HashSet<>();
        for (JsonValue item : array.values()) {
            if (!items.add(string(item))) {
                throw new IllegalArgumentException("Duplicate forward decision application");
            }
        }
        return items;
    }

    /**
     * Computes the shared storage key from unambiguous length-prefixed claim values.
     *
     * @param claims authenticated decision
     * @return digest that can be stored without retaining the nonce or identity claims
     */
    private static String nonceDigest(Claims claims) {
        var encoded = new ByteArrayOutputStream();
        writeField(encoded, claims.issuer());
        writeField(encoded, claims.audience());
        writeField(encoded, claims.nonce());
        return Builder.sha256Hex(encoded.toByteArray());
    }

    /**
     * Encodes one canonical multipart field.
     *
     * @param encoded target buffer
     * @param part    declared multipart part
     */
    private static void writePart(ByteArrayOutputStream encoded, Part part) {
        writeField(encoded, part.name());
        encoded.write(part.file() ? Normal._1 : Normal._0);
        writeField(encoded, part.filename() == null ? Normal.EMPTY : part.filename());
        writeField(encoded, part.mediaType());
        encoded.writeBytes(ByteBuffer.allocate(Long.BYTES).putLong(part.length()).array());
        writeField(encoded, part.digest());
    }

    /**
     * Encodes a UTF-8 field with a four-byte big-endian byte-count prefix.
     *
     * @param encoded target buffer
     * @param value   exact field value
     */
    private static void writeField(ByteArrayOutputStream encoded, String value) {
        byte[] utf8 = value.getBytes(Charset.UTF_8);
        encoded.writeBytes(ByteBuffer.allocate(Integer.BYTES).putInt(utf8.length).array());
        encoded.writeBytes(utf8);
    }

    /**
     * Returns a single header value and rejects separator-joined duplicate fields.
     *
     * @param values all header values
     * @return single unambiguous header
     */
    private static String unique(List<String> values) {
        if (values == null || values.size() != Normal._1 || values.getFirst() == null || values.getFirst().isBlank()
                || values.getFirst().indexOf(Symbol.C_COMMA) >= Normal._0) {
            throw new Rejected(Status.INVALID);
        }
        return values.getFirst();
    }

    /**
     * Compares a trusted digest with a candidate without revealing a partial match.
     *
     * @param expected trusted hexadecimal digest
     * @param actual   candidate hexadecimal digest
     * @return whether both digests are identical
     */
    private static boolean sameDigest(String expected, String actual) {
        return actual != null && SHA256.matcher(actual).matches()
                && MessageDigest.isEqual(expected.getBytes(Charset.US_ASCII), actual.getBytes(Charset.US_ASCII));
    }

    /**
     * Rejects a digest outside the canonical hexadecimal representation.
     *
     * @param value asserted digest
     */
    private static void requireDigest(String value) {
        if (value == null || !SHA256.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid forward decision digest");
        }
    }

    /**
     * Requires a nonblank transport-safe identifier.
     *
     * @param value asserted identifier
     */
    private static void requireText(String value) {
        if (value == null || value.isBlank() || !value.equals(value.strip())
                || value.codePoints().anyMatch(Character::isISOControl)
                || !Charset.UTF_8.newEncoder().canEncode(value)) {
            throw new IllegalArgumentException("Invalid forward decision identifier");
        }
    }

    /**
     * Validates a nullable claim when present.
     *
     * @param value nullable asserted identifier
     */
    private static void optionalText(String value) {
        if (value != null) {
            requireText(value);
        }
    }

    /**
     * Requires an absolute unambiguous endpoint path.
     *
     * @param path application or deployment path
     */
    private static void requirePath(String path) {
        requireText(path);
        if (!path.startsWith(Symbol.SLASH) || path.contains(Symbol.FORWARDSLASH) || path.contains(Symbol.PERCENT)
                || path.contains(Symbol.BACKSLASH) || path.contains(Symbol.QUESTION_MARK) || path.contains(Symbol.HASH)
                || path.contains(Symbol.SEMICOLON) || path.contains(Symbol.DOUBLE_DOT)
                || path.codePoints().anyMatch(Character::isWhitespace) || path.endsWith(Symbol.SLASH + Symbol.DOT)
                || path.contains(Symbol.SLASH + Symbol.DOT + Symbol.SLASH)) {
            throw new IllegalArgumentException("Invalid forward decision path");
        }
    }

    /**
     * Requires a supported combination of method, path, and payload contract.
     *
     * @param method      exact uppercase HTTP method
     * @param path        application-relative path
     * @param pathDigest  digest of the final raw path
     * @param queryDigest digest of the raw query
     * @param mediaType   normalized media type
     * @param payload     signed payload contract
     */
    private static void validateRoute(
            String method,
            String path,
            String pathDigest,
            String queryDigest,
            String mediaType,
            Payload payload) {
        requirePath(path);
        requireDigest(pathDigest);
        requireDigest(queryDigest);
        boolean read = Http.Method.GET.value().equals(method) && Normal.EMPTY.equals(mediaType)
                && payload == Payload.HTTP_BODY_V1;
        boolean write = Http.Method.POST.value().equals(method) && payload != null
                && (payload == Payload.HTTP_BODY_V1 ? MediaType.APPLICATION_JSON : MediaType.MULTIPART_FORM_DATA)
                        .equals(mediaType);
        if (!read && !write) {
            throw new IllegalArgumentException("Unsupported forward decision method or media type");
        }
    }

    /**
     * Normalizes the allowed downstream media type while excluding a multipart transport boundary.
     *
     * @param contentType declared downstream Content-Type
     * @param payload     enrolled payload contract
     * @return normalized media type for this contract
     */
    private static String normalizeMediaType(String contentType, Payload payload) {
        if (contentType == null || contentType.isEmpty()) {
            return Normal.EMPTY;
        }
        MediaType type = parseType(contentType);
        String bare = type.getType() + Symbol.SLASH + type.getSubtype();
        var parameters = type.getParameters();
        if (payload == Payload.HTTP_BODY_V1 && MediaType.APPLICATION_JSON.equals(bare)
                && (parameters.isEmpty() || parameters.keySet().equals(Set.of(MediaType.CHARSET_PARAMETER))
                        && Charset.UTF_8.equals(type.charset()))) {
            return bare;
        }
        if (payload == Payload.MULTIPART_PARTS_V1 && MediaType.MULTIPART_FORM_DATA.equals(bare)
                && (parameters.isEmpty() || parameters.keySet().equals(Set.of("boundary")))) {
            return bare;
        }
        throw new IllegalArgumentException("Unsupported forward decision Content-Type");
    }

    /**
     * Normalizes part media types consistently on both sides of the multipart transport.
     *
     * @param mediaType declared part Content-Type, when present
     * @return unambiguous canonical part media type
     */
    private static String normalizePartType(String mediaType) {
        if (mediaType == null || mediaType.isEmpty()) {
            return Normal.EMPTY;
        }
        requireText(mediaType);
        MediaType type = parseType(mediaType);
        if (type.getType().indexOf(Symbol.C_STAR) >= Normal._0
                || type.getSubtype().indexOf(Symbol.C_STAR) >= Normal._0) {
            throw new IllegalArgumentException("Invalid forward decision part Content-Type");
        }
        var parameters = new TreeMap<>(type.getParameters());
        return new MediaType(type.getType(), type.getSubtype(), parameters).toString();
    }

    /**
     * Prevents different consumers from selecting different values of a repeated media parameter.
     *
     * @param contentType declared media type
     * @return parsed media type without duplicate parameters
     */
    private static MediaType parseType(String contentType) {
        MediaType type = MediaType.parse(contentType);
        if (MediaType.PARAMETER.matcher(contentType).results().count() != type.getParameters().size()) {
            throw new IllegalArgumentException("Duplicate forward decision media parameter");
        }
        return type;
    }

}
