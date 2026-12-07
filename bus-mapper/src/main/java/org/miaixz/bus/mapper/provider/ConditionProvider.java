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

import java.util.stream.Collectors;

import org.apache.ibatis.builder.annotation.ProviderContext;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.mapper.parsing.SqlScript;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Provides dynamic SQL generation based on conditions for basic CRUD operations.
 *
 * @author Kimi Liu
 */
public class ConditionProvider extends BasicProvider {

    /**
     * Constructs a new ConditionProvider instance.
     */
    public ConditionProvider() {
        // No initialization required.
    }

    /**
     * Deletes records based on a Condition object.
     *
     * @param context The provider context, containing method and interface information.
     * @return The generated SQL cache key.
     */
    public static String deleteByCondition(ProviderContext context) {
        return SqlScript.caching(
                context,
                (entity, script) -> script.ifTest("startSql != null and startSql != ''", () -> "${startSql}")
                        + "DELETE FROM " + entity.tableName() + script.parameterNotNull("Condition cannot be null")
                        // Whether to allow empty conditions; defaults to true, allowing deletion without a WHERE
                        // clause.
                        + (entity.getBoolean("deleteByCondition.allowEmpty", true) ? Normal.EMPTY
                                : script.variableIsFalse("_parameter.isEmpty()", "Condition Criteria cannot be empty"))
                        + CONDITION_ROOT_WHERE + script.ifTest("endSql != null and endSql != ''", () -> "${endSql}"));
    }

    /**
     * Updates entity information in batch based on a Condition object, updating all fields.
     *
     * @param context The provider context, containing method and interface information.
     * @return The generated SQL cache key.
     */
    public static String updateByCondition(ProviderContext context) {
        return SqlScript.caching(context, new SqlScript() {

            /**
             * Returns the SQL statement for the given table metadata.
             *
             * @param entity the table metadata
             * @return the SQL statement
             */
            @Override
            public String getSql(TableMeta entity) {
                return ifTest("condition.startSql != null and condition.startSql != ''", () -> "${condition.startSql}")
                        + "UPDATE " + entity.tableName()
                        + set(
                                () -> entity.updateColumns().stream()
                                        .map(column -> column.columnEqualsProperty("entity."))
                                        .collect(Collectors.joining(Symbol.COMMA)))
                        + variableNotNull("condition", "Condition cannot be null")
                // Whether to allow empty conditions; defaults to true.
                        + (entity.getBoolean("updateByCondition.allowEmpty", true) ? Normal.EMPTY
                                : variableIsFalse("condition.isEmpty()", "Condition Criteria cannot be empty"))
                        + CONDITION_PARAMETER_WHERE
                        + ifTest("condition.endSql != null and condition.endSql != ''", () -> "${condition.endSql}");
            }

        });
    }

    /**
     * Updates entity information in batch based on a Condition object, using specified set values.
     *
     * @param context The provider context, containing method and interface information.
     * @return The generated SQL cache key.
     */
    public static String updateByConditionSetValues(ProviderContext context) {
        return SqlScript.caching(context, new SqlScript() {

            /**
             * Returns the SQL statement for the given table metadata.
             *
             * @param entity the table metadata
             * @return the SQL statement
             */
            @Override
            public String getSql(TableMeta entity) {
                return ifTest("condition.startSql != null and condition.startSql != ''", () -> "${condition.startSql}")
                        + variableNotEmpty("condition.setValues", "Condition setValues cannot be empty") + "UPDATE "
                        + entity.tableName() + CONDITION_SET_VALUES
                        + variableNotNull("condition", "Condition cannot be null")
                // Whether to allow empty conditions; defaults to true.
                        + (entity.getBoolean("updateByCondition.allowEmpty", true) ? Normal.EMPTY
                                : variableIsFalse("condition.isEmpty()", "Condition Criteria cannot be empty"))
                        + CONDITION_PARAMETER_WHERE
                        + ifTest("condition.endSql != null and condition.endSql != ''", () -> "${condition.endSql}");
            }

        });
    }

    /**
     * Updates non-null fields of an entity in batch based on a Condition object.
     *
     * @param context The provider context, containing method and interface information.
     * @return The generated SQL cache key.
     */
    public static String updateByConditionSelective(ProviderContext context) {
        return SqlScript.caching(context, new SqlScript() {

            /**
             * Returns the SQL statement for the given table metadata.
             *
             * @param entity the table metadata
             * @return the SQL statement
             */
            @Override
            public String getSql(TableMeta entity) {
                return ifTest("condition.startSql != null and condition.startSql != ''", () -> "${condition.startSql}")
                        + "UPDATE " + entity.tableName()
                        + set(
                                () -> entity.updateColumns().stream()
                                        .map(
                                                column -> ifTest(
                                                        column.notNullTest("entity."),
                                                        () -> column.columnEqualsProperty("entity.") + Symbol.COMMA))
                                        .collect(Collectors.joining(Symbol.LF)))
                        + variableNotNull("condition", "Condition cannot be null")
                // Whether to allow empty conditions; defaults to true.
                        + (entity.getBoolean("updateByConditionSelective.allowEmpty", true) ? Normal.EMPTY
                                : variableIsFalse("condition.isEmpty()", "Condition Criteria cannot be empty"))
                        + CONDITION_PARAMETER_WHERE
                        + ifTest("condition.endSql != null and condition.endSql != ''", () -> "${condition.endSql}");
            }

        });
    }

    /**
     * Selects records in batch based on a Condition object. The number of results is defined by the method.
     *
     * @param context The provider context, containing method and interface information.
     * @return The generated SQL cache key.
     */
    public static String selectByCondition(ProviderContext context) {
        return SqlScript.caching(context, new SqlScript() {

            /**
             * Returns the SQL statement for the given table metadata.
             *
             * @param entity the table metadata
             * @return the SQL statement
             */
            @Override
            public String getSql(TableMeta entity) {
                return ifTest("startSql != null and startSql != ''", () -> "${startSql}") + "SELECT "
                        + ifTest("distinct", () -> "distinct ")
                        + ifTest("selectColumns != null and selectColumns != ''", () -> "${selectColumns}")
                        + ifTest("selectColumns == null or selectColumns == ''", entity::baseColumnAsPropertyList)
                        + " FROM " + entity.tableName() + ifParameterNotNull(() -> CONDITION_ROOT_WHERE)
                        + ifTest("orderByClause != null", () -> " Order BY ${orderByClause}")
                        + ifTest("orderByClause == null", () -> entity.orderByColumn().orElse(Normal.EMPTY))
                        + ifTest("endSql != null and endSql != ''", () -> "${endSql}");
            }

        });
    }

    /**
     * Counts the total number of records based on a Condition object.
     *
     * @param context The provider context, containing method and interface information.
     * @return The generated SQL cache key.
     */
    public static String countByCondition(ProviderContext context) {
        return SqlScript.caching(context, new SqlScript() {

            /**
             * Returns the SQL statement for the given table metadata.
             *
             * @param entity the table metadata
             * @return the SQL statement
             */
            @Override
            public String getSql(TableMeta entity) {
                return ifTest("startSql != null and startSql != ''", () -> "${startSql}") + "SELECT COUNT("
                        + ifTest("distinct", () -> "distinct ")
                        + ifTest(
                                "simpleSelectColumns != null and simpleSelectColumns != ''",
                                () -> "${simpleSelectColumns}")
                        + ifTest("simpleSelectColumns == null or simpleSelectColumns == ''", () -> Symbol.STAR)
                        + ") FROM " + entity.tableName() + ifParameterNotNull(() -> CONDITION_ROOT_WHERE)
                        + ifTest("endSql != null and endSql != ''", () -> "${endSql}");
            }

        });
    }

}
