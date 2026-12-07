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

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.mapper.Charter.Behavior;
import org.miaixz.bus.mapper.Charter.Modify;
import org.miaixz.bus.mapper.feature.paging.Pageable;
import org.miaixz.bus.mapper.feature.schema.SqlTypeDescriptor;
import org.miaixz.bus.mapper.parsing.ColumnMeta;
import org.miaixz.bus.mapper.parsing.IndexMeta;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Dialect implementation for Informix databases.
 *
 * <p>
 * Informix supports multiple JDBC URL prefixes, uses {@code SKIP/FIRST} pagination, and maps UPSERT handling to the
 * {@code MERGE_USING_VALUES} family in this framework.
 * </p>
 *
 * @author Kimi Liu
 */
public class Informix extends AbstractDialect {

    /**
     * Reads whether the connected database uses ANSI owner-qualified names.
     */
    private static final String INDEX_SCHEMA = """
            SELECT is_ansi, USER FROM sysmaster:sysdatabases WHERE name = DBINFO('dbname')
            """;

    /**
     * Reads an index owner in an ANSI database.
     */
    private static final String ANSI_INDEX_OWNER = """
            SELECT t.owner, t.tabname FROM sysindexes i JOIN systables t ON t.tabid = i.tabid
            WHERE i.owner = ? AND i.idxname = ?
            """;

    /**
     * Reads an index owner in a database with unqualified index names.
     */
    private static final String INDEX_OWNER = """
            SELECT t.owner, t.tabname FROM sysindexes i JOIN systables t ON t.tabid = i.tabid WHERE i.idxname = ?
            """;

    /**
     * Creates the Informix dialect.
     */
    public Informix() {
        super("Informix", "jdbc:informix-sqli:");
    }

    /**
     * Resolves Informix URLs that use either the standard or legacy JDBC prefix.
     *
     * @param jdbcUrl the JDBC URL to inspect
     * @return this dialect if the URL belongs to Informix, or {@code null} otherwise
     */
    @Override
    public Dialect resolve(String jdbcUrl) {
        if (jdbcUrl == null) {
            return null;
        }
        String lower = StringKit.toLowerCase(jdbcUrl);
        return lower.startsWith("jdbc:informix-sqli:") || lower.startsWith("jdbc:ids:") ? this : null;
    }

    /**
     * Returns the UPSERT family used by Informix in this framework.
     *
     * @return {@link Behavior#MERGE_USING_VALUES}
     */
    @Override
    public Behavior getUpsertType() {
        return Behavior.MERGE_USING_VALUES;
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
     * Determines whether the Informix database uses owner-scoped or database-wide index names.
     *
     * @param connection active database connection
     * @param target     physical coordinates of the indexed table
     * @return the session owner in ANSI mode, or {@code null} for database-wide names
     * @throws SQLException when the database naming mode cannot be read
     */
    @Override
    protected String indexSchema(Connection connection, MetadataTarget target) throws SQLException {
        try (var query = connection.createStatement(); var rows = query.executeQuery(INDEX_SCHEMA)) {
            if (rows.next())
                return rows.getInt(1) == 0 ? null : rows.getString(2).stripTrailing();
        }
        throw new SQLException("Informix database owner scope is unavailable for index initialization");
    }

    /**
     * Checks Informix index ownership within the ANSI owner scope or the database-wide namespace.
     *
     * @param connection active database connection
     * @param table      target of the proposed index
     * @param index      proposed index definition
     * @throws SQLException when another table owns the name or the catalogue cannot be read
     */
    @Override
    public void validateIndexName(Connection connection, TableMeta table, IndexMeta index) throws SQLException {
        MetadataTarget target = metadataTarget(connection.getMetaData(), table);
        boolean ansi = indexSchema(connection, target) != null;
        validateIndexOwner(connection, table, index, ansi ? ANSI_INDEX_OWNER : INDEX_OWNER, ansi);
    }

    /**
     * Recognizes Informix duplicate-index diagnostics for index creation.
     *
     * @param failure error reported by the index creation statement
     * @return whether the error indicates an existing index name
     */
    @Override
    public boolean isDuplicateIndexName(SQLException failure) {
        return failure.getErrorCode() == -316 || super.isDuplicateIndexName(failure);
    }

    /**
     * Resolves the SQL type descriptor used by this dialect for the supplied mapper column.
     *
     * @param column the mapper column metadata
     * @return the SQL type descriptor for the column
     */
    @Override
    public SqlTypeDescriptor resolveType(ColumnMeta column) {
        return commonType(
                column,
                "INTEGER",
                "DATETIME YEAR TO FRACTION",
                "DATETIME YEAR TO FRACTION",
                "BYTE",
                "TEXT",
                "DECIMAL");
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
        return "ALTER TABLE " + tableName(table) + " ADD (" + columnDefinition(column) + Symbol.PARENTHESE_RIGHT;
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
        return modifyColumn(table, column, Modify.MODIFY_PARENTHESES);
    }

    /**
     * Returns the Informix keyword used for row limits.
     *
     * @return the keyword {@code FIRST}
     */
    @Override
    public String getLimitKeyword() {
        return "FIRST";
    }

    /**
     * Returns the Informix keyword used for row offsets.
     *
     * @return the keyword {@code SKIP}
     */
    @Override
    public String getOffsetKeyword() {
        return "SKIP";
    }

    /**
     * Builds paginated SQL by injecting Informix {@code SKIP/FIRST} clauses after the {@code SELECT} keyword.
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
            if (pageable.getOffset() > 0) {
                sql.append(" SKIP ").append(pageable.getOffset());
            }
            sql.append(" FIRST ").append(pageable.getPageSize());
            sql.append(originalSql.substring(selectIndex + 6));
        } else {
            sql.append(originalSql);
        }
        return sql.toString();
    }

}
