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
import java.util.Locale;
import java.util.regex.Pattern;

import org.miaixz.bus.mapper.Charter.Behavior;
import org.miaixz.bus.mapper.Charter.Modify;
import org.miaixz.bus.mapper.feature.paging.Pageable;
import org.miaixz.bus.mapper.feature.schema.SqlTypeDescriptor;
import org.miaixz.bus.mapper.parsing.ColumnMeta;
import org.miaixz.bus.mapper.parsing.IndexMeta;
import org.miaixz.bus.mapper.parsing.TableMeta;

/**
 * Dialect implementation for Herddb databases.
 *
 * <p>
 * Herddb uses standard {@code LIMIT/OFFSET} pagination in this framework but does not advertise any UPSERT support.
 * </p>
 *
 * @author Kimi Liu
 */
public class Herddb extends AbstractDialect {

    /**
     * Matches a simple, delimited tablespace prefix so index DDL reaches the correct JDBC router destination.
     */
    private static final Pattern QUOTED_TABLESPACE = Pattern.compile("^([`\"])([A-Za-z_][A-Za-z_0-9]*)\\1\\.");

    /**
     * Looks up ownership in the requested tablespace instead of the JDBC connection's default tablespace.
     */
    private static final String INDEX_OWNER = """
            SELECT tablespace, table_name FROM %s.sysindexes WHERE index_name = ?
            """;

    /**
     * Reads HerdDB's physical ordered key columns. Its native catalogue uses zero-based ordinals.
     */
    private static final String INDEX_COLUMNS = """
            SELECT index_name, index_type, column_name, ordinal_position, `unique`
              FROM %s.sysindexcolumns WHERE table_name = ? AND clustered = 0
             ORDER BY index_name, ordinal_position
            """;

    /**
     * Creates the Herddb dialect.
     */
    public Herddb() {
        super("Herddb", "jdbc:herddb:");
    }

    /**
     * Returns the UPSERT family used by Herddb in this framework.
     *
     * @return {@link Behavior#NONE}
     */
    @Override
    public Behavior getUpsertType() {
        return Behavior.NONE;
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
     * Reads HerdDB secondary indexes by key position from the target tablespace. Only complete BRIN keys are eligible
     * for equivalence checks.
     *
     * @param connection active database connection
     * @param table      physical table to inspect
     * @return secondary indexes with unsupported or incomplete keys marked incomplete
     * @throws SQLException when the tablespace or its index metadata cannot be read
     */
    @Override
    public List<IndexMeta> readIndexes(Connection connection, TableMeta table) throws SQLException {
        var target = metadataTarget(connection.getMetaData(), table);
        var indexes = new LinkedHashMap<String, IndexMeta>();
        var incomplete = new HashSet<String>();
        String sql = INDEX_COLUMNS.formatted(tablespace(target.schema()));
        try (var query = connection.prepareStatement(sql)) {
            query.setString(1, target.table());
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    String name = rows.getString(1);
                    boolean unique = rows.getBoolean(5);
                    var index = indexes.computeIfAbsent(name, key -> new IndexMeta().name(key).unique(unique));
                    String column = rows.getString(3);
                    if (!"brin".equalsIgnoreCase(rows.getString(2)) || column == null
                            || rows.getInt(4) != index.columns().size() || unique != index.unique()) {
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
     * Checks HerdDB index ownership within the tablespace of the target table.
     *
     * @param connection active database connection
     * @param table      target of the proposed index
     * @param index      proposed index definition
     * @throws SQLException when the name belongs to another table or the tablespace cannot be inspected
     */
    @Override
    public void validateIndexName(Connection connection, TableMeta table, IndexMeta index) throws SQLException {
        var metadata = connection.getMetaData();
        var target = metadataTarget(metadata, table);
        var name = indexName(connection, table, index);
        String sql = INDEX_OWNER.formatted(tablespace(target.schema()));
        try (var query = connection.prepareStatement(sql)) {
            query.setString(1, name.name().toLowerCase(Locale.ROOT));
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    String owner = rows.getString(2);
                    if (!target.table().equalsIgnoreCase(owner))
                        throw indexOwnerConflict(table, index, target.schema(), rows.getString(1), owner);
                }
            }
        }
    }

    /**
     * Recognizes the native duplicate-index exception wrapped by HerdDB's JDBC driver.
     *
     * @param failure database failure from index creation
     * @return whether the database reports a duplicate index
     */
    @Override
    public boolean isDuplicateIndexName(SQLException failure) {
        String exception = "herddb.model.IndexAlreadyExistsException";
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (exception.equals(cause.getClass().getName()) || message != null && message.contains(exception + ":"))
                return true;
        }
        return super.isDuplicateIndexName(failure);
    }

    /**
     * Removes delimiters around the already validated tablespace in index DDL.
     *
     * @param table mapped table
     * @return index target understood by the HerdDB router
     */
    @Override
    protected String indexTarget(TableMeta table) {
        return QUOTED_TABLESPACE.matcher(super.indexTarget(table)).replaceFirst("$2.");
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
     * Builds the dialect-specific DDL used to replace or modify a column definition.
     *
     * @param table  the mapper table metadata
     * @param column the mapper column metadata
     * @return the generated column modification SQL
     */
    @Override
    protected String modifyColumn(TableMeta table, ColumnMeta column) {
        return modifyColumn(table, column, Modify.ALTER_COLUMN);
    }

    /**
     * Builds paginated SQL using standard {@code LIMIT/OFFSET} syntax.
     *
     * @param originalSql the original SQL statement
     * @param pageable    the requested pagination information
     * @return the paginated SQL statement
     */
    @Override
    public String buildPaginationSql(String originalSql, Pageable pageable) {
        return buildPaginatedSql(originalSql, pageable);
    }

    /**
     * Renders a tablespace that HerdDB's JDBC query router can resolve. The router passes quoted qualifiers through as
     * part of the tablespace name, so the physical name must be safe to use without delimiters.
     *
     * @param name physical tablespace name
     * @return unquoted SQL qualifier
     * @throws SQLException when the tablespace cannot be rendered safely
     */
    private String tablespace(String name) throws SQLException {
        if (name == null || !name.matches("[A-Za-z_][A-Za-z_0-9]*"))
            throw new SQLException("Unsupported HerdDB index tablespace: " + name);
        return name;
    }

}
