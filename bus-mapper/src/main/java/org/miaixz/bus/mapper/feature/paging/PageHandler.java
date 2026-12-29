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
package org.miaixz.bus.mapper.feature.paging;

import java.io.Serial;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.UnaryOperator;

import org.apache.ibatis.cache.CacheKey;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.*;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;

import org.miaixz.bus.core.basic.normal.Errors;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.MapperException;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.errors.ComponentFailure;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.mapper.Args;
import org.miaixz.bus.mapper.Order;
import org.miaixz.bus.mapper.dialect.Dialect;
import org.miaixz.bus.mapper.dialect.DialectRegistry;
import org.miaixz.bus.mapper.dialect.SqlServer;
import org.miaixz.bus.mapper.dialect.SqlServer2012;
import org.miaixz.bus.mapper.feature.identifier.IdentifierValidator;
import org.miaixz.bus.mapper.handler.AbstractSqlHandler;
import org.miaixz.bus.mapper.handler.MapperHandler;
import org.miaixz.bus.mapper.parsing.SqlScanner;

/**
 * Pagination interceptor handler for automatic pagination support.
 *
 * <p>
 * This handler intercepts query executions and automatically applies pagination based on the thread-local pagination
 * information set by {@link PageContext}. It supports multiple database dialects and automatically generates count
 * queries. It also integrates with the {@link PageBuilder} to handle sorting.
 * </p>
 *
 * <p>
 * Usage:
 * </p>
 *
 * <pre>{@code
 *
 * // Configure the interceptor
 * MybatisInterceptor interceptor = new MybatisInterceptor();
 * interceptor.addHandler(new PageHandler());
 *
 * // Use with PageContext and Sort
 * Sort sort = Sort.by("name").ascending().and("age").descending();
 * PageContext.of(1, 10, true, sort);
 * List<User> users = userMapper.selectAll();
 * // users is now a Page<User> with pagination info
 * }</pre>
 *
 * @param <T> the generic type parameter
 * @author Kimi Liu
 */
public class PageHandler<T> extends AbstractSqlHandler implements MapperHandler<T> {

    /**
     * Reports SQL and pagination failures while preserving MyBatis exception and fallback contracts.
     */
    private static final ComponentFailure FAILURES = new ComponentFailure("bus-mapper", "pagination");

    @Serial
    private static final long serialVersionUID = 2551599500001L;

    /**
     * Cache for database dialect detection (JDBC URL -> Dialect)
     */
    private final ConcurrentMap<String, Dialect> dialectCache = new ConcurrentHashMap<>();

    /**
     * Cache for internally generated count mapped statements.
     */
    private final ConcurrentMap<CountStatementKey, MappedStatement> countMappedStatementCache = new ConcurrentHashMap<>();

    /**
     * Optional physical identifier validator used before pagination SQL assembly.
     */
    private final IdentifierValidator identifierValidator;

    /**
     * Pagination builder for sorting and SQL generation
     */
    private final PageBuilder paginationBuilder;

    /**
     * Custom parameter name mappings (e.g., "count=countSql")
     */
    private final Map<String, String> paramsMap = new HashMap<>();

    /**
     * Thread-local flag used to skip secondary statement handling for internally generated pagination queries.
     */
    private final ThreadLocal<Boolean> internalPaginationQuery = ThreadLocal.withInitial(() -> false);

    /**
     * Whether to enable pagination reasonableness. If enabled, page numbers will be adjusted to be within valid ranges.
     */
    private boolean reasonable = false;

    /**
     * Whether to support passing pagination parameters through method arguments.
     */
    private boolean supportMethodsArguments = false;

    /**
     * Flattened pagination configuration containing global and database-specific entries.
     */
    private Properties properties;

    /**
     * Initializes pagination handling with the default SQL pagination builder and default-enabled identifier validator.
     */
    public PageHandler() {
        this(IdentifierValidator.createDefault());
    }

    /**
     * Initializes pagination handling with an explicitly resolved identifier validator.
     *
     * @param identifierValidator identifier validator, or {@code null} when explicitly disabled
     */
    public PageHandler(IdentifierValidator identifierValidator) {
        this.identifierValidator = identifierValidator;
        this.paginationBuilder = new PageBuilder();
    }

    /**
     * Applies pagination sorting while MyBatis exposes the bound SQL.
     *
     * @param statementHandler the MyBatis statement handler
     */
    @Override
    public void getBoundSql(StatementHandler statementHandler) {
        if (!settings().enabled()) {
            return;
        }
        // Check if pagination is enabled for this thread
        Pageable pageable = PageContext.getLocalPage();
        if (pageable == null || pageable.isUnpaged()) {
            Logger.trace(true, "Mapper", "Pagination getBoundSql skipped: reason=pageMissing");
            return;
        }
        if (isInternalPaginationQuery()) {
            Logger.trace(true, "Mapper", "Pagination getBoundSql skipped: reason=internalQuery");
            return;
        }

        // Get BoundSql
        var statement = mapperStatementHandler(statementHandler);
        BoundSql boundSql = statement.boundSql();
        if (boundSql == null) {
            Logger.trace(true, "Mapper", "Pagination getBoundSql skipped: reason=boundSqlMissing");
            return;
        }

        // Get MappedStatement
        MappedStatement ms = statement.mappedStatement();
        if (ms == null) {
            Logger.trace(true, "Mapper", "Pagination getBoundSql skipped: reason=mappedStatementMissing");
            return;
        }
        if (isCountMappedStatement(ms)) {
            Logger.trace(true, "Mapper", "Pagination getBoundSql skipped: method={}, reason=countQuery", ms.getId());
            return;
        }

        Logger.trace(true, "Mapper", "Pagination getBoundSql observed without SQL mutation: method={}", ms.getId());
    }

    /**
     * Returns the execution order for the pagination handler in the mapper interceptor chain.
     *
     * @return the handler order value
     */
    @Override
    public int getOrder() {
        return MIN_VALUE + 6;
    }

    /**
     * Applies pagination sorting before the JDBC statement is prepared.
     *
     * @param statementHandler the MyBatis statement handler
     */
    @Override
    public void prepare(StatementHandler statementHandler) {
        if (!settings().enabled()) {
            return;
        }
        // Apply pagination SQL modifications
        Pageable pageable = PageContext.getLocalPage();
        if (pageable == null || pageable.isUnpaged()) {
            Logger.trace(true, "Mapper", "Pagination prepare skipped: reason=pageMissing");
            return;
        }
        if (isInternalPaginationQuery()) {
            Logger.trace(true, "Mapper", "Pagination prepare skipped: reason=internalQuery");
            return;
        }

        var statement = mapperStatementHandler(statementHandler);
        MappedStatement ms = statement.mappedStatement();
        if (ms != null && isCountMappedStatement(ms)) {
            Logger.trace(true, "Mapper", "Pagination prepare skipped: method={}, reason=countQuery", ms.getId());
            return;
        }

        Logger.trace(
                true,
                "Mapper",
                "Pagination prepare observed without SQL mutation: method={}, pageNo={}, pageSize={}",
                ms != null ? ms.getId() : "unknown",
                pageable.getPageNo(),
                pageable.getPageSize());
    }

    /**
     * Executes a paginated query when a page request is active and writes the page result into the result holder.
     *
     * @param result          the mutable result holder used by the interceptor chain
     * @param executor        the MyBatis executor
     * @param mappedStatement the mapped statement being processed
     * @param parameter       the statement parameter object
     * @param rowBounds       the MyBatis row bounds
     * @param resultHandler   the MyBatis result handler
     * @param boundSql        the bound SQL being processed
     */
    @Override
    public void query(
            Object result,
            Executor executor,
            MappedStatement mappedStatement,
            Object parameter,
            RowBounds rowBounds,
            ResultHandler resultHandler,
            BoundSql boundSql) {
        PageSettings currentSettings = settings();
        if (!currentSettings.enabled()) {
            return;
        }
        // Check if pagination is enabled for this thread
        Pageable pageable = PageContext.getLocalPage();

        // If no thread-local pagination, check supportMethodsArguments
        if (pageable == null || pageable.isUnpaged()) {
            if (currentSettings.supportMethodsArguments() && parameter != null) {
                try {
                    pageable = extractPageableFromParameter(parameter);
                    if (pageable != null) {
                        PageContext.setLocalPage(pageable);
                        Logger.trace(
                                false,
                                "Mapper",
                                "Pagination extracted from method arguments: method={}, pageNo={}, pageSize={}",
                                mappedStatement.getId(),
                                pageable.getPageNo(),
                                pageable.getPageSize());
                    }
                } catch (Exception e) {
                    Logger.debug(
                            true,
                            "Mapper",
                            "Pagination argument extraction failed: method={}, exception={}",
                            mappedStatement.getId(),
                            e.getMessage());
                }
            }

            if (pageable == null || pageable.isUnpaged()) {
                Logger.trace(
                        true,
                        "Mapper",
                        "Pagination query skipped: method={}, reason=pageMissing",
                        mappedStatement.getId());
                // No pagination, let the query proceed normally
                return;
            }
        }

        Logger.debug(
                false,
                "Mapper",
                "Pagination query started: method={}, pageNo={}, pageSize={}, countEnabled={}",
                mappedStatement.getId(),
                pageable.getPageNo(),
                pageable.getPageSize(),
                PageContext.getLocalCount());

        Dialect dialect = null;
        try {
            Connection connection = executor.getTransaction().getConnection();
            // Get database dialect and validate sorting before any internal count or pagination query is executed.
            dialect = getDialect(connection);
            validateSorting(connection, pageable);
            Logger.trace(
                    false,
                    "Mapper",
                    "Pagination dialect resolved: method={}, dialect={}",
                    mappedStatement.getId(),
                    dialect.getClass().getSimpleName());

            // Execute count query if needed
            long total = 0;
            boolean performCount = PageContext.getLocalCount();
            if (performCount) {
                Logger.trace(true, "Mapper", "Pagination count query started: method={}", mappedStatement.getId());
                total = executeCountQuery(executor, mappedStatement, parameter, boundSql, pageable, dialect);
                Logger.debug(
                        false,
                        "Mapper",
                        "Pagination count query completed: method={}, total={}",
                        mappedStatement.getId(),
                        total);
                if (total == 0) {
                    Logger.debug(
                            false,
                            "Mapper",
                            "Pagination completed with empty result: method={}",
                            mappedStatement.getId());
                    // No results, return empty page
                    if (result instanceof Object[]) {
                        ((Object[]) result)[0] = Page.builder().result(Collections.emptyList()).pageable(pageable)
                                .total(0).build();
                    }
                    return;
                }
            }

            // Apply reasonable logic if enabled
            if (currentSettings.reasonable() && performCount && total > 0) {
                Logger.trace(
                        false,
                        "Mapper",
                        "Pagination reasonable adjustment evaluated: method={}, total={}",
                        mappedStatement.getId(),
                        total);
                pageable = applyReasonable(pageable, total);
            }

            // Execute pagination query
            Logger.trace(
                    true,
                    "Mapper",
                    "Pagination data query started: method={}, pageNo={}, pageSize={}",
                    mappedStatement.getId(),
                    pageable.getPageNo(),
                    pageable.getPageSize());
            List<Object> data = executePaginationQuery(
                    executor,
                    mappedStatement,
                    parameter,
                    resultHandler,
                    boundSql,
                    pageable,
                    dialect);

            // Wrap result in Page
            Page<Object> page = Page.builder().result(data).pageable(pageable).total(total).build();
            Logger.debug(
                    false,
                    "Mapper",
                    "Pagination completed: method={}, returnedRows={}, total={}",
                    mappedStatement.getId(),
                    data.size(),
                    total);

            // Set result
            if (result instanceof Object[]) {
                ((Object[]) result)[0] = page;
            }

        } catch (Exception e) {
            FAILURES.failed(Errors.Type.EXECUTION_FAILURE, e);
            Logger.error(
                    false,
                    "Mapper",
                    e,
                    "Pagination query failed: method={}, pageNo={}, pageSize={}, dialect={}, exception={}",
                    mappedStatement.getId(),
                    pageable.getPageNo(),
                    pageable.getPageSize(),
                    dialect == null ? "unresolved" : dialect.getClass().getSimpleName(),
                    e.getClass().getSimpleName());
            throw new MapperException("Failed to execute pagination query: " + e.getMessage(), e);
        }
    }

    /**
     * Sets the pagination-related configuration properties. This method is typically called during plugin
     * initialization to configure default behaviors.
     *
     * @param properties the configuration properties
     * @return true if properties were successfully set, false if properties is null
     */
    @Override
    public boolean setProperties(Properties properties) {
        if (properties == null) {
            return false;
        }

        this.properties = properties;
        String reasonableStr = find(Args.PAGE_REASONABLE, properties.getProperty(Args.PAGE_REASONABLE));
        if (StringKit.isNotEmpty(reasonableStr)) {
            this.reasonable = Boolean.parseBoolean(reasonableStr);
        }

        String supportMethodsArgumentsStr = find(
                Args.PAGE_SUPPORT_METHOD_ARGUMENTS,
                properties.getProperty(Args.PAGE_SUPPORT_METHOD_ARGUMENTS));
        if (StringKit.isNotEmpty(supportMethodsArgumentsStr)) {
            this.supportMethodsArguments = Boolean.parseBoolean(supportMethodsArgumentsStr);
        }

        String params = find(Args.PAGE_PARAMS, properties.getProperty(Args.PAGE_PARAMS));
        paramsMap.clear();
        if (StringKit.isNotEmpty(params)) {
            parseParams(params);
        }
        Logger.info(
                false,
                "Mapper",
                "Pagination handler configured: reasonable={}, supportMethodsArguments={}, paramsMapped={}",
                reasonable,
                supportMethodsArguments,
                paramsMap.size());
        return true;
    }

    /**
     * Applies reasonable logic to adjust page number if out of bounds.
     *
     * @param pageable      the original pageable
     * @param totalElements the total number of elements
     * @return the adjusted pageable
     */
    private Pageable applyReasonable(Pageable pageable, long totalElements) {
        int pageNo = pageable.getPageNo();
        int pageSize = pageable.getPageSize();
        int totalPages = (int) Math.ceil((double) totalElements / pageSize);

        // If page number is less than 1, set to 1 (first page)
        if (pageNo < 1) {
            return Pageable.of(1, pageSize, pageable.getSort());
        }

        // If page number is greater than total pages, set to last page
        if (totalPages > 0 && pageNo > totalPages) {
            return Pageable.of(totalPages, pageSize, pageable.getSort());
        }

        return pageable;
    }

    /**
     * Builds a count mapped statement on cache miss.
     *
     * @param ms          the original mapped statement
     * @param statementId the count statement ID
     * @return the count mapped statement
     */
    private MappedStatement buildCountMappedStatement(MappedStatement ms, String statementId) {
        MappedStatement.Builder builder = new MappedStatement.Builder(ms.getConfiguration(), statementId,
                new CountSqlSource(ms), ms.getSqlCommandType());

        builder.resource(ms.getResource());
        builder.fetchSize(ms.getFetchSize());
        builder.statementType(ms.getStatementType());
        builder.keyGenerator(ms.getKeyGenerator());

        String[] keyProperties = ms.getKeyProperties();
        if (keyProperties != null) {
            builder.keyProperty(String.join(Symbol.COMMA, keyProperties));
        }

        builder.timeout(ms.getTimeout());
        builder.parameterMap(ms.getParameterMap());

        // Use Long result map for count
        List<ResultMap> resultMaps = new ArrayList<>();
        ResultMap resultMap = new ResultMap.Builder(ms.getConfiguration(), ms.getId(), Long.class,
                Collections.emptyList()).build();
        resultMaps.add(resultMap);
        builder.resultMaps(resultMaps);

        builder.resultSetType(ms.getResultSetType());
        builder.cache(ms.getCache());
        builder.flushCacheRequired(ms.isFlushCacheRequired());
        builder.useCache(ms.isUseCache());

        return builder.build();
    }

    /**
     * Builds a MappedStatement for count queries.
     *
     * @param ms               the original mapped statement
     * @param countStatementId the count statement ID
     * @return the count mapped statement
     */
    private MappedStatement countMappedStatement(MappedStatement ms, String countStatementId) {
        CountStatementKey key = new CountStatementKey(ms.getConfiguration(), ms.getId(), countStatementId,
                Long.class.getName());
        return countMappedStatementCache
                .computeIfAbsent(key, ignored -> buildCountMappedStatement(ms, countStatementId));
    }

    /**
     * Executes a count query to get the total number of elements.
     *
     * @param executor  MyBatis executor used to run the generated count statement
     * @param ms        the mapped statement
     * @param parameter mapper method parameters copied to the count statement
     * @param boundSql  the bound SQL
     * @param pageable  effective ordering used for tie-sensitive limits
     * @param dialect   the database dialect
     * @return the total number of elements
     * @throws Exception if the count query fails
     */
    private long executeCountQuery(
            Executor executor,
            MappedStatement ms,
            Object parameter,
            BoundSql boundSql,
            Pageable pageable,
            Dialect dialect) throws Exception {
        // Create count statement ID based on params mapping
        String countStatementId = ms.getId() + "_COUNT";
        Map<String, String> currentParams = settings().params();
        if (currentParams.containsKey("count")) {
            countStatementId = ms.getId() + Symbol.UNDERLINE + currentParams.get("count");
        }

        // Create count statement
        MappedStatement countMs = countMappedStatement(ms, countStatementId);
        BoundSql countBoundSql = pageSql(ms, boundSql, parameter, pageable, dialect, true);

        // Execute count query
        CacheKey cacheKey = executor.createCacheKey(countMs, parameter, RowBounds.DEFAULT, countBoundSql);
        List<Object> countResult;
        internalPaginationQuery.set(true);
        try {
            countResult = executor.query(countMs, parameter, RowBounds.DEFAULT, null, cacheKey, countBoundSql);
        } finally {
            internalPaginationQuery.remove();
        }

        if (countResult != null && !countResult.isEmpty()) {
            Object count = countResult.get(0);
            if (count instanceof Number) {
                return ((Number) count).longValue();
            }
        }

        return 0;
    }

    /**
     * Executes a pagination query.
     *
     * @param executor      MyBatis executor used to run the generated pagination statement
     * @param ms            the mapped statement
     * @param parameter     mapper method parameters copied to the pagination statement
     * @param resultHandler the result handler
     * @param boundSql      the bound SQL
     * @param pageable      requested page bounds and sorting
     * @param dialect       the database dialect
     * @return the paginated results
     * @throws Exception if the pagination query fails
     */
    private List<Object> executePaginationQuery(
            Executor executor,
            MappedStatement ms,
            Object parameter,
            ResultHandler resultHandler,
            BoundSql boundSql,
            Pageable pageable,
            Dialect dialect) throws Exception {
        BoundSql paginatedBoundSql = pageSql(ms, boundSql, parameter, pageable, dialect, false);

        // Execute pagination query
        CacheKey cacheKey = executor.createCacheKey(ms, parameter, RowBounds.DEFAULT, paginatedBoundSql);
        List<Object> result;
        internalPaginationQuery.set(true);
        try {
            putSqlRewrite(ms, paginatedBoundSql.getSql());
            result = executor.query(ms, parameter, RowBounds.DEFAULT, resultHandler, cacheKey, paginatedBoundSql);
        } finally {
            internalPaginationQuery.remove();
        }

        return result != null ? result : Collections.emptyList();
    }

    /**
     * Extracts pagination parameters from the method parameter object when supportMethodsArguments is enabled.
     *
     * @param parameter the method parameter object
     * @return a Pageable object with extracted parameters, or null if no pagination parameters are found
     */
    private Pageable extractPageableFromParameter(Object parameter) {
        if (parameter == null) {
            return null;
        }

        // Use reflection to extract pagination parameters from the parameter object
        MetaObject metaObject = SystemMetaObject.forObject(parameter);

        // Default parameter names - can be configured via paramsMap
        Map<String, String> currentParams = settings().params();
        String pageNoParam = currentParams.getOrDefault("pageNo", "pageNo");
        String pageSizeParam = currentParams.getOrDefault("pageSize", "pageSize");
        String countParam = currentParams.getOrDefault("count", "count");
        String orderByParam = currentParams.getOrDefault("orderBy", "orderBy");

        // Extract page number and page size
        Object pageNoValue = getParamValue(metaObject, pageNoParam);
        Object pageSizeValue = getParamValue(metaObject, pageSizeParam);

        if (pageNoValue == null || pageSizeValue == null) {
            // Try alternative parameter names
            pageNoValue = getParamValue(metaObject, "pageNum");
            pageSizeValue = getParamValue(metaObject, "limit");

            if (pageNoValue == null || pageSizeValue == null) {
                return null; // No valid pagination parameters found
            }
        }

        try {
            int pageNo = Integer.parseInt(String.valueOf(pageNoValue));
            int pageSize = Integer.parseInt(String.valueOf(pageSizeValue));

            if (pageNo < 1 || pageSize < 0) {
                return null; // Invalid pagination parameters
            }

            // Create Sort if orderBy parameter exists
            Sort sort = null;
            Object orderByValue = getParamValue(metaObject, orderByParam);
            if (orderByValue != null && StringKit.isNotEmpty(orderByValue.toString())) {
                sort = parseOrderBy(orderByValue.toString());
            }

            // Create Pageable
            Pageable pageable = Pageable.of(pageNo, pageSize, sort);

            // Extract optional parameters
            Object countValue = getParamValue(metaObject, countParam);
            if (countValue != null) {
                boolean performCount = Boolean.parseBoolean(String.valueOf(countValue));
                PageContext.setLocalCount(performCount);
            }

            // Note: reasonable and pageSizeZero parameters are not yet implemented
            // They can be added in future versions as needed

            return pageable;

        } catch (NumberFormatException e) {
            Logger.debug(true, "Mapper", "Invalid pagination parameter format: exception={}", e.getMessage());
            return null;
        }
    }

    /**
     * Finds a pagination setting using database-specific, shared, then legacy-default precedence.
     *
     * @param name     setting name
     * @param fallback fallback value when no configured value exists
     * @return resolved setting value
     */
    private String find(String name, String fallback) {
        String suffix = Symbol.DOT + Args.PAGE_KEY + Symbol.DOT + name;
        String key = getDatasourceKey();
        String value = properties.getProperty(key + suffix);
        if (value == null) {
            value = properties.getProperty(Args.SHARED_KEY + suffix);
        }
        if (value == null) {
            value = properties.getProperty(Normal.DEFAULT + suffix, fallback);
        }
        return value;
    }

    /**
     * Gets the database dialect for the given executor.
     *
     * @param connection MyBatis-managed connection
     * @return the database dialect
     * @throws SQLException if unable to determine the dialect
     */
    private Dialect getDialect(Connection connection) throws SQLException {
        String url = connection.getMetaData().getURL();
        return dialectCache.computeIfAbsent(url, DialectRegistry::getDialectByUrl);
    }

    /**
     * Gets parameter value from MetaObject with null check.
     *
     * @param metaObject the MetaObject
     * @param paramName  the parameter name
     * @return the parameter value or null
     */
    private Object getParamValue(MetaObject metaObject, String paramName) {
        if (!metaObject.hasGetter(paramName)) {
            return null;
        }

        Object value = metaObject.getValue(paramName);
        if (value != null && value.getClass().isArray()) {
            Object[] values = (Object[]) value;
            if (values.length > 0) {
                value = values[0];
            } else {
                value = null;
            }
        }

        return value;
    }

    /**
     * Tests whether the mapped statement belongs to the internal count query.
     *
     * @param ms the mapped statement
     * @return {@code true} when the mapped statement is an internal count query
     */
    private boolean isCountMappedStatement(MappedStatement ms) {
        Map<String, String> currentParams = settings().params();
        String countSuffix = currentParams.containsKey("count") ? Symbol.UNDERLINE + currentParams.get("count")
                : Symbol.UNDERLINE + "COUNT";
        return ms != null && ms.getId().endsWith(countSuffix);
    }

    /**
     * Tests whether the current thread is executing an internally generated pagination query.
     *
     * @return {@code true} when statement-level pagination handling must be skipped
     */
    private boolean isInternalPaginationQuery() {
        return Boolean.TRUE.equals(internalPaginationQuery.get());
    }

    /**
     * Builds a count or page statement with the same positional mapping edits as its ordering. Copies dynamic bindings
     * by root name so nested properties and foreach values remain available.
     *
     * @param ms        mapped statement
     * @param original  original query and parameter mappings
     * @param parameter argument object
     * @param page      requested page and ordering
     * @param dialect   active database dialect
     * @param count     whether to prepare a count query
     * @return independent bound statement ready for cache key calculation
     */
    private BoundSql pageSql(
            MappedStatement ms,
            BoundSql original,
            Object parameter,
            Pageable page,
            Dialect dialect,
            boolean count) {
        Sort sort = page.getSort();
        String clause = sort != null && sort.isSorted() ? paginationBuilder.buildOrderByClause(sort) : null;
        List<ParameterMapping> mappings = new ArrayList<>(original.getParameterMappings());
        SqlScanner query = new SqlScanner(original.getSql(), mappings.size());
        UnaryOperator<String> render = count ? dialect::buildCountSql : body -> dialect.buildPaginationSql(body, page);
        String sql = (dialect instanceof SqlServer || dialect instanceof SqlServer2012) && query.hasRowLimit()
                ? render.apply(query.window(clause, count))
                : query.page(clause, count, mappings, render);
        BoundSql result = new BoundSql(ms.getConfiguration(), sql, mappings, parameter);
        setAdditionalParameter(result, original.getAdditionalParameters());
        return result;
    }

    /**
     * Parses orderBy string into Sort object.
     *
     * @param orderBy the orderBy string
     * @return the Sort object, or null if invalid
     */
    private Sort parseOrderBy(String orderBy) {
        if (StringKit.isBlank(orderBy)) {
            return null;
        }

        try {
            // Simple parsing for comma-separated field:direction pairs
            // Example: "name ASC, age DESC, email"
            Sort sort = Sort.unsorted();
            String[] parts = orderBy.split(Symbol.COMMA);

            for (String part : parts) {
                part = part.trim();
                if (StringKit.isBlank(part)) {
                    continue;
                }

                String[] fieldAndDirection = part.split("\\s+");
                String field = fieldAndDirection[0].trim();

                if (StringKit.isBlank(field)) {
                    continue;
                }

                if (fieldAndDirection.length > 1) {
                    String direction = StringKit.toUpperCase(fieldAndDirection[1].trim());
                    if (Order.DESC.equals(direction)) {
                        sort = sort.and(Sort.by(field).descending());
                    } else {
                        sort = sort.and(Sort.by(field).ascending());
                    }
                } else {
                    sort = sort.and(Sort.by(field).ascending());
                }
            }

            return sort.isSorted() ? sort : null;
        } catch (Exception e) {
            Logger.debug(true, "Mapper", "Pagination orderBy parsing failed: exception={}", e.getMessage());
            return null;
        }
    }

    /**
     * Parses the params string and populates the paramsMap.
     *
     * @param params the params string (e.g., "count=countSql;pageSize=limit")
     */
    private void parseParams(String params) {
        String[] ps = params.split("[;|,|&]");
        for (String s : ps) {
            String[] ss = s.split("[=|:]");
            if (ss.length == 2) {
                paramsMap.put(ss[0].trim(), ss[1].trim());
            }
        }
    }

    /**
     * Resolves immutable pagination settings for the effective JDBC data source key.
     *
     * @return pagination settings for the current statement execution
     */
    private PageSettings settings() {
        if (properties == null) {
            return new PageSettings(true, reasonable, supportMethodsArguments, Map.copyOf(paramsMap));
        }
        boolean enabled = Boolean.parseBoolean(find(Args.PROP_ENABLED, Normal.TRUE));
        boolean currentReasonable = Boolean.parseBoolean(find(Args.PAGE_REASONABLE, String.valueOf(reasonable)));
        boolean currentSupport = Boolean
                .parseBoolean(find(Args.PAGE_SUPPORT_METHOD_ARGUMENTS, String.valueOf(supportMethodsArguments)));
        Map<String, String> currentParams = new HashMap<>();
        String params = find(Args.PAGE_PARAMS, null);
        if (StringKit.isNotEmpty(params)) {
            for (String item : params.split("[;|,|&]")) {
                String[] pair = item.split("[=|:]");
                if (pair.length == 2) {
                    currentParams.put(pair[0].trim(), pair[1].trim());
                }
            }
        } else {
            currentParams.putAll(paramsMap);
        }
        return new PageSettings(enabled, currentReasonable, currentSupport, Map.copyOf(currentParams));
    }

    /**
     * Validates pagination sorting before executing any internal database query.
     *
     * @param connection MyBatis-managed connection used for database identifier rules
     * @param pageable   pagination request containing optional sorting
     */
    private void validateSorting(Connection connection, Pageable pageable) {
        Sort sort = pageable.getSort();
        if (sort == null || !sort.isSorted()) {
            return;
        }
        if (identifierValidator != null) {
            identifierValidator.validateSort(connection, getDatasourceKey(), sort);
        }
    }

    /**
     * Immutable pagination settings resolved for one statement execution.
     *
     * @param enabled                 whether pagination is enabled
     * @param reasonable              whether page numbers are normalized
     * @param supportMethodsArguments whether mapper arguments may supply pagination
     * @param params                  immutable pagination parameter mapping
     */
    private record PageSettings(boolean enabled, boolean reasonable, boolean supportMethodsArguments,
            Map<String, String> params) {
    }

    /**
     * SQL source for count queries.
     */
    private static class CountSqlSource implements SqlSource {

        /**
         * Mapped statement used to build the original bound SQL.
         */
        private final MappedStatement ms;

        /**
         * Creates a count SQL source.
         *
         * @param ms the mapped statement used for parameter metadata
         */
        public CountSqlSource(MappedStatement ms) {
            this.ms = ms;
        }

        /**
         * Creates bound SQL for the generated pagination count statement.
         *
         * @param parameterObject the parameter object used to build bound SQL
         * @return the bound SQL for the count query
         */
        @Override
        public BoundSql getBoundSql(Object parameterObject) {
            return ms.getBoundSql(parameterObject);
        }

    }

    /**
     * Cache key for an internally generated count mapped statement.
     */
    private static final class CountStatementKey {

        /**
         * MyBatis configuration compared by identity.
         */
        private final Configuration configuration;

        /**
         * Original mapped statement id.
         */
        private final String statementId;

        /**
         * Count mapped statement id.
         */
        private final String countStatementId;

        /**
         * Count result type name.
         */
        private final String resultType;

        /**
         * Creates a count statement cache key.
         *
         * @param configuration    the MyBatis configuration
         * @param statementId      the original mapped statement id
         * @param countStatementId the count mapped statement id
         * @param resultType       the count result type name
         */
        private CountStatementKey(Configuration configuration, String statementId, String countStatementId,
                String resultType) {
            this.configuration = configuration;
            this.statementId = statementId;
            this.countStatementId = countStatementId;
            this.resultType = resultType;
        }

        /**
         * Tests equality using configuration identity and value fields.
         *
         * @param object the object to compare
         * @return {@code true} when both keys represent the same count statement
         */
        @Override
        public boolean equals(Object object) {
            if (this == object) {
                return true;
            }
            if (!(object instanceof CountStatementKey that)) {
                return false;
            }
            return configuration == that.configuration && Objects.equals(statementId, that.statementId)
                    && Objects.equals(countStatementId, that.countStatementId)
                    && Objects.equals(resultType, that.resultType);
        }

        /**
         * Returns a hash code based on configuration identity and value fields.
         *
         * @return the hash code
         */
        @Override
        public int hashCode() {
            return Objects.hash(System.identityHashCode(configuration), statementId, countStatementId, resultType);
        }

    }

}
