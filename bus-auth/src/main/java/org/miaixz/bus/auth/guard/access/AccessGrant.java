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
package org.miaixz.bus.auth.guard.access;

import java.util.Map;
import java.util.Objects;

import org.miaixz.bus.auth.Outcome;
import org.miaixz.bus.auth.guard.access.AccessRequest.Target;
import org.miaixz.bus.core.basic.entity.Authorize;
import org.miaixz.bus.core.basic.normal.ErrorCode;
import org.miaixz.bus.core.xyz.MapKit;
import org.miaixz.bus.extra.json.JsonValue.ObjectValue;

/**
 * Holds an issuer decision for one operation. Only a target-specific grant conveys resource permission.
 *
 * @author Kimi Liu
 */
public final class AccessGrant {

    /**
     * Immutable user projection without issuer extensions.
     */
    private final Map<String, String> fields;

    /**
     * Approved resource, absent for authentication alone.
     */
    private final Target approvedTarget;

    /**
     * Request-local forwarding material excluded from the user projection.
     */
    private final transient Forward forward;

    /**
     * Takes an immutable snapshot of a decision.
     *
     * @param subject verified user or null for anonymous access
     * @param target  approved operation, if any
     * @param forward existing exchange result
     */
    private AccessGrant(Authorize subject, Target target, Forward forward) {
        this.fields = AccessClaims.project(subject);
        this.approvedTarget = target;
        this.forward = forward;
    }

    /**
     * Allows the evaluator to admit a public operation without user data.
     *
     * @return anonymous grant
     */
    public static AccessGrant anonymous() {
        return new AccessGrant(null, null, null);
    }

    /**
     * Authenticates a user without approving a particular resource.
     *
     * @param subject verified user
     * @param forward optional forwarding material
     * @return authentication grant
     */
    public static AccessGrant authenticated(Authorize subject, Forward forward) {
        return new AccessGrant(Objects.requireNonNull(subject), null, forward);
    }

    /**
     * Records a resource permission confirmed by the authority for this user.
     *
     * @param subject verified user
     * @param target  explicitly approved target
     * @param forward optional forwarding material
     * @return target-bound grant
     */
    public static AccessGrant authorized(Authorize subject, Target target, Forward forward) {
        return new AccessGrant(Objects.requireNonNull(subject), Objects.requireNonNull(target), forward);
    }

    /**
     * Returns a detached user snapshot.
     *
     * @return verified user or null for anonymous access
     */
    public Authorize subject() {
        return AccessClaims.subject(fields);
    }

    /**
     * Returns the confirmed resource.
     *
     * @return approved target or null for authentication alone
     */
    public Target approvedTarget() {
        return approvedTarget;
    }

    /**
     * Supplies the existing credential exchange result only to the request transport.
     *
     * @return optional forwarding material
     */
    public Forward forward() {
        return forward;
    }

    /**
     * Captures only the existing issuer exchange result.
     *
     * @param bearer      exchanged bearer value without a scheme, if any
     * @param partition   issuer-verified data domain, if any
     * @param issuerAppId registered issuer application
     */
    public record Forward(String bearer, String partition, String issuerAppId) {

        /**
         * Hides credentials and issuer coordinates.
         *
         * @return redacted marker
         */
        @Override
        public String toString() {
            return "Forward[redacted]";
        }

    }

    /**
     * Constructs the standard unauthenticated result without disclosing credentials.
     *
     * @return a public authentication refusal
     */
    public static Outcome<AccessGrant> unauthenticated() {
        var code = ErrorCode._401;
        return Outcome.rejected(new Outcome.Failure(code, code.getValue(), new ObjectValue(MapKit.empty())));
    }

}
