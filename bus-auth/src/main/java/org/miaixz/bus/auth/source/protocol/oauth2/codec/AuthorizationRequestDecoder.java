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
package org.miaixz.bus.auth.source.protocol.oauth2.codec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.miaixz.bus.auth.Endpoint;
import org.miaixz.bus.auth.FabricX.Request;
import org.miaixz.bus.auth.FabricX.Url;
import org.miaixz.bus.auth.codec.FormCodec;
import org.miaixz.bus.auth.codec.NameValue;
import org.miaixz.bus.auth.source.protocol.oauth2.AuthorizationRequest;
import org.miaixz.bus.auth.source.protocol.oauth2.OAuth2;
import org.miaixz.bus.auth.source.protocol.oauth2.ResponseType;
import org.miaixz.bus.auth.source.protocol.oauth2.Scope;
import org.miaixz.bus.core.codec.Decoder;
import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Charset;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.extra.json.JsonValue;

/**
 * Decodes a standard OAuth 2.x authorization endpoint query into its immutable protocol model.
 * <p>
 * The OAuth 2.0 entry point consumes the decoded Fabric query. The OAuth 2.1 endpoint uses {@link #fields(Request)} to
 * read the encoded query as form data exactly once and selects the registered redirect before calling
 * {@link #decodeFields(Map)}. Already decoded input belongs in {@link #fields(List)}.
 * </p>
 *
 * @author Kimi Liu
 */
public class AuthorizationRequestDecoder implements Decoder<Request, AuthorizationRequest> {

    /**
     * Raw registration query preceding the authorization fields, or {@code null} when absent.
     */
    private final String fixedQuery;

    /**
     * Creates a decoder for an authorization endpoint without a fixed query.
     */
    public AuthorizationRequestDecoder() {
        this(null);
    }

    /**
     * Binds only the deployment-owned query, independently of per-request OAuth fields.
     *
     * @param endpoint registered endpoint whose fixed query is separate from request fields, or {@code null} for no
     *                 fixed query
     */
    public AuthorizationRequestDecoder(final Endpoint endpoint) {
        this.fixedQuery = endpoint == null ? null : endpoint.url().toUri().getRawQuery();
    }

    /**
     * Copies decoded URL pairs into an insertion-ordered unique-name map.
     *
     * @param url parsed Fabric request URL
     * @return mutable unique parameter map
     * @throws ValidateException if a parameter other than resource occurs more than once
     */
    private static Map<String, List<String>> parameters(final Url url) {
        final Map<String, List<String>> values = new LinkedHashMap<>(url.querySize());
        for (int index = 0; index < url.querySize(); index++) {
            final String name = url.queryParameterName(index);
            final String value = url.queryParameterValue(index);
            final List<String> existing = values.computeIfAbsent(name, ignored -> new ArrayList<>());
            if (!existing.isEmpty() && !OAuth2.Parameters.RESOURCE.equals(name)) {
                throw new ValidateException("OAuth 2.x authorization request parameters must not be repeated");
            }
            existing.add(value);
        }
        return values;
    }

    /**
     * Removes one required non-empty parameter.
     *
     * @param parameters mutable unique parameter map
     * @param name       registered parameter name
     * @return required wire value
     * @throws ValidateException if the parameter is absent or empty
     */
    private static String required(final Map<String, List<String>> parameters, final String name) {
        final String value = optional(parameters, name);
        if (value == null || value.isEmpty()) {
            throw new ValidateException("OAuth 2.x authorization request requires non-empty " + name);
        }
        return value;
    }

    /**
     * Removes one optional parameter that may occur no more than once.
     *
     * @param parameters mutable grouped parameter map
     * @param name       registered parameter name
     * @return sole wire value or {@code null} when absent
     * @throws ValidateException if the parameter occurs more than once
     */
    private static String optional(final Map<String, List<String>> parameters, final String name) {
        final List<String> values = parameters.remove(name);
        if (values == null) {
            return null;
        }
        if (values.size() != 1) {
            throw new ValidateException("OAuth 2.x authorization parameter must not be repeated: " + name);
        }
        return values.get(0);
    }

    /**
     * Converts one unknown query parameter group to its implementation-neutral extension representation.
     *
     * @param name   extension parameter name
     * @param values ordered wire values
     * @return string scalar or RFC 8707 string array
     * @throws ValidateException if a non-resource extension is repeated
     */
    private static JsonValue extension(final String name, final List<String> values) {
        if (values.size() == 1) {
            return new JsonValue.StringValue(values.get(0));
        }
        if (!OAuth2.Parameters.RESOURCE.equals(name)) {
            throw new ValidateException("OAuth 2.x authorization extension parameters must not be repeated");
        }
        return new JsonValue.ArrayValue(
                values.stream().map(JsonValue.StringValue::new).map(JsonValue.class::cast).toList());
    }

    /**
     * Decodes one GET authorization request without applying deployment policy.
     *
     * @param encoded immutable Fabric HTTP request
     * @return validated standard authorization request
     * @throws IllegalArgumentException if the request is {@code null}
     * @throws ValidateException        if method, body, fragment, multiplicity, or parameter syntax is invalid
     */
    @Override
    public AuthorizationRequest decode(final Request encoded) {
        return request(parameters(checkedUrl(encoded)));
    }

    /**
     * Checks the authorization transport before reading any query fields.
     *
     * @param encoded incoming HTTP request
     * @return the checked request URL with its original query
     * @throws ValidateException if the request is not a bodyless GET or its URL has a fragment
     */
    private static Url checkedUrl(final Request encoded) {
        Assert.notNull(encoded, "OAuth 2.x authorization HTTP request must not be null");
        if (encoded.method() != Http.Method.GET) {
            throw new ValidateException("OAuth 2.x authorization endpoint requires HTTP GET");
        }
        if (encoded.body().length() != 0) {
            throw new ValidateException("OAuth 2.x authorization GET request must not contain a body");
        }
        final Url url = encoded.url();
        if (url.fragment() != null) {
            throw new ValidateException("OAuth 2.x authorization request URL must not contain a fragment");
        }

        return url;
    }

    /**
     * Keeps raw query multiplicity so a trusted error redirect can be selected before full decoding.
     *
     * @param encoded incoming HTTP request
     * @return the immutable recognized fields before removal of empty values
     * @throws ValidateException if transport, fixed query or form encoding is invalid
     */
    public Map<String, List<String>> fields(final Request encoded) {
        String query = checkedUrl(encoded).toUri().getRawQuery();
        if (fixedQuery != null) {
            if (fixedQuery.equals(query)) {
                return Map.of();
            }
            if (query == null || !query.startsWith(fixedQuery + Symbol.AND)) {
                throw new ValidateException("OAuth authorization endpoint query does not match registration");
            }
            query = query.substring(fixedQuery.length() + 1);
        }
        return query == null ? Map.of() : fields(new FormCodec().decode(query.getBytes(Charset.UTF_8)));
    }

    /**
     * Uses already form-decoded pairs without a second URL decoding pass.
     *
     * @param pairs ordered, already decoded name-value pairs, including repeated and empty entries
     * @return recognized fields grouped by name with values in request order
     * @throws ValidateException if a parameter has no name
     */
    public Map<String, List<String>> fields(final List<NameValue> pairs) {
        return OAuth2.Parameters.group(pairs, OAuth2.Parameters::authorizationField);
    }

    /**
     * Decodes recognized OAuth 2.1 fields after the redirect decision.
     *
     * @param fields recognized request fields with all original occurrences
     * @return the authorization request after single-value checks and omission of empty values
     * @throws ValidateException if a recognized single-valued field is repeated or required data is invalid
     */
    public AuthorizationRequest decodeFields(final Map<String, List<String>> fields) {
        return request(new LinkedHashMap<>(OAuth2.Parameters.effective(fields, OAuth2.Parameters.RESOURCE::equals)));
    }

    /**
     * Consumes the private parameter map and retains permitted extensions in the authorization request.
     *
     * @param parameters private parameter map consumed while building the request
     * @return the validated authorization request model
     * @throws ValidateException if a required value or extension is invalid
     */
    private AuthorizationRequest request(final Map<String, List<String>> parameters) {
        final String responseType = required(parameters, OAuth2.Parameters.RESPONSE_TYPE);
        final String clientId = required(parameters, OAuth2.Parameters.CLIENT_ID);
        final String redirectUri = optional(parameters, OAuth2.Parameters.REDIRECT_URI);
        final String scope = optional(parameters, OAuth2.Parameters.SCOPE);
        final String state = optional(parameters, OAuth2.Parameters.STATE);
        final String codeChallenge = optional(parameters, OAuth2.Parameters.CODE_CHALLENGE);
        final String codeChallengeMethod = optional(parameters, OAuth2.Parameters.CODE_CHALLENGE_METHOD);
        final Map<String, JsonValue> extensions = new LinkedHashMap<>(parameters.size());
        parameters.forEach((name, values) -> extensions.put(name, extension(name, values)));

        return new AuthorizationRequest(new ResponseType(responseType), clientId, Optional.ofNullable(redirectUri),
                scope == null ? Optional.empty() : Optional.of(Scope.parse(scope)), Optional.ofNullable(state),
                Optional.ofNullable(codeChallenge), Optional.ofNullable(codeChallengeMethod),
                new JsonValue.ObjectValue(extensions));
    }

}
