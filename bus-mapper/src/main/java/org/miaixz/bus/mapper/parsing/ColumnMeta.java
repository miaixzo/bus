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
package org.miaixz.bus.mapper.parsing;

import static org.miaixz.bus.mapper.Args.DELIMITER;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.persistence.EnumType;
import jakarta.persistence.GenerationType;

import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;

import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.TypeHandler;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Optional;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.mapper.dialect.Dialect;
import org.miaixz.bus.mapper.feature.keygen.GenId;

/**
 * Represents the mapping between an entity field and a database column, storing column information provided on the
 * field.
 *
 * @author Kimi Liu
 */
@Getter
@Setter
@Accessors(fluent = true)
public class ColumnMeta extends PropertyMeta<ColumnMeta> {

    /**
     * Dialect scoped to the current SQL rendering operation.
     */
    private static final ThreadLocal<Dialect> SQL_DIALECT = new ThreadLocal<>();

    /**
     * Simple projected or sorted column names, with optional aliases and directions.
     */
    private static final Pattern COLUMN_LIST = Pattern.compile(
            "(?i)\\s*[a-z_][a-z0-9_]*(?:\\s+(?:AS\\s+[a-z_][a-z0-9_]*|ASC|DESC))?"
                    + "(?:\\s*,\\s*[a-z_][a-z0-9_]*(?:\\s+(?:AS\\s+[a-z_][a-z0-9_]*|ASC|DESC))?)*\\s*");

    /**
     * Finds a leading bare identifier without consuming the operator or suffix.
     */
    private static final Pattern LEADING_COLUMN = Pattern.compile("^\\s*([a-zA-Z_][a-zA-Z0-9_]*)(?=\\s|$)");

    /**
     * The entity class field.
     */
    protected final FieldMeta fieldMeta;

    /**
     * The entity class this column belongs to.
     */
    protected TableMeta tableMeta;

    /**
     * The column name.
     */
    protected String column;

    /**
     * Whether this column is a primary key.
     */
    protected boolean id;

    /**
     * Whether this column can be null.
     */
    protected boolean nullable;

    /**
     * Explicit DDL nullable value. {@code null} means the entity did not declare nullability.
     */
    protected Boolean ddlNullable;

    /**
     * Primary key strategy 1 (Priority 1): Whether to use JDBC to get the primary key. This has the highest priority.
     */
    protected boolean useGeneratedKeys;

    /**
     * Primary key strategy 2 (Priority 2): The SQL to get the primary key, executed after an INSERT statement.
     */
    protected String afterSql;

    /**
     * Primary key strategy 3 (Priority 3): Generate the primary key in Java, can be used with an ID generator service.
     */
    protected Class<? extends GenId> genId;

    /**
     * The timing for executing `genId`, only effective when `genId` is not null. Defaults to before insertion.
     */
    protected boolean genIdExecuteBefore;

    /**
     * The sort order for this column.
     */
    protected String orderBy;

    /**
     * The priority of the sort order, lower values have higher priority.
     */
    protected int orderByPriority;

    /**
     * Whether this column is selectable.
     */
    protected boolean selectable = true;

    /**
     * Whether this column is insertable.
     */
    protected boolean insertable = true;

    /**
     * Whether this column is updatable.
     */
    protected boolean updatable = true;

    /**
     * The JDBC type of the column.
     */
    protected JdbcType jdbcType;

    /**
     * The type handler for this column.
     */
    protected Class<? extends TypeHandler> typeHandler;

    /**
     * The numeric scale for this column.
     */
    protected String numericScale;

    /**
     * DDL character length.
     */
    protected Integer length;

    /**
     * DDL numeric precision.
     */
    protected Integer precision;

    /**
     * DDL numeric scale.
     */
    protected Integer scale;

    /**
     * Whether this column has a unique constraint.
     */
    protected Boolean unique;

    /**
     * Native column definition.
     */
    protected String columnDefinition;

    /**
     * Column comment.
     */
    protected String comment;

    /**
     * Whether this column is a large object.
     */
    protected Boolean lob;

    /**
     * Enum persistence strategy.
     */
    protected EnumType enumType;

    /**
     * Primary key generation strategy.
     */
    protected GenerationType generationType;

    /**
     * Constructs a new MapperColumn.
     *
     * @param fieldMeta The entity class field.
     */
    public ColumnMeta(FieldMeta fieldMeta) {
        this.fieldMeta = fieldMeta;
    }

    /**
     * Creates a new MapperColumn instance.
     *
     * @param field The entity class field.
     * @return A new MapperColumn instance.
     */
    public static ColumnMeta of(FieldMeta field) {
        return new ColumnMeta(field);
    }

    /**
     * Sets the entity table.
     *
     * @param entityTable The entity table information.
     * @return This MapperColumn instance.
     */
    public ColumnMeta tableMeta(TableMeta entityTable) {
        this.tableMeta = entityTable;
        return this;
    }

    /**
     * Sets the column name.
     *
     * @param column The column name.
     * @return This MapperColumn instance.
     */
    public ColumnMeta column(String column) {
        this.column = column;
        return this;
    }

    /**
     * Returns the physical column in the syntax of the active SQL rendering operation.
     *
     * @return mapped column name or its dialect-specific rendering
     */
    public String column() {
        Dialect dialect = SQL_DIALECT.get();
        return dialect == null ? column : dialect.column(column);
    }

    /**
     * Uses the specified dialect only for the lifetime of one SQL rendering operation.
     *
     * @param <T>     operation result type
     * @param dialect current datasource dialect
     * @param action  SQL rendering or parameter binding operation
     * @return operation result
     */
    public static <T> T render(Dialect dialect, SupplierX<T> action) {
        Dialect previous = SQL_DIALECT.get();
        if (previous == null && !dialect.rendersColumns()) {
            return action.get();
        }
        SQL_DIALECT.set(dialect);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                SQL_DIALECT.remove();
            } else {
                SQL_DIALECT.set(previous);
            }
        }
    }

    /**
     * Renders the leading column of a simple predicate or assignment.
     *
     * @param sql predicate or assignment text
     * @return rendered text
     */
    public static String renderLeadingColumn(String sql) {
        Dialect dialect = SQL_DIALECT.get();
        if (dialect == null || sql == null) {
            return sql;
        }
        Matcher matcher = LEADING_COLUMN.matcher(sql);
        return matcher.find()
                ? sql.substring(0, matcher.start(1)) + dialect.column(matcher.group(1)) + sql.substring(matcher.end(1))
                : sql;
    }

    /**
     * Renders simple column lists without changing caller-supplied SQL expressions.
     *
     * @param sql projection or order clause
     * @return rendered column list
     */
    public static String renderColumnList(String sql) {
        if (SQL_DIALECT.get() == null || sql == null || !COLUMN_LIST.matcher(sql).matches()) {
            return sql;
        }
        return java.util.Arrays.stream(sql.split(Symbol.COMMA)).map(ColumnMeta::renderLeadingColumn)
                .collect(java.util.stream.Collectors.joining(Symbol.COMMA));
    }

    /**
     * Sets whether this column is a primary key.
     *
     * @param id Whether this column is a primary key.
     * @return This MapperColumn instance.
     */
    public ColumnMeta id(boolean id) {
        this.id = id;
        return this;
    }

    /**
     * Sets whether this column can be null.
     *
     * @param nullable Whether this column can be null.
     * @return This MapperColumn instance.
     */
    public ColumnMeta nullable(boolean nullable) {
        this.nullable = nullable;
        this.ddlNullable = nullable;
        return this;
    }

    /**
     * Sets whether to use JDBC to get the primary key.
     *
     * @param useGeneratedKeys Whether to use JDBC.
     * @return This MapperColumn instance.
     */
    public ColumnMeta useGeneratedKeys(boolean useGeneratedKeys) {
        this.useGeneratedKeys = useGeneratedKeys;
        return this;
    }

    /**
     * Sets the SQL to get the primary key.
     *
     * @param afterSql The primary key SQL.
     * @return This MapperColumn instance.
     */
    public ColumnMeta afterSql(String afterSql) {
        this.afterSql = afterSql;
        return this;
    }

    /**
     * Sets the class for generating the primary key in Java.
     *
     * @param genId The primary key generator class.
     * @return This MapperColumn instance.
     */
    public ColumnMeta genId(Class<? extends GenId> genId) {
        this.genId = genId;
        return this;
    }

    /**
     * Sets the timing for executing `genId`.
     *
     * @param genIdExecuteBefore Whether to execute before insertion.
     * @return This MapperColumn instance.
     */
    public ColumnMeta genIdExecuteBefore(boolean genIdExecuteBefore) {
        this.genIdExecuteBefore = genIdExecuteBefore;
        return this;
    }

    /**
     * Sets the sort order.
     *
     * @param orderBy The sort order.
     * @return This MapperColumn instance.
     */
    public ColumnMeta orderBy(String orderBy) {
        this.orderBy = orderBy;
        return this;
    }

    /**
     * Sets the sort priority.
     *
     * @param orderByPriority The sort priority.
     * @return This MapperColumn instance.
     */
    public ColumnMeta orderByPriority(int orderByPriority) {
        this.orderByPriority = orderByPriority;
        return this;
    }

    /**
     * Sets whether this is a selectable column.
     *
     * @param selectable Whether this is a selectable column.
     * @return This MapperColumn instance.
     */
    public ColumnMeta selectable(boolean selectable) {
        this.selectable = selectable;
        return this;
    }

    /**
     * Sets whether this is an insertable column.
     *
     * @param insertable Whether this is an insertable column.
     * @return This MapperColumn instance.
     */
    public ColumnMeta insertable(boolean insertable) {
        this.insertable = insertable;
        return this;
    }

    /**
     * Sets whether this is an updatable column.
     *
     * @param updatable Whether this is an updatable column.
     * @return This MapperColumn instance.
     */
    public ColumnMeta updatable(boolean updatable) {
        this.updatable = updatable;
        return this;
    }

    /**
     * Sets the JDBC type.
     *
     * @param jdbcType The JDBC type.
     * @return This MapperColumn instance.
     */
    public ColumnMeta jdbcType(JdbcType jdbcType) {
        this.jdbcType = jdbcType;
        return this;
    }

    /**
     * Sets the explicit type handler, or delegates handler resolution to MyBatis when {@code null}.
     *
     * @param typeHandler The type handler class, or {@code null} for automatic resolution.
     * @return This MapperColumn instance.
     */
    public ColumnMeta typeHandler(Class<? extends TypeHandler> typeHandler) {
        this.typeHandler = typeHandler;
        return this;
    }

    /**
     * Sets the numeric scale.
     *
     * @param numericScale The numeric scale.
     * @return This MapperColumn instance.
     */
    public ColumnMeta numericScale(String numericScale) {
        this.numericScale = numericScale;
        return this;
    }

    /**
     * Gets the Java type of the field.
     *
     * @return The Java type of the field.
     */
    public Class<?> javaType() {
        return fieldMeta().getType();
    }

    /**
     * Gets the property name.
     *
     * @return The property name.
     */
    public String property() {
        return property(Normal.EMPTY);
    }

    /**
     * Gets the property name with a specified prefix.
     *
     * @param prefix The prefix, which should include a ".".
     * @return The prefixed property name.
     */
    public String property(String prefix) {
        return prefix + fieldMeta().getName();
    }

    /**
     * Returns an XML variable in the form #{property}.
     *
     * @return The XML variable string.
     */
    public String variables() {
        return variables(Normal.EMPTY);
    }

    /**
     * Returns a prefixed XML variable in the form #{prefix.property}.
     *
     * @param prefix The prefix, which should include a ".".
     * @return The prefixed XML variable string.
     */
    public String variables(String prefix) {
        return "#{" + property(prefix) + jdbcTypeVariables().orElse(Normal.EMPTY)
                + javaTypeVariables().orElse(Normal.EMPTY) + typeHandlerVariables().orElse(Normal.EMPTY)
                + numericScaleVariables().orElse(Normal.EMPTY) + Symbol.BRACE_RIGHT;
    }

    /**
     * Gets the Java type variable string, e.g., ", javaType=java.lang.String".
     *
     * @return An {@link Optional} containing the Java type variable string.
     */
    public Optional<String> javaTypeVariables() {
        Class<?> javaType = this.javaType();
        if (javaType != null) {
            return Optional.of(", javaType=" + javaType.getName());
        }
        return Optional.empty();
    }

    /**
     * Gets the database type variable string, e.g., ", jdbcType=VARCHAR".
     *
     * @return An {@link Optional} containing the database type variable string.
     */
    public Optional<String> jdbcTypeVariables() {
        if (this.jdbcType != null && this.jdbcType != JdbcType.UNDEFINED) {
            return Optional.of(", jdbcType=" + jdbcType);
        }
        return Optional.empty();
    }

    /**
     * Gets the type handler variable string, e.g., ", typeHandler=XXTypeHandler".
     *
     * @return An {@link Optional} containing the type handler variable string, or empty when no explicit handler is
     *         configured.
     */
    public Optional<String> typeHandlerVariables() {
        if (this.typeHandler != null) {
            return Optional.of(", typeHandler=" + typeHandler.getName());
        }
        return Optional.empty();
    }

    /**
     * Gets the numeric scale variable string, e.g., ", numericScale=2".
     *
     * @return An {@link Optional} containing the numeric scale variable string.
     */
    public Optional<String> numericScaleVariables() {
        if (StringKit.isNotEmpty(this.numericScale)) {
            return Optional.of(", numericScale=" + numericScale);
        }
        return Optional.empty();
    }

    /**
     * Returns a string in the format "column AS property". No alias is used if column and property are the same.
     *
     * @return The "column AS property" string.
     */
    public String columnAsProperty() {
        return columnAsProperty(Normal.EMPTY);
    }

    /**
     * Returns a string in the format "column AS prefix.property".
     *
     * @param prefix The prefix, which should include a ".".
     * @return The "column AS prefix.property" string.
     */
    public String columnAsProperty(String prefix) {
        // When comparing column and property, ignore delimiters (e.g., `order` in MySQL should be treated as the same
        // as the field 'order').
        String column = column();
        Matcher matcher = DELIMITER.matcher(column());
        if (matcher.find()) {
            column = matcher.group(1);
        }
        if (!Objects.equals(column, property(prefix))) {
            return column() + " AS " + property(prefix);
        }
        return column();
    }

    /**
     * Returns a string in the format "column = #{property}".
     *
     * @return The "column = #{property}" string.
     */
    public String columnEqualsProperty() {
        return columnEqualsProperty(Normal.EMPTY);
    }

    /**
     * Returns a prefixed string in the format "column = #{prefix.property}".
     *
     * @param prefix The prefix, which should include a ".".
     * @return The "column = #{prefix.property}" string.
     */
    public String columnEqualsProperty(String prefix) {
        return column() + " = " + variables(prefix);
    }

    /**
     * Returns a string in the format "property != null".
     *
     * @return The "property != null" string.
     */
    public String notNullTest() {
        return notNullTest(Normal.EMPTY);
    }

    /**
     * Returns a prefixed string in the format "prefix.property != null".
     *
     * @param prefix The prefix, which should include a ".".
     * @return The "prefix.property != null" string.
     */
    public String notNullTest(String prefix) {
        return property(prefix) + " != null";
    }

    /**
     * Returns "property != null and property != ''" for String types; otherwise, same as `notNullTest`.
     *
     * @return The non-empty check string.
     */
    public String notEmptyTest() {
        return notEmptyTest(Normal.EMPTY);
    }

    /**
     * Returns "prefix.property != null and prefix.property != ''" for String types; otherwise, same as `notNullTest`.
     *
     * @param prefix The prefix, which should include a ".".
     * @return The non-empty check string.
     */
    public String notEmptyTest(String prefix) {
        if (fieldMeta().getType() == String.class) {
            return notNullTest(prefix) + " and " + property(prefix) + " != \'\' ";
        }
        return notNullTest();
    }

    /**
     * Checks if a primary key strategy is set for this column.
     *
     * @return {@code true} if a primary key strategy is set, {@code false} otherwise.
     */
    public boolean hasPrimaryKeyStrategy() {
        return id && (useGeneratedKeys || (afterSql != null && !afterSql.isEmpty())
                || (genId != null && genId != GenId.NULL.class));
    }

    /**
     * Compares this MapperColumn with another object for equality.
     *
     * @param o The object to compare with.
     * @return {@code true} if the objects are equal, {@code false} otherwise.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o)
            return true;
        if (!(o instanceof ColumnMeta that))
            return false;
        return column.equals(that.column);
    }

    /**
     * Computes the hash code for this object.
     *
     * @return The hash code.
     */
    @Override
    public int hashCode() {
        return Objects.hash(column);
    }

    /**
     * Returns a string representation in the format "column = #{property}".
     *
     * @return The string representation.
     */
    @Override
    public String toString() {
        return columnEqualsProperty();
    }

}
