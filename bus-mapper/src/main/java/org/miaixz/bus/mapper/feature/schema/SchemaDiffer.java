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
package org.miaixz.bus.mapper.feature.schema;

import java.util.*;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.mapper.Charter.Behavior;
import org.miaixz.bus.mapper.Charter.Risk;
import org.miaixz.bus.mapper.behavior.SchemaBehavior;
import org.miaixz.bus.mapper.parsing.*;

/**
 * Computes schema differences.
 *
 * @author Kimi Liu
 */
@RequiredArgsConstructor
public class SchemaDiffer {

    /**
     * Schema behavior used to resolve expected database types.
     */
    private final SchemaBehavior operations;

    /**
     * Optional schema configuration used by rename detection.
     */
    private final SchemaConfig config;

    /**
     * Facts that could not be established in the most recent diff call; cleared before each comparison.
     */
    private final List<String> unknowns = new ArrayList<>();

    /**
     * Creates a schema differ without additional configuration.
     *
     * @param operations the schema behavior
     */
    public SchemaDiffer(SchemaBehavior operations) {
        this(operations, null);
    }

    /**
     * Computes risk for a numeric size change.
     *
     * @param expected the expected value
     * @param actual   the actual value
     * @return the schema risk level
     */
    private static Risk risk(Integer expected, Integer actual) {
        if (expected == null || actual == null) {
            return Risk.CAUTION;
        }
        return expected < actual ? Risk.DANGEROUS : Risk.SAFE;
    }

    /**
     * Computes risk for a numeric precision or scale change.
     *
     * @param expected the expected SQL type descriptor
     * @param actual   the actual SQL type descriptor
     * @return the schema risk level
     */
    private static Risk decimalRisk(SqlTypeDescriptor expected, SqlTypeDescriptor actual) {
        if (expected.precision() != null && actual.precision() != null && expected.precision() < actual.precision()) {
            return Risk.DANGEROUS;
        }
        if (expected.scale() != null && actual.scale() != null && expected.scale() < actual.scale()) {
            return Risk.DANGEROUS;
        }
        return Risk.SAFE;
    }

    /**
     * Null-safe equality check.
     *
     * @param left  the left value
     * @param right the right value
     * @return {@code true} when values are equal
     */
    private static boolean equals(Object left, Object right) {
        return left == null ? right == null : left.equals(right);
    }

    /**
     * Tests whether an expected comment should be enforced.
     *
     * @param comment the expected comment
     * @return {@code true} when the comment is non-blank
     */
    private static boolean hasComment(String comment) {
        return comment != null && !comment.isBlank();
    }

    /**
     * Tests whether expected and actual comments match after trimming metadata padding.
     *
     * @param expected the expected comment
     * @param actual   the actual database comment
     * @return {@code true} when comments match
     */
    private static boolean sameComment(String expected, String actual) {
        return normalizeComment(expected).equals(normalizeComment(actual));
    }

    /**
     * Normalizes a comment for comparison.
     *
     * @param comment the comment value
     * @return the normalized comment
     */
    private static String normalizeComment(String comment) {
        return comment == null ? Normal.EMPTY : comment.trim();
    }

    /**
     * Computes schema differences between entity table metadata and a database snapshot.
     *
     * @param table    the entity table metadata
     * @param snapshot the database table snapshot
     * @return the actionable schema differences; consult unknowns() for facts that could not be compared
     */
    public List<SchemaDiff> diff(TableMeta table, TableSnapshot snapshot) {
        unknowns.clear();
        List<SchemaDiff> diffs = new ArrayList<>();
        if (snapshot != null)
            unknowns.addAll(snapshot.issues());
        if (snapshot == null || !snapshot.exists()) {
            diffs.add(
                    SchemaDiff
                            .of(Behavior.CREATE_TABLE, Risk.SAFE, table, "Table does not exist: " + table.tableName()));
            diffTableComment(table, snapshot, diffs, true);
            diffCreateColumnComments(table, diffs);
            diffCreatePrimaryKey(table, diffs);
            diffCreateIndexes(table, diffs);
            diffCreateForeignKeys(table, diffs);
            return diffs;
        }
        diffTableComment(table, snapshot, diffs, false);
        diffColumns(table, snapshot, diffs);
        diffColumnOrder(table, snapshot, diffs);
        diffPrimaryKey(table, snapshot, diffs);
        diffIndexes(table, snapshot, diffs);
        diffForeignKeys(table, snapshot, diffs);
        return diffs;
    }

    /**
     * Adds table comment differences when a target comment is declared.
     *
     * @param table    the entity table metadata
     * @param snapshot the database table snapshot
     * @param diffs    the difference collector
     * @param created  whether the table is being created in the same schema plan
     */
    private void diffTableComment(TableMeta table, TableSnapshot snapshot, List<SchemaDiff> diffs, boolean created) {
        if (!hasComment(table.comment())) {
            return;
        }
        if (snapshot == null || !sameComment(table.comment(), snapshot.comment())) {
            diffs.add(
                    SchemaDiff.of(
                            Behavior.MODIFY_TABLE_COMMENT,
                            Risk.SAFE,
                            table,
                            "Table comment differs: " + table.tableName()).tableCreated(created));
        }
    }

    /**
     * Adds column comment differences for a table that will be created.
     *
     * @param table the entity table metadata
     * @param diffs the difference collector
     */
    private void diffCreateColumnComments(TableMeta table, List<SchemaDiff> diffs) {
        for (ColumnMeta column : table.columns()) {
            if (hasComment(column.comment())) {
                diffs.add(
                        SchemaDiff
                                .of(
                                        Behavior.MODIFY_COLUMN_COMMENT,
                                        Risk.SAFE,
                                        table,
                                        "Column comment differs: " + column.column())
                                .columnMeta(column).tableCreated(true).columnCreated(true));
            }
        }
    }

    /**
     * Adds primary key creation differences for a missing table.
     *
     * @param table the entity table metadata
     * @param diffs the difference collector
     */
    private void diffCreatePrimaryKey(TableMeta table, List<SchemaDiff> diffs) {
        PrimaryKeyMeta primaryKey = table.primaryKey();
        if (primaryKey != null && !operations.inlinePrimaryKey()) {
            diffs.add(
                    SchemaDiff
                            .of(
                                    Behavior.CREATE_PRIMARY_KEY,
                                    Risk.SAFE,
                                    table,
                                    "Primary key does not exist: " + primaryKey.name())
                            .primaryKey(primaryKey).tableCreated(true));
        }
    }

    /**
     * Adds index creation differences for a missing table.
     *
     * @param table the entity table metadata
     * @param diffs the difference collector
     */
    private void diffCreateIndexes(TableMeta table, List<SchemaDiff> diffs) {
        for (IndexMeta index : expectedIndexes(table)) {
            diffs.add(
                    SchemaDiff.of(
                            index.unique() ? Behavior.CREATE_UNIQUE : Behavior.CREATE_INDEX,
                            Risk.SAFE,
                            table,
                            "Index does not exist: " + index.name()).index(index).tableCreated(true));
        }
    }

    /**
     * Adds foreign key creation differences for a missing table.
     *
     * @param table the entity table metadata
     * @param diffs the difference collector
     */
    private void diffCreateForeignKeys(TableMeta table, List<SchemaDiff> diffs) {
        for (ForeignKeyMeta foreignKey : table.foreignKeys()) {
            diffs.add(
                    SchemaDiff
                            .of(
                                    Behavior.CREATE_FOREIGN_KEY,
                                    Risk.SAFE,
                                    table,
                                    "Foreign key does not exist: " + foreignKey.name())
                            .foreignKey(foreignKey).tableCreated(true));
        }
    }

    /**
     * Adds default removal for a column explicitly designated by the maintenance configuration.
     *
     * @param table  physical table mapping
     * @param column expected column mapping
     * @param actual observed physical column
     * @param diffs  collected schema differences
     */
    private void diffColumnDefault(TableMeta table, ColumnMeta column, ColumnSnapshot actual, List<SchemaDiff> diffs) {
        String coordinate = table.tableName() + Symbol.DOT + column.column();
        String local = table.table() + Symbol.DOT + column.column();
        if (config == null
                || !config.dropColumnDefaults().contains(coordinate) && !config.dropColumnDefaults().contains(local)) {
            return;
        }
        if (!actual.defaultKnown()) {
            unknowns.add("Default metadata is unavailable for: " + coordinate);
        } else if (actual.identity() || actual.generated()) {
            unknowns.add("Default removal cannot be applied to an identity or generated column: " + coordinate);
        } else if (operations.hasColumnDefault(actual)) {
            diffs.add(
                    SchemaDiff
                            .of(
                                    Behavior.DROP_COLUMN_DEFAULT,
                                    Risk.DANGEROUS,
                                    table,
                                    "Column has a database default: " + coordinate)
                            .columnMeta(column).actualColumn(actual));
        }
    }

    /**
     * Checks the ordered shape of a table explicitly selected for physical reordering.
     *
     * @param table    expected entity table metadata
     * @param snapshot physical table snapshot
     * @param diffs    collected schema differences
     */
    private void diffColumnOrder(TableMeta table, TableSnapshot snapshot, List<SchemaDiff> diffs) {
        if (config == null || !config.reorderTables().contains(table.tableName())
                && !config.reorderTables().contains(table.table())) {
            return;
        }
        var actual = snapshot.columns().stream().map(ColumnSnapshot::name).toList();
        var expected = table.columns().stream().map(ColumnMeta::column).toList();
        if (snapshot.matchesColumns(actual, expected, operations::column)) {
            return;
        }
        var actualKeys = actual.stream().map(snapshot::actualKey).collect(Collectors.toSet());
        var expectedKeys = expected.stream().map(operations::column).map(snapshot::key).collect(Collectors.toSet());
        if (actual.size() != expected.size() || !actualKeys.equals(expectedKeys)) {
            unknowns.add("Physical reordering requires identical column coverage: " + table.tableName());
            return;
        }
        diffs.add(
                SchemaDiff.of(
                        Behavior.REORDER_COLUMNS,
                        Risk.DANGEROUS,
                        table,
                        "Physical column order differs: " + table.tableName()));
    }

    /**
     * Computes column differences.
     *
     * @param table    the entity table metadata
     * @param snapshot the database table snapshot
     * @param diffs    the difference collector
     */
    private void diffColumns(TableMeta table, TableSnapshot snapshot, List<SchemaDiff> diffs) {
        Set<String> expected = new HashSet<>();
        Set<String> renamedActual = new HashSet<>();
        for (ColumnMeta column : table.columns()) {
            String mapped = operations.column(column.column());
            String expectedKey = snapshot.key(mapped);
            expected.add(expectedKey);
            ColumnSnapshot actual = findColumn(snapshot, mapped);
            if (actual == null) {
                ColumnSnapshot renameSource = renameSource(table, snapshot, expectedKey);
                if (renameSource != null) {
                    renamedActual.add(snapshot.actualKey(renameSource.name()));
                    diffs.add(
                            SchemaDiff.of(
                                    Behavior.RENAME_COLUMN,
                                    Risk.DANGEROUS,
                                    table,
                                    "Column rename configured: " + renameSource.name() + " -> " + column.column())
                                    .columnMeta(column).actualColumn(renameSource));
                    if (hasComment(column.comment()) && !sameComment(column.comment(), renameSource.comment())) {
                        diffs.add(
                                SchemaDiff
                                        .of(
                                                Behavior.MODIFY_COLUMN_COMMENT,
                                                Risk.SAFE,
                                                table,
                                                "Column comment differs: " + column.column())
                                        .columnMeta(column).actualColumn(renameSource));
                    }
                    continue;
                }
                diffs.add(
                        SchemaDiff
                                .of(Behavior.ADD_COLUMN, Risk.SAFE, table, "Column does not exist: " + column.column())
                                .columnMeta(column));
                if (hasComment(column.comment())) {
                    diffs.add(
                            SchemaDiff
                                    .of(
                                            Behavior.MODIFY_COLUMN_COMMENT,
                                            Risk.SAFE,
                                            table,
                                            "Column comment differs: " + column.column())
                                    .columnMeta(column).columnCreated(true));
                }
                continue;
            }
            diffColumnDefault(table, column, actual, diffs);
            SqlTypeDescriptor expectedType = operations.resolveType(column);
            SqlTypeDescriptor actualType = actual.type();
            SqlTypeDescriptor.Comparison typeResult = operations.compareType(expectedType, actualType);
            SqlTypeDescriptor.Comparison lengthResult = typeResult == SqlTypeDescriptor.Comparison.SAME
                    ? operations.compareLength(expectedType, actualType)
                    : SqlTypeDescriptor.Comparison.UNKNOWN;
            SqlTypeDescriptor.Comparison decimalResult = typeResult == SqlTypeDescriptor.Comparison.SAME
                    ? operations.compareDecimal(expectedType, actualType)
                    : SqlTypeDescriptor.Comparison.UNKNOWN;
            if (typeResult == SqlTypeDescriptor.Comparison.UNKNOWN) {
                unknowns.add("Unknown column type: " + table.tableName() + Symbol.DOT + column.column());
            } else if (typeResult == SqlTypeDescriptor.Comparison.DIFFERENT) {
                diffs.add(
                        SchemaDiff
                                .of(
                                        Behavior.MODIFY_COLUMN_TYPE,
                                        Risk.CAUTION,
                                        table,
                                        "Column type differs: " + column.column())
                                .columnMeta(column).actualColumn(actual));
            } else if (lengthResult == SqlTypeDescriptor.Comparison.UNKNOWN) {
                unknowns.add("Unknown column capacity: " + table.tableName() + Symbol.DOT + column.column());
            } else if (lengthResult == SqlTypeDescriptor.Comparison.DIFFERENT) {
                Risk risk = risk(expectedType.length(), actualType.length());
                diffs.add(
                        SchemaDiff
                                .of(
                                        Behavior.MODIFY_COLUMN_LENGTH,
                                        risk,
                                        table,
                                        "Column length differs: " + column.column())
                                .columnMeta(column).actualColumn(actual));
            } else if (decimalResult == SqlTypeDescriptor.Comparison.UNKNOWN) {
                unknowns.add("Unknown column precision: " + table.tableName() + Symbol.DOT + column.column());
            } else if (decimalResult == SqlTypeDescriptor.Comparison.DIFFERENT) {
                Risk risk = decimalRisk(expectedType, actualType);
                diffs.add(
                        SchemaDiff
                                .of(
                                        Behavior.MODIFY_COLUMN_DECIMAL,
                                        risk,
                                        table,
                                        "Column decimal differs: " + column.column())
                                .columnMeta(column).actualColumn(actual));
            }
            Boolean expectedNullable = column.id() ? Boolean.FALSE : column.ddlNullable();
            if (expectedNullable != null && actual.nullable() == null) {
                unknowns.add("Unknown column nullable flag: " + table.tableName() + Symbol.DOT + column.column());
            }
            if (expectedNullable != null && actual.nullable() != null && typeResult == SqlTypeDescriptor.Comparison.SAME
                    && lengthResult != SqlTypeDescriptor.Comparison.UNKNOWN
                    && decimalResult != SqlTypeDescriptor.Comparison.UNKNOWN
                    && !expectedNullable.equals(actual.nullable())) {
                diffs.add(
                        SchemaDiff
                                .of(
                                        Behavior.MODIFY_COLUMN_NULLABLE,
                                        Risk.CAUTION,
                                        table,
                                        "Column nullable differs: " + column.column())
                                .columnMeta(column).actualColumn(actual));
            }
            if (hasComment(column.comment()) && !sameComment(column.comment(), actual.comment())) {
                diffs.add(
                        SchemaDiff
                                .of(
                                        Behavior.MODIFY_COLUMN_COMMENT,
                                        Risk.SAFE,
                                        table,
                                        "Column comment differs: " + column.column())
                                .columnMeta(column).actualColumn(actual));
            }
        }
        for (ColumnSnapshot actual : snapshot.columns()) {
            String actualName = snapshot.actualKey(actual.name());
            if (!expected.contains(actualName) && !renamedActual.contains(actualName)) {
                diffs.add(
                        SchemaDiff.of(
                                Behavior.DROP_COLUMN,
                                Risk.DANGEROUS,
                                table,
                                "Database column is not mapped: " + actual.name()).actualColumn(actual));
            }
        }
    }

    /**
     * Finds the configured source column for a rename difference.
     *
     * @param table       the entity table metadata
     * @param snapshot    the database table snapshot
     * @param expectedKey the key of the dialect-rendered target column
     * @return the source column snapshot, or {@code null}
     */
    private ColumnSnapshot renameSource(TableMeta table, TableSnapshot snapshot, String expectedKey) {
        if (config == null || config.renameMappings() == null || config.renameMappings().isEmpty()) {
            return null;
        }
        for (Map.Entry<String, String> entry : config.renameMappings().entrySet()) {
            String source = sourceColumn(entry.getKey(), table);
            String target = entry.getValue();
            if (source != null && target != null && expectedKey.equals(snapshot.key(operations.column(target)))) {
                // A rename source identifies an existing column using the configured spelling and delimiters.
                return findColumn(snapshot, source);
            }
        }
        return null;
    }

    /**
     * Resolves a source column name from a rename mapping key.
     *
     * @param mappingKey the rename mapping key
     * @param table      the entity table metadata
     * @return the source column name, or {@code null}
     */
    private String sourceColumn(String mappingKey, TableMeta table) {
        if (mappingKey == null || mappingKey.isBlank()) {
            return null;
        }
        String key = mappingKey.trim();
        int dot = key.lastIndexOf(Symbol.C_DOT);
        if (dot < 0) {
            return key;
        }
        String tableName = key.substring(0, dot);
        if (TableSnapshot.normalizeIdentifier(tableName).equals(TableSnapshot.normalizeIdentifier(table.table()))
                || TableSnapshot.normalizeIdentifier(tableName)
                        .equals(TableSnapshot.normalizeIdentifier(table.tableName()))) {
            return key.substring(dot + 1);
        }
        return null;
    }

    /**
     * Computes index differences.
     *
     * @param table    the entity table metadata
     * @param snapshot the database table snapshot
     * @param diffs    the difference collector
     */
    private void diffIndexes(TableMeta table, TableSnapshot snapshot, List<SchemaDiff> diffs) {
        List<IndexMeta> expected = expectedIndexes(table);
        Set<String> expectedNames = new HashSet<>();
        Set<String> legacyNames = new HashSet<>();
        for (IndexMeta index : expected)
            expectedNames.add(snapshot.key(index.name()));
        for (IndexMeta index : expected) {
            IndexMeta actual = findIndex(snapshot, index);
            if (actual != null && snapshot.incompleteIndexes().contains(snapshot.actualKey(actual.name())))
                continue;
            if (actual == null) {
                IndexMeta legacy = legacyIndex(snapshot, index, expectedNames);
                if (legacy != null) {
                    legacyNames.add(snapshot.actualKey(legacy.name()));
                    unknowns.add(
                            "Equivalent index requires an explicit rename: " + legacy.name() + " -> " + index.name());
                    continue;
                }
                diffs.add(
                        SchemaDiff.of(
                                index.unique() ? Behavior.CREATE_UNIQUE : Behavior.CREATE_INDEX,
                                Risk.SAFE,
                                table,
                                "Index does not exist: " + index.name()).index(index));
            } else if (!snapshot.matchesIndex(actual, index, operations::column)) {
                unknowns.add("Different index definition requires an explicit migration: " + actual.name());
            }
        }
        for (IndexMeta actual : snapshot.indexes()) {
            String name = snapshot.actualKey(actual.name());
            if (snapshot.incompleteIndexes().contains(name) || legacyNames.contains(name)
                    || primaryKeyIndex(table, snapshot, actual)) {
                continue;
            }
            if (actual.predicate() == null && !expectedNames.contains(name)) {
                diffs.add(
                        SchemaDiff.of(
                                actual.unique() ? Behavior.DROP_UNIQUE : Behavior.DROP_INDEX,
                                Risk.DANGEROUS,
                                table,
                                "Database index is not mapped: " + actual.name()).index(actual));
            }
        }
    }

    /**
     * Finds an index by name using the active dialect's identifier comparison.
     *
     * @param snapshot the table snapshot
     * @param expected the mapped index
     * @return the index using the mapped name, or null when the name is absent
     */
    IndexMeta findIndex(TableSnapshot snapshot, IndexMeta expected) {
        return snapshot.indexes().stream()
                .filter(actual -> operations.sameIdentifier(snapshot, actual.name(), expected.name())).findFirst()
                .orElse(null);
    }

    /**
     * Finds a complete, equivalent index owned by the target table under an undeclared name.
     *
     * @param snapshot      the table snapshot
     * @param expected      the missing index
     * @param expectedNames physical names already declared on the target table
     * @return the equivalent index, or null when no explicit rename candidate exists
     */
    IndexMeta legacyIndex(TableSnapshot snapshot, IndexMeta expected, Set<String> expectedNames) {
        String primary = snapshot.primaryKey() == null ? null : snapshot.actualKey(snapshot.primaryKey().name());
        for (IndexMeta actual : snapshot.indexes()) {
            String name = snapshot.actualKey(actual.name());
            if (!name.equals(primary) && !expectedNames.contains(name) && !snapshot.incompleteIndexes().contains(name)
                    && snapshot.matchesIndexDefinition(actual, expected, operations::column)) {
                return actual;
            }
        }
        return null;
    }

    /**
     * Computes primary key differences.
     *
     * @param table    the entity table metadata
     * @param snapshot the database table snapshot
     * @param diffs    the difference collector
     */
    private void diffPrimaryKey(TableMeta table, TableSnapshot snapshot, List<SchemaDiff> diffs) {
        PrimaryKeyMeta expected = table.primaryKey();
        PrimaryKeyMeta actual = snapshot.primaryKey();
        if (expected != null && actual == null) {
            diffs.add(
                    SchemaDiff.of(
                            Behavior.CREATE_PRIMARY_KEY,
                            Risk.SAFE,
                            table,
                            "Primary key does not exist: " + expected.name()).primaryKey(expected));
            return;
        }
        if (expected == null && actual != null) {
            diffs.add(
                    SchemaDiff.of(
                            Behavior.DROP_PRIMARY_KEY,
                            Risk.DANGEROUS,
                            table,
                            "Database primary key is not mapped: " + actual.name()).primaryKey(actual));
            return;
        }
        if (expected != null && !snapshot.matchesColumns(actual.columns(), expected.columns(), operations::column)) {
            diffs.add(
                    SchemaDiff.of(
                            Behavior.DROP_PRIMARY_KEY,
                            Risk.DANGEROUS,
                            table,
                            "Primary key differs: " + actual.name()).primaryKey(actual));
            diffs.add(
                    SchemaDiff.of(
                            Behavior.CREATE_PRIMARY_KEY,
                            Risk.DANGEROUS,
                            table,
                            "Primary key differs: " + expected.name()).primaryKey(expected));
        }
    }

    /**
     * Computes foreign key differences.
     *
     * @param table    the entity table metadata
     * @param snapshot the database table snapshot
     * @param diffs    the difference collector
     */
    private void diffForeignKeys(TableMeta table, TableSnapshot snapshot, List<SchemaDiff> diffs) {
        List<ForeignKeyMeta> expected = table.foreignKeys();
        Set<String> expectedNames = new HashSet<>();
        for (ForeignKeyMeta foreignKey : expected) {
            expectedNames.add(snapshot.key(foreignKey.name()));
            ForeignKeyMeta actual = snapshot.foreignKeys().stream()
                    .filter(item -> operations.sameIdentifier(snapshot, item.name(), foreignKey.name())).findFirst()
                    .orElse(null);
            if (actual == null) {
                diffs.add(
                        SchemaDiff.of(
                                Behavior.CREATE_FOREIGN_KEY,
                                Risk.SAFE,
                                table,
                                "Foreign key does not exist: " + foreignKey.name()).foreignKey(foreignKey));
            } else if (!(snapshot.matchesTable(actual.referencedTable(), foreignKey.referencedTable())
                    && snapshot.matchesColumns(actual.columns(), foreignKey.columns(), operations::column)
                    && snapshot.matchesColumns(
                            actual.referencedColumns(),
                            foreignKey.referencedColumns(),
                            operations::column))) {
                diffs.add(
                        SchemaDiff.of(
                                Behavior.DROP_FOREIGN_KEY,
                                Risk.DANGEROUS,
                                table,
                                "Foreign key differs: " + actual.name()).foreignKey(actual));
                diffs.add(
                        SchemaDiff.of(
                                Behavior.CREATE_FOREIGN_KEY,
                                Risk.DANGEROUS,
                                table,
                                "Foreign key differs: " + foreignKey.name()).foreignKey(foreignKey));
            }
        }
        for (ForeignKeyMeta actual : snapshot.foreignKeys()) {
            if (!expectedNames.contains(snapshot.actualKey(actual.name()))) {
                diffs.add(
                        SchemaDiff.of(
                                Behavior.DROP_FOREIGN_KEY,
                                Risk.DANGEROUS,
                                table,
                                "Database foreign key is not mapped: " + actual.name()).foreignKey(actual));
            }
        }
    }

    /**
     * Tests whether a database index represents the table primary key.
     *
     * @param table    the table metadata
     * @param snapshot the observed naming context
     * @param index    the database index metadata
     * @return {@code true} when the index covers the primary key columns
     */
    private boolean primaryKeyIndex(TableMeta table, TableSnapshot snapshot, IndexMeta index) {
        if (index == null || index.columns() == null || index.columns().isEmpty()) {
            return false;
        }
        PrimaryKeyMeta primaryKey = table.primaryKey();
        if (primaryKey == null) {
            return false;
        }
        return snapshot.matchesColumns(index.columns(), primaryKey.columns(), operations::column);
    }

    /**
     * Builds expected index definitions from table and column metadata.
     *
     * @param table the entity table metadata
     * @return the expected index definitions
     */
    public List<IndexMeta> expectedIndexes(TableMeta table) {
        List<IndexMeta> indexes = new ArrayList<>();
        for (IndexMeta index : table.indexes()) {
            boolean supported = index.unique() ? operations.supportsConditionalUniqueIndexes()
                    : operations.supportsPartialIndexes();
            if (index.predicate() == null || supported) {
                addIndex(indexes, index);
            } else {
                unknowns.add(
                        "Dialect cannot enforce the mapped index predicate: " + table.tableName() + Symbol.DOT
                                + index.name());
            }
        }
        for (ColumnMeta column : table.columns()) {
            if (Boolean.TRUE.equals(column.unique())) {
                addIndex(
                        indexes,
                        IndexMeta
                                .of(table.table() + Symbol.UNDERLINE + column.column() + "_uk", true, column.column()));
            }
        }
        indexes.sort((left, right) -> Boolean.compare(right.unique(), left.unique()));
        return indexes;
    }

    /**
     * Returns an immutable copy of the most recent comparison's incomplete-metadata diagnostics. An empty difference
     * list alone does not establish consistency when this list is non-empty.
     *
     * @return the last comparison's unknown facts, detached from the mutable collector
     */
    public List<String> unknowns() {
        return List.copyOf(unknowns);
    }

    /**
     * Adds an index definition when an equivalent definition is not already present.
     *
     * @param indexes the index collector
     * @param index   the index metadata
     */
    private void addIndex(List<IndexMeta> indexes, IndexMeta index) {
        if (index == null || index.columns() == null || index.columns().isEmpty()) {
            return;
        }
        boolean exists = indexes.stream().anyMatch(
                current -> current.unique() == index.unique() && Objects.equals(current.predicate(), index.predicate())
                        && TableSnapshot.sameColumns(current.columns(), index.columns()));
        if (!exists) {
            indexes.add(index);
        }
    }

    /**
     * Finds a physical column through the dialect's identifier comparison extension.
     *
     * @param snapshot the observed columns and naming context
     * @param name     the mapped column name
     * @return the first matching column, or null when none matches
     */
    private ColumnSnapshot findColumn(TableSnapshot snapshot, String name) {
        return snapshot.columns().stream().filter(column -> operations.sameIdentifier(snapshot, column.name(), name))
                .findFirst().orElse(null);
    }

}
