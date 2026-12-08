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
package org.miaixz.bus.mapper.feature.keygen;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.stream.Collectors;

import org.apache.ibatis.annotations.InsertProvider;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.SelectKey;
import org.apache.ibatis.builder.annotation.ProviderContext;
import org.apache.ibatis.executor.keygen.Jdbc3KeyGenerator;
import org.apache.ibatis.executor.keygen.KeyGenerator;
import org.apache.ibatis.executor.keygen.NoKeyGenerator;
import org.apache.ibatis.executor.keygen.SelectKeyGenerator;
import org.apache.ibatis.mapping.*;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.scripting.LanguageDriver;
import org.apache.ibatis.session.Configuration;

import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.mapper.Caching;
import org.miaixz.bus.mapper.Registry;
import org.miaixz.bus.mapper.feature.identifier.IdentifierValidator;
import org.miaixz.bus.mapper.parsing.ColumnMeta;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Handles primary key strategies on entity classes, automatically configuring primary key generation logic.
 * <p>
 * If a method has primary key strategies configured via MyBatis annotations (e.g., {@code @Options} or
 * {@code @SelectKey}), a warning will be logged, and the entity class's primary key strategy configuration will be
 * skipped.
 * </p>
 *
 * @author Kimi Liu
 */
public class KeySqlRegistry implements Registry {

    /**
     * Physical return columns resolved from each generated mapper statement.
     */
    private static final Map<MappedStatement, String> JDBC_COLUMNS = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Constructs a new KeySqlRegistry instance.
     */
    public KeySqlRegistry() {
        // No initialization required.
    }

    /**
     * Records the physical primary key columns for a statement using JDBC-generated keys.
     *
     * @param statement original MyBatis statement
     * @param table     mapped entity metadata
     */
    public static void rememberColumns(MappedStatement statement, TableMeta table) {
        String[] properties = statement.getKeyProperties();
        if (statement.getSqlCommandType() != SqlCommandType.INSERT
                || !(statement.getKeyGenerator() instanceof Jdbc3KeyGenerator) || statement.getKeyColumns() != null
                || properties == null || properties.length == 0) {
            return;
        }
        List<String> columns = new ArrayList<>(properties.length);
        for (String key : properties) {
            String property = key.substring(key.lastIndexOf('.') + 1);
            ColumnMeta column = table.columns().stream().filter(candidate -> candidate.property().equals(property))
                    .findFirst().orElse(null);
            if (column == null) {
                return;
            }
            columns.add(IdentifierValidator.unquoteIdentifier(column.column()));
        }
        JDBC_COLUMNS.put(statement, String.join(",", columns));
    }

    /**
     * Copies a statement with the physical return columns required by the JDBC driver.
     *
     * @param statement statement with an implicit generated-key column list
     * @return equivalent statement requesting explicit generated-key columns
     */
    public static MappedStatement withNamedColumns(MappedStatement statement) {
        String columns = JDBC_COLUMNS.get(statement);
        if (columns == null) {
            return statement;
        }
        var builder = new MappedStatement.Builder(statement.getConfiguration(), statement.getId(),
                statement.getSqlSource(), statement.getSqlCommandType()).resource(statement.getResource())
                        .parameterMap(statement.getParameterMap()).resultMaps(statement.getResultMaps())
                        .fetchSize(statement.getFetchSize()).timeout(statement.getTimeout())
                        .statementType(statement.getStatementType()).resultSetType(statement.getResultSetType())
                        .cache(statement.getCache()).flushCacheRequired(statement.isFlushCacheRequired())
                        .useCache(statement.isUseCache()).resultOrdered(statement.isResultOrdered())
                        .keyGenerator(statement.getKeyGenerator())
                        .keyProperty(String.join(",", statement.getKeyProperties())).keyColumn(columns)
                        .databaseId(statement.getDatabaseId()).lang(statement.getLang());
        if (statement.getResultSets() != null) {
            builder.resultSets(String.join(",", statement.getResultSets()));
        }
        try {
            builder.paramNameResolver(statement.getParamNameResolver());
        } catch (NoSuchMethodError ignored) {
            // MyBatis 3.5 does not store a parameter-name resolver on the statement.
        }
        return builder.build();
    }

    /**
     * Customizes the primary key strategy, checking and applying primary key generation logic on entity classes.
     *
     * @param entity  The entity table information.
     * @param ms      The {@link MappedStatement} object.
     * @param context The provider context, containing method and interface information.
     * @throws RuntimeException if multiple fields are configured with a primary key strategy.
     */
    @Override
    public void customize(TableMeta entity, MappedStatement ms, ProviderContext context) {
        Method mapperMethod = context.getMapperMethod();
        if (mapperMethod.isAnnotationPresent(InsertProvider.class)) {
            List<ColumnMeta> ids = entity.idColumns().stream().filter(ColumnMeta::hasPrimaryKeyStrategy)
                    .collect(Collectors.toList());
            if (ids.size() > 1) {
                throw new RuntimeException("Only one field can be configured with a primary key strategy");
            }
            if (ids.isEmpty()) {
                return;
            }
            if (mapperMethod.isAnnotationPresent(Options.class)) {
                Options options = mapperMethod.getAnnotation(Options.class);
                if (options.useGeneratedKeys()) {
                    Logger.warn(
                            false,
                            "Mapper",
                            "Interface {} method {} uses @Options(useGeneratedKeys = true), ignoring entity primary key strategy",
                            context.getMapperType().getName(),
                            mapperMethod.getName());
                    return;
                }
            }
            if (mapperMethod.isAnnotationPresent(SelectKey.class)) {
                Logger.warn(
                        false,
                        "Mapper",
                        "Interface {} method {} uses @SelectKey, ignoring entity primary key strategy",
                        context.getMapperType().getName(),
                        mapperMethod.getName());
                return;
            }
            ColumnMeta id = ids.get(0);
            if (id.useGeneratedKeys()) {
                MetaObject metaObject = ms.getConfiguration().newMetaObject(ms);
                metaObject.setValue("keyGenerator", Jdbc3KeyGenerator.INSTANCE);
                metaObject.setValue("keyProperties", new String[] { id.property() });
            } else if (id.afterSql() != null && !id.afterSql().isEmpty()) {
                KeyGenerator keyGenerator = handleSelectKeyGenerator(ms, id, id.afterSql(), false);
                MetaObject metaObject = ms.getConfiguration().newMetaObject(ms);
                metaObject.setValue("keyGenerator", keyGenerator);
                metaObject.setValue("keyProperties", new String[] { id.property() });
            } else if (id.genId() != null && id.genId() != GenId.NULL.class) {
                Class<? extends GenId> genIdClass = id.genId();
                boolean executeBefore = id.genIdExecuteBefore();
                GenId<?> genId;
                try {
                    genId = genIdClass.getConstructor(new Class[] {}).newInstance();
                } catch (Exception e) {
                    Logger.warn(
                            false,
                            "Mapper",
                            e,
                            "Mapper operation failed: provider={}, exception={}",
                            "KeySqlRegistry",
                            e.getClass().getSimpleName());
                    throw new RuntimeException(e);
                }
                KeyGenerator keyGenerator = new GenIdKeyGenerator(genId, entity, id, ms.getConfiguration(),
                        executeBefore);
                MetaObject metaObject = ms.getConfiguration().newMetaObject(ms);
                metaObject.setValue("keyGenerator", keyGenerator);
                metaObject.setValue("keyProperties", new String[] { id.property() });
            }
        }
    }

    /**
     * Generates a {@link SelectKeyGenerator} that executes SQL to obtain the primary key value.
     *
     * @param ms            The {@link MappedStatement} object.
     * @param column        The primary key column.
     * @param sql           The SQL for primary key generation.
     * @param executeBefore Whether to execute before insertion.
     * @return The configured {@link SelectKeyGenerator}.
     */
    private KeyGenerator handleSelectKeyGenerator(
            MappedStatement ms,
            ColumnMeta column,
            String sql,
            boolean executeBefore) {
        String id = ms.getId() + SelectKeyGenerator.SELECT_KEY_SUFFIX;
        Configuration configuration = ms.getConfiguration();
        LanguageDriver languageDriver = configuration.getLanguageDriver(Caching.class);
        SqlSource sqlSource = languageDriver.createSqlSource(configuration, sql, ms.getParameterMap().getType());

        MappedStatement.Builder statementBuilder = new MappedStatement.Builder(configuration, id, sqlSource,
                SqlCommandType.SELECT).resource(ms.getResource()).fetchSize(null).timeout(null)
                        .statementType(StatementType.PREPARED).keyGenerator(NoKeyGenerator.INSTANCE)
                        .keyProperty(column.property()).keyColumn(column.column()).databaseId(null).lang(languageDriver)
                        .resultOrdered(false).resultSets(null)
                        .resultMaps(getStatementResultMaps(ms, column.javaType(), id)).resultSetType(null)
                        .flushCacheRequired(false).useCache(false).cache(null);
        ParameterMap statementParameterMap = getStatementParameterMap(ms, ms.getParameterMap().getType(), id);
        if (statementParameterMap != null) {
            statementBuilder.parameterMap(statementParameterMap);
        }

        MappedStatement statement = statementBuilder.build();
        configuration.addMappedStatement(statement);

        SelectKeyGenerator keyGenerator = new SelectKeyGenerator(statement, executeBefore);
        configuration.addKeyGenerator(id, keyGenerator);
        return keyGenerator;
    }

    /**
     * Creates a parameter mapping configuration.
     *
     * @param ms                 The {@link MappedStatement} object.
     * @param parameterTypeClass The parameter type.
     * @param statementId        The statement ID.
     * @return The parameter map object.
     */
    private ParameterMap getStatementParameterMap(MappedStatement ms, Class<?> parameterTypeClass, String statementId) {
        List<ParameterMapping> parameterMappings = new ArrayList<>();
        ParameterMap parameterMap = new ParameterMap.Builder(ms.getConfiguration(), statementId + "-Inline",
                parameterTypeClass, parameterMappings).build();
        return parameterMap;
    }

    /**
     * Creates a result mapping configuration.
     *
     * @param ms          The {@link MappedStatement} object.
     * @param resultType  The result type.
     * @param statementId The statement ID.
     * @return The list of result maps.
     */
    private List<ResultMap> getStatementResultMaps(MappedStatement ms, Class<?> resultType, String statementId) {
        List<ResultMap> resultMaps = new ArrayList<>();
        ResultMap inlineResultMap = new ResultMap.Builder(ms.getConfiguration(), statementId + "-Inline", resultType,
                new ArrayList<>(), null).build();
        resultMaps.add(inlineResultMap);
        return resultMaps;
    }

}
