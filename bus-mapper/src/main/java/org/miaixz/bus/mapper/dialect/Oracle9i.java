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

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.mapper.Charter.Behavior;
import org.miaixz.bus.mapper.feature.paging.Pageable;
import org.miaixz.bus.mapper.feature.schema.SqlTypeDescriptor;
import org.miaixz.bus.mapper.parsing.ColumnMeta;
import org.miaixz.bus.mapper.parsing.IndexMeta;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Dialect implementation for legacy Oracle 9i style pagination.
 *
 * <p>
 * This dialect uses a {@code ROWNUM} wrapping strategy for pagination and maps UPSERT handling to the
 * {@code MERGE_USING_DUAL} family.
 * </p>
 *
 * @author Kimi Liu
 */
public class Oracle9i extends AbstractDialect {

    /**
     * Oracle 9i shares the Oracle catalogue and index naming rules.
     */
    private static final Oracle INDEX_DIALECT = new Oracle();

    /**
     * Creates the Oracle 9i dialect.
     */
    public Oracle9i() {
        super("Oracle9i", "jdbc:oracle:");
    }

    /**
     * Returns the UPSERT family used by Oracle 9i in this framework.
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
     * Resolves the physical index name in the Oracle session schema that owns an unqualified index.
     *
     * @param connection active database connection
     * @param table      target of the proposed index
     * @param index      proposed index definition
     * @return physical index name and its owning schema
     * @throws SQLException when the identifier rules or current schema cannot be read
     */
    @Override
    public IndexName indexName(Connection connection, TableMeta table, IndexMeta index) throws SQLException {
        return INDEX_DIALECT.indexName(connection, table, index);
    }

    /**
     * Reads Oracle index definitions owned by the current schema for the target table.
     *
     * @param connection active database connection
     * @param table      physical table to inspect
     * @return indexes with invalid or unsupported definitions marked incomplete
     * @throws SQLException when index metadata cannot be read
     */
    @Override
    public List<IndexMeta> readIndexes(Connection connection, TableMeta table) throws SQLException {
        return INDEX_DIALECT.readIndexes(connection, table);
    }

    /**
     * Checks the Oracle index schema for another table using the proposed index name.
     *
     * @param connection active database connection
     * @param table      target of the proposed index
     * @param index      proposed index definition
     * @throws SQLException when another table owns the name or the catalogue cannot be read
     */
    @Override
    public void validateIndexName(Connection connection, TableMeta table, IndexMeta index) throws SQLException {
        INDEX_DIALECT.validateIndexName(connection, table, index);
    }

    /**
     * Recognizes Oracle duplicate-object diagnostics for index creation.
     *
     * @param failure error reported by the index creation statement
     * @return whether an existing database object may occupy the index name
     */
    @Override
    public boolean isDuplicateIndexName(SQLException failure) {
        return INDEX_DIALECT.isDuplicateIndexName(failure);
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
     * Builds the dialect-specific DDL used to replace or modify a column definition.
     *
     * @param table  the mapper table metadata
     * @param column the mapper column metadata
     * @return the generated column modification SQL
     */
    @Override
    protected String modifyColumn(TableMeta table, ColumnMeta column) {
        return oracleModifyColumn(table, column);
    }

    /**
     * Returns the keyword used by Oracle 9i to express row limits.
     *
     * @return the keyword {@code ROWNUM}
     */
    @Override
    public String getLimitKeyword() {
        return "ROWNUM";
    }

    /**
     * Builds a count query for Oracle 9i by wrapping the original SQL as a subquery.
     *
     * @param originalSql the original SQL statement
     * @return the generated count SQL
     */
    @Override
    public String buildCountSql(String originalSql) {
        return "SELECT COUNT(*) FROM (" + originalSql + Symbol.PARENTHESE_RIGHT;
    }

    /**
     * Builds paginated SQL using a {@code ROWNUM} wrapper query.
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
        long startRow = pageable.getOffset();
        long endRow = startRow + pageable.getPageSize();
        StringBuilder sql = new StringBuilder(originalSql.length() + 200);
        sql.append("SELECT * FROM ( SELECT rownum AS rn__, inner__.* FROM ( ");
        sql.append(originalSql);
        sql.append(" ) inner__ WHERE rownum <= ").append(endRow);
        sql.append(" ) WHERE rn__ > ").append(startRow);
        return sql.toString();
    }

}
