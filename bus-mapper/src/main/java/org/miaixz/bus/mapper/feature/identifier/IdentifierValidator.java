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
package org.miaixz.bus.mapper.feature.identifier;

import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.miaixz.bus.core.center.map.reference.WeakKeyConcurrentMap;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.MapperException;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.mapper.Args;
import org.miaixz.bus.mapper.Order;
import org.miaixz.bus.mapper.dialect.Dameng;
import org.miaixz.bus.mapper.dialect.Dialect;
import org.miaixz.bus.mapper.dialect.DialectRegistry;
import org.miaixz.bus.mapper.feature.affix.AffixRuleConfig;
import org.miaixz.bus.mapper.feature.paging.Sort;
import org.miaixz.bus.mapper.parsing.*;
import org.miaixz.bus.mapper.runtime.MapperOptions;

/**
 * Default-enabled physical SQL identifier validator.
 *
 * <p>
 * Validation may be disabled globally or for an individual datasource namespace. The validator loads database reserved
 * words and quote rules lazily from JDBC metadata, validates entity metadata during application startup, and validates
 * pagination sort identifiers before SQL assembly. All physical identifier syntax, quoting, and reserved-word
 * compliance rules are owned here. The validator never changes, quotes, or renames identifiers.
 * </p>
 *
 * @author Kimi Liu
 */
public class IdentifierValidator {

    /**
     * Portable unquoted SQL identifier syntax.
     */
    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /**
     * SQL standard reserved words excluded from {@link DatabaseMetaData#getSQLKeywords()}, whose JDBC contract reports
     * database-specific words outside the SQL standard.
     */
    private static final Set<String> STANDARD_RESERVED_WORDS = words(
            "ADD",
            "ALL",
            "ALTER",
            "AND",
            "ANY",
            "AS",
            "ASC",
            "AUTHORIZATION",
            "BETWEEN",
            "BOTH",
            "BY",
            "CASE",
            "CAST",
            "CHECK",
            "COLUMN",
            "CONSTRAINT",
            "CREATE",
            "CROSS",
            "CURRENT_DATE",
            "CURRENT_TIME",
            "CURRENT_TIMESTAMP",
            "CURRENT_USER",
            "DEFAULT",
            "DELETE",
            "DESC",
            "DISTINCT",
            "DROP",
            "ELSE",
            "END",
            "ESCAPE",
            "EXCEPT",
            "EXISTS",
            "FALSE",
            "FETCH",
            "FOR",
            "FOREIGN",
            "FROM",
            "FULL",
            "GRANT",
            "GROUP",
            "HAVING",
            "IN",
            "INNER",
            "INSERT",
            "INTERSECT",
            "INTO",
            "IS",
            "JOIN",
            "LEADING",
            "LEFT",
            "LIKE",
            "NATURAL",
            "NOT",
            "NULL",
            "ON",
            "OR",
            "ORDER",
            "OUTER",
            "PRIMARY",
            "REFERENCES",
            "RIGHT",
            "SELECT",
            "SET",
            "SOME",
            "TABLE",
            "THEN",
            "TO",
            "TRAILING",
            "TRUE",
            "UNION",
            "UNIQUE",
            "UPDATE",
            "USER",
            "USING",
            "VALUES",
            "WHEN",
            "WHERE",
            "WITH");

    /**
     * PostgreSQL query returning only fully reserved and type/function-reserved words.
     *
     * <p>
     * {@link DatabaseMetaData#getSQLKeywords()} cannot be used for this purpose because PostgreSQL exposes unreserved
     * and context-sensitive keywords through that JDBC method as well.
     * </p>
     */
    private static final String POSTGRESQL_RESERVED_WORDS_SQL = "SELECT word FROM pg_get_keywords() WHERE catcode IN ('R', 'T')";

    /**
     * Caches Dameng server rules per JDBC connection without retaining closed connections.
     */
    private static final Map<Connection, MetadataRules> DAMENG_METADATA_RULES = new WeakKeyConcurrentMap<>();

    /**
     * Flattened identifier validation configuration.
     */
    private final Properties properties;

    /**
     * JDBC identifier policies cached for this validator lifecycle.
     */
    private final ConcurrentMap<DatabaseKey, Policy> policies = new ConcurrentHashMap<>();

    /**
     * Creates an identifier validator from a defensive property copy.
     *
     * @param properties flattened Mapper configuration
     */
    public IdentifierValidator(Properties properties) {
        this.properties = new Properties();
        if (properties != null) {
            this.properties.putAll(properties);
        }
    }

    /**
     * Creates the effective validator for Mapper options.
     *
     * <p>
     * Validation is enabled when no identifier setting is present. The method returns {@code null} only when the
     * default scope and every declared datasource namespace explicitly resolve to disabled.
     * </p>
     *
     * @param options Mapper runtime options
     * @return configured validator, or {@code null} when every effective scope is disabled
     */
    public static IdentifierValidator create(MapperOptions options) {
        if (options == null) {
            return null;
        }
        Properties properties = MapperOptions.resolve(options);
        MapperOptions.IdentifierOptions identifier = options.getIdentifier();
        if (identifier != null) {
            properties.setProperty(
                    Args.SHARED_KEY + Symbol.DOT + Args.IDENTIFIER_KEY + Symbol.DOT + Args.PROP_ENABLED,
                    Boolean.toString(identifier.isEnabled()));
        }
        return required(properties) ? new IdentifierValidator(properties) : null;
    }

    /**
     * Creates the default enabled validator used by direct {@code PageHandler} construction.
     *
     * @return default enabled validator
     */
    public static IdentifierValidator createDefault() {
        return new IdentifierValidator(null);
    }

    /**
     * Captures immutable lookup rules for the active metadata connection. The returned value contains no connection
     * handle and must not be used as a substitute for reserved-word validation.
     *
     * @param metadata the active JDBC metadata
     * @return immutable naming rules for this metadata read
     * @throws SQLException when the driver cannot supply the required rules
     */
    public static MetadataRules metadataRules(DatabaseMetaData metadata) throws SQLException {
        if (!(DialectRegistry.getDialectByUrl(metadata.getURL()) instanceof Dameng)) {
            return metadataRules(metadata, false);
        }

        Connection connection = metadata.getConnection();
        MetadataRules rules = DAMENG_METADATA_RULES.get(connection);
        if (rules != null) {
            return rules;
        }

        // The Dameng driver reports the same JDBC identifier flags in both server modes.
        try (var statement = connection.createStatement();
                var result = statement.executeQuery("SELECT CASE_SENSITIVE() FROM DUAL")) {
            if (!result.next()) {
                throw new SQLException("Dameng did not return its identifier case mode");
            }
            int mode = result.getInt(1);
            if (result.wasNull() || mode != 0 && mode != 1) {
                throw new SQLException("Dameng returned an invalid identifier case mode");
            }
            rules = metadataRules(metadata, mode == 0);
        }
        DAMENG_METADATA_RULES.put(connection, rules);
        return rules;
    }

    /**
     * Captures the JDBC naming rules with an explicit case-insensitive override and no server query.
     *
     * @param metadata        active JDBC metadata
     * @param caseInsensitive whether to ignore case regardless of the JDBC flags
     * @return immutable naming rules for this metadata read
     * @throws SQLException when the driver cannot supply the required rules
     */
    public static MetadataRules metadataRules(DatabaseMetaData metadata, boolean caseInsensitive) throws SQLException {
        return new MetadataRules(metadata, caseInsensitive);
    }

    /**
     * Removes one complete outer pair of double quotes, backticks, or brackets and unescapes its closing delimiter.
     * Internal quotes and qualified-name separators are retained; this helper does not validate identifier syntax.
     *
     * @param value the optionally delimited component
     * @return the unwrapped component, the trimmed unquoted input, or null when input is null
     */
    public static String unquoteIdentifier(String value) {
        if (value == null)
            return null;
        String v = value.trim();
        if (v.length() >= 2) {
            String start = v.substring(0, 1), end = v.substring(v.length() - 1);
            if ((start.equals(Symbol.DOUBLE_QUOTES) || start.equals(Symbol.BACKTICK)) && start.equals(end)
                    || start.equals(Symbol.BRACKET_LEFT) && end.equals(Symbol.BRACKET_RIGHT)) {
                return v.substring(1, v.length() - 1).replace(end + end, end);
            }
        }
        return v;
    }

    /**
     * Determines whether any effective scope requires the validator.
     *
     * @param properties mapper options, or {@code null} for defaults
     * @return {@code true} if validation is enabled for at least one effective scope
     */
    private static boolean required(Properties properties) {
        if (enabled(properties, Normal.DEFAULT)) {
            return true;
        }
        for (String namespace : MapperOptions.resolveNamespaceNames(properties)) {
            if (enabled(properties, namespace)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves enablement with namespace, shared, default, then enabled-default precedence.
     *
     * @param properties    mapper options, or {@code null} for defaults
     * @param datasourceKey the datasource namespace; blank values use the default namespace
     * @return {@code true} if identifier validation is enabled for the namespace
     */
    private static boolean enabled(Properties properties, String datasourceKey) {
        if (properties == null) {
            return true;
        }
        String key = datasourceKey == null || datasourceKey.isBlank() ? Normal.DEFAULT : datasourceKey;
        String suffix = Symbol.DOT + Args.IDENTIFIER_KEY + Symbol.DOT + Args.PROP_ENABLED;
        String value = properties.getProperty(key + suffix);
        if (value == null) {
            value = properties.getProperty(Args.SHARED_KEY + suffix);
        }
        if (value == null) {
            value = properties.getProperty(Normal.DEFAULT + suffix, Boolean.TRUE.toString());
        }
        return Boolean.parseBoolean(value);
    }

    /**
     * Adds PostgreSQL words whose server-side category requires identifier quoting.
     *
     * @param connection    the PostgreSQL connection used to read keyword classifications
     * @param reservedWords the mutable set receiving normalized reserved words
     * @throws SQLException if the server keyword classifications cannot be read
     */
    private static void addPostgreSqlReservedWords(Connection connection, Set<String> reservedWords)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(POSTGRESQL_RESERVED_WORDS_SQL);
                ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                addWord(reservedWords, resultSet.getString(1));
            }
        }
    }

    /**
     * Adds JDBC-reported database keywords for drivers without a more precise classification source.
     *
     * @param metadata      the database metadata supplying SQL keywords
     * @param reservedWords the mutable set receiving normalized keywords
     * @throws SQLException if the driver cannot provide SQL keywords
     */
    private static void addJdbcKeywords(DatabaseMetaData metadata, Set<String> reservedWords) throws SQLException {
        String keywords = metadata.getSQLKeywords();
        if (keywords != null) {
            for (String keyword : keywords.split(Symbol.COMMA)) {
                addWord(reservedWords, keyword);
            }
        }
    }

    /**
     * Normalizes and adds one non-empty word.
     *
     * @param reservedWords the mutable set receiving the word
     * @param word          the word to normalize; null or blank values are ignored
     */
    private static void addWord(Set<String> reservedWords, String word) {
        String normalized = normalize(word);
        if (!normalized.isEmpty()) {
            reservedWords.add(normalized);
        }
    }

    /**
     * Adds a non-duplicate quote rule.
     *
     * @param quotes the mutable list of supported quote rules
     * @param quote  the rule to add if not already present
     */
    private static void addQuote(List<Quote> quotes, Quote quote) {
        if (!quotes.contains(quote)) {
            quotes.add(quote);
        }
    }

    /**
     * Removes qualification and common explicit quotes for comparisons and suggestions.
     *
     * @param identifier the possibly qualified and quoted identifier
     * @return the trimmed simple name without common surrounding quotes, or an empty string for {@code null}
     */
    private static String plain(String identifier) {
        if (identifier == null) {
            return Normal.EMPTY;
        }
        String value = identifier.trim();
        int dot = value.lastIndexOf(Symbol.C_DOT);
        if (dot >= 0) {
            value = value.substring(dot + 1);
        }
        if (value.length() > 1 && ((value.startsWith(Symbol.DOUBLE_QUOTES) && value.endsWith(Symbol.DOUBLE_QUOTES))
                || (value.startsWith(Symbol.BACKTICK) && value.endsWith(Symbol.BACKTICK))
                || (value.startsWith(Symbol.BRACKET_LEFT) && value.endsWith(Symbol.BRACKET_RIGHT)))) {
            value = value.substring(1, value.length() - 1);
        }
        return value;
    }

    /**
     * Joins physical columns for diagnostics.
     *
     * @param columns the physical column names, or {@code null}
     * @return comma-separated column names, or {@code null} when the list is null
     */
    private static String joined(List<String> columns) {
        return columns == null ? null : String.join(Symbol.COMMA, columns);
    }

    /**
     * Creates an immutable normalized word set.
     *
     * @param values the words to normalize; null and blank entries are ignored
     * @return an immutable set of normalized, non-empty words
     */
    private static Set<String> words(String... values) {
        Set<String> words = new LinkedHashSet<>();
        if (values != null) {
            for (String value : values) {
                String normalized = normalize(value);
                if (!normalized.isEmpty()) {
                    words.add(normalized);
                }
            }
        }
        return Set.copyOf(words);
    }

    /**
     * Normalizes a keyword.
     *
     * @param value the keyword to normalize
     * @return the trimmed uppercase keyword, or an empty string for {@code null}
     */
    private static String normalize(String value) {
        return value == null ? Normal.EMPTY : StringKit.toUpperCase(value.trim());
    }

    /**
     * Normalizes an optional JDBC value.
     *
     * @param value the optional JDBC metadata value
     * @return the original value, or an empty string for {@code null}
     */
    private static String value(String value) {
        return value == null ? Normal.EMPTY : value;
    }

    /**
     * Formats an optional diagnostic value.
     *
     * @param value the optional diagnostic value
     * @return the original value, or a dash for null or blank values
     */
    private static String display(String value) {
        return value == null || value.isBlank() ? Symbol.MINUS : value;
    }

    /**
     * Tests whether identifier validation is enabled for a datasource namespace.
     *
     * @param datasourceKey datasource namespace
     * @return {@code true} when validation is enabled
     */
    public boolean isEnabled(String datasourceKey) {
        return enabled(properties, datasourceKey);
    }

    /**
     * Validates physical identifiers resolved from Mapper entity metadata.
     *
     * @param dataSource      datasource used to load database rules
     * @param datasourceKey   datasource namespace
     * @param entityClasses   Mapper entity classes
     * @param affixRuleConfig effective physical table-name affix rules
     * @throws MapperException when JDBC metadata is unavailable or any resolved physical identifier violates the
     *                         effective database rules
     */
    public void validate(
            DataSource dataSource,
            String datasourceKey,
            Collection<Class<?>> entityClasses,
            AffixRuleConfig affixRuleConfig) {
        if (!isEnabled(datasourceKey)) {
            return;
        }
        if (dataSource == null) {
            throw new MapperException("Mapper identifier validation failed: datasource is unavailable");
        }
        try (Connection connection = dataSource.getConnection()) {
            Policy policy = policy(connection);
            Dialect dialect = DialectRegistry.getDialect(connection);
            List<Entry> entries = new ArrayList<>();
            if (entityClasses != null) {
                for (Class<?> entityClass : entityClasses) {
                    if (entityClass != null) {
                        entries.addAll(entries(MapperFactory.of(entityClass), affixRuleConfig, dialect));
                    }
                }
            }
            inspect(policy, datasourceKey, entries);
        } catch (SQLException exception) {
            throw new MapperException(
                    "Mapper identifier validation failed: unable to resolve database identifier rules for datasource="
                            + display(datasourceKey),
                    exception);
        }
    }

    /**
     * Validates pagination sort identifiers using the current MyBatis connection.
     *
     * @param connection    MyBatis-managed connection
     * @param datasourceKey datasource namespace
     * @param sort          requested sort specification
     * @throws MapperException when JDBC metadata is unavailable or any sort identifier violates the effective database
     *                         rules
     */
    public void validateSort(Connection connection, String datasourceKey, Sort sort) {
        if (!isEnabled(datasourceKey) || sort == null || !sort.isSorted()) {
            return;
        }
        if (connection == null) {
            throw new MapperException("Mapper sort identifier validation failed: JDBC connection is unavailable");
        }
        try {
            Policy policy = policy(connection);
            List<Entry> entries = new ArrayList<>();
            for (Order order : sort.getOrders()) {
                String property = order == null ? null : order.getProperty();
                entries.add(new Entry("SORT", null, property, null, property, property, property, "value", true));
            }
            inspect(policy, datasourceKey, entries);
        } catch (SQLException exception) {
            throw new MapperException(
                    "Mapper sort identifier validation failed: unable to resolve database identifier rules for datasource="
                            + display(datasourceKey),
                    exception);
        }
    }

    /**
     * Resolves and caches the database identifier policy for a connection.
     *
     * @param connection the connection whose database rules are required
     * @return the immutable policy cached for the database identity
     * @throws SQLException if database metadata or keyword rules cannot be read
     */
    private Policy policy(Connection connection) throws SQLException {
        DatabaseMetaData metadata = connection.getMetaData();
        DatabaseKey key = new DatabaseKey(value(metadata.getURL()), value(metadata.getDatabaseProductName()),
                value(metadata.getDatabaseProductVersion()));
        Policy cached = policies.get(key);
        if (cached != null) {
            return cached;
        }
        Policy resolved = policy(connection, metadata, key);
        Policy previous = policies.putIfAbsent(key, resolved);
        return previous == null ? resolved : previous;
    }

    /**
     * Builds one immutable policy from JDBC metadata and database-native keyword classification when available.
     *
     * @param connection the connection used to obtain database-native keywords
     * @param metadata   the JDBC metadata supplying keywords and identifier quotes
     * @param key        the database identity, including its product name
     * @return the immutable reserved-word and quoting policy
     * @throws SQLException if keyword or quoting metadata cannot be read
     */
    private Policy policy(Connection connection, DatabaseMetaData metadata, DatabaseKey key) throws SQLException {
        Set<String> reservedWords = new LinkedHashSet<>(STANDARD_RESERVED_WORDS);
        String product = StringKit.toLowerCase(key.product());
        if (product.contains("postgresql")) {
            addPostgreSqlReservedWords(connection, reservedWords);
        } else {
            addJdbcKeywords(metadata, reservedWords);
        }
        List<Quote> quotes = new ArrayList<>();
        String quote = metadata.getIdentifierQuoteString();
        if (quote != null && !quote.isBlank()) {
            addQuote(quotes, new Quote(quote, quote, quote + quote));
        }
        if (product.contains("sql server")) {
            addQuote(
                    quotes,
                    new Quote(Symbol.BRACKET_LEFT, Symbol.BRACKET_RIGHT, Symbol.BRACKET_RIGHT + Symbol.BRACKET_RIGHT));
        }
        return new Policy(key.product(), Set.copyOf(reservedWords), List.copyOf(quotes));
    }

    /**
     * Converts one entity table into generic validation entries.
     *
     * @param table           the entity metadata containing physical identifiers
     * @param affixRuleConfig the effective physical table-name affix rules
     * @param dialect         dialect used to render physical columns
     * @return validation entries for the table, columns, constraints and referenced identifiers
     */
    private List<Entry> entries(TableMeta table, AffixRuleConfig affixRuleConfig, Dialect dialect) {
        List<Entry> entries = new ArrayList<>();
        String entity = table.entityClass() == null ? null : table.entityClass().getName();
        addOptional(entries, "CATALOG", entity, table.table(), table.catalog(), "catalog", true);
        addOptional(entries, "SCHEMA", entity, table.table(), table.schema(), "schema", true);
        String physicalTable = affixed(table.table(), affixRuleConfig);
        entries.add(
                new Entry("TABLE", entity, null, physicalTable, null, physicalTable, physicalTable, "record", true));

        for (ColumnMeta column : table.columns()) {
            String identifier = dialect.column(column.column());
            entries.add(
                    new Entry("COLUMN", entity, column.property(), physicalTable, column.column(), identifier,
                            column.column(), "value", false));
        }
        for (IndexMeta index : table.indexes()) {
            String columns = joined(index.columns());
            entries.add(
                    new Entry(index.unique() ? "UNIQUE" : "INDEX", entity, properties(table, index.columns()),
                            physicalTable, columns, index.name(), physicalTable + Symbol.UNDERLINE + columns,
                            index.unique() ? "uk" : "idx", false));
            addColumnReferences(entries, table, entity, physicalTable, index.columns());
        }
        PrimaryKeyMeta primaryKey = table.primaryKey();
        if (primaryKey != null) {
            String columns = joined(primaryKey.columns());
            entries.add(
                    new Entry("PRIMARY_KEY", entity, properties(table, primaryKey.columns()), physicalTable, columns,
                            primaryKey.name(), physicalTable, "pk", false));
            addColumnReferences(entries, table, entity, physicalTable, primaryKey.columns());
        }
        for (ForeignKeyMeta foreignKey : table.foreignKeys()) {
            String columns = joined(foreignKey.columns());
            String referencedTable = affixed(foreignKey.referencedTable(), affixRuleConfig);
            entries.add(
                    new Entry("FOREIGN_KEY", entity, properties(table, foreignKey.columns()), physicalTable, columns,
                            foreignKey.name(), physicalTable + Symbol.UNDERLINE + columns, "fk", false));
            addColumnReferences(entries, table, entity, physicalTable, foreignKey.columns());
            addOptional(entries, "REFERENCED_TABLE", entity, physicalTable, referencedTable, "record", true);
            if (foreignKey.referencedColumns() != null) {
                for (String column : foreignKey.referencedColumns()) {
                    entries.add(
                            new Entry("REFERENCED_COLUMN", entity, null, referencedTable, column, column, column,
                                    "value", false));
                }
            }
        }
        return entries;
    }

    /**
     * Adds an optional qualified identifier when present.
     *
     * @param entries    the mutable list receiving the identifier entry
     * @param type       the identifier category used in diagnostics
     * @param entity     the entity class name used in diagnostics
     * @param table      the physical table name used in diagnostics
     * @param identifier the optional identifier; null or blank values are ignored
     * @param suffix     the suffix used to disambiguate replacement suggestions
     * @param qualified  whether the identifier may contain qualified name parts
     */
    private void addOptional(
            List<Entry> entries,
            String type,
            String entity,
            String table,
            String identifier,
            String suffix,
            boolean qualified) {
        if (identifier != null && !identifier.isBlank()) {
            entries.add(new Entry(type, entity, null, table, null, identifier, identifier, suffix, qualified));
        }
    }

    /**
     * Adds referenced columns that are not already represented by an exact mapped column.
     *
     * @param entries       the mutable list receiving column-reference entries
     * @param table         the entity table metadata used to resolve mapped columns
     * @param entity        the entity class name used in diagnostics
     * @param physicalTable the resolved physical table name
     * @param columns       the referenced physical column names; null lists are ignored
     */
    private void addColumnReferences(
            List<Entry> entries,
            TableMeta table,
            String entity,
            String physicalTable,
            List<String> columns) {
        if (columns == null) {
            return;
        }
        for (String column : columns) {
            ColumnMeta mapped = mapped(table, column);
            if (mapped == null || mapped.column() == null || !plain(mapped.column()).equalsIgnoreCase(plain(column))) {
                entries.add(
                        new Entry("COLUMN_REFERENCE", entity, mapped == null ? null : mapped.property(), physicalTable,
                                column, column, column, "value", false));
            }
        }
    }

    /**
     * Finds a mapped column for a physical column reference.
     *
     * @param table  the entity table metadata to search
     * @param column the physical column reference to match
     * @return the first matching mapped column, or {@code null} when none matches
     */
    private ColumnMeta mapped(TableMeta table, String column) {
        String target = plain(column);
        return table.columns().stream().filter(value -> plain(value.column()).equalsIgnoreCase(target)).findFirst()
                .orElse(null);
    }

    /**
     * Resolves Java properties corresponding to physical columns.
     *
     * @param table   the entity table metadata used to resolve properties
     * @param columns the physical column names in declaration order
     * @return comma-separated property names with dashes for missing mappings, or {@code null} for an empty list
     */
    private String properties(TableMeta table, List<String> columns) {
        if (columns == null || columns.isEmpty()) {
            return null;
        }
        return columns.stream().map(column -> mapped(table, column))
                .map(
                        value -> value == null || value.property() == null || value.property().isBlank() ? Symbol.MINUS
                                : value.property())
                .collect(Collectors.joining(Symbol.COMMA));
    }

    /**
     * Applies effective affix rules while retaining an explicit table quote.
     *
     * @param table  the physical table name, optionally quoted
     * @param config the effective affix configuration, or {@code null}
     * @return the affixed table name, retaining surrounding quotes; the original name when no rules apply
     */
    private String affixed(String table, AffixRuleConfig config) {
        if (table == null || config == null || config.getProvider() == null) {
            return table;
        }
        String prefix = config.getProvider().getPrefix();
        String suffix = config.getProvider().getSuffix();
        String simple = plain(table);
        List<String> prefixIgnore = config.getPrefixIgnore();
        List<String> suffixIgnore = config.getSuffixIgnore();
        boolean ignorePrefix = prefixIgnore != null && prefixIgnore.stream().anyMatch(simple::equalsIgnoreCase);
        boolean ignoreSuffix = suffixIgnore != null && suffixIgnore.stream().anyMatch(simple::equalsIgnoreCase);
        if ((prefix == null || prefix.isBlank() || ignorePrefix)
                && (suffix == null || suffix.isBlank() || ignoreSuffix)) {
            return table;
        }
        String physical = (prefix == null || prefix.isBlank() || ignorePrefix || simple.startsWith(prefix)
                ? Normal.EMPTY
                : prefix) + simple
                + (suffix == null || suffix.isBlank() || ignoreSuffix || simple.endsWith(suffix) ? Normal.EMPTY
                        : suffix);
        if (table.length() > 1 && ((table.startsWith(Symbol.DOUBLE_QUOTES) && table.endsWith(Symbol.DOUBLE_QUOTES))
                || (table.startsWith(Symbol.BACKTICK) && table.endsWith(Symbol.BACKTICK))
                || (table.startsWith(Symbol.BRACKET_LEFT) && table.endsWith(Symbol.BRACKET_RIGHT)))) {
            return table.substring(0, 1) + physical + table.substring(table.length() - 1);
        }
        return physical;
    }

    /**
     * Validates all entries and reports every violation together.
     *
     * @param policy        the database reserved-word and quoting rules
     * @param datasourceKey the datasource namespace used in diagnostics
     * @param entries       the identifiers to validate; null collections and entries are ignored
     * @throws MapperException if any identifier violates the database rules
     */
    private void inspect(Policy policy, String datasourceKey, Collection<Entry> entries) {
        List<String> violations = new ArrayList<>();
        if (entries != null) {
            for (Entry entry : entries) {
                if (entry == null) {
                    continue;
                }
                List<String> parts = entry.qualified() ? split(policy, entry.identifier())
                        : Collections.singletonList(entry.identifier());
                for (String part : parts) {
                    String reason = violation(policy, part);
                    if (reason != null) {
                        violations.add(message(entry, part, reason, suggestion(policy, entry)));
                    }
                }
            }
        }
        if (!violations.isEmpty()) {
            throw new MapperException("Mapper identifier validation failed: datasource=" + display(datasourceKey)
                    + ", database=" + display(policy.database()) + ", violations=" + violations.size()
                    + System.lineSeparator() + String.join(System.lineSeparator(), violations));
        }
    }

    /**
     * Returns a violation reason, or {@code null} when the identifier is valid.
     *
     * @param policy     the database reserved-word and quoting rules
     * @param identifier the simple identifier to validate
     * @return the violation reason, or {@code null} when the identifier is valid
     */
    private String violation(Policy policy, String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return "identifier is blank";
        }
        String value = identifier.trim();
        for (Quote quote : policy.quotes()) {
            boolean starts = value.startsWith(quote.start());
            boolean ends = value.endsWith(quote.end());
            if (starts || ends) {
                if (!starts || !ends || value.length() <= quote.start().length() + quote.end().length()) {
                    return "identifier quote is not closed or is empty";
                }
                String content = value.substring(quote.start().length(), value.length() - quote.end().length());
                return escaped(content, quote) ? null : "identifier contains an unescaped quote";
            }
        }
        if (!IDENTIFIER_PATTERN.matcher(value).matches()) {
            return "identifier contains unsupported characters or delimiters";
        }
        return policy.reservedWords().contains(normalize(value)) ? "reserved word" : null;
    }

    /**
     * Tests quote escaping inside an explicitly quoted identifier.
     *
     * @param content the identifier content without its surrounding quotes
     * @param quote   the quote rule defining escaped closing sequences
     * @return {@code true} if every closing quote inside the content is escaped
     */
    private static boolean escaped(String content, Quote quote) {
        int index = 0;
        while (index < content.length()) {
            int end = content.indexOf(quote.end(), index);
            if (end < 0) {
                return true;
            }
            if (!content.startsWith(quote.escapedEnd(), end)) {
                return false;
            }
            index = end + quote.escapedEnd().length();
        }
        return true;
    }

    /**
     * Splits a qualified identifier without splitting quoted content.
     *
     * @param policy     the database quote rules
     * @param identifier the qualified identifier to split
     * @return the qualified parts retaining quotes, or a singleton null entry for a null identifier
     */
    private static List<String> split(Policy policy, String identifier) {
        if (identifier == null) {
            return Collections.singletonList(null);
        }
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        Quote active = null;
        for (int index = 0; index < identifier.length(); index++) {
            if (active == null) {
                Quote opening = opening(policy, identifier, index);
                if (opening != null) {
                    active = opening;
                    current.append(opening.start());
                    index += opening.start().length() - 1;
                } else if (identifier.charAt(index) == Symbol.C_DOT) {
                    parts.add(current.toString());
                    current.setLength(0);
                } else {
                    current.append(identifier.charAt(index));
                }
            } else if (identifier.startsWith(active.escapedEnd(), index)) {
                current.append(active.escapedEnd());
                index += active.escapedEnd().length() - 1;
            } else if (identifier.startsWith(active.end(), index)) {
                current.append(active.end());
                index += active.end().length() - 1;
                active = null;
            } else {
                current.append(identifier.charAt(index));
            }
        }
        parts.add(current.toString());
        return parts;
    }

    /**
     * Finds a quote rule opening at an identifier position.
     *
     * @param policy     the supported database quote rules
     * @param identifier the identifier being scanned
     * @param index      the character offset at which to check for an opening quote
     * @return the first matching quote rule, or {@code null} when none matches
     */
    private static Quote opening(Policy policy, String identifier, int index) {
        return policy.quotes().stream().filter(quote -> identifier.startsWith(quote.start(), index)).findFirst()
                .orElse(null);
    }

    /**
     * Builds one stable replacement suggestion without applying it.
     *
     * @param policy the database reserved-word and quoting rules
     * @param entry  the identifier context supplying a candidate and fallback suffix
     * @return an unquoted replacement name suitable for the supported identifier alphabet
     */
    private String suggestion(Policy policy, Entry entry) {
        String value = StringKit.toLowerCase(
                plain(entry.candidate()).replaceAll("[^A-Za-z0-9_]+", Symbol.UNDERLINE)
                        .replaceAll("_+", Symbol.UNDERLINE).replaceAll("^_+|_+$", Normal.EMPTY));
        if (value.isBlank() || Character.isDigit(value.charAt(0))) {
            value = "mapper" + Symbol.UNDERLINE + value;
        }
        if (!IDENTIFIER_PATTERN.matcher(value).matches() || policy.reservedWords().contains(normalize(value))) {
            value += Symbol.UNDERLINE + entry.suffix();
        }
        return value;
    }

    /**
     * Builds one detailed diagnostic line.
     *
     * @param entry      the identifier and its entity mapping context
     * @param identifier the invalid identifier or qualified name part
     * @param reason     the validation failure reason
     * @param suggestion the proposed replacement name
     * @return a diagnostic line containing mapping context, failure reason and replacement suggestion
     */
    private String message(Entry entry, String identifier, String reason, String suggestion) {
        return "type=" + entry.type() + ", entity=" + display(entry.entity()) + ", property="
                + display(entry.property()) + ", table=" + display(entry.table()) + ", column="
                + display(entry.column()) + ", identifier=" + display(identifier) + ", reason=" + reason
                + ", suggestion=" + suggestion;
    }

    /**
     * JDBC policy cache key.
     *
     * @param url     JDBC connection URL
     * @param product database product name
     * @param version database product version
     */
    private record DatabaseKey(String url, String product, String version) {
    }

    /**
     * Immutable database reserved-word and identifier-quote rules.
     *
     * @param database      normalized database product name
     * @param reservedWords normalized reserved words
     * @param quotes        supported identifier quote pairs
     */
    private record Policy(String database, Set<String> reservedWords, List<Quote> quotes) {
    }

    /**
     * One legal identifier quote pair and its escaped closing representation.
     *
     * @param start      opening quote sequence
     * @param end        closing quote sequence
     * @param escapedEnd escaped closing sequence inside a quoted identifier
     */
    private record Quote(String start, String end, String escapedEnd) {
    }

    /**
     * Physical identifier and diagnostic context.
     *
     * @param type       identifier category
     * @param entity     entity class name
     * @param property   mapped property name
     * @param table      physical table name
     * @param column     physical column name
     * @param identifier identifier being validated
     * @param candidate  unquoted candidate used to build a suggestion
     * @param suffix     suffix used to disambiguate a generated suggestion
     * @param qualified  whether the identifier may contain qualified segments
     */
    private record Entry(String type, String entity, String property, String table, String column, String identifier,
            String candidate, String suffix, boolean qualified) {
    }

    /**
     * Immutable JDBC naming rules owned by one metadata read, never by the shared entity cache.
     */
    public static final class MetadataRules {

        /**
         * Quote delimiters reused from the validator parser; reserved-word validation is not performed by these lookup
         * rules.
         */
        private final Policy policy;

        /**
         * Storage folding flags for unquoted and quoted names, plus fully case-insensitive physical-name comparison.
         * These flags belong to this metadata read and must not be cached on shared entity mappings.
         */
        private final boolean upper, lower, quotedUpper, quotedLower, insensitive;

        /**
         * Captures the current driver's quote and case rules without retaining its connection.
         *
         * @param metadata        the metadata for the active lookup connection
         * @param caseInsensitive whether to ignore case even when JDBC reports identifier folding
         * @throws SQLException when quote or case capabilities cannot be read
         */
        private MetadataRules(DatabaseMetaData metadata, boolean caseInsensitive) throws SQLException {
            List<Quote> quotes = new ArrayList<>();
            String quote = metadata.getIdentifierQuoteString();
            if (quote != null && !quote.isBlank()) {
                quotes.add(new Quote(quote, quote, quote + quote));
            }
            if (metadata.getDatabaseProductName().toLowerCase(java.util.Locale.ROOT).contains("sql server")) {
                quotes.add(new Quote(Symbol.BRACKET_LEFT, Symbol.BRACKET_RIGHT, "]]"));
            }
            policy = new Policy(metadata.getDatabaseProductName(), Set.of(), List.copyOf(quotes));
            upper = !caseInsensitive && metadata.storesUpperCaseIdentifiers();
            lower = !caseInsensitive && metadata.storesLowerCaseIdentifiers();
            quotedUpper = !caseInsensitive && metadata.storesUpperCaseQuotedIdentifiers();
            quotedLower = !caseInsensitive && metadata.storesLowerCaseQuotedIdentifiers();
            insensitive = caseInsensitive || !upper && !lower && !metadata.supportsMixedCaseIdentifiers()
                    && !metadata.supportsMixedCaseQuotedIdentifiers();
        }

        /**
         * Splits a qualified mapping name while preserving delimiters and dots inside quoted components.
         *
         * @param name the optionally qualified mapped name
         * @return ordered components retaining their delimiters; a singleton null component for a null input
         */
        public List<String> parts(String name) {
            return IdentifierValidator.split(policy, name);
        }

        /**
         * Converts one mapped component into its physical comparison key. Quoted content is unescaped and follows
         * quoted-name storage rules; unquoted content follows ordinary storage folding. This does not render SQL.
         *
         * @param mapped one mapped component, optionally quoted
         * @return the physical comparison key, or an empty string for null
         * @throws IllegalArgumentException when a supported delimiter is unclosed, empty, or incorrectly escaped
         */
        public String key(String mapped) {
            if (mapped == null)
                return Normal.EMPTY;
            String value = mapped.trim();
            boolean quoted = false;
            for (Quote quote : policy.quotes()) {
                if (value.startsWith(quote.start()) || value.endsWith(quote.end())) {
                    if (!value.startsWith(quote.start()) || !value.endsWith(quote.end())
                            || value.length() <= quote.start().length() + quote.end().length()) {
                        throw new IllegalArgumentException("Unclosed or empty identifier: " + mapped);
                    }
                    String content = value.substring(quote.start().length(), value.length() - quote.end().length());
                    if (!IdentifierValidator.escaped(content, quote)) {
                        throw new IllegalArgumentException("Invalid identifier escaping: " + mapped);
                    }
                    value = content.replace(quote.escapedEnd(), quote.end());
                    quoted = true;
                    break;
                }
            }
            return (quoted ? quotedUpper : upper) ? value.toUpperCase(java.util.Locale.ROOT)
                    : (quoted ? quotedLower : lower) || insensitive ? value.toLowerCase(java.util.Locale.ROOT) : value;
        }

        /**
         * Builds a key for an already physical JDBC name without applying mapping-side case folding again. Only
         * databases that report fully insensitive identifiers receive case-insensitive comparison.
         *
         * @param actual the physical component returned by JDBC
         * @return the comparison key, or an empty string for null
         */
        public String actualKey(String actual) {
            return actual == null ? Normal.EMPTY : insensitive ? actual.toLowerCase(java.util.Locale.ROOT) : actual;
        }

        /**
         * Compares a physical JDBC component against one mapped component using their respective rules.
         *
         * @param actual the physical name returned by JDBC
         * @param mapped the mapped name, possibly quoted
         * @return true when both non-null names resolve to the same physical comparison key
         */
        public boolean matches(String actual, String mapped) {
            return actual != null && mapped != null && actualKey(actual).equals(key(mapped));
        }

    }

}
