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

import org.miaixz.bus.mapper.Charter.Behavior;
import org.miaixz.bus.mapper.Charter.Modify;
import org.miaixz.bus.mapper.feature.paging.Pageable;
import org.miaixz.bus.mapper.feature.schema.ColumnSnapshot;
import org.miaixz.bus.mapper.feature.schema.SqlTypeDescriptor;
import org.miaixz.bus.mapper.parsing.ColumnMeta;
import org.miaixz.bus.mapper.parsing.IndexMeta;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Dialect implementation for IBM DB2 databases.
 *
 * <p>
 * This dialect uses {@code OFFSET ... FETCH FIRST} pagination and maps UPSERT handling to the
 * {@code MERGE_USING_VALUES} family.
 * </p>
 *
 * @author Kimi Liu
 */
public class Db2 extends AbstractDialect {

    /**
     * Reads Db2 LUW index ownership independently of the table's schema.
     */
    private static final String INDEX_OWNER = """
            SELECT TABSCHEMA, TABNAME FROM SYSCAT.INDEXES WHERE INDSCHEMA = ? AND INDNAME = ?
            """;

    /**
     * Reads the equivalent catalogue on Db2 for z/OS.
     */
    private static final String ZOS_INDEX_OWNER = """
            SELECT RTRIM(TBCREATOR), RTRIM(TBNAME)
              FROM SYSIBM.SYSINDEXES WHERE CREATOR = ? AND NAME = ?
            """;

    /**
     * Creates the DB2 dialect.
     */
    public Db2() {
        super("DB2", "jdbc:db2:");
    }

    /**
     * Returns the UPSERT family used by DB2 in this framework.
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
     * Resolves the Db2 current schema that owns an unqualified index name.
     *
     * @param connection active database connection
     * @param target     physical coordinates of the indexed table
     * @return current schema read from the connection
     * @throws SQLException when the current schema cannot be read
     */
    @Override
    protected String indexSchema(Connection connection, MetadataTarget target) throws SQLException {
        return db2IndexSchema(connection);
    }

    /**
     * Checks index ownership in the current schema using the Db2 LUW or z/OS system catalogue.
     *
     * @param connection active database connection
     * @param table      target of the proposed index
     * @param index      proposed index definition
     * @throws SQLException when another table owns the name or the catalogue cannot be read
     */
    @Override
    public void validateIndexName(Connection connection, TableMeta table, IndexMeta index) throws SQLException {
        String version = connection.getMetaData().getDatabaseProductVersion();
        validateIndexOwner(
                connection,
                table,
                index,
                version != null && version.startsWith("DSN") ? ZOS_INDEX_OWNER : INDEX_OWNER,
                true);
    }

    /**
     * Recognizes Db2 duplicate-object diagnostics for index creation.
     *
     * @param failure error reported by the index creation statement
     * @return whether the diagnostic indicates a possible index name collision
     */
    @Override
    public boolean isDuplicateIndexName(SQLException failure) {
        return "42710".equals(failure.getSQLState()) || super.isDuplicateIndexName(failure);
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
        return commonType(column, "INTEGER", "TIMESTAMP", "TIMESTAMP", "BLOB", "CLOB", "DECIMAL");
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
        return modifyColumn(table, column, Modify.SET_DATA_TYPE);
    }

    /**
     * Builds paginated SQL using the DB2 {@code OFFSET ... FETCH FIRST} syntax.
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
        sql.append(" FETCH FIRST ").append(pageable.getPageSize()).append(" ROWS ONLY");
        return sql.toString();
    }

    /**
     * Reads CURRENT SCHEMA for unqualified Db2 index DDL.
     *
     * @param connection active Db2 connection
     * @return the current schema special register value
     * @throws SQLException when the default index owner cannot be read
     */
    static String db2IndexSchema(Connection connection) throws SQLException {
        try (var query = connection.createStatement(); var rows = query.executeQuery("VALUES CURRENT SCHEMA")) {
            if (rows.next() && rows.getString(1) != null)
                return rows.getString(1).stripTrailing();
        }
        throw new SQLException("Db2 current schema is unavailable for index initialization");
    }

}
