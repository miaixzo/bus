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
package org.miaixz.bus.mapper.feature.visible;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.Visible;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.mapper.parsing.SqlScanner;

/**
 * Visibility builder.
 *
 * <p>
 * Responsible for data visibility control logic. This class handles:
 * </p>
 * <ul>
 * <li>Entity metadata caching and management</li>
 * <li>SQL modification to add visibility conditions</li>
 * <li>Table name and alias extraction</li>
 * <li>Visibility condition generation</li>
 * </ul>
 *
 * @author Kimi Liu
 */
public class VisibleBuilder {

    /**
     * Cache for entity visibility metadata.
     */
    private final Map<Class<?>, Boolean> visibilityCache = new ConcurrentHashMap<>();

    /**
     * Visibility configuration.
     */
    private final VisibleConfig config;

    /**
     * Constructor.
     *
     * @param config the visibility configuration
     */
    public VisibleBuilder(VisibleConfig config) {
        this.config = config;
    }

    /**
     * Applies the configured policy to the outer query. Explicit exclusions and empty policies leave the original SQL
     * untouched. Provider failures propagate to prevent an unrestricted query.
     *
     * @param sql original SQL
     * @return filtered query or the original statement when filtering is not requested
     * @throws RuntimeException if the query cannot be filtered or the provider fails
     */
    public String applyVisibility(String sql) {
        if (config.getProvider() == null || StringKit.isEmpty(sql)) {
            return sql;
        }
        SqlScanner query = new SqlScanner(sql);
        if (query.exempt(config::isIgnore)) {
            return sql;
        }
        String alias = query.alias();
        String condition = normalizeCondition(config.getProvider().getVisible(query.table(), alias), alias);
        return StringKit.isEmpty(condition) ? sql
                : query.filter(Symbol.PARENTHESE_LEFT + condition + Symbol.PARENTHESE_RIGHT);
    }

    /**
     * Clear metadata cache.
     */
    public void clear() {
        visibilityCache.clear();
    }

    /**
     * Check if entity requires visibility control.
     *
     * @param entityClass the entity class
     * @return true if visibility control is required, false otherwise
     */
    public boolean requiresVisibility(Class<?> entityClass) {
        if (entityClass == null) {
            return false;
        }
        return visibilityCache.computeIfAbsent(entityClass, this::hasVisibleAnnotation);
    }

    /**
     * Check if entity class has @Visible annotation.
     *
     * @param entityClass the entity class
     * @return true if has annotation, false otherwise
     */
    private boolean hasVisibleAnnotation(Class<?> entityClass) {
        return entityClass.isAnnotationPresent(Visible.class);
    }

    /**
     * Tests whether a character may start an unquoted SQL token during condition parsing.
     * <p>
     * This clause parser does not validate identifiers.
     * </p>
     *
     * @param value the character to test
     * @return {@code true} when the character can start the parsed token
     */
    private boolean identifierStart(char value) {
        return Character.isLetter(value) || value == Symbol.C_UNDERLINE;
    }

    /**
     * Normalizes a provider condition for SQL without a real table alias.
     * <p>
     * Older provider examples concatenated {@code tableAlias + ".column"}. When the SQL has no alias, the corrected
     * alias value is empty, so those implementations would otherwise produce a leading dot such as {@code .user_id}.
     * This keeps that common legacy expression valid without inventing a table-name qualifier.
     *
     * @param condition  the provider condition
     * @param tableAlias the real table alias, or empty when absent
     * @return the normalized provider condition
     */
    private String normalizeCondition(String condition, String tableAlias) {
        if (StringKit.isEmpty(condition) || StringKit.isNotEmpty(tableAlias)) {
            return condition;
        }
        StringBuilder builder = null;
        boolean singleQuoted = false;
        boolean doubleQuoted = false;
        for (int i = 0; i < condition.length(); i++) {
            char current = condition.charAt(i);
            if (singleQuoted) {
                if (current == Symbol.C_SINGLE_QUOTE && i + 1 < condition.length()
                        && condition.charAt(i + 1) == Symbol.C_SINGLE_QUOTE) {
                    if (builder != null) {
                        builder.append(current).append(condition.charAt(i + 1));
                    }
                    i++;
                    continue;
                }
                if (current == Symbol.C_SINGLE_QUOTE) {
                    singleQuoted = false;
                }
            } else if (doubleQuoted) {
                if (current == Symbol.C_DOUBLE_QUOTES && i + 1 < condition.length()
                        && condition.charAt(i + 1) == Symbol.C_DOUBLE_QUOTES) {
                    if (builder != null) {
                        builder.append(current).append(condition.charAt(i + 1));
                    }
                    i++;
                    continue;
                }
                if (current == Symbol.C_DOUBLE_QUOTES) {
                    doubleQuoted = false;
                }
            } else if (current == Symbol.C_SINGLE_QUOTE) {
                singleQuoted = true;
            } else if (current == Symbol.C_DOUBLE_QUOTES) {
                doubleQuoted = true;
            }
            if (!singleQuoted && !doubleQuoted && current == Symbol.C_DOT && removableLeadingDot(condition, i)) {
                if (builder == null) {
                    builder = new StringBuilder(condition.length());
                    builder.append(condition, 0, i);
                }
                continue;
            }
            if (builder != null) {
                builder.append(current);
            }
        }
        return builder == null ? condition : builder.toString();
    }

    /**
     * Tests whether a dot belongs to a legacy alias-prefix expression that should be removed.
     *
     * @param condition the provider condition
     * @param index     the dot index
     * @return {@code true} when the dot can be removed
     */
    private boolean removableLeadingDot(String condition, int index) {
        if (index + 1 >= condition.length() || !identifierStart(condition.charAt(index + 1))) {
            return false;
        }
        if (index == 0) {
            return true;
        }
        char previous = condition.charAt(index - 1);
        return Character.isWhitespace(previous) || previous == Symbol.C_PARENTHESE_LEFT
                || previous == Symbol.C_BRACKET_LEFT || previous == Symbol.C_BRACE_LEFT || previous == Symbol.C_COMMA
                || previous == Symbol.C_EQUAL || previous == Symbol.C_LT || previous == Symbol.C_GT
                || previous == Symbol.C_NOT || previous == Symbol.C_AND || previous == Symbol.C_OR
                || previous == Symbol.C_PLUS || previous == Symbol.C_MINUS || previous == Symbol.C_STAR
                || previous == Symbol.C_SLASH;
    }

}
