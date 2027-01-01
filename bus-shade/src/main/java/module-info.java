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
 * Module: {@code bus.shade}
 *
 * <p>
 * Provides build-time packaging protection and database documentation generation.
 *
 * <p>
 * Includes archive and executable JAR protection, safety algorithms and providers, protected stream processing,
 * database metadata extraction, documentation engines, schema mappings, and database-specific dialects.
 *
 * @author Kimi Liu
 */
module bus.shade {

    requires java.desktop;
    requires java.sql;

    requires bus.core;
    requires bus.crypto;
    requires bus.errors;
    requires bus.logger;

    requires static freemarker;
    requires static lombok;
    requires static org.apache.commons.compress;
    requires static spring.boot.loader;

    exports org.miaixz.bus.shade.beans;
    exports org.miaixz.bus.shade.safety;
    exports org.miaixz.bus.shade.safety.algorithm;
    exports org.miaixz.bus.shade.safety.archive;
    exports org.miaixz.bus.shade.safety.boot;
    exports org.miaixz.bus.shade.safety.boot.jar;
    exports org.miaixz.bus.shade.safety.complex;
    exports org.miaixz.bus.shade.safety.provider;
    exports org.miaixz.bus.shade.safety.streams;
    exports org.miaixz.bus.shade.screw;
    exports org.miaixz.bus.shade.screw.dialect;
    exports org.miaixz.bus.shade.screw.dialect.cachedb;
    exports org.miaixz.bus.shade.screw.dialect.db2;
    exports org.miaixz.bus.shade.screw.dialect.h2;
    exports org.miaixz.bus.shade.screw.dialect.mariadb;
    exports org.miaixz.bus.shade.screw.dialect.mysql;
    exports org.miaixz.bus.shade.screw.dialect.oracle;
    exports org.miaixz.bus.shade.screw.dialect.postgresql;
    exports org.miaixz.bus.shade.screw.dialect.sqlserver;
    exports org.miaixz.bus.shade.screw.engine;
    exports org.miaixz.bus.shade.screw.execute;
    exports org.miaixz.bus.shade.screw.mapping;
    exports org.miaixz.bus.shade.screw.metadata;
    exports org.miaixz.bus.shade.screw.process;

}
