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
package org.miaixz.bus.mapper.dialect;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.logger.Logger;
import org.miaixz.bus.mapper.Charter.Behavior;
import org.miaixz.bus.mapper.feature.paging.Pageable;
import org.miaixz.bus.mapper.feature.schema.ColumnSnapshot;
import org.miaixz.bus.mapper.feature.schema.SqlTypeDescriptor;
import org.miaixz.bus.mapper.feature.schema.SqlTypeDescriptor.Comparison;
import org.miaixz.bus.mapper.parsing.ColumnMeta;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Dameng database dialect.
 *
 * <p>
 * All supported server modes share the Dameng SQL syntax. Only a live connection can identify the active
 * {@code COMPATIBLE_MODE}, independently of the JDBC driver's compatibility settings.
 * </p>
 *
 * @author Kimi Liu
 */
public class Dameng extends AbstractDialect {

    /**
     * Dameng keywords that need delimiters when used as mapped physical column names.
     */
    private static final Set<String> DELIMITED_COLUMNS = Set.of(
            "CATEGORY",
            "COMMENT",
            "COMMITTED",
            "DOMAIN",
            "NEXT",
            "ONCE",
            "OVERLAY",
            "POLICY",
            "REFERENCE",
            "SCHEMA");

    /**
     * Temporal types whose comparison may depend on the server mode.
     */
    private static final Set<String> TEMPORAL_TYPES = Set.of("DATE", "TIMESTAMP", "DATETIME");

    /**
     * Creates a stateless Dameng dialect shared across connections.
     */
    public Dameng() {
        super("Dameng", "jdbc:dm:");
    }

    /**
     * Reads the effective in-memory setting without modifying the shared URL dialect or the caller's connection.
     *
     * @param connection active Dameng connection
     * @return the detected mode, or {@code null} when unavailable or unsupported
     */
    public Mode detectMode(Connection connection) {
        try (var statement = connection.createStatement()) {
            try {
                statement.setQueryTimeout(3);
            } catch (SQLFeatureNotSupportedException ignored) {
                // Some drivers only support connection-level timeouts.
            }
            try (var result = statement.executeQuery("SELECT SF_GET_PARA_VALUE(2, 'COMPATIBLE_MODE') FROM DUAL")) {
                if (!result.next()) {
                    return null;
                }
                int value = result.getInt(1);
                return result.wasNull() ? null : Mode.fromValue(value);
            }
        } catch (SQLException e) {
            Logger.debug(false, "Mapper", "Unable to read Dameng COMPATIBLE_MODE, SQLState={}", e.getSQLState());
        }
        return null;
    }

    /**
     * Delimits mapped Dameng keywords while preserving the configured spelling.
     *
     * @param name physical column name
     * @return the rendered column name
     */
    @Override
    public String column(String name) {
        return name != null && DELIMITED_COLUMNS.contains(StringKit.toUpperCase(name, Locale.ROOT))
                ? Symbol.DOUBLE_QUOTES + name + Symbol.DOUBLE_QUOTES
                : name;
    }

    /**
     * Enables keyword delimiters when the framework generates mapper SQL.
     *
     * @return true for Dameng
     */
    @Override
    public boolean rendersColumns() {
        return true;
    }

    /**
     * Requests the primary key by column name because the default JDBC return value is ROWID.
     *
     * @return true for Dameng
     */
    @Override
    public boolean requiresGeneratedKeyColumns() {
        return true;
    }

    /**
     * Applies the same identifier delimiters to generated schema statements.
     *
     * @param identifier physical identifier
     * @return the rendered identifier
     */
    @Override
    protected String identifier(String identifier) {
        return column(identifier);
    }

    /**
     * Returns the UPSERT family used by Dameng in this framework.
     *
     * @return {@link Behavior#MERGE_USING_DUAL}
     */
    @Override
    public Behavior getUpsertType() {
        return Behavior.MERGE_USING_DUAL;
    }

    /**
     * Returns the database behavior set advertised by this dialect.
     *
     * @return the supported behavior set
     */
    @Override
    public EnumSet<Behavior> types() {
        return schemaTypes(getUpsertType());
    }

    /**
     * Reports the native column default removal supported by this dialect.
     *
     * @return true when an ALTER COLUMN DROP DEFAULT statement can be generated
     */
    @Override
    protected boolean supportsStandardColumnDefault() {
        return true;
    }

    /**
     * Restores a named check constraint from a single catalogue definition in this dialect.
     *
     * @param table      physical table receiving the check
     * @param name       actual constraint name
     * @param definition complete CHECK clause from the database catalogue
     * @return native DDL for the named constraint
     */
    @Override
    public String restoreCheck(TableMeta table, String name, String definition) {
        return standardRestoreCheck(table, name, definition);
    }

    /**
     * Resolves the SQL type descriptor used by this dialect for the supplied mapper column.
     *
     * @param column the mapper column metadata
     * @return the SQL type descriptor for the column
     */
    @Override
    public SqlTypeDescriptor resolveType(ColumnMeta column) {
        return oracleType(column);
    }

    /**
     * Detects the mode once per temporal snapshot and checks VARCHAR capacities and Oracle-mode TIMESTAMP(0) columns in
     * a single dictionary lookup.
     *
     * @param connection active Dameng connection
     * @param table      mapped table
     * @return column snapshots with confirmed length units and zero fractional seconds where applicable
     * @throws SQLException if the base JDBC metadata cannot be read
     */
    @Override
    public List<ColumnSnapshot> readColumns(Connection connection, TableMeta table) throws SQLException {
        var columns = super.readColumns(connection, table);
        var types = new HashMap<String, SqlTypeDescriptor>();
        Mode mode = null;
        boolean modeChecked = false;
        boolean hasTimestamp = false;
        for (var column : columns) {
            var type = column.type();
            if ("VARCHAR2".equalsIgnoreCase(type.typeName()) || "VARCHAR".equalsIgnoreCase(type.typeName())) {
                type.lengthUnit(SqlTypeDescriptor.LengthUnit.UNKNOWN);
                if (type.length() != null && type.length() > 0) {
                    types.put(column.name(), type);
                }
            } else if (TEMPORAL_TYPES.contains(type.normalizedTypeName())) {
                if (!modeChecked) {
                    mode = detectMode(connection);
                    modeChecked = true;
                }
                var temporal = new DamengType(type, mode);
                column.type(temporal);
                if (mode == Mode.ORACLE && "TIMESTAMP".equalsIgnoreCase(type.typeName())) {
                    types.put(column.name(), temporal);
                    hasTimestamp = true;
                }
            }
        }
        if (types.isEmpty()) {
            return columns;
        }
        var target = metadataTarget(connection.getMetaData(), table);
        String timestampFilter = hasTimestamp ? " OR (DATA_TYPE = 'TIMESTAMP' AND DATA_SCALE = 0)" : "";
        try (var statement = connection.prepareStatement("""
                SELECT COLUMN_NAME, DATA_TYPE, DATA_SCALE, CHAR_USED, CHAR_LENGTH, DATA_LENGTH
                FROM ALL_TAB_COLUMNS
                WHERE OWNER = ? AND TABLE_NAME = ?
                  AND ((DATA_TYPE IN ('VARCHAR2', 'VARCHAR') AND SF_GET_LENGTH_IN_CHAR() = 0)%s)
                """.formatted(timestampFilter))) {
            statement.setString(1, target.schema());
            statement.setString(2, target.table());
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    var type = types.get(rows.getString("COLUMN_NAME"));
                    if (type == null) {
                        continue;
                    }
                    int scale = rows.getInt("DATA_SCALE");
                    if (rows.wasNull()) {
                        continue;
                    }
                    if ("TIMESTAMP".equals(rows.getString("DATA_TYPE"))) {
                        if (scale == 0 && "TIMESTAMP".equalsIgnoreCase(type.typeName())) {
                            type.scale(0);
                        }
                        continue;
                    }
                    if (type.length() == null || type.length() != rows.getInt("CHAR_LENGTH")) {
                        continue;
                    }
                    int bytes = rows.getInt("DATA_LENGTH");
                    String unit = rows.getString("CHAR_USED");
                    if (bytes < type.length()) {
                        continue;
                    }
                    // Some DM8 versions report CHAR_USED = B even for a column declared with CHAR semantics.
                    if (scale == 7 || "C".equals(unit)) {
                        type.lengthUnit(SqlTypeDescriptor.LengthUnit.CHARACTER);
                    } else if (scale == 0 && "B".equals(unit) && bytes == type.length()) {
                        type.lengthUnit(SqlTypeDescriptor.LengthUnit.BYTE);
                    }
                }
            }
        } catch (SQLException e) {
            for (var type : types.values()) {
                if ("TIMESTAMP".equalsIgnoreCase(type.typeName())) {
                    type.scale(null);
                } else {
                    type.lengthUnit(SqlTypeDescriptor.LengthUnit.UNKNOWN);
                }
            }
            Logger.debug(false, "Mapper", "Unable to verify Dameng column metadata, SQLState={}", e.getSQLState());
        }
        return columns;
    }

    /**
     * Compares an implicit VARCHAR2 length in bytes only when the dictionary confirms byte semantics.
     *
     * @param expected entity type
     * @param actual   JDBC column type
     * @return the capacity comparison without changing the generated column definition
     */
    @Override
    public Comparison compareLength(SqlTypeDescriptor expected, SqlTypeDescriptor actual) {
        if ("VARCHAR2".equals(expected.typeName()) && expected.nativeDefinition() == null
                && expected.lengthUnit() == SqlTypeDescriptor.LengthUnit.UNKNOWN && expected.length() != null
                && expected.length() > 0 && actual.lengthUnit() == SqlTypeDescriptor.LengthUnit.BYTE
                && "VARCHAR".equals(actual.normalizedTypeName())) {
            expected = SqlTypeDescriptor.of("VARCHAR2").length(expected.length())
                    .lengthUnit(SqlTypeDescriptor.LengthUnit.BYTE);
        }
        return super.compareLength(expected, actual);
    }

    /**
     * Recognizes Dameng timestamp aliases while preserving ambiguous Oracle-mode DATE metadata.
     *
     * @param expected entity type
     * @param actual   JDBC column type
     * @return the type comparison for the active server mode
     */
    @Override
    public Comparison compareType(SqlTypeDescriptor expected, SqlTypeDescriptor actual) {
        Comparison comparison = super.compareType(expected, actual);
        if (comparison != Comparison.DIFFERENT) {
            return comparison;
        }
        String left = expected.normalizedTypeName();
        String right = actual.normalizedTypeName();
        // Dropping time zone semantics is unsafe even when the server mode is known.
        if (TEMPORAL_TYPES.contains(left) && ("TIMESTAMP WITH TIME ZONE".equals(right)
                || "DATETIME WITH TIME ZONE".equals(right) || "TIMESTAMP WITH LOCAL TIME ZONE".equals(right)
                || "DATETIME WITH LOCAL TIME ZONE".equals(right))) {
            return Comparison.UNKNOWN;
        }
        Mode mode = actual instanceof DamengType type ? type.mode : null;
        if (mode == null) {
            // An unresolved server mode cannot safely authorize a conversion between temporal aliases.
            return TEMPORAL_TYPES.contains(left) && TEMPORAL_TYPES.contains(right) ? Comparison.UNKNOWN : comparison;
        }
        if ("TIMESTAMP".equals(left) && "DATETIME".equals(right)
                || "DATETIME".equals(left) && "TIMESTAMP".equals(right)) {
            return Comparison.SAME;
        }
        if ("DATE".equals(left) && ("TIMESTAMP".equals(right) || "DATETIME".equals(right))) {
            // Only Oracle-mode TIMESTAMP(0) confirms DATE equivalence. Converting other timestamps can lose time.
            return mode == Mode.ORACLE && "TIMESTAMP".equals(right) && Integer.valueOf(0).equals(actual.scale())
                    ? Comparison.SAME
                    : Comparison.UNKNOWN;
        }
        return comparison;
    }

    /**
     * Builds the DDL used to add a column to an existing table.
     *
     * @param table  the mapper table metadata
     * @param column the mapper column metadata
     * @return the generated add-column SQL
     */
    @Override
    public String addColumn(TableMeta table, ColumnMeta column) {
        return oracleAddColumn(table, column);
    }

    /**
     * Changes nullability without redefining the existing type, length or precision.
     *
     * @param table        table containing the column
     * @param column       mapped column with the desired nullability
     * @param actualColumn existing column snapshot, unused for a nullability-only alteration
     * @return Dameng ALTER TABLE statement for the requested nullability
     */
    @Override
    public String modifyColumnNullable(TableMeta table, ColumnMeta column, ColumnSnapshot actualColumn) {
        String nullable = nullableSql(column);
        return ALTER_TABLE + Symbol.SPACE + tableName(table) + " MODIFY (" + identifier(column.column())
                + (nullable.isEmpty() ? " NULL" : nullable) + Symbol.PARENTHESE_RIGHT;
    }

    /**
     * Builds the dialect-specific DDL used to replace or modify a column definition.
     *
     * @param table  the mapper table metadata
     * @param column the mapper column metadata
     * @return the generated column modification SQL
     */
    @Override
    protected String modifyColumn(TableMeta table, ColumnMeta column) {
        // Type, length and precision changes must preserve the existing nullability.
        return ALTER_TABLE + Symbol.SPACE + tableName(table) + " MODIFY (" + identifier(column.column()) + Symbol.SPACE
                + resolveType(column).definition() + Symbol.PARENTHESE_RIGHT;
    }

    /**
     * Returns the keyword used by Dameng to express row limits.
     *
     * @return the keyword {@code FETCH NEXT}
     */
    @Override
    public String getLimitKeyword() {
        return "FETCH NEXT";
    }

    /**
     * Builds a count query for Dameng by wrapping the original SQL as a subquery.
     *
     * @param originalSql the original SQL statement
     * @return the generated count SQL
     */
    @Override
    public String buildCountSql(String originalSql) {
        return "SELECT COUNT(*) FROM (" + originalSql + Symbol.PARENTHESE_RIGHT;
    }

    /**
     * Builds paginated SQL using Dameng's Oracle-compatible {@code OFFSET ... FETCH NEXT} syntax.
     *
     * @param originalSql the original SQL statement
     * @param pageable    the requested pagination information
     * @return the paginated SQL statement
     */
    @Override
    public String buildPaginationSql(String originalSql, Pageable pageable) {
        if (pageable.isUnpaged()) {
            return originalSql;
        }
        StringBuilder sql = new StringBuilder(originalSql.length() + 100);
        sql.append(originalSql);
        if (pageable.getOffset() > 0) {
            sql.append(" OFFSET ").append(pageable.getOffset()).append(" ROWS");
        }
        sql.append(" FETCH NEXT ").append(pageable.getPageSize()).append(" ROWS ONLY");
        return sql.toString();
    }

    /**
     * Keeps the mode on the actual column snapshot without retaining the connection or changing the shared dialect.
     */
    private static final class DamengType extends SqlTypeDescriptor {

        /**
         * Compatibility mode observed on the connection that supplied this column, or {@code null} if unknown.
         */
        private final Mode mode;

        /**
         * Copies the observed column type and associates it with the server's compatibility mode.
         *
         * @param source physical type reported for the column
         * @param mode   detected compatibility mode, or {@code null} if unavailable
         */
        private DamengType(SqlTypeDescriptor source, Mode mode) {
            this.mode = mode;
            jdbcType(source.jdbcType()).typeName(source.typeName()).length(source.length())
                    .lengthUnit(source.lengthUnit()).precision(source.precision()).scale(source.scale())
                    .nativeDefinition(source.nativeDefinition());
        }

    }

    /**
     * Supported Dameng server compatibility modes.
     */
    public enum Mode {

        /**
         * Native Dameng semantics.
         */
        NATIVE(0),

        /**
         * Oracle compatibility.
         */
        ORACLE(2),

        /**
         * MySQL compatibility.
         */
        MYSQL(4),

        /**
         * PostgreSQL compatibility.
         */
        POSTGRESQL(7);

        /**
         * Numeric setting reported by the server.
         */
        private final int value;

        /**
         * Associates this mode with a server setting.
         *
         * @param value numeric {@code COMPATIBLE_MODE} setting
         */
        Mode(int value) {
            this.value = value;
        }

        /**
         * Resolves a server setting without assuming a default for unrecognized values.
         *
         * @param value numeric {@code COMPATIBLE_MODE} setting
         * @return matching mode, or {@code null} if unsupported
         */
        private static Mode fromValue(int value) {
            for (Mode mode : values()) {
                if (mode.value == value) {
                    return mode;
                }
            }
            return null;
        }

        /**
         * Returns the configuration value used to identify this mode.
         *
         * @return the numeric value of the server's {@code COMPATIBLE_MODE} parameter
         */
        public int value() {
            return value;
        }

    }

}
