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
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.mapper.Charter.Behavior;
import org.miaixz.bus.mapper.feature.paging.Pageable;
import org.miaixz.bus.mapper.feature.schema.SqlTypeDescriptor;
import org.miaixz.bus.mapper.parsing.ColumnMeta;
import org.miaixz.bus.mapper.parsing.IndexMeta;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Dialect implementation for Oracle databases.
 *
 * <p>
 * This dialect uses Oracle-style {@code OFFSET ... FETCH NEXT} pagination and maps UPSERT handling to the
 * {@code MERGE_USING_DUAL} family.
 * </p>
 *
 * @author Kimi Liu
 */
public class Oracle extends AbstractDialect {

    /**
     * Resolves the owner of an unqualified Oracle index name.
     */
    private static final String CURRENT_INDEX_SCHEMA = "SELECT SYS_CONTEXT('USERENV','CURRENT_SCHEMA') FROM DUAL";

    /**
     * Looks up a schema-scoped Oracle index, even when its table is owned by another schema.
     */
    private static final String INDEX_OWNER = """
            SELECT TABLE_OWNER, TABLE_NAME FROM ALL_INDEXES WHERE OWNER = ? AND INDEX_NAME = ?
            """;

    /**
     * Reads ordered Oracle index columns together with the native index type and validity.
     */
    private static final String INDEX_STATE = """
            SELECT i.INDEX_NAME, i.UNIQUENESS, i.STATUS, i.INDEX_TYPE, c.COLUMN_NAME, c.DESCEND
              FROM ALL_INDEXES i LEFT JOIN ALL_IND_COLUMNS c
                ON c.INDEX_OWNER = i.OWNER AND c.INDEX_NAME = i.INDEX_NAME
             WHERE i.OWNER = ? AND i.TABLE_OWNER = ? AND i.TABLE_NAME = ?
             ORDER BY i.INDEX_NAME, c.COLUMN_POSITION
            """;

    /**
     * Creates the Oracle dialect.
     */
    public Oracle() {
        super("Oracle", "jdbc:oracle:");
    }

    /**
     * Returns the UPSERT family used by Oracle in this framework.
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
     * Uses the session's current schema, which owns an unqualified CREATE INDEX name.
     *
     * @param connection active Oracle connection
     * @param target     the indexed table, which may be in a different schema
     * @return the current index schema
     * @throws SQLException when the current schema cannot be established
     */
    @Override
    protected String indexSchema(Connection connection, MetadataTarget target) throws SQLException {
        try (var query = connection.createStatement(); var rows = query.executeQuery(CURRENT_INDEX_SCHEMA)) {
            if (rows.next() && rows.getString(1) != null)
                return rows.getString(1);
        }
        throw new SQLException("Oracle current schema is unavailable for index initialization");
    }

    /**
     * Reads Oracle index definitions in the scope that an unqualified CREATE INDEX uses.
     *
     * @param connection active Oracle connection
     * @param table      physical table
     * @return indexes with unsupported or unusable definitions marked incomplete
     * @throws SQLException when the Oracle catalogue cannot be read
     */
    @Override
    public List<IndexMeta> readIndexes(Connection connection, TableMeta table) throws SQLException {
        MetadataTarget target = metadataTarget(connection.getMetaData(), table);
        var indexes = new LinkedHashMap<String, IndexMeta>();
        var incomplete = new HashSet<String>();
        try (var query = connection.prepareStatement(INDEX_STATE)) {
            query.setString(1, indexSchema(connection, target));
            query.setString(2, target.schema());
            query.setString(3, target.table());
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    String name = rows.getString(1);
                    boolean unique = "UNIQUE".equals(rows.getString(2));
                    var index = indexes.computeIfAbsent(name, key -> new IndexMeta().name(key).unique(unique));
                    String column = rows.getString(5);
                    if (!"VALID".equals(rows.getString(3)) || !"NORMAL".equals(rows.getString(4)) || column == null
                            || !"ASC".equals(rows.getString(6))) {
                        incomplete.add(name);
                    } else {
                        index.columns().add(column);
                    }
                }
            }
        }
        for (String name : incomplete)
            indexes.get(name).columns().clear();
        return new ArrayList<>(indexes.values());
    }

    /**
     * Checks Oracle's index owner namespace before applying index DDL.
     *
     * @param connection active Oracle connection
     * @param table      index target
     * @param index      mapped index name
     * @throws SQLException when another table already uses the name
     */
    @Override
    public void validateIndexName(Connection connection, TableMeta table, IndexMeta index) throws SQLException {
        validateIndexOwner(connection, table, index, INDEX_OWNER, true);
    }

    /**
     * Recognizes Oracle's duplicate database-object diagnostic.
     *
     * @param failure index creation error
     * @return whether the index name may already be in use
     */
    @Override
    public boolean isDuplicateIndexName(SQLException failure) {
        return failure.getErrorCode() == 955 || super.isDuplicateIndexName(failure);
    }

    /**
     * Resolves the SQL type descriptor used by this dialect for the supplied mapper column.
     *
     * @param column the mapper column metadata
     * @return the SQL type descriptor for the column
     */
    @Override
    public SqlTypeDescriptor resolveType(ColumnMeta column) {
        SqlTypeDescriptor type = oracleType(column);
        if ("VARCHAR2".equals(type.typeName()) && type.nativeDefinition() == null) {
            type.lengthUnit(SqlTypeDescriptor.LengthUnit.CHARACTER);
        }
        return type;
    }

    /**
     * Reads generic JDBC columns and supplements character capacities from Oracle ALL_TAB_COLUMNS. CHAR_USED determines
     * whether CHAR_LENGTH or DATA_LENGTH is authoritative; columns without native capacity evidence retain UNKNOWN
     * rather than assuming that bytes equal characters.
     *
     * @param connection the active Oracle connection
     * @param table      the mapped table whose owner and physical name are resolved using this connection
     * @return column snapshots with native character/byte capacity information when available
     * @throws java.sql.SQLException when JDBC or Oracle dictionary metadata cannot be read
     */
    @Override
    public java.util.List<org.miaixz.bus.mapper.feature.schema.ColumnSnapshot> readColumns(
            java.sql.Connection connection,
            TableMeta table) throws java.sql.SQLException {
        var columns = super.readColumns(connection, table);
        var rules = org.miaixz.bus.mapper.feature.identifier.IdentifierValidator
                .metadataRules(connection.getMetaData());
        String owner = table.schema() == null || table.schema().isBlank() ? connection.getSchema()
                : rules.key(table.schema());
        var parts = rules.parts(table.table());
        if (parts.size() > 1)
            owner = rules.key(parts.get(parts.size() - 2));
        for (var column : columns)
            if (column.type().length() != null)
                column.type().lengthUnit(SqlTypeDescriptor.LengthUnit.UNKNOWN);
        try (var statement = connection.prepareStatement(
                "SELECT COLUMN_NAME, CHAR_USED, CHAR_LENGTH, DATA_LENGTH FROM ALL_TAB_COLUMNS WHERE OWNER = ? AND TABLE_NAME = ?")) {
            statement.setString(1, owner);
            statement.setString(2, rules.key(parts.getLast()));
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    for (var column : columns) {
                        if (!column.name().equals(rows.getString("COLUMN_NAME")) || column.type().length() == null)
                            continue;
                        String unit = rows.getString("CHAR_USED");
                        if ("C".equals(unit))
                            column.type().length(rows.getInt("CHAR_LENGTH"))
                                    .lengthUnit(SqlTypeDescriptor.LengthUnit.CHARACTER);
                        else if ("B".equals(unit))
                            column.type().length(rows.getInt("DATA_LENGTH"))
                                    .lengthUnit(SqlTypeDescriptor.LengthUnit.BYTE);
                    }
                }
            }
        }
        return columns;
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
     * Returns the keyword used by Oracle to express row limits.
     *
     * @return the keyword {@code FETCH NEXT}
     */
    @Override
    public String getLimitKeyword() {
        return "FETCH NEXT";
    }

    /**
     * Builds a count query for Oracle by wrapping the original SQL as a subquery.
     *
     * @param originalSql the original SQL statement
     * @return the generated count SQL
     */
    @Override
    public String buildCountSql(String originalSql) {
        return "SELECT COUNT(*) FROM (" + originalSql + Symbol.PARENTHESE_RIGHT;
    }

    /**
     * Builds paginated SQL using Oracle {@code OFFSET ... FETCH NEXT} syntax.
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

}
