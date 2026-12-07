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
package org.miaixz.bus.mapper.provider;

import java.util.List;
import java.util.stream.Collectors;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.builder.annotation.ProviderContext;

import org.miaixz.bus.core.lang.Assert;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.mapper.parsing.ColumnMeta;
import org.miaixz.bus.mapper.parsing.SqlScript;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Provides dynamic SQL generation methods for batch operations.
 *
 * @author Kimi Liu
 */
public class ListProvider {

    /**
     * Constructs a new ListProvider instance.
     */
    public ListProvider() {
        // No initialization required.
    }

    /**
     * Batch inserts a list of entities.
     *
     * @param context The provider context, containing method and interface information.
     * @param list    The list of entities, which must be annotated with {@code @Param("list")}.
     * @return The cache key.
     * @throws NullPointerException if list is null or empty.
     */
    public static String insertList(ProviderContext context, @Param("list") List<?> list) {
        Assert.notEmpty(list, "Parameter cannot be empty");
        return SqlScript.caching(context, new SqlScript() {

            /**
             * Returns the SQL statement for the given table metadata.
             *
             * @param entity the table metadata
             * @return the SQL statement
             */
            @Override
            public String getSql(TableMeta entity) {
                return "INSERT INTO " + entity.tableName() + Symbol.PARENTHESE_LEFT + entity.insertColumnList()
                        + Symbol.PARENTHESE_RIGHT + " VALUES "
                        + foreach(
                                "list",
                                "entity",
                                Symbol.COMMA,
                                () -> trimSuffixOverrides(
                                        Symbol.PARENTHESE_LEFT,
                                        Symbol.PARENTHESE_RIGHT,
                                        Symbol.COMMA,
                                        () -> entity.insertColumns().stream().map(column -> column.variables("entity."))
                                                .collect(Collectors.joining(Symbol.COMMA))));
            }

        });
    }

    /**
     * Batch updates a list of entities.
     *
     * @param context The provider context, containing method and interface information.
     * @param list    The list of entities, which must be annotated with {@code @Param("list")}.
     * @return The cache key.
     * @throws NullPointerException if list is null or empty.
     */
    public static String updateList(ProviderContext context, @Param("list") List<?> list) {
        Assert.notEmpty(list, "Parameter cannot be empty");
        return SqlScript.caching(context, new SqlScript() {

            /**
             * Returns the SQL statement for the given table metadata.
             *
             * @param entity the table metadata
             * @return the SQL statement
             */
            @Override
            public String getSql(TableMeta entity) {
                List<ColumnMeta> idColumns = entity.idColumns();
                String sql = "UPDATE " + entity.tableName()
                        + trimSuffixOverrides(
                                "SET",
                                Symbol.SPACE,
                                Symbol.COMMA,
                                () -> entity.updateColumns().stream()
                                        .map(
                                                column -> trimSuffixOverrides(
                                                        column.column() + " = CASE ",
                                                        "end, ",
                                                        Normal.EMPTY,
                                                        () -> foreach(
                                                                "list",
                                                                "entity",
                                                                Symbol.SPACE,
                                                                () -> "WHEN ( " + idColumns.stream()
                                                                        .map(id -> id.columnEqualsProperty("entity."))
                                                                        .collect(Collectors.joining(" AND "))
                                                                        + ") THEN " + column.variables("entity.")

                                                        ))).collect(Collectors.joining(Normal.EMPTY)))
                        + where(
                                () -> Symbol.PARENTHESE_LEFT + idColumns
                                        .stream().map(ColumnMeta::column).collect(Collectors.joining(Symbol.COMMA))
                                        + ") in " + " ("
                                        + foreach(
                                                "list",
                                                "entity",
                                                "),(",
                                                Symbol.PARENTHESE_LEFT,
                                                Symbol.PARENTHESE_RIGHT,
                                                () -> idColumns.stream().map(id -> id.variables("entity."))
                                                        .collect(Collectors.joining(Symbol.COMMA)))
                                        + Symbol.PARENTHESE_RIGHT);
                return sql;
            }

        });
    }

    /**
     * Batch updates non-null fields of a list of entities.
     *
     * @param context The provider context, containing method and interface information.
     * @param list    The list of entities, which must be annotated with {@code @Param("list")}.
     * @return The cache key.
     * @throws NullPointerException if list is null or empty.
     */
    public static String updateListSelective(ProviderContext context, @Param("list") List<?> list) {
        Assert.notEmpty(list, "Parameter cannot be empty");
        return SqlScript.caching(context, new SqlScript() {

            /**
             * Returns the SQL statement for the given table metadata.
             *
             * @param entity the table metadata
             * @return the SQL statement
             */
            @Override
            public String getSql(TableMeta entity) {
                List<ColumnMeta> idColumns = entity.idColumns();
                String sql = "UPDATE " + entity.tableName() + trimSuffixOverrides(
                        "SET",
                        Symbol.SPACE,
                        Symbol.COMMA,
                        () -> entity.updateColumns().stream().map(
                                column -> trimSuffixOverrides(
                                        column.column() + " = CASE ",
                                        "end, ",
                                        Normal.EMPTY,
                                        () -> foreach(
                                                "list",
                                                "entity",
                                                Symbol.SPACE,
                                                () -> choose(
                                                        () -> whenTest(
                                                                column.notNullTest("entity."),
                                                                () -> "WHEN ( " + idColumns.stream()
                                                                        .map(id -> id.columnEqualsProperty("entity."))
                                                                        .collect(Collectors.joining(" AND "))
                                                                        + ") THEN " + column.variables("entity."))
                                                                + otherwise(
                                                                        () -> "WHEN ( "
                                                                                + idColumns.stream().map(
                                                                                        id -> id.columnEqualsProperty(
                                                                                                "entity."))
                                                                                        .collect(
                                                                                                Collectors.joining(
                                                                                                        " AND "))
                                                                                + " ) THEN " + column.column())))))
                                .collect(Collectors.joining(Normal.EMPTY)))

                        + where(
                                () -> Symbol.PARENTHESE_LEFT + idColumns
                                        .stream().map(ColumnMeta::column).collect(Collectors.joining(Symbol.COMMA))
                                        + ") in " + " ("
                                        + foreach(
                                                "list",
                                                "entity",
                                                "),(",
                                                Symbol.PARENTHESE_LEFT,
                                                Symbol.PARENTHESE_RIGHT,
                                                () -> idColumns.stream().map(id -> id.variables("entity."))
                                                        .collect(Collectors.joining(Symbol.COMMA)))
                                        + Symbol.PARENTHESE_RIGHT

                        );
                return sql;
            }

        });
    }

}
