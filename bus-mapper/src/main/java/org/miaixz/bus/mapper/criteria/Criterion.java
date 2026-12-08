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
package org.miaixz.bus.mapper.criteria;

import java.util.Collection;
import java.util.List;

import lombok.Getter;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.CollKit;
import org.miaixz.bus.mapper.parsing.ColumnMeta;

/**
 * Represents a single SQL query condition unit.
 *
 * @author Kimi Liu
 */
@Getter
@Setter
@SuperBuilder
public class Criterion {

    /**
     * Standard bounded IN group size supported by Oracle as well as MySQL and PostgreSQL.
     */
    private static final int IN_GROUP_SIZE = 1000;

    /**
     * The condition expression, e.g., "column = ".
     */
    private final String condition;

    /**
     * The value for the condition.
     */
    private Object value;

    /**
     * The second value for a 'between' condition.
     */
    private Object secondValue;

    /**
     * The name of the Java type.
     */
    private String javaType;

    /**
     * The name of the type handler.
     */
    private String typeHandler;

    /**
     * Indicates if this is a no-value condition.
     */
    private boolean noValue;

    /**
     * Indicates if this is a single-value condition.
     */
    private boolean singleValue;

    /**
     * Indicates if this is a between-value (range) condition.
     */
    private boolean betweenValue;

    /**
     * Indicates if this is a list-value condition.
     */
    private boolean listValue;

    /**
     * Indicates if this is an OR condition.
     */
    private boolean orValue;

    /**
     * Constructor for a no-value condition.
     *
     * @param condition The condition expression.
     */
    public Criterion(String condition) {
        super();
        this.condition = condition;
        this.noValue = true;
    }

    /**
     * Constructor for a single-value condition.
     *
     * @param condition The condition expression.
     * @param value     The value for the condition.
     */
    protected Criterion(String condition, Object value) {
        this(condition, value, null);
    }

    /**
     * Constructor for a single-value or list-value condition, associated with column metadata.
     *
     * @param condition The condition expression.
     * @param value     The value for the condition.
     * @param column    The column metadata.
     */
    public Criterion(String condition, Object value, ColumnMeta column) {
        super();
        this.condition = condition;
        this.value = value;
        if (column != null) {
            Class<?> javaTypeClass = column.javaType();
            if (javaTypeClass != null) {
                this.javaType = javaTypeClass.getName();
            }
            if (column.typeHandler() != null) {
                this.typeHandler = column.typeHandler().getName();
            }
        }
        if (value instanceof Collection<?>) {
            if (condition != null) {
                this.listValue = true;
            } else {
                this.orValue = true;
            }
        } else {
            this.singleValue = true;
        }
    }

    /**
     * Constructor for a between-value (range) condition.
     *
     * @param condition   The condition expression.
     * @param value       The starting value.
     * @param secondValue The ending value.
     */
    protected Criterion(String condition, Object value, Object secondValue) {
        this(condition, value, secondValue, null);
    }

    /**
     * Constructor for a between-value (range) condition, associated with column metadata.
     *
     * @param condition   The condition expression.
     * @param value       The starting value.
     * @param secondValue The ending value.
     * @param column      The column metadata.
     */
    protected Criterion(String condition, Object value, Object secondValue, ColumnMeta column) {
        super();
        this.condition = condition;
        this.value = value;
        this.secondValue = secondValue;
        if (column != null) {
            Class<?> javaTypeClass = column.javaType();
            if (javaTypeClass != null) {
                this.javaType = javaTypeClass.getName();
            }
            if (column.typeHandler() != null) {
                this.typeHandler = column.typeHandler().getName();
            }
        }
        this.betweenValue = true;
    }

    /**
     * Generates a MyBatis parameter placeholder string.
     *
     * @param field The parameter field name.
     * @return The placeholder string.
     */
    public String variables(String field) {
        StringBuilder variables = new StringBuilder();
        variables.append(Symbol.HASH_LEFT_BRACE).append(field);
        if (javaType != null && !javaType.isEmpty()) {
            variables.append(",javaType=").append(javaType);
        }
        if (typeHandler != null && !typeHandler.isEmpty()) {
            variables.append(",typeHandler=").append(typeHandler);
        }
        return variables.append(Symbol.BRACE_RIGHT).toString();
    }

    /**
     * Returns the predicate with its column rendered for the active datasource.
     *
     * @return the SQL condition expression
     */
    public String getCondition() {
        return ColumnMeta.renderLeadingColumn(condition);
    }

    /**
     * Checks whether an IN predicate exceeds the portable expression count.
     *
     * @return whether bounded groups are required
     */
    public boolean isGroupedList() {
        return listValue && condition != null && condition.endsWith(" IN") && value instanceof Collection<?> values
                && values.size() > IN_GROUP_SIZE;
    }

    /**
     * Provides bound groups without dropping NULLs or duplicate values.
     *
     * @return groups with at most the portable expression count
     */
    public List<? extends List<?>> getValueGroups() {
        return CollKit.partition((Collection<?>) value, IN_GROUP_SIZE);
    }

    /**
     * Combines IN groups as a union and NOT IN groups as an intersection.
     *
     * @return the SQL boolean separator
     */
    public String getGroupSeparator() {
        return condition.endsWith(" NOT IN") ? " AND " : " OR ";
    }

    /**
     * Checks if this is an OR condition.
     *
     * @return {@code true} if it is an OR condition, {@code false} otherwise.
     */
    public boolean isOrValue() {
        if (orValue && this.value instanceof Collection) {
            return ((Collection<?>) this.value).stream().filter(item -> item instanceof OrCriteria)
                    .map(OrCriteria.class::cast).anyMatch(Criteria::isValid);
        }
        return false;
    }

}
