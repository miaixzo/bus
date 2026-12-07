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
 * Dialect implementation for IBM AS/400 databases.
 *
 * <p>
 * This dialect uses {@code OFFSET ... FETCH FIRST} pagination and maps UPSERT handling to the
 * {@code MERGE_USING_VALUES} family.
 * </p>
 *
 * @author Kimi Liu
 */
public class AS400 extends AbstractDialect {

    /**
     * Reads Db2 for i index ownership from the SQL catalogue.
     */
    private static final String INDEX_OWNER = """
            SELECT TABLE_SCHEMA, TABLE_NAME FROM QSYS2.SYSINDEXES WHERE INDEX_SCHEMA = ? AND INDEX_NAME = ?
            """;

    /**
     * Creates the AS/400 dialect.
     */
    public AS400() {
        super("AS400", "jdbc:as400:");
    }

    /**
     * Returns the UPSERT family used by AS/400 in this framework.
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
     * Resolves the Db2 for i session schema used for an unqualified index name.
     *
     * @param connection active database connection
     * @param target     physical coordinates of the indexed table
     * @return current schema read from the connection
     * @throws SQLException when the current schema cannot be read
     */
    @Override
    protected String indexSchema(Connection connection, MetadataTarget target) throws SQLException {
        return Db2.db2IndexSchema(connection);
    }

    /**
     * Checks the Db2 for i SQL catalogue for another table using the name in the current index schema.
     *
     * @param connection active database connection
     * @param table      target of the proposed index
     * @param index      proposed index definition
     * @throws SQLException when another table owns the name or the catalogue cannot be read
     */
    @Override
    public void validateIndexName(Connection connection, TableMeta table, IndexMeta index) throws SQLException {
        validateIndexOwner(connection, table, index, INDEX_OWNER, true);
    }

    /**
     * Recognizes Db2 for i duplicate-object diagnostics for index creation.
     *
     * @param failure error reported by the index creation statement
     * @return whether the diagnostic indicates a possible index name collision
     */
    @Override
    public boolean isDuplicateIndexName(SQLException failure) {
        return "42710".equals(failure.getSQLState()) || super.isDuplicateIndexName(failure);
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
     * Builds paginated SQL using the AS/400 {@code OFFSET ... FETCH FIRST} syntax.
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

}
