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
package org.miaixz.bus.mapper.feature.tenant;

import java.util.Collections;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import org.miaixz.bus.core.center.map.FixedLinkedHashMap;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.mapper.parsing.SqlScanner;

/**
 * Adds tenant restrictions using offsets in the original statement. Only immutable scans are cached. The interceptor
 * supplies JDBC markers while text-only callers receive escaped string literals.
 *
 * @author Kimi Liu
 */
public class TenantBuilder {

    /**
     * Column and table policy for this builder.
     */
    private final TenantConfig config;

    /**
     * Bounded cache for reusable builders. Request-local rendering needs no cache.
     */
    private final Map<String, SqlScanner> sqlCache;

    /**
     * Creates a reusable tenant renderer.
     *
     * @param config tenant policy
     */
    public TenantBuilder(TenantConfig config) {
        this(config, config.isEnableSqlCache());
    }

    /**
     * Creates a renderer with the specified scan lifetime.
     *
     * @param config tenant policy
     * @param cache  whether to retain scans across calls
     */
    TenantBuilder(TenantConfig config, boolean cache) {
        this.config = config;
        this.sqlCache = cache ? Collections.synchronizedMap(new FixedLinkedHashMap<>(Normal._16)) : null;
    }

    /**
     * Discards all cached statement scans.
     */
    public void clear() {
        if (sqlCache != null) {
            sqlCache.clear();
        }
    }

    /**
     * Applies a tenant literal for callers that operate on SQL text alone.
     *
     * @param originalSql statement to rewrite
     * @param tenantId    tenant identifier
     * @return rewritten statement or the unchanged input for an exempt operation
     */
    public String handleSql(String originalSql, String tenantId) {
        if (TenantContext.isIgnore() || tenantId == null || tenantId.isEmpty()) {
            return originalSql;
        }
        String literal = Symbol.SINGLE_QUOTE + tenantId.replace(Symbol.SINGLE_QUOTE, "''") + Symbol.SINGLE_QUOTE;
        return rewrite(originalSql, () -> literal, null, -1);
    }

    /**
     * Renders a template and reports the original marker count before each insertion, relative to the preceding
     * insertion. Explicit tenant columns on inserts remain caller-supplied.
     *
     * @param originalSql SQL before tenant processing
     * @param expression  supplies the literal or JDBC marker once after exclusions, or null to skip filtering
     * @param positions   callback for positional bindings, or null for literal rendering
     * @param bindings    original binding count, or a negative value if unknown
     * @return statement with the tenant expression inserted where applicable
     */
    String rewrite(String originalSql, Supplier<String> expression, IntConsumer positions, int bindings) {
        String sql = originalSql.trim();
        int start = SqlScanner.skip(sql, 0);
        if (SqlScanner.keywordAt(sql, start, "INSERT")) {
            return insert(sql, SqlScanner.skip(sql, start + 6), expression, positions);
        }
        if (!SqlScanner.keywordAt(sql, start, "SELECT") && !SqlScanner.keywordAt(sql, start, "WITH")
                && !SqlScanner.keywordAt(sql, start, "UPDATE") && !SqlScanner.keywordAt(sql, start, "DELETE")) {
            return originalSql;
        }
        SqlScanner query = sqlCache == null ? new SqlScanner(sql, bindings)
                : sqlCache.computeIfAbsent(sql, SqlScanner::new);
        if (query.exempt(config::isIgnoreTable)) {
            return originalSql;
        }
        String value = expression.get();
        if (value == null) {
            return originalSql;
        }
        String column = config.getColumn();
        if (!query.alias().isEmpty()) {
            column = query.alias() + Symbol.DOT + column;
        }
        if (positions != null) {
            positions.accept(query.filterParameters(bindings));
        }
        return query.filter(column + " = " + value);
    }

    /**
     * Adds one column and one value per tuple without splitting literals or nested expressions.
     *
     * @param sql        original statement
     * @param into       position of the INTO keyword
     * @param expression supplies the tenant expression for an implicit tenant column
     * @param positions  parameter counts for successive tuples, or null for text-only output
     * @return rewritten insert or the unchanged statement for an exempt table or explicit tenant
     * @throws ValidateException if a protected insert has no unambiguous column and value lists
     */
    private String insert(String sql, int into, Supplier<String> expression, IntConsumer positions) {
        if (!SqlScanner.keywordAt(sql, into, "INTO")) {
            throw new ValidateException("Expected INSERT INTO for tenant filtering");
        }
        int table = SqlScanner.skip(sql, into + 4);
        int end = SqlScanner.qualifiedEnd(sql, table);
        if (end == table) {
            throw new ValidateException("Expected an insert target");
        }
        if (SqlScanner.ignored(sql.substring(table, end), config::isIgnoreTable)) {
            return sql;
        }
        int columns = SqlScanner.skip(sql, end);
        if (columns >= sql.length() || sql.charAt(columns) != Symbol.C_PARENTHESE_LEFT) {
            if (expression.get() == null) {
                return sql;
            }
            throw new ValidateException("Expected an explicit insert column list for tenant filtering");
        }
        int close = SqlScanner.groupEnd(sql, columns) - 1;
        String column = config.getColumn();
        for (int i = SqlScanner.skip(sql, columns + 1); i < close;) {
            int next = SqlScanner.identifierEnd(sql, i);
            if (next == i) {
                throw new ValidateException("Invalid insert column");
            }
            String name = sql.substring(i, next);
            if (name.equalsIgnoreCase(column)
                    || name.length() == column.length() + 2 && !Character.isJavaIdentifierPart(name.charAt(0))
                            && name.regionMatches(true, 1, column, 0, column.length())) {
                return sql;
            }
            i = SqlScanner.skip(sql, next);
            if (i != close && sql.charAt(i) != Symbol.C_COMMA) {
                throw new ValidateException("Expected a comma between insert columns");
            }
            i = SqlScanner.skip(sql, i + 1);
        }
        String value = expression.get();
        if (value == null) {
            return sql;
        }
        int values = SqlScanner.skip(sql, close + 1);
        if (!SqlScanner.keywordAt(sql, values, "VALUES")) {
            throw new ValidateException("Expected VALUES for tenant filtering");
        }
        StringBuilder result = new StringBuilder(sql.length() + column.length() + value.length() + 4);
        result.append(sql, 0, close).append(", ").append(column);
        int previous = close;
        int tuple = SqlScanner.skip(sql, values + 6);
        while (true) {
            int last = SqlScanner.groupEnd(sql, tuple) - 1;
            if (positions != null) {
                positions.accept(SqlScanner.parameters(sql, previous, last));
            }
            result.append(sql, previous, last).append(", ").append(value);
            previous = last;
            int comma = SqlScanner.skip(sql, last + 1);
            if (comma >= sql.length() || sql.charAt(comma) != Symbol.C_COMMA) {
                return result.append(sql, last, sql.length()).toString();
            }
            tuple = SqlScanner.skip(sql, comma + 1);
        }
    }

}
