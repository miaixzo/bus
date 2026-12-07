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
package org.miaixz.bus.auth.cache;

import java.io.InvalidObjectException;
import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;

import org.miaixz.bus.auth.FabricX.Clock;
import org.miaixz.bus.cache.CacheX;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Optional;

/**
 * Stores OAuth refresh-token family state for rotation and reuse detection.
 * <p>
 * Each backend key is an isolated irreversible refresh-token digest. Atomic replace advances one refresh-token
 * lifecycle, while {@link AuthorizationCache} is the authoritative lifecycle shared by the complete family and its
 * access tokens. Plaintext refresh tokens are never retained in this value.
 * </p>
 *
 * @author Kimi Liu
 */
public class RefreshTokenCache extends AuthCache<RefreshTokenCache.Entry> {

    /**
     * Isolates refresh-token state from every other bus-cache consumer.
     */
    private static final String PURPOSE = "refresh-token";

    /**
     * Creates a refresh-token cache view backed entirely by bus-cache.
     *
     * @param cache      shared bus-cache backend
     * @param deployment deployment-unique cache scope
     * @param clock      shared runtime clock used to derive entry lifetimes
     */
    public RefreshTokenCache(final CacheX<String, Object> cache, final String deployment, final Clock clock) {
        super(cache, deployment, PURPOSE, Entry.class, clock);
    }

    /**
     * Creates a Source-epoch-scoped refresh-token cache view for compiled runtime use.
     *
     * @param cache      shared bus-cache backend
     * @param deployment deployment-unique cache scope
     * @param sourceId   exact Source identifier
     * @param epoch      non-negative Source configuration epoch
     * @param clock      shared runtime clock used to derive entry lifetimes
     */
    public RefreshTokenCache(final CacheX<String, Object> cache, final String deployment, final String sourceId,
            final long epoch, final Clock clock) {
        super(cache, deployment, PURPOSE, Entry.class, sourceId, epoch, clock);
    }

    /**
     * Stores a new refresh-token entry.
     *
     * @param key   token digest
     * @param value state and expiry
     * @return creation stage
     */
    public CompletionStage<Boolean> issue(final String key, final ExpiringValue<Entry> value) {
        return super.doIssue(key, value);
    }

    /**
     * Finds one refresh-token entry.
     *
     * @param key token digest
     * @return stored state stage
     */
    public CompletionStage<ExpiringValue<Entry>> find(final String key) {
        return super.doFind(key);
    }

    /**
     * Atomically rotates one exact token entry.
     *
     * @param key      token digest
     * @param expected current state
     * @param update   replacement state
     * @return replacement stage
     */
    public CompletionStage<Boolean> rotate(
            final String key,
            final ExpiringValue<Entry> expected,
            final ExpiringValue<Entry> update) {
        return super.doUpdate(key, expected, update);
    }

    /**
     * Revokes one refresh-token entry.
     *
     * @param key token digest
     * @return removal stage
     */
    public CompletionStage<Boolean> revoke(final String key) {
        return super.doRevoke(key);
    }

    /**
     * Enumerates the lifecycle state of one refresh-token entry.
     *
     * @author Kimi Liu
     */
    public enum Status {

        /**
         * Token may be used for one successful rotation.
         */
        ACTIVE,

        /**
         * Token was successfully exchanged and must not be accepted again.
         */
        ROTATED,

        /**
         * Token or its family was administratively or automatically revoked.
         */
        REVOKED,

        /**
         * A previously rotated token was presented again and family reuse was detected.
         */
        REUSED

    }

    /**
     * Carries immutable refresh-token family and sender-binding state.
     *
     * @param sourceId      OAuth authorization-server Source identifier
     * @param clientId      OAuth client identifier
     * @param subjectId     authorized subject identifier
     * @param familyId      stable identifier shared by all rotations in one family
     * @param sequence      non-negative rotation sequence
     * @param scope         scope retained by this refresh token
     * @param audience      intended resource audience retained across rotation
     * @param confirmation  optional safe sender-constraining confirmation identifier
     * @param openIdBinding optional OpenID Connect authorization context retained across family rotation
     * @param status        current token lifecycle status
     * @author Kimi Liu
     */
    public record Entry(String sourceId, String clientId, String subjectId, String familyId, long sequence,
            List<String> scope, List<String> audience, Optional<String> confirmation,
            Optional<AuthorizationCodeCache.OpenIdBinding> openIdBinding, Status status) implements Serializable {

        /**
         * Creates immutable refresh-token state.
         *
         * @param sourceId      OAuth authorization-server Source identifier
         * @param clientId      OAuth client identifier
         * @param subjectId     authorized subject identifier
         * @param familyId      rotation family identifier
         * @param sequence      non-negative family sequence
         * @param scope         retained scope values
         * @param audience      retained intended resource audience
         * @param confirmation  optional sender confirmation identifier
         * @param openIdBinding optional OpenID Connect authorization context
         * @param status        current lifecycle status
         * @throws IllegalArgumentException if required text is blank, sequence is negative, scope is invalid, or a
         *                                  container is {@code null}
         */
        public Entry {
            Assert.notBlank(sourceId, "Refresh token Source id must not be blank");
            Assert.notBlank(clientId, "Refresh token client id must not be blank");
            Assert.notBlank(subjectId, "Refresh token subject id must not be blank");
            Assert.notBlank(familyId, "Refresh token family id must not be blank");
            Assert.isTrue(sequence >= 0, "Refresh token sequence must not be negative");
            Assert.notNull(scope, "Refresh token scope must not be null");
            final List<String> scopeCopy = new ArrayList<>(scope.size());
            for (String value : scope) {
                scopeCopy.add(Assert.notBlank(value, "Refresh token scope must not contain blank values"));
            }
            scope = List.copyOf(scopeCopy);
            Assert.notNull(audience, "Refresh token audience must not be null");
            final List<String> audienceCopy = new ArrayList<>(audience.size());
            for (String value : audience) {
                audienceCopy.add(Assert.notBlank(value, "Refresh token audience must not contain blank values"));
            }
            audience = List.copyOf(audienceCopy);
            Assert.notNull(confirmation, "Refresh token confirmation container must not be null");
            if (!confirmation.isEmpty()) {
                Assert.notBlank(confirmation.getOrNull(), "Refresh token confirmation must not be blank");
            }
            confirmation = Optional.ofNullable(confirmation.getOrNull());
            Assert.notNull(openIdBinding, "Refresh token OpenID Connect binding container must not be null");
            openIdBinding = Optional.ofNullable(openIdBinding.getOrNull());
            Assert.notNull(status, "Refresh token status must not be null");
        }

        /**
         * Uses the required native serialization form for the current refresh-entry schema.
         *
         * @return stable native serialization proxy
         */
        @Serial
        private Object writeReplace() {
            return new SerializedEntry(sourceId, clientId, subjectId, familyId, sequence, scope, audience, confirmation,
                    openIdBinding, status);
        }

        /**
         * Rejects direct record streams that bypass the required serialization form and canonical validation.
         *
         * @return never returns normally
         * @throws InvalidObjectException if a direct record stream bypasses the serialization proxy
         */
        @Serial
        private Object readResolve() throws InvalidObjectException {
            throw new InvalidObjectException("Refresh token entries require the sequence serialization proxy");
        }

    }

    /**
     * Explicit native wire form for refresh entries; reconstructed entries always pass canonical validation.
     *
     * @param sourceId      exact Source identifier
     * @param clientId      registered client identifier
     * @param subjectId     authorized subject identifier
     * @param familyId      authorization family identifier
     * @param sequence      zero-based rotation sequence within the family
     * @param scope         retained scopes
     * @param audience      retained audiences
     * @param confirmation  optional sender constraint
     * @param openIdBinding optional OpenID Connect binding
     * @param status        refresh-token lifecycle state
     */
    private record SerializedEntry(String sourceId, String clientId, String subjectId, String familyId, long sequence,
            List<String> scope, List<String> audience, Optional<String> confirmation,
            Optional<AuthorizationCodeCache.OpenIdBinding> openIdBinding, Status status) implements Serializable {

        @Serial
        private static final long serialVersionUID = 2558602268388L;

        /**
         * Reconstructs a refresh-token entry through its canonical validation after deserialization.
         *
         * @return validated refresh-token entry replacing this serialized wire form
         */
        @Serial
        private Object readResolve() {
            return new Entry(sourceId, clientId, subjectId, familyId, sequence, scope, audience, confirmation,
                    openIdBinding, status);
        }

    }

}
