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
 * Module: {@code bus.spring}
 *
 * <p>
 * Provides shared integration APIs for Spring Framework and Spring Boot applications.
 *
 * <p>
 * Includes annotations, AOP, bean lookup, runtime context propagation, startup hooks, conditional configuration, JDBC
 * data source routing, web binding, configurers, converters, handlers, interceptors, argument resolvers, and wrappers.
 *
 * @author Kimi Liu
 */
module bus.spring {

    requires java.desktop;
    requires java.management;
    requires java.sql;

    requires bus.auth;
    requires bus.core;
    requires bus.cortex;
    requires bus.errors;
    requires bus.extra;
    requires bus.fabric;
    requires bus.logger;

    requires static jakarta.servlet;
    requires static lombok;
    requires static org.aspectj.weaver;
    requires static reactor.core;
    requires static spring.aop;
    requires static spring.beans;
    requires static spring.boot;
    requires static spring.boot.autoconfigure;
    requires static spring.context;
    requires static spring.core;
    requires static spring.jdbc;
    requires static spring.tx;
    requires static spring.web;
    requires static spring.webflux;
    requires static spring.webmvc;

    exports org.miaixz.bus.spring;
    exports org.miaixz.bus.spring.annotation;
    exports org.miaixz.bus.spring.aop;
    exports org.miaixz.bus.spring.bean;
    exports org.miaixz.bus.spring.boot;
    exports org.miaixz.bus.spring.boot.banner;
    exports org.miaixz.bus.spring.boot.condition;
    exports org.miaixz.bus.spring.boot.environment;
    exports org.miaixz.bus.spring.boot.listener;
    exports org.miaixz.bus.spring.boot.startup;
    exports org.miaixz.bus.spring.context;
    exports org.miaixz.bus.spring.context.resolver to bus.starter;
    exports org.miaixz.bus.spring.context.spi;
    exports org.miaixz.bus.spring.context.task;
    exports org.miaixz.bus.spring.context.web;
    exports org.miaixz.bus.spring.jdbc;
    exports org.miaixz.bus.spring.web.accessor;
    exports org.miaixz.bus.spring.web.advice;
    exports org.miaixz.bus.spring.web.binding;
    exports org.miaixz.bus.spring.web.configurer;
    exports org.miaixz.bus.spring.web.converter;
    exports org.miaixz.bus.spring.web.handler;
    exports org.miaixz.bus.spring.web.interceptor;
    exports org.miaixz.bus.spring.web.resolver;
    exports org.miaixz.bus.spring.web.routing;
    exports org.miaixz.bus.spring.web.wrapper;

    opens org.miaixz.bus.spring.boot to spring.boot, spring.core;
    opens org.miaixz.bus.spring.boot.environment to spring.boot, spring.core;
    opens org.miaixz.bus.spring.boot.listener to spring.boot, spring.core;
    opens org.miaixz.bus.spring.boot.startup to spring.boot;

    uses org.miaixz.bus.spring.boot.environment.EnvironmentContributor;

}
