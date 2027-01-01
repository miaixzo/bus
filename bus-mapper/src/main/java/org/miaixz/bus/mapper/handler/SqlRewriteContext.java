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
package org.miaixz.bus.mapper.handler;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

import org.apache.ibatis.mapping.BoundSql;

/**
 * Thread-bound SQL rewrite context for one MyBatis executor invocation.
 *
 * <p>
 * Mapper handlers use this context to pass request-scoped SQL rewrites from executor-level interception to
 * statement-level interception without mutating the shared {@code MappedStatement}.
 * </p>
 *
 * @author Kimi Liu
 */
final class SqlRewriteContext {

    /**
     * Stack of SQL rewrite scopes for nested executor calls on the current thread.
     */
    private static final ThreadLocal<Deque<SqlRewriteContext>> SCOPES = ThreadLocal.withInitial(ArrayDeque::new);

    /**
     * Identifier of the statement rewritten in this executor invocation.
     */
    private String statementId;

    /**
     * Latest SQL after all participating handlers.
     */
    private String sql;

    /**
     * Deferred write bindings for the statement handler's actual BoundSql.
     */
    private Consumer<BoundSql> bindings;

    /**
     * Applies write bindings once, even when a batch or reuse executor requests SQL before preparation.
     *
     * @param target statement to bind
     */
    static void bind(BoundSql target) {
        SqlRewriteContext scope = SCOPES.get().peek();
        if (scope.bindings != null) {
            scope.bindings.accept(target);
            scope.bindings = null;
        }
    }

    /**
     * Closes the current SQL rewrite scope.
     */
    static void close() {
        Deque<SqlRewriteContext> scopes = SCOPES.get();
        if (!scopes.isEmpty()) {
            scopes.pop();
        }
        if (scopes.isEmpty()) {
            SCOPES.remove();
        }
    }

    /**
     * Returns the SQL for this invocation only.
     *
     * @param statementId mapped statement identifier
     * @return rewritten SQL or null
     */
    static String get(String statementId) {
        SqlRewriteContext scope = SCOPES.get().peek();
        return scope != null && statementId != null && statementId.equals(scope.statementId) ? scope.sql : null;
    }

    /**
     * Opens an isolated scope, including for recursive invocations of the same statement.
     */
    static void open() {
        SCOPES.get().push(new SqlRewriteContext());
    }

    /**
     * Records a rewrite without discarding pending parameter changes from an earlier handler.
     *
     * @param statementId mapped statement identifier
     * @param sql         rewritten statement
     */
    static void put(String statementId, String sql) {
        put(statementId, sql, null);
    }

    /**
     * Associates a rewrite and its deferred parameter changes with the current invocation.
     *
     * @param statementId mapped statement identifier
     * @param sql         rewritten statement
     * @param bindings    optional parameter adjustment
     */
    static void put(String statementId, String sql, Consumer<BoundSql> bindings) {
        if (statementId == null || sql == null) {
            return;
        }
        if (SCOPES.get().isEmpty()) {
            open();
        }
        SqlRewriteContext scope = SCOPES.get().peek();
        if (bindings != null || !statementId.equals(scope.statementId)) {
            scope.bindings = bindings;
        }
        scope.statementId = statementId;
        scope.sql = sql;
    }

}
