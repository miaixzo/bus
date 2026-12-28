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
package org.miaixz.bus.auth.source.vendor.wechat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.miaixz.bus.auth.*;
import org.miaixz.bus.auth.source.SourceWorkflow;
import org.miaixz.bus.auth.source.protocol.oauth2.OAuth2;
import org.miaixz.bus.auth.source.protocol.oauth2.client.OAuth2ClientScheme;
import org.miaixz.bus.auth.source.vendor.Vendor;
import org.miaixz.bus.auth.source.vendor.VendorDeviation;
import org.miaixz.bus.auth.source.vendor.VendorManifest;
import org.miaixz.bus.auth.source.vendor.VendorTargets;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.net.Http;
import org.miaixz.bus.core.net.MediaType;
import org.miaixz.bus.core.net.Protocol;

/**
 * Declares the frozen WeChat identity-source and WeCom enterprise directory variants.
 * <p>
 * Open Platform and Official Account browser authorization are OAuth 2.0 authorization operations, while their
 * query-authenticated token and profile documents remain private Source-authentication steps because successful token
 * responses omit the mandatory {@code token_type}. Mini Program and all WeCom variants use proprietary platform
 * operations and therefore never expose OAuth token or UserInfo capabilities. The independent {@code ee-enterprise}
 * Variant exposes only implementation-neutral directory operations over the official WeCom management endpoints.
 * </p>
 *
 * @author Kimi Liu
 */
public class WeChatManifest implements VendorManifest<WeChatOptions> {

    /**
     * Stable WeChat platform routing identifier.
     */
    public static final Vendor.Id ID = new Vendor.Id("wechat");

    /**
     * Stable WeChat Open Platform browser variant identifier.
     */
    public static final Vendor.Variant OPEN = new Vendor.Variant("open");

    /**
     * Stable WeChat Official Account browser variant identifier.
     */
    public static final Vendor.Variant MP = new Vendor.Variant("mp");

    /**
     * Stable WeChat Mini Program direct variant identifier.
     */
    public static final Vendor.Variant MINI = new Vendor.Variant("mini");

    /**
     * Stable WeCom corporate QR-code variant identifier.
     */
    public static final Vendor.Variant EE = new Vendor.Variant("ee");

    /**
     * Stable WeCom service-provider QR-code variant identifier.
     */
    public static final Vendor.Variant EE_QRCODE = new Vendor.Variant("ee-qrcode");

    /**
     * Stable WeCom web authorization variant identifier.
     */
    public static final Vendor.Variant EE_WEB = new Vendor.Variant("ee-web");

    /**
     * Stable WeCom enterprise directory Variant identifier retained under the WeChat Vendor.
     */
    public static final Vendor.Variant EE_ENTERPRISE = new Vendor.Variant("ee-enterprise");

    /**
     * WeChat client-secret authentication transported in endpoint query parameters.
     */
    private static final Endpoint.Authentication CLIENT_SECRET_QUERY = new Endpoint.Authentication(
            "client_secret_query");

    /**
     * WeChat provider-secret authentication transported in a JSON request entity.
     */
    private static final Endpoint.Authentication PROVIDER_SECRET_JSON = new Endpoint.Authentication(
            "provider_secret_json");

    /**
     * Additional enterprise member endpoints retained outside the standard OAuth endpoint set.
     */
    private static final WeChatTargets EE_TARGETS = new WeChatTargets(
            VendorTargets.Fixed
                    .of("https://qyapi.weixin.qq.com/cgi-bin/user/get", Http.Method.GET, Endpoint.Authentication.NONE),
            VendorTargets.Fixed.of(
                    "https://qyapi.weixin.qq.com/cgi-bin/auth/getuserdetail",
                    Http.Method.POST,
                    Endpoint.Authentication.NONE));

    /**
     * Browser Source authentication plus the public OAuth authorization operation.
     */
    private static final Capability.Manifest OAUTH_BROWSER_CAPABILITIES = new Capability.Manifest(List.of(
            SourceWorkflow.initiate(Set.of(Capability.Interaction.REDIRECT)),
            SourceWorkflow.complete(Set.of(Capability.Interaction.REDIRECT)),
            OAuth2ClientScheme.AUTHORIZATION));

    /**
     * Direct one-time-code Source authentication exposed by Mini Program.
     */
    private static final Capability.Manifest MINI_CAPABILITIES = new Capability.Manifest(
            List.of(SourceWorkflow.initiate(Set.of(Capability.Interaction.DIRECT))));

    /**
     * Browser Source authentication exposed by each proprietary WeCom variant.
     */
    private static final Capability.Manifest WORK_BROWSER_CAPABILITIES = new Capability.Manifest(List.of(
            SourceWorkflow.initiate(Set.of(Capability.Interaction.REDIRECT)),
            SourceWorkflow.complete(Set.of(Capability.Interaction.REDIRECT))));

    /**
     * Exact Realm coverage description shared with the compiled WeCom Realm adapter.
     */
    private static final Realm.Description REALM_DESCRIPTION = new Realm.Description(
            Set.of(Realm.Kind.USER, Realm.Kind.ORGANIZATION, Realm.Kind.GROUP),
            Set.of(Realm.RelationKind.PARENT, Realm.RelationKind.MEMBER, Realm.RelationKind.MANAGER),
            Set.of(Realm.Operation.DESCRIBE, Realm.Operation.SNAPSHOT, Realm.Operation.RETRIEVE),
            Realm.Coverage.PARTIAL, Builder.MAXIMUM_REALM_PAGE_SIZE,
            List.of(
                    Builder.REALM_LIMITATION_APPLICATION_VISIBLE_CONTACT_SCOPE,
                    Builder.REALM_LIMITATION_UNPAGED_REPLAY,
                    Builder.REALM_LIMITATION_REPLAY_CHANGE_FAILURE));

    /**
     * Exact implementation-neutral capabilities implemented by the WeCom enterprise directory adapter.
     */
    private static final Capability.Manifest REALM_CAPABILITIES = Realm.manifest(REALM_DESCRIPTION);

    /**
     * Registered Open Platform deviations confined to authorization and private Source authentication.
     */
    private static final List<VendorDeviation> OPEN_DEVIATIONS = List.of(
            deviation(
                    "authorize",
                    VendorDeviation.Location.QUERY,
                    "appid",
                    OAuth2.Parameters.CLIENT_ID,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.QUERY,
                    "code/appid/secret/grant_type",
                    "token request fields",
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.RESPONSE,
                    "access_token/refresh_token/expires_in/openid without token_type",
                    "token response",
                    Optional.of(MediaType.APPLICATION_JSON_TYPE),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.QUERY,
                    "access_token/openid/lang",
                    "Bearer profile request",
                    Optional.empty(),
                    Http.Method.GET,
                    false));

    /**
     * Registered Official Account deviations including snapshot-user identity projection.
     */
    private static final List<VendorDeviation> MP_DEVIATIONS = List.of(
            deviation(
                    "authorize",
                    VendorDeviation.Location.QUERY,
                    "appid",
                    OAuth2.Parameters.CLIENT_ID,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    "authorize",
                    VendorDeviation.Location.QUERY,
                    "comma-delimited scope",
                    OAuth2.Parameters.SCOPE,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    "authorize",
                    VendorDeviation.Location.RESPONSE,
                    "#wechat_redirect",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.QUERY,
                    "code/appid/secret/grant_type",
                    "token request fields",
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.RESPONSE,
                    "access_token/refresh_token/expires_in/openid/scope/is_snapshotuser without token_type",
                    "token response",
                    Optional.of(MediaType.APPLICATION_JSON_TYPE),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.QUERY,
                    "access_token/openid/lang",
                    "Bearer profile request",
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.RESPONSE,
                    "snapshot user identity",
                    null,
                    Optional.of(MediaType.APPLICATION_JSON_TYPE),
                    Http.Method.GET,
                    false));

    /**
     * Registered Mini Program code-to-session wire deviations.
     */
    private static final List<VendorDeviation> MINI_DEVIATIONS = List.of(
            deviation(
                    Builder.SOURCE_AUTHENTICATION_INITIATE,
                    VendorDeviation.Location.QUERY,
                    "appid/secret/js_code/grant_type",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_INITIATE,
                    VendorDeviation.Location.RESPONSE,
                    "session_key/openid/unionid/errcode/errmsg",
                    null,
                    Optional.of(MediaType.APPLICATION_JSON_TYPE),
                    Http.Method.GET,
                    false));

    /**
     * Registered WeCom corporate QR-code wire deviations.
     */
    private static final List<VendorDeviation> EE_DEVIATIONS = List.of(
            deviation(
                    Builder.SOURCE_AUTHENTICATION_INITIATE,
                    VendorDeviation.Location.QUERY,
                    "login_type/appid/agentid/redirect_uri/state/lang",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_INITIATE,
                    VendorDeviation.Location.RESPONSE,
                    "#wechat_redirect",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.QUERY,
                    "corpid/corpsecret",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.QUERY,
                    "access_token/code",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.RESPONSE,
                    "userid/user_ticket/errcode/errmsg",
                    null,
                    Optional.of(MediaType.APPLICATION_JSON_TYPE),
                    Http.Method.GET,
                    false));

    /**
     * Registered WeCom service-provider QR-code wire deviations.
     */
    private static final List<VendorDeviation> EE_QRCODE_DEVIATIONS = List.of(
            deviation(
                    Builder.SOURCE_AUTHENTICATION_INITIATE,
                    VendorDeviation.Location.QUERY,
                    "appid/redirect_uri/state/usertype",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.JSON,
                    "corpid/provider_secret",
                    null,
                    Optional.of(MediaType.APPLICATION_JSON_TYPE),
                    Http.Method.POST,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.QUERY,
                    OAuth2.Parameters.ACCESS_TOKEN,
                    null,
                    Optional.empty(),
                    Http.Method.POST,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.JSON,
                    "auth_code",
                    OAuth2.Parameters.CODE,
                    Optional.of(MediaType.APPLICATION_JSON_TYPE),
                    Http.Method.POST,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.RESPONSE,
                    "corp_info/user_info/redirect_login_info",
                    null,
                    Optional.of(MediaType.APPLICATION_JSON_TYPE),
                    Http.Method.POST,
                    true));

    /**
     * Registered WeCom web authorization wire deviations.
     */
    private static final List<VendorDeviation> EE_WEB_DEVIATIONS = List.of(
            deviation(
                    Builder.SOURCE_AUTHENTICATION_INITIATE,
                    VendorDeviation.Location.QUERY,
                    "appid/agentid/redirect_uri/response_type/scope/state",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_INITIATE,
                    VendorDeviation.Location.RESPONSE,
                    "#wechat_redirect",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.QUERY,
                    "corpid/corpsecret",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.QUERY,
                    "access_token/code",
                    null,
                    Optional.empty(),
                    Http.Method.GET,
                    false),
            deviation(
                    Builder.SOURCE_AUTHENTICATION_COMPLETE,
                    VendorDeviation.Location.RESPONSE,
                    "UserId/DeviceId/errcode/errmsg",
                    null,
                    Optional.of(MediaType.APPLICATION_JSON_TYPE),
                    Http.Method.GET,
                    false));

    /**
     * Complete immutable WeChat Open Platform manifest.
     */
    private static final VendorManifest.Variant OPEN_VARIANT = new VendorManifest.Variant(ID, OPEN, Protocol.OAUTH2,
            VendorManifest.Pkce.DISABLED, Credential.Type.CLIENT_SECRET, List.of("snsapi_login"),
            targets(
                    VendorTargets.Fixed.of(
                            "https://open.weixin.qq.com/connect/qrconnect",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE),
                    VendorTargets.Fixed.of(
                            "https://api.weixin.qq.com/sns/oauth2/access_token",
                            Http.Method.GET,
                            CLIENT_SECRET_QUERY),
                    VendorTargets.Fixed.of(
                            "https://api.weixin.qq.com/sns/userinfo",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE),
                    VendorTargets.Fixed.of(
                            "https://api.weixin.qq.com/sns/oauth2/refresh_token",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE)),
            OAUTH_BROWSER_CAPABILITIES, OPEN_DEVIATIONS);

    /**
     * Complete immutable WeChat Official Account manifest.
     */
    private static final VendorManifest.Variant MP_VARIANT = new VendorManifest.Variant(ID, MP, Protocol.OAUTH2,
            VendorManifest.Pkce.DISABLED, Credential.Type.CLIENT_SECRET, List.of("snsapi_userinfo"),
            targets(
                    VendorTargets.Fixed.of(
                            "https://open.weixin.qq.com/connect/oauth2/authorize",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE),
                    VendorTargets.Fixed.of(
                            "https://api.weixin.qq.com/sns/oauth2/access_token",
                            Http.Method.GET,
                            CLIENT_SECRET_QUERY),
                    VendorTargets.Fixed.of(
                            "https://api.weixin.qq.com/sns/userinfo",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE),
                    VendorTargets.Fixed.of(
                            "https://api.weixin.qq.com/sns/oauth2/refresh_token",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE)),
            OAUTH_BROWSER_CAPABILITIES, MP_DEVIATIONS);

    /**
     * Complete immutable WeChat Mini Program manifest.
     */
    private static final VendorManifest.Variant MINI_VARIANT = new VendorManifest.Variant(ID, MINI, Protocol.HTTPS,
            VendorManifest.Pkce.DISABLED, Credential.Type.CLIENT_SECRET, List.of(),
            targets(
                    null,
                    VendorTargets.Fixed
                            .of("https://api.weixin.qq.com/sns/jscode2session", Http.Method.GET, CLIENT_SECRET_QUERY),
                    null,
                    null),
            MINI_CAPABILITIES, MINI_DEVIATIONS);

    /**
     * Complete immutable WeCom corporate QR-code manifest.
     */
    private static final VendorManifest.Variant EE_VARIANT = new VendorManifest.Variant(ID, EE, Protocol.HTTPS,
            VendorManifest.Pkce.DISABLED, Credential.Type.CLIENT_SECRET, List.of(),
            targets(
                    VendorTargets.Fixed.of(
                            "https://login.work.weixin.qq.com/wwlogin/sso/login",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE),
                    VendorTargets.Fixed
                            .of("https://qyapi.weixin.qq.com/cgi-bin/gettoken", Http.Method.GET, CLIENT_SECRET_QUERY),
                    VendorTargets.Fixed.of(
                            "https://qyapi.weixin.qq.com/cgi-bin/auth/getuserinfo",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE),
                    null),
            WORK_BROWSER_CAPABILITIES, EE_DEVIATIONS);

    /**
     * Complete immutable WeCom service-provider QR-code manifest.
     */
    private static final VendorManifest.Variant EE_QRCODE_VARIANT = new VendorManifest.Variant(ID, EE_QRCODE,
            Protocol.HTTPS, VendorManifest.Pkce.DISABLED, Credential.Type.CLIENT_SECRET, List.of(),
            targets(
                    VendorTargets.Fixed.of(
                            "https://open.work.weixin.qq.com/wwopen/sso/3rd_qrConnect",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE),
                    VendorTargets.Fixed.of(
                            "https://qyapi.weixin.qq.com/cgi-bin/service/get_provider_token",
                            Http.Method.POST,
                            PROVIDER_SECRET_JSON),
                    VendorTargets.Fixed.of(
                            "https://qyapi.weixin.qq.com/cgi-bin/service/get_login_info",
                            Http.Method.POST,
                            Endpoint.Authentication.NONE),
                    null),
            WORK_BROWSER_CAPABILITIES, EE_QRCODE_DEVIATIONS);

    /**
     * Complete immutable WeCom web authorization manifest.
     */
    private static final VendorManifest.Variant EE_WEB_VARIANT = new VendorManifest.Variant(ID, EE_WEB, Protocol.HTTPS,
            VendorManifest.Pkce.DISABLED, Credential.Type.CLIENT_SECRET, List.of("snsapi_base"),
            targets(
                    VendorTargets.Fixed.of(
                            "https://open.weixin.qq.com/connect/oauth2/authorize",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE),
                    VendorTargets.Fixed
                            .of("https://qyapi.weixin.qq.com/cgi-bin/gettoken", Http.Method.GET, CLIENT_SECRET_QUERY),
                    VendorTargets.Fixed.of(
                            "https://qyapi.weixin.qq.com/cgi-bin/user/getuserinfo",
                            Http.Method.GET,
                            Endpoint.Authentication.NONE),
                    null),
            WORK_BROWSER_CAPABILITIES, EE_WEB_DEVIATIONS);

    /**
     * Complete immutable WeCom enterprise directory Variant declaration.
     */
    private static final VendorManifest.Variant EE_REALM_VARIANT = new VendorManifest.Variant(ID, EE_ENTERPRISE,
            Protocol.HTTPS, VendorManifest.Pkce.DISABLED, Credential.Type.CLIENT_SECRET, List.of(),
            new VendorTargets(Optional.empty(), Optional.of(
                    VendorTargets.Fixed
                            .of("https://qyapi.weixin.qq.com/cgi-bin/gettoken", Http.Method.GET, CLIENT_SECRET_QUERY)),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), managementTargets()),
            REALM_CAPABILITIES, List.of());

    /**
     * Creates the stateless WeChat manifest used by Vendor locator assembly.
     */
    public WeChatManifest() {
        // No initialization required.
    }

    /**
     * Returns the frozen WeCom Realm coverage description.
     *
     * @return immutable Realm description
     */
    static Realm.Description realmDescription() {
        return REALM_DESCRIPTION;
    }

    /**
     * Creates the ordered official WeCom management target map.
     *
     * @return immutable-by-construction management target declarations
     */
    private static Map<String, VendorTargets.Target> managementTargets() {
        final Map<String, VendorTargets.Target> targets = new LinkedHashMap<>();
        final VendorTargets.Target departmentUsers = VendorTargets.Fixed
                .of("https://qyapi.weixin.qq.com/cgi-bin/user/list", Http.Method.GET, Endpoint.Authentication.NONE);
        targets.put(Builder.REALM_USERS, departmentUsers);
        targets.put(
                Builder.REALM_USER,
                VendorTargets.Fixed.of(
                        "https://qyapi.weixin.qq.com/cgi-bin/user/get",
                        Http.Method.GET,
                        Endpoint.Authentication.NONE));
        targets.put(
                Builder.REALM_ORGANIZATIONS,
                VendorTargets.Fixed.of(
                        "https://qyapi.weixin.qq.com/cgi-bin/department/list",
                        Http.Method.GET,
                        Endpoint.Authentication.NONE));
        targets.put(Builder.REALM_ORGANIZATION_USERS, departmentUsers);
        targets.put(
                Builder.REALM_GROUPS,
                VendorTargets.Fixed.of(
                        "https://qyapi.weixin.qq.com/cgi-bin/tag/list",
                        Http.Method.GET,
                        Endpoint.Authentication.NONE));
        targets.put(
                Builder.REALM_GROUP_MEMBERS,
                VendorTargets.Fixed.of(
                        "https://qyapi.weixin.qq.com/cgi-bin/tag/get",
                        Http.Method.GET,
                        Endpoint.Authentication.NONE));
        return targets;
    }

    /**
     * Creates one endpoint set using the four historical WeChat slots.
     *
     * @param authorization authorization endpoint, or {@code null} for direct authentication
     * @param token         token or private credential endpoint
     * @param userInfo      private identity endpoint, or {@code null}
     * @param refresh       private refresh endpoint, or {@code null}
     * @return immutable endpoint set
     */
    private static VendorTargets targets(
            final VendorTargets.Fixed authorization,
            final VendorTargets.Fixed token,
            final VendorTargets.Fixed userInfo,
            final VendorTargets.Fixed refresh) {
        return new VendorTargets(Optional.ofNullable(authorization), Optional.ofNullable(token),
                Optional.ofNullable(userInfo), Optional.ofNullable(refresh), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Creates one immutable registered WeChat wire deviation.
     *
     * @param operation    affected operation
     * @param location     exact wire location
     * @param vendorName   exact WeChat field or representation name
     * @param standardName corresponding standard field, or {@code null}
     * @param mediaType    exact representation when applicable
     * @param method       exact HTTP method
     * @param enveloped    whether the result uses a platform envelope
     * @return immutable deviation declaration
     */
    private static VendorDeviation deviation(
            final String operation,
            final VendorDeviation.Location location,
            final String vendorName,
            final String standardName,
            final Optional<MediaType> mediaType,
            final Http.Method method,
            final boolean enveloped) {
        return new VendorDeviation(operation, location, vendorName, Optional.ofNullable(standardName), mediaType,
                method, enveloped);
    }

    /**
     * Returns the one-time WeChat client form for variant-scoped WeCom selectors.
     *
     * @param variant exact WeChat variant whose form is requested
     * @return immutable WeChat client configuration form
     */
    @Override
    public Scheme.Form form(final Vendor.Variant variant) {
        final VendorManifest.Variant selected = variant(variant);
        final List<Scheme.Form.Field> parameters;
        if (EE.equals(variant)) {
            parameters = List.of(
                    VendorManifest.Forms.field("loginType", "WeCom login type", Scheme.Form.Type.TEXT, false),
                    VendorManifest.Forms.field("agentId", "WeCom agent identifier", Scheme.Form.Type.TEXT, false),
                    VendorManifest.Forms.field("language", "WeCom language", Scheme.Form.Type.TEXT, false));
        } else if (EE_QRCODE.equals(variant)) {
            parameters = List
                    .of(VendorManifest.Forms.field("userType", "WeCom user type", Scheme.Form.Type.TEXT, true));
        } else if (EE_WEB.equals(variant)) {
            parameters = List
                    .of(VendorManifest.Forms.field("agentId", "WeCom agent identifier", Scheme.Form.Type.TEXT, true));
        } else {
            parameters = List.of();
        }
        final boolean scopes = OPEN.equals(variant) || MP.equals(variant) || EE_WEB.equals(variant);
        return VendorManifest.Forms.extended(selected, scopes, parameters);
    }

    /**
     * Returns the stable WeChat routing identifier.
     *
     * @return WeChat platform identifier
     */
    @Override
    public Vendor.Id vendor() {
        return ID;
    }

    /**
     * Returns non-sensitive WeChat presentation metadata.
     *
     * @return immutable WeChat management metadata
     */
    @Override
    public Scheme.Metadata metadata() {
        return new Scheme.Metadata("WeChat", "WeChat authentication and WeCom enterprise directory access", "wechat");
    }

    /**
     * Returns the additional enterprise member endpoints used after an EE identity callback.
     *
     * @return immutable enterprise member endpoint association
     */
    public WeChatTargets enterpriseTargets() {
        return EE_TARGETS;
    }

    /**
     * Returns all seven variants in stable management order.
     *
     * @return immutable ordered variant manifests
     */
    @Override
    public List<VendorManifest.Variant> variants() {
        return List.of(
                OPEN_VARIANT,
                MP_VARIANT,
                MINI_VARIANT,
                EE_VARIANT,
                EE_QRCODE_VARIANT,
                EE_WEB_VARIANT,
                EE_REALM_VARIANT);
    }

    /**
     * Resolves the unique selected WeChat variant.
     *
     * @param variant requested WeChat variant
     * @return exact immutable manifest
     * @throws ValidateException if the requested variant is unsupported
     */
    @Override
    public VendorManifest.Variant variant(final Vendor.Variant variant) {
        if (OPEN.equals(variant)) {
            return OPEN_VARIANT;
        }
        if (MP.equals(variant)) {
            return MP_VARIANT;
        }
        if (MINI.equals(variant)) {
            return MINI_VARIANT;
        }
        if (EE.equals(variant)) {
            return EE_VARIANT;
        }
        if (EE_QRCODE.equals(variant)) {
            return EE_QRCODE_VARIANT;
        }
        if (EE_WEB.equals(variant)) {
            return EE_WEB_VARIANT;
        }
        if (EE_ENTERPRISE.equals(variant)) {
            return EE_REALM_VARIANT;
        }
        throw new ValidateException("WeChat Vendor variant is not supported");
    }

}
