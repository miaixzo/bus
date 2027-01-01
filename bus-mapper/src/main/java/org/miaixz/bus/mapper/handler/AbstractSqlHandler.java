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
package org.miaixz.bus.mapper.handler;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Plugin;
import org.apache.ibatis.reflection.DefaultReflectorFactory;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;

import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.FieldKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.logger.Logger;

/**
 * An abstract base class for SQL interception and handling in MyBatis.
 *
 * @author Kimi Liu
 */
public abstract class AbstractSqlHandler {

    /**
     * Reports a failed SQL rewrite without changing the existing boolean fallback.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("bus-mapper", "statement");

    /**
     * The property path for the `boundSql` field within a delegate proxy object.
     */
    public static final String DELEGATE_BOUNDSQL = "delegate.boundSql";

    /**
     * The property path for the `boundSql.sql` field within a delegate proxy object.
     */
    public static final String DELEGATE_BOUNDSQL_SQL = "delegate.boundSql.sql";

    /**
     * The property path for the `mappedStatement` field within a delegate proxy object.
     */
    public static final String DELEGATE_MAPPEDSTATEMENT = "delegate.mappedStatement";

    /**
     * The property key for the `mappedStatement` field.
     */
    public static final String MAPPEDSTATEMENT = "mappedStatement";

    /**
     * The default reflector factory used by MyBatis for reflection.
     */
    public static final DefaultReflectorFactory DEFAULT_REFLECTOR_FACTORY = new DefaultReflectorFactory();

    /**
     * A cache for the results of SQL parser annotation checks, keyed by the MappedStatement ID or class name.
     */
    private static final Map<String, Boolean> SQL_PARSER_CACHE = new ConcurrentHashMap<>();

    /**
     * Read-only provider for the effective JDBC data source key.
     */
    private SupplierX<String> datasourceKeyProvider;

    /**
     * Initializes common SQL interception state for a concrete handler.
     */
    public AbstractSqlHandler() {
        // No initialization required.
    }

    /**
     * Gets the metadata information for an object.
     *
     * @param object The target object.
     * @return The {@link MetaObject} for the object.
     */
    public static MetaObject getMetaObject(Object object) {
        return MetaObject.forObject(
                object,
                SystemMetaObject.DEFAULT_OBJECT_FACTORY,
                SystemMetaObject.DEFAULT_OBJECT_WRAPPER_FACTORY,
                DEFAULT_REFLECTOR_FACTORY);
    }

    /**
     * Creates a new {@link MapperBoundSql} instance.
     *
     * @param boundSql The bound SQL object.
     * @return A new {@link MapperBoundSql} instance.
     */
    public static MapperBoundSql mapperBoundSql(BoundSql boundSql) {
        return new MapperBoundSql(boundSql);
    }

    /**
     * Creates a new {@link MapperStatementHandler} instance.
     *
     * @param statementHandler The statement handler.
     * @return A new {@link MapperStatementHandler} instance.
     */
    public static MapperStatementHandler mapperStatementHandler(StatementHandler statementHandler) {
        statementHandler = realTarget(statementHandler);
        MetaObject object = getMetaObject(statementHandler);
        return new MapperStatementHandler(getMetaObject(object.getValue("delegate")));
    }

    /**
     * Sets additional parameters for a {@link BoundSql} object.
     *
     * @param boundSql             The bound SQL object.
     * @param additionalParameters A map of additional parameters.
     */
    public static void setAdditionalParameter(BoundSql boundSql, Map<String, Object> additionalParameters) {
        additionalParameters.forEach(boundSql::setAdditionalParameter);
    }

    /**
     * Installs the data source key provider owned by the data-access integration.
     * <p>
     * The handler invokes this provider when resolving database-specific Mapper settings. It does not retain a data
     * source or participate in routing.
     *
     * @param provider effective data source key provider
     */
    public void setDatasourceKeyProvider(SupplierX<String> provider) {
        this.datasourceKeyProvider = provider;
    }

    /**
     * Returns the effective JDBC data source key for configuration lookup.
     *
     * @return effective data source key, or {@code default} when the provider supplies no key
     */
    protected String getDatasourceKey() {
        String key = datasourceKeyProvider == null ? null : datasourceKeyProvider.get();
        return StringKit.isEmpty(key) ? Normal.DEFAULT : key;
    }

    /**
     * Gets the {@link MappedStatement} from the specified {@link MetaObject}.
     *
     * @param metaObject The meta-object containing the mapped statement.
     * @return The {@link MappedStatement} object.
     */
    protected static MappedStatement getMappedStatement(MetaObject metaObject) {
        return (MappedStatement) metaObject.getValue(DELEGATE_MAPPEDSTATEMENT);
    }

    /**
     * Gets the {@link MappedStatement} from a property path within the specified {@link MetaObject}.
     *
     * @param metaObject The meta-object containing the mapped statement.
     * @param property   The property path.
     * @return The {@link MappedStatement} object.
     */
    protected static MappedStatement getMappedStatement(MetaObject metaObject, String property) {
        return (MappedStatement) metaObject.getValue(property);
    }

    /**
     * Checks if a `SqlParser` annotation is present for the given {@link MetaObject}.
     *
     * @param metaObject The meta-object containing the mapped statement.
     * @return {@code true} if a `SqlParser` annotation is present, {@code false} otherwise.
     */
    protected static boolean getSqlParserInfo(MetaObject metaObject) {
        String id = getMappedStatement(metaObject).getId();
        Boolean value = SQL_PARSER_CACHE.get(id);
        if (null != value) {
            return value;
        }
        String mapperName = id.substring(0, id.lastIndexOf(Symbol.DOT));
        return SQL_PARSER_CACHE.getOrDefault(mapperName, false);
    }

    /**
     * Reads the request-scoped SQL rewrite for a mapped statement.
     *
     * @param ms the mapped statement
     * @return the rewritten SQL, or {@code null} when no rewrite exists
     */
    protected String getSqlRewrite(MappedStatement ms) {
        return SqlRewriteContext.get(ms.getId());
    }

    /**
     * Stores the request-scoped SQL rewrite for a mapped statement.
     *
     * @param ms  the mapped statement
     * @param sql the rewritten SQL
     */
    protected void putSqlRewrite(MappedStatement ms, String sql) {
        SqlRewriteContext.put(ms.getId(), sql);
    }

    /**
     * Stores write SQL together with the parameter adjustment for the actual statement.
     *
     * @param ms       mapped statement
     * @param sql      rewritten SQL
     * @param bindings parameter adjustment to run before statement reuse or preparation
     */
    protected void putSqlRewrite(MappedStatement ms, String sql, Consumer<BoundSql> bindings) {
        SqlRewriteContext.put(ms.getId(), sql, bindings);
    }

    /**
     * Gets the real target object by unwrapping multiple layers of proxies.
     *
     * @param <T>    The type of the target object.
     * @param target The proxy object.
     * @return The real target object.
     */
    protected static <T> T realTarget(Object target) {
        if (Proxy.isProxyClass(target.getClass())) {
            Plugin plugin = (Plugin) Proxy.getInvocationHandler(target);
            MetaObject metaObject = getMetaObject(plugin);
            return realTarget(metaObject.getValue("target"));
        }
        return (T) target;
    }

    /**
     * Modifies the SQL in a {@link BoundSql} object using reflection.
     *
     * <p>
     * This method uses reflection to directly modify the {@code sql} field in the BoundSql object, which is a private
     * field. This is useful for interceptors that need to modify SQL at runtime.
     * </p>
     *
     * @param boundSql  The BoundSql object to modify.
     * @param actualSql The actual SQL string to set.
     * @return {@code true} if the modification was successful, {@code false} otherwise.
     */
    protected static boolean setBoundSql(BoundSql boundSql, String actualSql) {
        try {
            FieldKit.setFieldValue(boundSql, "sql", actualSql);
            return true;
        } catch (Exception e) {
            FAILURES.failed(Errors.Type.EXECUTION_FAILURE, e);
            Logger.warn(
                    false,
                    "Mapper",
                    e,
                    "Mapper operation failed: provider={}, exception={}",
                    "AbstractSqlHandler",
                    e.getClass().getSimpleName());
            return false;
        }
    }

}
