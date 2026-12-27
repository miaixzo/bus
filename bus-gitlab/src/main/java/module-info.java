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
 * Module: {@code bus.gitlab}
 *
 * <p>
 * Provides a Java client abstraction for GitLab services and resources.
 *
 * <p>
 * Includes service clients, request support, domain models, system hooks, web hooks, and APIs for repositories,
 * pipelines, issues, merge requests, users, groups, and project administration.
 *
 * @author Kimi Liu
 */
module bus.gitlab {

    requires java.logging;

    requires bus.core;
    requires bus.crypto;
    requires bus.errors;
    requires bus.logger;

    requires static com.fasterxml.jackson.annotation;
    requires static jakarta.annotation;
    requires static jakarta.servlet;
    requires static jakarta.ws.rs;
    requires static lombok;
    requires static org.glassfish.jersey.core.client;
    requires static org.glassfish.jersey.core.common;
    requires static org.glassfish.jersey.media.multipart;
    requires static tools.jackson.core;
    requires static tools.jackson.databind;

    exports org.miaixz.bus.gitlab;
    exports org.miaixz.bus.gitlab.hooks.system;
    exports org.miaixz.bus.gitlab.hooks.web;
    exports org.miaixz.bus.gitlab.models;
    exports org.miaixz.bus.gitlab.services;
    exports org.miaixz.bus.gitlab.support;

}
