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
package org.miaixz.bus.mapper.parsing;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.ValidateException;
import org.miaixz.bus.core.xyz.StringKit;

/**
 * Locates the outer query clauses used by paging, visibility and tenant filtering. Offsets refer to the original
 * statement so comments, parameters, quoted text and nested queries need no reconstruction. Filter values are supplied
 * separately when the statement is rendered.
 *
 * @author Kimi Liu
 */
public final class SqlScanner {

    /**
     * Original SQL, including leading and trailing comments.
     */
    private final String sql;

    /**
     * Whether to exclude markers in separated projection aliases from the JDBC parameter count. Clause detection treats
     * delimited aliases as opaque even when no mappings are available.
     */
    private final boolean bracketAliases;

    /**
     * First outer relation following FROM.
     */
    private final String table;

    /**
     * Optional alias, including its original identifier delimiters.
     */
    private final String alias;

    /**
     * First offset after the outer WHERE keyword, or a negative value when absent.
     */
    private final int where;

    /**
     * End of the last significant token before grouping, ordering or pagination.
     */
    private final int boundary;

    /**
     * Offset before the outer ORDER BY, or a negative value when absent.
     */
    private final int order;

    /**
     * End of the outer ordering expression or the insertion point for a new order.
     */
    private final int sortEnd;

    /**
     * Whether the query combines multiple outer branches requiring separate policies.
     */
    private final boolean compound;

    /**
     * Whether the outer row limit requires its ordering to select all tied rows.
     */
    private final boolean ties;

    /**
     * Whether the outer statement already restricts the row range.
     */
    private final boolean limited;

    /**
     * End of the query before an outer row lock, or the last token when no lock is present.
     */
    private final int lock;

    /**
     * Offset after the last significant token, excluding a final delimiter and comments.
     */
    private final int lastToken;

    /**
     * Scans one statement. Parentheses and delimited text are opaque to outer clause recognition.
     *
     * @param sql original SQL
     * @throws ValidateException if delimiters are unbalanced or the input contains multiple statements
     */
    public SqlScanner(String sql) {
        this(sql, true, false);
    }

    /**
     * Resolves ambiguous brackets using the number of bindings supplied by the mapped statement. An array subscript and
     * an implicit SQL Server alias can both look like {@code value [?]}. Only switch to identifier syntax when it
     * accounts for the complete binding list.
     *
     * @param sql      original statement
     * @param bindings number of JDBC bindings, or a negative value for text-only callers
     */
    public SqlScanner(String sql, int bindings) {
        this(sql, true, bindings >= 0 && sql.indexOf(Symbol.C_BRACKET_LEFT) >= 0
                && parameters(sql, 0, sql.length()) != bindings && parameters(sql, 0, sql.length(), true) == bindings);
    }

    /**
     * Scans a query, resolving relation names only for policy rewrites.
     *
     * @param sql            original statement
     * @param filtering      whether a policy needs table and alias information
     * @param bracketAliases whether to recognize implicit bracketed projection aliases
     */
    private SqlScanner(String sql, boolean filtering, boolean bracketAliases) {
        this.bracketAliases = bracketAliases;
        this.sql = sql;
        int last = 0;
        int source = -1;
        int predicate = -1;
        int tail = -1;
        int sorting = -1;
        int paging = -1;
        int locking = -1;
        boolean multiple = false;
        boolean restricted = false;
        boolean withTies = false;
        for (int i = 0; i < sql.length();) {
            char ch = sql.charAt(i);
            if (Character.isWhitespace(ch)) {
                i++;
                continue;
            }
            if (ch == Symbol.C_SEMICOLON) {
                if (skip(sql, i + 1) != sql.length()) {
                    throw new ValidateException("Expected a single SQL statement");
                }
                break;
            }
            if (comment(sql, i)) {
                i = commentEnd(sql, i);
                continue;
            }
            if (ch == Symbol.C_PARENTHESE_RIGHT) {
                throw new ValidateException("Unexpected closing SQL parenthesis");
            }
            if (ch == Symbol.C_DOLLAR || quoted(ch) || ch == Symbol.C_PARENTHESE_LEFT) {
                i = Math.max(i + 1, regionEnd(sql, i, last, true));
            } else if (word(ch)) {
                int start = i++;
                while (i < sql.length() && word(sql.charAt(i))) {
                    i++;
                }
                if (i - start >= 3) {
                    if (source < 0
                            && (matches(sql, start, i, "FROM") || last == 0 && matches(sql, start, i, "UPDATE"))) {
                        source = skip(sql, i);
                    } else if (matches(sql, start, i, "UNION") || matches(sql, start, i, "INTERSECT")
                            || matches(sql, start, i, "EXCEPT") || matches(sql, start, i, "MINUS")) {
                        multiple = true;
                        sorting = paging = locking = -1;
                        restricted = withTies = false;
                    } else if (matches(sql, start, i, "ORDER") && keywordAt(sql, skip(sql, i), "BY")) {
                        sorting = last;
                        if (tail < 0) {
                            tail = last;
                        }
                    } else if (source >= 0 && matches(sql, start, i, "WHERE")) {
                        predicate = i;
                    } else if (restricted && matches(sql, start, i, "WITH") && keywordAt(sql, skip(sql, i), "TIES")) {
                        withTies = true;
                    } else {
                        boolean limit = matches(sql, start, i, "LIMIT") || matches(sql, start, i, "OFFSET")
                                || matches(sql, start, i, "FETCH");
                        boolean forClause = matches(sql, start, i, "FOR");
                        boolean lockClause = matches(sql, start, i, "LOCK");
                        if (limit || source >= 0 && (forClause || lockClause || matches(sql, start, i, "RETURNING"))) {
                            restricted |= limit;
                            if (locking < 0 && (forClause || lockClause)) {
                                int next = skip(sql, i);
                                if (lockClause ? keywordAt(sql, next, "IN")
                                        : keywordAt(sql, next, "UPDATE") || keywordAt(sql, next, "SHARE")
                                                || keywordAt(sql, next, "NO") || keywordAt(sql, next, "KEY")) {
                                    locking = last;
                                }
                            }
                            if (paging < 0) {
                                paging = last;
                            }
                            if (tail < 0) {
                                tail = last;
                            }
                        } else if (source >= 0 && tail < 0
                                && (matches(sql, start, i, "HAVING") || matches(sql, start, i, "WINDOW")
                                        || matches(sql, start, i, "QUALIFY")
                                        || matches(sql, start, i, "GROUP") && keywordAt(sql, skip(sql, i), "BY"))) {
                            tail = last;
                        }
                    }
                }
            } else {
                i++;
            }
            last = i;
        }
        if (!filtering) {
            source = -1;
        }
        lastToken = last;
        lock = locking < 0 ? last : locking;
        limited = restricted;
        ties = withTies;
        int end = source < 0 ? -1 : qualifiedEnd(sql, source);
        table = end > source ? sql.substring(source, end) : Normal.EMPTY;
        alias = table.isEmpty() ? Normal.EMPTY : alias(sql, end);
        where = predicate;
        boundary = tail < 0 ? last : tail;
        order = sorting;
        sortEnd = paging < 0 ? last : paging;
        compound = multiple;
    }

    /**
     * Returns the alias to use when qualifying filter columns.
     *
     * @return alias or an empty string
     */
    public String alias() {
        return alias;
    }

    /**
     * Checks for a constant probe or an explicitly excluded table before resolving a filter. An unsupported query is
     * never exempt and must pass {@link #table()} if a filter is supplied.
     *
     * @param excluded component-specific table exclusion test
     * @return whether both filter resolution and rewriting can be skipped
     */
    public boolean exempt(Predicate<String> excluded) {
        return isProbe() || isFilterable() && ignored(table, excluded);
    }

    /**
     * Inserts a trusted predicate while grouping the entire pre-existing predicate.
     *
     * @param condition policy expression, grouped by the caller when necessary
     * @return filtered statement
     */
    public String filter(String condition) {
        table();
        if (where < 0) {
            return sql.substring(0, boundary) + " WHERE " + condition + sql.substring(boundary);
        }
        return sql.substring(0, where) + Symbol.SPACE + condition + " AND ("
                + sql.substring(where, boundary).stripLeading() + Symbol.PARENTHESE_RIGHT + sql.substring(boundary);
    }

    /**
     * Locates the insertion point of the policy relative to the original JDBC parameters.
     *
     * @return character offset preceding the inserted predicate
     */
    public int filterOffset() {
        return where < 0 ? boundary : where;
    }

    /**
     * Counts bindings before the tenant predicate, accounting for subscript markers in the projection.
     *
     * @param bindings total number of bindings, or a negative value if the bindings will be checked at execution
     * @return number of original parameters before the filter
     * @throws ValidateException if neither bracket interpretation accounts for all parameters
     */
    public int filterParameters(int bindings) {
        int offset = filterOffset();
        int first = sql.indexOf(Symbol.C_QUESTION_MARK);
        int before = first < 0 || first >= offset ? 0 : parameters(sql, 0, offset, bracketAliases);
        if (bindings >= 0 && sql.indexOf(Symbol.C_BRACKET_LEFT) >= 0
                && before + parameters(sql, offset, sql.length(), bracketAliases) != bindings) {
            throw new ValidateException("Ambiguous SQL parameter order");
        }
        return before;
    }

    /**
     * Reads a complete parenthesized column or value group.
     *
     * @param sql   statement text
     * @param start position of the opening parenthesis
     * @return first offset following the group
     */
    public static int groupEnd(String sql, int start) {
        if (start >= sql.length() || sql.charAt(start) != Symbol.C_PARENTHESE_LEFT) {
            throw new ValidateException("Expected a parenthesized SQL list");
        }
        return regionEnd(sql, start, start, false);
    }

    /**
     * Reports the sort of the current query block, ignoring nested queries and delimited identifiers.
     *
     * @return whether the outer statement has an ORDER BY clause
     */
    public boolean hasOrderBy() {
        return order >= 0;
    }

    /**
     * Tests the final SQL Server query for an outer sort after any page wrapping or order replacement.
     *
     * @param sql statement using bracket-delimited identifiers
     * @return whether the outer query has an ORDER BY clause
     */
    public static boolean hasOrderBy(String sql) {
        return new SqlScanner(sql, false, true).hasOrderBy();
    }

    /**
     * Checks whether the outer query selects a limited row set, including a leading SQL Server TOP clause.
     *
     * @return whether an additional page must be applied outside the existing selection
     */
    public boolean hasRowLimit() {
        if (limited) {
            return true;
        }
        int start = skip(sql, 0);
        if (!keywordAt(sql, start, "SELECT")) {
            return false;
        }
        int i = skip(sql, start + 6);
        if (keywordAt(sql, i, "DISTINCT") || keywordAt(sql, i, "ALL")) {
            i = skip(sql, identifierEnd(sql, i));
        }
        if (!keywordAt(sql, i, "TOP")) {
            return false;
        }
        i = skip(sql, i + 3);
        return i < lastToken && (Character.isDigit(sql.charAt(i)) || sql.charAt(i) == Symbol.C_PARENTHESE_LEFT);
    }

    /**
     * Finds the end of an identifier, including any quote delimiters.
     *
     * @param sql   statement
     * @param start first possible identifier character
     * @return exclusive end or the original offset when no identifier is present
     */
    public static int identifierEnd(String sql, int start) {
        if (start < sql.length() && quoted(sql.charAt(start)) && sql.charAt(start) != Symbol.C_SINGLE_QUOTE) {
            return quotedEnd(sql, start);
        }
        while (start < sql.length() && word(sql.charAt(start))) {
            start++;
        }
        return start;
    }

    /**
     * Matches an exclusion against the qualified table name and its unqualified form.
     *
     * @param excluded component-specific exclusion test
     * @return whether the statement is explicitly exempt from filtering
     */
    public boolean ignored(Predicate<String> excluded) {
        return ignored(table(), excluded);
    }

    /**
     * Checks a table referenced by a query or a write statement.
     *
     * @param name     physical table name
     * @param excluded component-specific exclusion test
     * @return whether either spelling is excluded
     */
    public static boolean ignored(String name, Predicate<String> excluded) {
        int qualifier = name.lastIndexOf(Symbol.C_DOT);
        return excluded.test(name) || qualifier >= 0 && excluded.test(name.substring(qualifier + 1));
    }

    /**
     * Finds a keyword in the outer expression.
     *
     * @param sql     SQL fragment
     * @param keyword keyword with identifier boundaries
     * @return first matching offset or {@code -1}
     */
    public static int indexOf(String sql, String keyword) {
        return indexOf(sql, index -> keywordAt(sql, index, keyword));
    }

    /**
     * Tests original character offsets outside nested expressions, comments and quoted text.
     *
     * @param sql     SQL fragment
     * @param matches predicate on an offset in the original text
     * @return first matching offset or {@code -1}
     */
    public static int indexOf(String sql, IntPredicate matches) {
        int last = 0;
        for (int i = 0; i < sql.length();) {
            char ch = sql.charAt(i);
            if (comment(sql, i)) {
                i = commentEnd(sql, i);
                continue;
            }
            int end = regionEnd(sql, i, last, false);
            if (end > i) {
                i = end;
            } else if (matches.test(i)) {
                return i;
            } else {
                i++;
            }
            if (!Character.isWhitespace(ch)) {
                last = i;
            }
        }
        return -1;
    }

    /**
     * Recognizes table-free projections of literals, parameters and SQL clock values, including arithmetic, numeric
     * casts and aliases. Rejects unknown expressions, subqueries and set operations before exemption.
     *
     * @return whether the complete projection is independent of stored data
     */
    public boolean isProbe() {
        if (!table.isEmpty() || compound) {
            return false;
        }
        int start = skip(sql, 0);
        if (!keywordAt(sql, start, "SELECT")) {
            return false;
        }
        boolean value = false;
        List<String> aliases = order < 0 ? null : new ArrayList<>();
        for (int i = skip(sql, start + 6); i < boundary; i = skip(sql, i)) {
            char ch = sql.charAt(i);
            if (ch == Symbol.C_SINGLE_QUOTE) {
                i = quotedEnd(sql, i);
                value = true;
            } else if (Character.isDigit(ch) || ch == Symbol.C_QUESTION_MARK || ch == Symbol.C_DOT) {
                value = true;
                i++;
            } else if (ch == Symbol.C_PARENTHESE_RIGHT) {
                i++;
            } else if (ch == Symbol.C_PARENTHESE_LEFT || ch == Symbol.C_PLUS || ch == Symbol.C_MINUS
                    || value && (ch == Symbol.C_STAR || ch == Symbol.C_SLASH || ch == Symbol.C_PERCENT
                            || ch == Symbol.C_COMMA)) {
                value = false;
                i++;
            } else {
                int end = identifierEnd(sql, i);
                if (end == i) {
                    return false;
                }
                int next = skip(sql, end);
                if (value && keywordAt(sql, i, "AS")) {
                    end = identifierEnd(sql, next);
                    if (end == next || end > boundary) {
                        return false;
                    }
                    i = next;
                    next = skip(sql, end);
                }
                if (value && (end == boundary || next < boundary && sql.charAt(next) == Symbol.C_COMMA)) {
                    if (aliases != null) {
                        aliases.add(StringKit.toUpperCase(sql.substring(i, end)));
                    }
                    i = end;
                    continue;
                }
                switch (StringKit.toUpperCase(sql.substring(i, end))) {
                    case "CURRENT_DATE", "CURRENT_TIME", "CURRENT_TIMESTAMP", "TRUE", "FALSE", "NULL" -> value = true;
                    case "CAST" -> {
                        if (next >= lastToken || sql.charAt(next) != Symbol.C_PARENTHESE_LEFT) {
                            return false;
                        }
                        value = false;
                    }
                    case "INT", "INTEGER", "SMALLINT", "BIGINT", "DECIMAL", "NUMERIC" -> {
                        if (!value) {
                            return false;
                        }
                    }
                    default -> {
                        return false;
                    }
                }
                i = end;
            }
        }
        return value && (order < 0 || order == boundary && probeOrder(aliases)) && (!limited || probeLimit());
    }

    /**
     * Checks a keyword at a known token boundary.
     *
     * @param sql     statement
     * @param index   token offset
     * @param keyword expected keyword
     * @return whether the keyword occupies the entire token
     */
    public static boolean keywordAt(String sql, int index, String keyword) {
        int end = index + keyword.length();
        return index >= 0 && end <= sql.length() && matches(sql, index, end, keyword)
                && (index == 0 || !word(sql.charAt(index - 1))) && (end == sql.length() || !word(sql.charAt(end)));
    }

    /**
     * Prepares a subquery for counting or paging and updates the private copy of its parameter list. Existing row
     * limits are evaluated before applying a second page window.
     *
     * @param clause   replacement ordering, or null to retain the original ordering
     * @param count    whether to omit ordering that cannot affect cardinality
     * @param mappings mutable copy of the original positional mappings
     * @return statement safe to embed or pass to the pagination dialect
     */
    public String page(String clause, boolean count, List<?> mappings) {
        return page(clause, count, mappings, null);
    }

    /**
     * Applies the dialect before an outer locking clause. Count queries omit the lock and its arguments. Rendered
     * counts retain the ordering required by an existing OFFSET or FETCH clause.
     *
     * @param clause   replacement ordering, or null to retain the original ordering
     * @param count    whether to generate a count query
     * @param mappings mutable copy of the original positional mappings
     * @param render   dialect renderer for the unlocked query, or null for a raw template
     * @return rendered SQL with any row lock on the data query only
     * @throws ValidateException if pagination would change the target of the lock or its placement is unsupported
     */
    public String page(String clause, boolean count, List<?> mappings, UnaryOperator<String> render) {
        if (count) {
            boolean keepOrder = render != null && limited && order >= 0 && !keywordAt(sql, skip(sql, sortEnd), "LIMIT");
            clause = ties || keepOrder ? null : Normal.EMPTY;
        }
        String sorted = clause == null ? sql : ordered(clause, mappings);
        int end = sorted.length() - (sql.length() - lock);
        String body = sorted.substring(0, end);
        if (count && lock < lastToken && mappings != null) {
            removeMappings(sorted, end, sorted.length(), mappings);
        }
        if (lock < lastToken && (limited || compound)) {
            throw new ValidateException("Cannot preserve row locks across a derived page query");
        }
        String source = limited && !count ? derived(body) : body;
        String result = render == null ? source : render.apply(source);
        if (count || lock == lastToken) {
            return result;
        }
        if (!result.equals(body)
                && (!result.startsWith(body) || !keywordAt(result, skip(result, body.length()), "LIMIT"))) {
            throw new ValidateException("Cannot preserve row locks for this pagination syntax");
        }
        return result + Symbol.SPACE + sql.substring(lock, lastToken).stripLeading();
    }

    /**
     * Counts JDBC markers in a range bounded by complete SQL tokens. Nested expressions contribute their parameters,
     * while quoted text, escaped question marks and comments do not.
     *
     * @param sql   statement containing the range
     * @param start inclusive start offset
     * @param end   exclusive end offset
     * @return number of positional parameters
     */
    public static int parameters(String sql, int start, int end) {
        return parameters(sql, start, end, false);
    }

    /**
     * Reads a table identifier with optional schema qualifiers.
     *
     * @param sql    statement text
     * @param source first character of the name
     * @return offset after the qualified name
     */
    public static int qualifiedEnd(String sql, int source) {
        int end = identifierEnd(sql, source);
        while (end > source && end < sql.length() && sql.charAt(end) == Symbol.C_DOT) {
            int next = identifierEnd(sql, end + 1);
            if (next == end + 1) {
                throw new ValidateException("Incomplete qualified table name");
            }
            end = next;
        }
        return end;
    }

    /**
     * Advances past whitespace and SQL comments.
     *
     * @param sql   statement
     * @param index original offset
     * @return next significant offset
     */
    public static int skip(String sql, int index) {
        index = skipWhitespace(sql, index);
        while (index < sql.length() && comment(sql, index)) {
            index = skipWhitespace(sql, commentEnd(sql, index));
        }
        return index;
    }

    /**
     * Skips only whitespace, leaving comments intact.
     *
     * @param sql   statement
     * @param index first offset
     * @return next non-whitespace offset
     */
    public static int skipWhitespace(String sql, int index) {
        while (index < sql.length() && Character.isWhitespace(sql.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * Replaces only the outer sort, preserving trailing pagination, locks and comments.
     *
     * @param sql    original statement
     * @param clause replacement ORDER BY clause, or an empty string to remove ordering
     * @return statement with the requested ordering
     */
    public static String sort(String sql, String clause) {
        return new SqlScanner(sql, false, false).ordered(clause, null);
    }

    /**
     * Returns the first table to which an outer predicate can be applied safely.
     *
     * @return source table, preserving its schema qualifier
     * @throws ValidateException if there is no direct source or a single filter would cover only one branch
     */
    public String table() {
        if (!isFilterable()) {
            throw new ValidateException("Cannot apply a single filter to this SQL query");
        }
        return table;
    }

    /**
     * Preserves the original row selection and its bindings inside a derived table. Only output column names and
     * ordinals can be reused for the outer order without evaluating expressions or binding parameters twice.
     *
     * @param clause validated outer ordering, or null to reuse the original sort
     * @param count  whether to return the inner statement for counting
     * @return the query without trailing delimiters, wrapped only for a second page window
     * @throws ValidateException if a lock or an ordering expression cannot be preserved
     */
    public String window(String clause, boolean count) {
        if (lock < lastToken) {
            throw new ValidateException("Cannot preserve row locks across a derived page query");
        }
        String body = sql.substring(0, lastToken);
        if (count || !hasRowLimit()) {
            return body;
        }
        String source = derived(body);
        if (clause != null) {
            return source + Symbol.SPACE + clause;
        }
        if (order < 0) {
            return source;
        }
        int i = orderStart();
        StringBuilder sorted = new StringBuilder(source).append(" ORDER BY ");
        while (i < sortEnd) {
            int end = identifierEnd(sql, i);
            while (end > i && end < sortEnd && sql.charAt(end) == Symbol.C_DOT) {
                i = end + 1;
                end = identifierEnd(sql, i);
            }
            if (end == i) {
                break;
            }
            sorted.append(sql, i, end);
            i = skip(sql, end);
            if (keywordAt(sql, i, "ASC") || keywordAt(sql, i, "DESC")) {
                end = identifierEnd(sql, i);
                sorted.append(Symbol.SPACE).append(sql, i, end);
                i = skip(sql, end);
            }
            if (i >= sortEnd) {
                return sorted.toString();
            }
            if (sql.charAt(i) != Symbol.C_COMMA) {
                break;
            }
            sorted.append(Symbol.COMMA).append(Symbol.SPACE);
            i = skip(sql, i + 1);
        }
        throw new ValidateException("Cannot project the ordering of the original page");
    }

    /**
     * Reads an explicit or implicit table alias.
     *
     * @param sql statement
     * @param end end of the table name
     * @return alias or an empty string
     */
    private static String alias(String sql, int end) {
        int start = skip(sql, end);
        if (keywordAt(sql, start, "AS")) {
            start = skip(sql, start + 2);
        }
        String value = sql.substring(start, identifierEnd(sql, start));
        return switch (StringKit.toUpperCase(value)) {
            case "WHERE", "GROUP", "ORDER", "HAVING", "LIMIT", "OFFSET", "FETCH", "FOR", "JOIN", "INNER", "LEFT", "RIGHT", "FULL", "CROSS", "NATURAL", "OUTER", "UNION", "EXCEPT", "INTERSECT", "MINUS", "WINDOW", "QUALIFY", "WITH", "USE", "FORCE", "IGNORE", "LOCK", "SET", "RETURNING", "USING" -> Normal.EMPTY;
            default -> value;
        };
    }

    /**
     * Distinguishes array constructors and subscripts from bracket-delimited identifiers. Whitespace and comments may
     * separate a subscript from its operand. At a projection boundary a separated alias can contain clause keywords. A
     * possible JDBC subscript must still agree with the mapped bindings.
     *
     * @param sql            statement being scanned
     * @param start          opening bracket offset
     * @param end            end of the preceding token
     * @param bracketAliases whether the bindings allow implicit aliases at projection boundaries
     * @return whether the bracket starts an array expression
     */
    private static boolean arrayBracket(String sql, int start, int end, boolean bracketAliases) {
        if (end == 0) {
            return false;
        }
        char previous = sql.charAt(end - 1);
        if (!word(previous) && previous != Symbol.C_BRACKET_RIGHT && previous != Symbol.C_PARENTHESE_RIGHT
                && previous != Symbol.C_DOUBLE_QUOTES && previous != Symbol.C_BACKTICK) {
            return false;
        }
        int first = end;
        while (first > 0 && word(sql.charAt(first - 1))) {
            first--;
        }
        if (keywordAt(sql, first, "ARRAY")) {
            return true;
        }
        if (start > end) {
            int right = sql.indexOf(Symbol.C_BRACKET_RIGHT, start);
            if (right > start && sql.indexOf(Symbol.C_BRACKET_LEFT, start + 1, right) < 0
                    && (bracketAliases || sql.indexOf(Symbol.C_QUESTION_MARK, start, right) < 0)) {
                int next = skip(sql, quotedEnd(sql, start));
                if (keywordAt(sql, next, "FROM") || next < sql.length() && sql.charAt(next) == Symbol.C_COMMA) {
                    return false;
                }
            }
            int content = skip(sql, start + 1);
            if (content < sql.length() && Character.isLetter(sql.charAt(content))) {
                int next = skip(sql, identifierEnd(sql, content));
                if (next < sql.length()
                        && (sql.charAt(next) == Symbol.C_BRACKET_RIGHT || sql.charAt(next) == Symbol.C_QUESTION_MARK)) {
                    return false;
                }
            }
        }
        if (first == end) {
            return true;
        }
        return switch (StringKit.toUpperCase(sql.substring(first, end))) {
            case "SELECT", "DISTINCT", "ALL", "AS", "FROM", "JOIN", "ON", "USING", "WHERE", "BY", "HAVING", "UPDATE", "INTO", "SET", "RETURNING", "AND", "OR", "NOT", "WHEN", "THEN", "ELSE" -> false;
            default -> true;
        };
    }

    /**
     * Recognizes a comment opener at a valid offset.
     *
     * @param sql   statement
     * @param index character offset
     * @return whether a line or block comment begins here
     */
    private static boolean comment(String sql, int index) {
        char ch = sql.charAt(index);
        return ch == Symbol.C_MINUS && sql.startsWith("--", index)
                || ch == Symbol.C_SLASH && sql.startsWith("/*", index);
    }

    /**
     * Finds the end of a comment. Nested block comments have dialect-dependent semantics.
     *
     * @param sql   statement
     * @param index comment opener
     * @return first offset following the comment text
     * @throws ValidateException if a block comment is ambiguous or incomplete
     */
    private static int commentEnd(String sql, int index) {
        if (sql.charAt(index) == Symbol.C_MINUS) {
            index += 2;
            while (index < sql.length() && sql.charAt(index) != Symbol.C_CR && sql.charAt(index) != Symbol.C_LF) {
                index++;
            }
            return index;
        }
        for (int i = index + 2; i < sql.length(); i++) {
            if (sql.startsWith("*/", i)) {
                return i + 2;
            }
            if (sql.startsWith("/*", i)) {
                throw new ValidateException("Ambiguous nested SQL comment");
            }
        }
        throw new ValidateException("Unclosed SQL comment");
    }

    /**
     * Wraps an existing row selection before applying another page.
     *
     * @param body statement without a terminator or locking clause
     * @return a query over the selected rows
     */
    private static String derived(String body) {
        return "SELECT * FROM (" + body + ") page_source";
    }

    /**
     * Skips a PostgreSQL dollar-quoted literal.
     *
     * @param sql   statement
     * @param start initial dollar sign
     * @return original offset for a non-delimiter or the end of the literal
     * @throws ValidateException for an unterminated literal
     */
    private static int dollarEnd(String sql, int start) {
        int end = start + 1;
        while (end < sql.length() && sql.charAt(end) != Symbol.C_DOLLAR && word(sql.charAt(end))) {
            end++;
        }
        if (end == sql.length() || sql.charAt(end) != Symbol.C_DOLLAR) {
            return start;
        }
        String delimiter = sql.substring(start, end + 1);
        int close = sql.indexOf(delimiter, end + 1);
        if (close < 0) {
            throw new ValidateException("Unclosed dollar-quoted SQL literal");
        }
        return close + delimiter.length();
    }

    /**
     * Tests whether one outer predicate can cover the statement without requiring a source table for an optional filter
     * that may not apply.
     *
     * @return whether the statement has a single filterable outer source
     */
    private boolean isFilterable() {
        return !table.isEmpty() && !compound && where < boundary;
    }

    /**
     * Checks the boundaries of an already scanned token.
     *
     * @param sql     statement
     * @param start   first character
     * @param end     exclusive end
     * @param keyword expected keyword
     * @return whether the entire token matches
     */
    private static boolean matches(String sql, int start, int end, String keyword) {
        return end - start == keyword.length() && sql.regionMatches(true, start, keyword, 0, keyword.length());
    }

    /**
     * Applies a single outer ordering edit to the SQL and its positional bindings.
     *
     * @param clause   replacement ordering or an empty string for counts
     * @param mappings mutable mappings, or null for text-only callers
     * @return rewritten SQL including the original trailing delimiters
     */
    private String ordered(String clause, List<?> mappings) {
        if ((order < 0 || ties) && clause.isEmpty()) {
            return sql;
        }
        if (order > sortEnd) {
            throw new ValidateException("Ambiguous SQL ordering and pagination");
        }
        int start = order < 0 ? sortEnd : order;
        if (mappings != null && !mappings.isEmpty() && start < sortEnd) {
            removeMappings(sql, start, sortEnd, mappings);
        }
        if (clause.isEmpty() && sortEnd == sql.length()) {
            return sql.substring(0, start);
        }
        return sql.substring(0, start) + (clause.isEmpty() ? Normal.EMPTY : Symbol.SPACE + clause)
                + sql.substring(sortEnd);
    }

    /**
     * Skips the outer ORDER BY keywords and intervening comments.
     *
     * @return start of the first sorting expression
     */
    private int orderStart() {
        int by = skip(sql, identifierEnd(sql, skip(sql, order)));
        return skip(sql, identifierEnd(sql, by));
    }

    /**
     * Counts positional markers within complete tokens using the selected bracket syntax.
     *
     * @param sql            statement containing the range
     * @param start          inclusive start offset
     * @param end            exclusive end offset
     * @param bracketAliases whether to recognize implicit bracketed projection aliases
     * @return number of JDBC parameters
     */
    private static int parameters(String sql, int start, int end, boolean bracketAliases) {
        int count = 0;
        for (int i = start, last = start; i < end;) {
            char ch = sql.charAt(i);
            if (Character.isWhitespace(ch)) {
                i++;
                continue;
            }
            if (comment(sql, i)) {
                i = commentEnd(sql, i);
                continue;
            }
            if (ch == Symbol.C_QUESTION_MARK) {
                if (i + 1 < end && sql.charAt(i + 1) == ch) {
                    i++;
                } else {
                    count++;
                }
            } else if (quoted(ch) || ch == Symbol.C_DOLLAR) {
                i = Math.max(i + 1, regionEnd(sql, i, last, bracketAliases));
                last = i;
                continue;
            }
            last = ++i;
        }
        return count;
    }

    /**
     * Checks the complete row limit of a constant projection. Only integer literals and JDBC parameters may supply row
     * counts.
     *
     * @return whether the tail contains only a limit, offset or fetch clause
     */
    private boolean probeLimit() {
        int i = skip(sql, sortEnd);
        boolean comma = false;
        while (i < lastToken) {
            boolean fetch = keywordAt(sql, i, "FETCH");
            boolean offset = keywordAt(sql, i, "OFFSET");
            boolean limit = keywordAt(sql, i, "LIMIT");
            if (!fetch && !offset && !limit && !comma) {
                return false;
            }
            i = skip(sql, comma ? i + 1 : identifierEnd(sql, i));
            boolean direction = fetch && (keywordAt(sql, i, "FIRST") || keywordAt(sql, i, "NEXT"));
            if (direction) {
                i = skip(sql, identifierEnd(sql, i));
            }
            boolean implicit = fetch && (keywordAt(sql, i, "ROW") || keywordAt(sql, i, "ROWS"));
            if (i < lastToken && sql.charAt(i) == Symbol.C_QUESTION_MARK) {
                i++;
            } else if (!implicit) {
                int end = identifierEnd(sql, i);
                if (i == end || !StringKit.isNumeric(sql.substring(i, end))) {
                    return false;
                }
                i = end;
            }
            i = skip(sql, i);
            boolean rows = (offset || fetch) && (keywordAt(sql, i, "ROW") || keywordAt(sql, i, "ROWS"));
            if (rows) {
                i = skip(sql, identifierEnd(sql, i));
            }
            if (fetch) {
                if (order >= 0 && direction && rows && keywordAt(sql, i, "WITH")) {
                    i = skip(sql, i + 4);
                    return keywordAt(sql, i, "TIES") && i + 4 == lastToken;
                }
                return keywordAt(sql, i, "ONLY") && i + 4 == lastToken;
            }
            comma = limit && i < lastToken && sql.charAt(i) == Symbol.C_COMMA;
        }
        return true;
    }

    /**
     * Accepts only projection aliases and numeric positions in a table-free ordering clause.
     *
     * @param aliases normalized names declared by this projection
     * @return whether the complete ordering is independent of table data
     */
    private boolean probeOrder(List<String> aliases) {
        int i = orderStart();
        while (i < sortEnd) {
            int end = identifierEnd(sql, i);
            String key = sql.substring(i, end);
            if (end == i || !StringKit.isNumeric(key) && !aliases.contains(StringKit.toUpperCase(key))) {
                return false;
            }
            i = skip(sql, end);
            if (keywordAt(sql, i, "ASC") || keywordAt(sql, i, "DESC")) {
                i = skip(sql, identifierEnd(sql, i));
            }
            if (keywordAt(sql, i, "NULLS")) {
                i = skip(sql, i + 5);
                if (!keywordAt(sql, i, "FIRST") && !keywordAt(sql, i, "LAST")) {
                    return false;
                }
                i = skip(sql, identifierEnd(sql, i));
            }
            if (i >= sortEnd) {
                return true;
            }
            if (sql.charAt(i) != Symbol.C_COMMA) {
                return false;
            }
            i = skip(sql, i + 1);
        }
        return false;
    }

    /**
     * Recognizes strings and delimited identifiers.
     *
     * @param value opening character
     * @return whether the character opens a quoted region
     */
    private static boolean quoted(char value) {
        return value == Symbol.C_SINGLE_QUOTE || value == Symbol.C_DOUBLE_QUOTES || value == Symbol.C_BACKTICK
                || value == Symbol.C_BRACKET_LEFT;
    }

    /**
     * Skips quoted text, including doubled closing delimiters.
     *
     * @param sql   statement
     * @param start opening delimiter
     * @return offset after the closing delimiter
     * @throws ValidateException for an unterminated region
     */
    private static int quotedEnd(String sql, int start) {
        char open = sql.charAt(start);
        char close = open == Symbol.C_BRACKET_LEFT ? Symbol.C_BRACKET_RIGHT : open;
        for (int i = start + 1; i < sql.length(); i++) {
            if (sql.charAt(i) == close) {
                if (i + 1 == sql.length() || sql.charAt(i + 1) != close) {
                    return i + 1;
                }
                i++;
            }
        }
        throw new ValidateException("Unclosed SQL quotation");
    }

    /**
     * Skips an opaque region, using a depth counter rather than recursion for nested expressions.
     *
     * @param sql            statement
     * @param start          possible opening offset
     * @param last           end of the previous significant token
     * @param bracketAliases whether to recognize implicit bracketed projection aliases
     * @return offset after the region or the original position for ordinary text
     * @throws ValidateException if a nested expression is incomplete
     */
    private static int regionEnd(String sql, int start, int last, boolean bracketAliases) {
        int depth = 0;
        int i = start;
        do {
            if (i == sql.length()) {
                throw new ValidateException("Unclosed SQL parenthesis");
            }
            char ch = sql.charAt(i);
            if (ch == Symbol.C_PARENTHESE_LEFT) {
                depth++;
                i++;
            } else if (depth > 0 && ch == Symbol.C_PARENTHESE_RIGHT) {
                depth--;
                i++;
            } else if (quoted(ch) && (ch != Symbol.C_BRACKET_LEFT || !arrayBracket(sql, i, last, bracketAliases))) {
                i = quotedEnd(sql, i);
            } else if (ch == Symbol.C_DOLLAR) {
                int end = dollarEnd(sql, i);
                if (end == i && depth == 0) {
                    return i;
                }
                i = Math.max(i + 1, end);
            } else if (comment(sql, i)) {
                i = commentEnd(sql, i);
                continue;
            } else if (depth == 0) {
                return start;
            } else {
                i++;
            }
            if (!Character.isWhitespace(ch)) {
                last = i;
            }
        } while (depth > 0);
        return i;
    }

    /**
     * Removes bindings only when the marker counts agree with the original parameter list.
     *
     * @param sql      statement before the edit
     * @param start    first offset to remove
     * @param end      first retained offset after the edit
     * @param mappings mutable parameter list
     */
    private void removeMappings(String sql, int start, int end, List<?> mappings) {
        int removed = parameters(sql, start, end, bracketAliases);
        if (removed == 0 && sql.indexOf(Symbol.C_QUESTION_MARK, start) < 0) {
            return;
        }
        int first = parameters(sql, 0, start, bracketAliases);
        if (first + removed + parameters(sql, end, sql.length(), bracketAliases) != mappings.size()) {
            throw new ValidateException("Ambiguous SQL parameter order");
        }
        if (removed > 0) {
            mappings.subList(first, first + removed).clear();
        }
    }

    /**
     * Tests an unquoted identifier character.
     *
     * @param value input character
     * @return whether the character belongs to an identifier
     */
    private static boolean word(char value) {
        return Character.isLetterOrDigit(value) || value == Symbol.C_UNDERLINE || value == Symbol.C_DOLLAR;
    }

}
