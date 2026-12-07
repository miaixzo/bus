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
import java.util.EnumSet;
import java.util.List;

import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.mapper.Charter.Behavior;
import org.miaixz.bus.mapper.feature.paging.Pageable;
import org.miaixz.bus.mapper.feature.schema.ColumnSnapshot;
import org.miaixz.bus.mapper.feature.schema.SqlTypeDescriptor;
import org.miaixz.bus.mapper.parsing.ColumnMeta;
import org.miaixz.bus.mapper.parsing.IndexMeta;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Dialect implementation for Firebird databases.
 *
 * <p>
 * This dialect uses Firebird {@code FIRST/SKIP} pagination and maps UPSERT handling to the {@code UPDATE_OR_INSERT}
 * family.
 * </p>
 *
 * @author Kimi Liu
 */
public class Firebird extends AbstractDialect {

    /**
     * Resolves an index anywhere in the Firebird database.
     */
    private static final String INDEX_OWNER = """
            SELECT CAST(NULL AS VARCHAR(63)), TRIM(TRAILING FROM RDB$RELATION_NAME)
              FROM RDB$INDICES WHERE RDB$INDEX_NAME = ?
            """;

    /**
     * Finds indexes which cannot be accepted as a normal active ascending index.
     */
    private static final String INCOMPLETE_INDEXES = """
            SELECT TRIM(TRAILING FROM RDB$INDEX_NAME) FROM RDB$INDICES WHERE RDB$RELATION_NAME = ?
               AND (COALESCE(RDB$INDEX_INACTIVE, 0) <> 0 OR COALESCE(RDB$INDEX_TYPE, 0) <> 0
                    OR RDB$EXPRESSION_SOURCE IS NOT NULL)
            """;

    /**
     * Creates the Firebird dialect.
     */
    public Firebird() {
        super("Firebird", "jdbc:firebirdsql:");
    }

    /**
     * Returns the UPSERT family used by Firebird in this framework.
     *
     * @return {@link Behavior#UPDATE_OR_INSERT}
     */
    @Override
    public Behavior getUpsertType() {
        return Behavior.UPDATE_OR_INSERT;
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
     * Reads Firebird index metadata and marks inactive, descending and expression indexes as incomplete.
     *
     * @param connection active database connection
     * @param table      physical table to inspect
     * @return table indexes with unsupported definitions marked incomplete
     * @throws SQLException when index metadata cannot be read
     */
    @Override
    public List<IndexMeta> readIndexes(Connection connection, TableMeta table) throws SQLException {
        List<IndexMeta> indexes = super.readIndexes(connection, table);
        if (indexes.isEmpty())
            return indexes;
        MetadataTarget target = metadataTarget(connection.getMetaData(), table);
        try (var query = connection.prepareStatement(INCOMPLETE_INDEXES)) {
            query.setString(1, target.table());
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    String name = rows.getString(1);
                    indexes.stream().filter(index -> name.equals(index.name()))
                            .forEach(index -> index.columns().clear());
                }
            }
        }
        return indexes;
    }

    /**
     * Checks the database-wide Firebird index namespace for another table using the proposed name.
     *
     * @param connection active database connection
     * @param table      target of the proposed index
     * @param index      proposed index definition
     * @throws SQLException when another table owns the name or the catalogue cannot be read
     */
    @Override
    public void validateIndexName(Connection connection, TableMeta table, IndexMeta index) throws SQLException {
        validateIndexOwner(connection, table, index, INDEX_OWNER, false);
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
        return commonType(column, "INTEGER", "TIMESTAMP", "TIMESTAMP", "BLOB", "BLOB SUB_TYPE TEXT", "DECIMAL");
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
        return "ALTER TABLE " + tableName(table) + " ADD " + columnDefinition(column);
    }

    /**
     * Builds the DDL used to change the nullable flag for a column.
     *
     * @param table        the mapper table metadata
     * @param column       the mapper column metadata
     * @param actualColumn the column metadata currently present in the database
     * @return the generated nullable-change SQL
     */
    @Override
    public String modifyColumnNullable(TableMeta table, ColumnMeta column, ColumnSnapshot actualColumn) {
        return alterColumnNullable(table, column);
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
        return "ALTER TABLE " + tableName(table) + " ALTER " + identifier(column.column()) + " TYPE "
                + resolveType(column).definition();
    }

    /**
     * Returns the Firebird keyword used for row limits.
     *
     * @return the keyword {@code FIRST}
     */
    @Override
    public String getLimitKeyword() {
        return "FIRST";
    }

    /**
     * Returns the Firebird keyword used for row offsets.
     *
     * @return the keyword {@code SKIP}
     */
    @Override
    public String getOffsetKeyword() {
        return "SKIP";
    }

    /**
     * Builds paginated SQL by injecting Firebird {@code FIRST/SKIP} clauses after the {@code SELECT} keyword.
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
        int selectIndex = StringKit.toUpperCase(originalSql).indexOf("SELECT");
        if (selectIndex >= 0) {
            sql.append(originalSql, 0, selectIndex + 6);
            sql.append(" FIRST ").append(pageable.getPageSize());
            if (pageable.getOffset() > 0) {
                sql.append(" SKIP ").append(pageable.getOffset());
            }
            sql.append(originalSql.substring(selectIndex + 6));
        } else {
            sql.append(originalSql);
        }
        return sql.toString();
    }

}
