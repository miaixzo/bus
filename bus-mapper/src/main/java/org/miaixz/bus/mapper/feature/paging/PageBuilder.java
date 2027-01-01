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

import lombok.Getter;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.text.PooledStringBuilder;
import org.miaixz.bus.core.text.StringBuilderPool;
import org.miaixz.bus.mapper.Order;
import org.miaixz.bus.mapper.parsing.SqlScanner;

/**
 * Pagination SQL builder that handles sorting and pagination SQL generation.
 *
 * <p>
 * This builder provides functionality to:
 * </p>
 * <ul>
 * <li>Apply sorting to SQL queries using the Sort interface</li>
 * <li>Generate pagination SQL for different database dialects</li>
 * <li>Handle complex Order BY clauses</li>
 * <li>Append sort properties after caller-side validation</li>
 * </ul>
 *
 * <p>
 * Example usage:
 * </p>
 *
 * <pre>{@code
 *
 * PageBuilder builder = new PageBuilder();
 *
 * // Apply sorting
 * Sort sort = Sort.by("name").ascending().and("age").descending();
 *
 * String sortedSql = builder.applySort("SELECT * FROM users", sort);
 *
 * // Generate pagination SQL
 * Pageable pageable = Pageable.of(1, 10, sort);
 *
 * String pageSql = builder.buildPaginationSql(sortedSql, pageable, dialect);
 * }</pre>
 *
 * @author Kimi Liu
 */
public class PageBuilder {

    /**
     * Creates a new PageBuilder with default settings.
     */
    public PageBuilder() {
        // No initialization required.
    }

    /**
     * Applies sorting to the given SQL query.
     *
     * @param originalSql the original SQL query
     * @param sort        the sort specification
     * @return the SQL query with sorting applied
     */
    public String applySort(String originalSql, Sort sort) {
        if (originalSql == null || originalSql.trim().isEmpty() || sort == null || !sort.isSorted()) {
            return originalSql;
        }

        return SqlScanner.sort(originalSql, buildOrderByClause(sort));
    }

    /**
     * Removes the outer ordering unless a WITH TIES limit depends on it.
     *
     * @param originalSql the original SQL query
     * @return the count input with any required ordering intact
     */
    public String removeSort(String originalSql) {
        return originalSql == null || originalSql.isBlank() ? originalSql : SqlScanner.sort(originalSql, Normal.EMPTY);
    }

    /**
     * Builds Order BY clause from Sort object.
     *
     * @param sort the sort specification
     * @return Order BY clause
     */
    String buildOrderByClause(Sort sort) {
        PooledStringBuilder builder = StringBuilderPool.acquire(256);
        builder.append("ORDER BY ");

        boolean first = true;
        for (Order order : sort.getOrders()) {
            if (!first) {
                builder.append(Symbol.COMMA).append(Symbol.SPACE);
            }

            builder.append(order.getProperty());

            if (order.isDescending()) {
                builder.append(" DESC");
            } else {
                builder.append(" ASC");
            }

            first = false;
        }
        return builder.toString();
    }

    /**
     * Result object containing pagination SQL and related information.
     */
    @Getter
    public static class PaginationResult {

        /**
         * SQL statement with pagination applied.
         */
        private final String sql;

        /**
         * SQL statement used for count queries.
         */
        private final String countSql;

        /**
         * Whether a count query must be executed.
         */
        private final boolean countRequired;

        /**
         * Creates a pagination result.
         *
         * @param sql           SQL statement with pagination applied
         * @param countSql      SQL statement used for count queries
         * @param countRequired whether a count query must be executed
         */
        public PaginationResult(String sql, String countSql, boolean countRequired) {
            this.sql = sql;
            this.countSql = countSql;
            this.countRequired = countRequired;
        }

    }

}
