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
package org.miaixz.bus.auth.source.protocol.oauth2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.miaixz.bus.auth.Capability;
import org.miaixz.bus.auth.Endpoint;
import org.miaixz.bus.auth.codec.NameValue;
import org.miaixz.bus.auth.resolver.ConsumerMetadata;
import org.miaixz.bus.auth.source.SourceDriver;
import org.miaixz.bus.auth.source.protocol.oauth2.client.OAuth2ClientOptions;
import org.miaixz.bus.auth.source.protocol.oauth2.server.OAuth2ServerOptions;
import org.miaixz.bus.core.Version;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Protocol;

/**
 * Exposes direction-neutral OAuth 2.x operation keys and explicit server and client driver factories.
 *
 * @author Kimi Liu
 */
public class OAuth2 {

    /**
     * Shared protocol identifier used by the client and server schemes and the HTTP Basic realm.
     */
    public static final String ID = "oauth2";

    /**
     * OAuth authorization endpoint operation key.
     */
    public static final Capability.Key AUTHORIZATION = Capability.Key.standard(Protocol.OAUTH2, "authorize");

    /**
     * OAuth token endpoint operation key shared by every supported grant type.
     */
    public static final Capability.Key TOKEN = Capability.Key.standard(Protocol.OAUTH2, "token");

    /**
     * OAuth token introspection endpoint operation key.
     */
    public static final Capability.Key INTROSPECTION = Capability.Key.standard(Protocol.OAUTH2, "introspect");

    /**
     * OAuth token revocation endpoint operation key.
     */
    public static final Capability.Key REVOCATION = Capability.Key.standard(Protocol.OAUTH2, "revoke");

    /**
     * OAuth device authorization endpoint operation key.
     */
    public static final Capability.Key DEVICE_AUTHORIZATION = Capability.Key
            .standard(Protocol.OAUTH2, "device_authorization");

    /**
     * OAuth Authorization Server Metadata operation key.
     */
    public static final Capability.Key AUTHORIZATION_SERVER_METADATA = Capability.Key
            .standard(Protocol.OAUTH2, "authorization_server_metadata");

    /**
     * Creates an OAuth 2.x operation constant holder with no retained state.
     */
    public OAuth2() {
        // No initialization required.
    }

    /**
     * Creates the server-side OAuth 2.x driver.
     *
     * @return new OAuth 2.x Server driver
     */
    public static SourceDriver<OAuth2ServerOptions> server() {
        return new OAuth2ServerDriver();
    }

    /**
     * Creates the client-side OAuth 2.x driver.
     *
     * @return new OAuth 2.x Client driver
     */
    public static SourceDriver<OAuth2ClientOptions> client() {
        return new OAuth2ClientDriver();
    }

    /**
     * Defines portable framework configuration keys, separate from protocol wire and discovery member names.
     */
    public static class Options {

        /**
         * Default version for existing drivers and OpenID Connect.
         */
        public static final Version VERSION_2_0 = new Version("2.0");

        /**
         * Explicit, registration-selected OAuth 2.1 behavior.
         */
        public static final Version VERSION_2_1 = new Version("2.1");

        /**
         * Selects an exact protocol version without accepting normalized aliases.
         *
         * @param version trusted protocol version, exactly {@code 2.0} or {@code 2.1}
         * @return {@code true} for 2.1 or {@code false} for 2.0
         * @throws ValidateException if the version is absent or its original text does not identify an accepted version
         */
        static boolean strict(final Version version) {
            if (version != null && VERSION_2_1.toString().equals(version.toString())) {
                return true;
            }
            if (version == null || !VERSION_2_0.toString().equals(version.toString())) {
                throw new ValidateException("Unsupported OAuth version");
            }
            return false;
        }

        /**
         * Configured action or identity scope set; the OAuth wire parameter remains Parameters.SCOPE.
         */
        public static final String SCOPES = "scopes";

        /**
         * Configured endpoint for an OAuth provider profile adapter; not an RFC metadata member.
         */
        public static final String PROFILE_ENDPOINT = "profile_endpoint";

        /**
         * Configured provider logout adapter endpoint; not an RFC metadata member.
         */
        public static final String LOGOUT_ENDPOINT = "logout_endpoint";

        /**
         * Configured authorization code lifetime in seconds.
         */
        public static final String AUTHORIZATION_CODE_LIFETIME = "authorization_code_lifetime";

        /**
         * Configured access token lifetime in seconds.
         */
        public static final String ACCESS_TOKEN_LIFETIME = "access_token_lifetime";

        /**
         * Configured refresh token lifetime in seconds.
         */
        public static final String REFRESH_TOKEN_LIFETIME = "refresh_token_lifetime";

        /**
         * Creates a configuration key holder with no retained state.
         */
        public Options() {
            // No initialization required.
        }

    }

    /**
     * Defines standard OAuth request and response member names used on the wire.
     */
    public static class Parameters {

        /**
         * Success and failure fields that must not be pre-populated in a return address.
         *
         * @param name decoded redirect query name
         * @return whether the name belongs to an understood authorization response
         */
        public static boolean response(final String name) {
            return CODE.equals(name) || ISS.equals(name) || SCOPE.equals(name) || authorizationError(name);
        }

        /**
         * Standard authorization error fields, excluding response extensions.
         *
         * @param name case-sensitive decoded parameter name
         * @return whether the name identifies state or a standard error member
         */
        public static boolean authorizationError(final String name) {
            return STATE.equals(name) || error(name);
        }

        /**
         * Identifies token success members that cannot coexist with an error or be preset on a callback.
         *
         * @param name case-sensitive decoded member name
         * @return whether the member belongs to a core or token exchange success response
         */
        public static boolean tokenSuccess(final String name) {
            return switch (name) {
                case ACCESS_TOKEN, TOKEN_TYPE, EXPIRES_IN, REFRESH_TOKEN, SCOPE, ISSUED_TOKEN_TYPE -> true;
                default -> false;
            };
        }

        /**
         * Error members shared by authorization and token responses.
         *
         * @param name case-sensitive decoded parameter name
         * @return whether the name identifies an error code, description or URI
         */
        public static boolean error(final String name) {
            return ERROR.equals(name) || ERROR_DESCRIPTION.equals(name) || ERROR_URI.equals(name);
        }

        /**
         * Fields represented by authorization request components (resource remains an extension).
         *
         * @param name case-sensitive decoded parameter name
         * @return whether the name maps to an explicit authorization request component
         */
        public static boolean authorization(final String name) {
            return switch (name) {
                case RESPONSE_TYPE, CLIENT_ID, REDIRECT_URI, SCOPE, STATE, CODE_CHALLENGE, CODE_CHALLENGE_METHOD -> true;
                default -> false;
            };
        }

        /**
         * Fields modeled or understood by the authorization endpoint.
         *
         * @param name case-sensitive decoded parameter name
         * @return whether the authorization decoder recognizes the name, including the resource extension
         */
        public static boolean authorizationField(final String name) {
            return authorization(name) || RESOURCE.equals(name);
        }

        /**
         * Fixed endpoint queries cannot supply request fields or credentials.
         *
         * @param endpoint trusted endpoint including its configured query
         * @throws ValidateException if the URL is not HTTPS, contains user information or a fragment, or supplies
         *                           protocol fields
         */
        public static void validateEndpoint(final Endpoint endpoint) {
            final var uri = endpoint.url().toUri();
            if (!Protocol.HTTPS.name.equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
                throw new ValidateException("OAuth endpoint must use an absolute HTTPS address without credentials");
            }
            for (final String name : endpoint.url().queryParameterNames()) {
                if (token(name) || credential(name) || authorization(name) || response(name) || tokenSuccess(name)
                        || TOKEN.equals(name) || TOKEN_TYPE_HINT.equals(name)) {
                    throw new ValidateException("OAuth endpoint predefines a protocol field");
                }
            }
        }

        /**
         * Grant-specific fields, excluding authentication credentials.
         *
         * @param name case-sensitive decoded parameter name
         * @return whether a standard grant or supported grant extension owns the field
         */
        public static boolean token(final String name) {
            return switch (name) {
                case GRANT_TYPE, CODE, REDIRECT_URI, CLIENT_ID, CODE_VERIFIER, REFRESH_TOKEN, SCOPE, RESOURCE, AUDIENCE, SUBJECT_TOKEN, SUBJECT_TOKEN_TYPE, REQUESTED_TOKEN_TYPE, ACTOR_TOKEN, ACTOR_TOKEN_TYPE, DEVICE_CODE -> true;
                default -> false;
            };
        }

        /**
         * Client authentication material that must never be forwarded as an extension.
         *
         * @param name case-sensitive decoded parameter name
         * @return whether the name carries a client secret or assertion parameter
         */
        public static boolean credential(final String name) {
            return CLIENT_SECRET.equals(name) || CLIENT_ASSERTION.equals(name) || CLIENT_ASSERTION_TYPE.equals(name);
        }

        /**
         * Retains the raw cardinality of recognized fields until the endpoint has selected a trusted client.
         *
         * @param pairs ordered, already decoded name-value pairs, including repeated and empty entries
         * @param known predicate selecting the fields understood by this endpoint
         * @return an immutable insertion-ordered view retaining repeated and valueless occurrences
         * @throws ValidateException if a parameter has no name
         */
        public static Map<String, List<String>> group(final List<NameValue> pairs, final Predicate<String> known) {
            final Map<String, List<String>> fields = new LinkedHashMap<>();
            for (final NameValue pair : pairs) {
                if (pair.name().isEmpty()) {
                    throw new ValidateException("Missing OAuth parameter name");
                }
                if (known.test(pair.name())) {
                    fields.computeIfAbsent(pair.name(), ignored -> new ArrayList<>()).add(pair.value());
                }
            }
            fields.replaceAll((name, values) -> List.copyOf(values));
            return Collections.unmodifiableMap(fields);
        }

        /**
         * Checks multiplicity before treating a single valueless field as omitted.
         *
         * @param fields recognized request fields with all original occurrences
         * @param name   case-sensitive decoded parameter name
         * @return the unique nonempty value, or {@code null} for a missing or single empty field
         * @throws ValidateException if the field occurs more than once, even if an occurrence is empty
         */
        public static String single(final Map<String, List<String>> fields, final String name) {
            final List<String> values = fields.get(name);
            if (values == null) {
                return null;
            }
            if (values.size() != 1) {
                throw new ValidateException("OAuth parameter must occur once: " + name);
            }
            return values.getFirst().isEmpty() ? null : values.getFirst();
        }

        /**
         * Returns an immutable view shared by authentication and grant decoding. Only an empty value is omitted.
         * Whitespace and the order of repeated values are significant. The result can contain credentials.
         *
         * @param fields     recognized request fields with all original occurrences
         * @param repeatable predicate allowing repeated values for the selected grant or endpoint
         * @return the effective fields, including credentials when present
         * @throws ValidateException if a nonrepeatable parameter occurs more than once
         */
        public static Map<String, List<String>> effective(
                final Map<String, List<String>> fields,
                final Predicate<String> repeatable) {
            final Map<String, List<String>> result = new LinkedHashMap<>();
            fields.forEach((name, values) -> {
                if (repeatable.test(name)) {
                    final List<String> nonEmpty = values.stream().filter(value -> !value.isEmpty()).toList();
                    if (!nonEmpty.isEmpty()) {
                        result.put(name, nonEmpty);
                    }
                } else if (single(fields, name) != null) {
                    result.put(name, values);
                }
            });
            return Collections.unmodifiableMap(result);
        }

        /**
         * Standard access token member name.
         */
        public static final String ACCESS_TOKEN = "access_token";

        /**
         * Standard actor token parameter name.
         */
        public static final String ACTOR_TOKEN = "actor_token";

        /**
         * Standard actor token type parameter name.
         */
        public static final String ACTOR_TOKEN_TYPE = "actor_token_type";

        /**
         * Standard active introspection member name.
         */
        public static final String ACTIVE = "active";

        /**
         * Standard audience parameter name.
         */
        public static final String AUDIENCE = "audience";

        /**
         * Standard authorization code parameter name.
         */
        public static final String CODE = "code";

        /**
         * Standard PKCE code challenge parameter name.
         */
        public static final String CODE_CHALLENGE = "code_challenge";

        /**
         * Standard PKCE code challenge method parameter name.
         */
        public static final String CODE_CHALLENGE_METHOD = "code_challenge_method";

        /**
         * Standard PKCE code verifier parameter name.
         */
        public static final String CODE_VERIFIER = "code_verifier";

        /**
         * Standard client identifier parameter name.
         */
        public static final String CLIENT_ID = "client_id";

        /**
         * Standard JWT client assertion parameter name.
         */
        public static final String CLIENT_ASSERTION = "client_assertion";

        /**
         * Standard JWT client assertion type parameter name.
         */
        public static final String CLIENT_ASSERTION_TYPE = "client_assertion_type";

        /**
         * Standard RFC 7523 JWT bearer client assertion type value.
         */
        public static final String JWT_BEARER_ASSERTION_TYPE = "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";

        /**
         * Standard client secret parameter name.
         */
        public static final String CLIENT_SECRET = "client_secret";

        /**
         * Standard device code member name.
         */
        public static final String DEVICE_CODE = "device_code";

        /**
         * Standard error code member name.
         */
        public static final String ERROR = "error";

        /**
         * Standard human-readable error description member name.
         */
        public static final String ERROR_DESCRIPTION = "error_description";

        /**
         * Standard error documentation URI member name.
         */
        public static final String ERROR_URI = "error_uri";

        /**
         * Standard token lifetime member name.
         */
        public static final String EXPIRES_IN = "expires_in";

        /**
         * Standard grant type parameter name.
         */
        public static final String GRANT_TYPE = "grant_type";

        /**
         * Standard polling interval member name.
         */
        public static final String INTERVAL = "interval";

        /**
         * RFC 9207 authorization response issuer parameter name.
         */
        public static final String ISS = "iss";

        /**
         * Standard issued token type member name.
         */
        public static final String ISSUED_TOKEN_TYPE = "issued_token_type";

        /**
         * Standard redirect URI parameter name.
         */
        public static final String REDIRECT_URI = "redirect_uri";

        /**
         * Standard refresh token member name.
         */
        public static final String REFRESH_TOKEN = "refresh_token";

        /**
         * Standard requested token type parameter name.
         */
        public static final String REQUESTED_TOKEN_TYPE = "requested_token_type";

        /**
         * Standard resource indicator parameter name.
         */
        public static final String RESOURCE = "resource";

        /**
         * Standard response type parameter name.
         */
        public static final String RESPONSE_TYPE = "response_type";

        /**
         * Standard scope parameter or member name.
         */
        public static final String SCOPE = "scope";

        /**
         * Standard authorization state parameter name.
         */
        public static final String STATE = "state";

        /**
         * Standard subject token parameter name.
         */
        public static final String SUBJECT_TOKEN = "subject_token";

        /**
         * Standard subject token type parameter name.
         */
        public static final String SUBJECT_TOKEN_TYPE = "subject_token_type";

        /**
         * Standard token parameter name used by introspection and revocation.
         */
        public static final String TOKEN = "token";

        /**
         * Standard token type hint parameter name.
         */
        public static final String TOKEN_TYPE_HINT = "token_type_hint";

        /**
         * Standard token type member name.
         */
        public static final String TOKEN_TYPE = "token_type";

        /**
         * Standard resource-owner username parameter name.
         */
        public static final String USERNAME = "username";

        /**
         * Standard device user code member name.
         */
        public static final String USER_CODE = "user_code";

        /**
         * Standard device verification URI member name.
         */
        public static final String VERIFICATION_URI = "verification_uri";

        /**
         * Standard complete device verification URI member name.
         */
        public static final String VERIFICATION_URI_COMPLETE = "verification_uri_complete";

        /**
         * Creates an OAuth request-parameter constant holder.
         */
        public Parameters() {
            // No initialization required.
        }

    }

    /**
     * Defines OAuth authorization response-mode values published by authorization-server metadata.
     */
    public static class ResponseModes {

        /**
         * Query-encoded authorization response mode.
         */
        public static final String QUERY = "query";

        /**
         * Creates an OAuth response-mode constant holder.
         */
        public ResponseModes() {
            // No initialization required.
        }

    }

    /**
     * Defines client registration fields and their OAuth authentication constraints.
     */
    public static class ClientMetadata {

        /**
         * Checks the registered authentication methods and assertion key before authorization and authentication. OAuth
         * 2.1 requires one method. In both versions the public method excludes all other methods and only private key
         * JWT registrations carry an assertion key identifier.
         *
         * @param consumer resolved consumer registration
         * @param strict   whether this Source uses the OAuth 2.1 registration policy
         * @return whether the method set and key binding are consistent
         */
        public static boolean validAuthenticationRegistration(final ConsumerMetadata consumer, final boolean strict) {
            final Set<Endpoint.Authentication> methods = consumer.authenticationMethods();
            if ((strict || methods.contains(Endpoint.Authentication.NONE)) && methods.size() != 1) {
                return false;
            }
            return methods.contains(Endpoint.Authentication.PRIVATE_KEY_JWT) == consumer.clientAssertionKeyId()
                    .isPresent();
        }

        /**
         * Internal registration field. Never part of the public discovery document.
         */
        public static final String RESOURCE_SERVERS = "resource_servers";

        /**
         * Native application type, selected exclusively from the registered consumer.
         */
        public static final String NATIVE = "native";

        /**
         * Registered redirect URI array defined by RFC 7591 section 2.
         */
        public static final String REDIRECT_URIS = "redirect_uris";

        /**
         * Registered token endpoint authentication method defined by RFC 7591 section 2.
         */
        public static final String TOKEN_ENDPOINT_AUTH_METHOD = "token_endpoint_auth_method";

        /**
         * Creates a client registration metadata constant holder with no retained state.
         */
        public ClientMetadata() {
            // No initialization required.
        }

    }

    /**
     * Defines standard RFC 8414 authorization-server metadata member names.
     */
    public static class Metadata {

        /**
         * Authorization endpoint metadata member name.
         */
        public static final String AUTHORIZATION_ENDPOINT = "authorization_endpoint";

        /**
         * Authorization response issuer support metadata member name.
         */
        public static final String AUTHORIZATION_RESPONSE_ISSUER_SUPPORTED = "authorization_response_iss_parameter_supported";

        /**
         * PKCE method metadata member name.
         */
        public static final String CODE_CHALLENGE_METHODS_SUPPORTED = "code_challenge_methods_supported";

        /**
         * Device authorization endpoint metadata member name.
         */
        public static final String DEVICE_AUTHORIZATION_ENDPOINT = "device_authorization_endpoint";

        /**
         * DPoP algorithm metadata member name.
         */
        public static final String DPOP_SIGNING_ALGORITHMS_SUPPORTED = "dpop_signing_alg_values_supported";

        /**
         * Grant type metadata member name.
         */
        public static final String GRANT_TYPES_SUPPORTED = "grant_types_supported";

        /**
         * Introspection endpoint metadata member name.
         */
        public static final String INTROSPECTION_ENDPOINT = "introspection_endpoint";

        /**
         * Introspection authentication method metadata member name.
         */
        public static final String INTROSPECTION_ENDPOINT_AUTH_METHODS_SUPPORTED = "introspection_endpoint_auth_methods_supported";

        /**
         * Introspection signing algorithm metadata member name.
         */
        public static final String INTROSPECTION_ENDPOINT_AUTH_SIGNING_ALGORITHMS_SUPPORTED = "introspection_endpoint_auth_signing_alg_values_supported";

        /**
         * Issuer metadata member name.
         */
        public static final String ISSUER = "issuer";

        /**
         * JSON Web Key Set URI metadata member name.
         */
        public static final String JWKS_URI = "jwks_uri";

        /**
         * Operator policy URI metadata member name.
         */
        public static final String OP_POLICY_URI = "op_policy_uri";

        /**
         * Operator terms-of-service URI metadata member name.
         */
        public static final String OP_TOS_URI = "op_tos_uri";

        /**
         * Dynamic client registration endpoint metadata member name.
         */
        public static final String REGISTRATION_ENDPOINT = "registration_endpoint";

        /**
         * Response mode metadata member name.
         */
        public static final String RESPONSE_MODES_SUPPORTED = "response_modes_supported";

        /**
         * Response type metadata member name.
         */
        public static final String RESPONSE_TYPES_SUPPORTED = "response_types_supported";

        /**
         * Revocation endpoint metadata member name.
         */
        public static final String REVOCATION_ENDPOINT = "revocation_endpoint";

        /**
         * Revocation authentication method metadata member name.
         */
        public static final String REVOCATION_ENDPOINT_AUTH_METHODS_SUPPORTED = "revocation_endpoint_auth_methods_supported";

        /**
         * Revocation signing algorithm metadata member name.
         */
        public static final String REVOCATION_ENDPOINT_AUTH_SIGNING_ALGORITHMS_SUPPORTED = "revocation_endpoint_auth_signing_alg_values_supported";

        /**
         * Scope metadata member name.
         */
        public static final String SCOPES_SUPPORTED = "scopes_supported";

        /**
         * Service documentation URI metadata member name.
         */
        public static final String SERVICE_DOCUMENTATION = "service_documentation";

        /**
         * Signed metadata member name.
         */
        public static final String SIGNED_METADATA = "signed_metadata";

        /**
         * Token endpoint metadata member name.
         */
        public static final String TOKEN_ENDPOINT = "token_endpoint";

        /**
         * Token endpoint authentication method metadata member name.
         */
        public static final String TOKEN_ENDPOINT_AUTH_METHODS_SUPPORTED = "token_endpoint_auth_methods_supported";

        /**
         * Token endpoint signing algorithm metadata member name.
         */
        public static final String TOKEN_ENDPOINT_AUTH_SIGNING_ALGORITHMS_SUPPORTED = "token_endpoint_auth_signing_alg_values_supported";

        /**
         * User-interface locale metadata member name.
         */
        public static final String UI_LOCALES_SUPPORTED = "ui_locales_supported";

        /**
         * Tests whether an extension name belongs to the standard OAuth metadata shared by authorization server and
         * OpenID provider documents.
         *
         * @param name metadata member name
         * @return whether the name is handled as a standard OAuth member
         */
        public static boolean registered(final String name) {
            return switch (name) {
                case ISSUER, AUTHORIZATION_ENDPOINT, TOKEN_ENDPOINT, JWKS_URI, REGISTRATION_ENDPOINT, SCOPES_SUPPORTED, RESPONSE_TYPES_SUPPORTED, RESPONSE_MODES_SUPPORTED, GRANT_TYPES_SUPPORTED, TOKEN_ENDPOINT_AUTH_METHODS_SUPPORTED, TOKEN_ENDPOINT_AUTH_SIGNING_ALGORITHMS_SUPPORTED, SERVICE_DOCUMENTATION, UI_LOCALES_SUPPORTED, OP_POLICY_URI, OP_TOS_URI, REVOCATION_ENDPOINT, REVOCATION_ENDPOINT_AUTH_METHODS_SUPPORTED, REVOCATION_ENDPOINT_AUTH_SIGNING_ALGORITHMS_SUPPORTED, INTROSPECTION_ENDPOINT, INTROSPECTION_ENDPOINT_AUTH_METHODS_SUPPORTED, INTROSPECTION_ENDPOINT_AUTH_SIGNING_ALGORITHMS_SUPPORTED, CODE_CHALLENGE_METHODS_SUPPORTED, SIGNED_METADATA, DEVICE_AUTHORIZATION_ENDPOINT, AUTHORIZATION_RESPONSE_ISSUER_SUPPORTED, DPOP_SIGNING_ALGORITHMS_SUPPORTED -> true;
                default -> false;
            };
        }

        /**
         * Creates an OAuth metadata-name constant holder.
         */
        public Metadata() {
            // No initialization required.
        }

    }

}
