package com.svedentsov.qa.agent.datageneration.domain;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Fail-closed lexical boundary for AI-generated data-subset SQL.
 *
 * <p>This is intentionally stricter than PostgreSQL grammar.  The subset agent is a
 * read tool: only one SELECT statement (optionally introduced by read-only CTEs) is
 * accepted.  The database read-only transaction remains the authoritative second
 * line of defense against parser gaps and user-defined SQL functions.</p>
 */
@Component
public class ReadOnlySubsetSqlValidator {

    static final int MAX_SQL_LENGTH = 65_536;

    private static final Set<String> FORBIDDEN_WORDS = Set.of(
            "insert", "update", "delete", "merge", "upsert",
            "create", "alter", "drop", "truncate", "comment",
            "grant", "revoke", "copy", "do", "call", "execute",
            "prepare", "deallocate", "declare", "fetch", "move", "close",
            "vacuum", "analyze", "cluster", "reindex", "refresh", "lock",
            "discard", "listen", "unlisten", "notify", "checkpoint",
            "begin", "commit", "rollback", "savepoint", "release", "start",
            "set", "reset", "into"
    );

    private static final Set<String> FORBIDDEN_FUNCTIONS = Set.of(
            "nextval", "setval",
            "pg_advisory_lock", "pg_try_advisory_lock",
            "pg_advisory_xact_lock", "pg_try_advisory_xact_lock",
            "pg_notify", "pg_terminate_backend", "pg_cancel_backend",
            "pg_reload_conf", "pg_rotate_logfile", "pg_switch_wal",
            "pg_create_restore_point", "pg_log_backend_memory_contexts",
            "pg_backup_start", "pg_backup_stop", "pg_promote",
            "pg_replication_origin_advance", "pg_export_snapshot",
            "set_config", "lo_import", "lo_export",
            "dblink", "dblink_exec", "dblink_connect", "dblink_connect_u",
            "pg_read_file", "pg_read_binary_file", "pg_ls_dir", "pg_stat_file",
            "pg_ls_logdir", "pg_ls_waldir", "pg_ls_archive_statusdir", "pg_ls_tmpdir"
    );

    public String requireReadOnlyQuery(String rawSql) {
        if (rawSql == null || rawSql.isBlank()) {
            throw rejected("query is blank");
        }
        if (rawSql.length() > MAX_SQL_LENGTH) {
            throw rejected("query exceeds the maximum length");
        }
        if (rawSql.indexOf('\0') >= 0) {
            throw rejected("query contains a NUL character");
        }

        String sql = rawSql.trim();
        List<Token> tokens = tokenize(sql);
        if (tokens.isEmpty()) {
            throw rejected("query has no SQL tokens");
        }

        validateSingleStatement(tokens);
        validateStatementShape(tokens);
        validateForbiddenOperations(tokens);
        validateNoUnicodeEscapedIdentifiers(tokens);
        validateDangerousFunctions(tokens);
        validateLockingClauses(tokens);
        return sql;
    }

    private void validateSingleStatement(List<Token> tokens) {
        int semicolons = 0;
        int lastSemicolon = -1;
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.get(index).symbol(";")) {
                semicolons++;
                lastSemicolon = index;
            }
        }
        if (semicolons > 1 || (semicolons == 1 && lastSemicolon != tokens.size() - 1)) {
            throw rejected("only one SQL statement is allowed");
        }
    }

    private void validateStatementShape(List<Token> tokens) {
        Token first = tokens.getFirst();
        if (!first.word("select") && !first.word("with")) {
            throw rejected("only SELECT or WITH ... SELECT is allowed");
        }

        int depth = 0;
        boolean topLevelSelect = false;
        for (Token token : tokens) {
            if (token.symbol("(")) {
                depth++;
            } else if (token.symbol(")")) {
                depth--;
                if (depth < 0) {
                    throw rejected("query has unbalanced parentheses");
                }
            } else if (depth == 0 && token.word("select")) {
                topLevelSelect = true;
            }
        }
        if (depth != 0) {
            throw rejected("query has unbalanced parentheses");
        }
        if (!topLevelSelect) {
            throw rejected("WITH must terminate in a top-level SELECT");
        }
    }

    private void validateForbiddenOperations(List<Token> tokens) {
        for (Token token : tokens) {
            if (token.type() == TokenType.WORD && FORBIDDEN_WORDS.contains(token.normalized())) {
                throw rejected("query contains a forbidden SQL operation");
            }
        }
    }

    private void validateDangerousFunctions(List<Token> tokens) {
        for (int index = 0; index + 1 < tokens.size(); index++) {
            Token token = tokens.get(index);
            if (token.identifier()
                    && FORBIDDEN_FUNCTIONS.contains(token.normalized())
                    && tokens.get(index + 1).symbol("(")) {
                throw rejected("query calls a forbidden side-effecting function");
            }
        }
    }

    private void validateNoUnicodeEscapedIdentifiers(List<Token> tokens) {
        for (int index = 0; index + 2 < tokens.size(); index++) {
            if (tokens.get(index).word("u")
                    && tokens.get(index + 1).symbol("&")
                    && tokens.get(index + 2).type() == TokenType.QUOTED_IDENTIFIER) {
                throw rejected("Unicode-escaped identifiers are not allowed");
            }
        }
    }

    private void validateLockingClauses(List<Token> tokens) {
        for (int index = 0; index < tokens.size(); index++) {
            if (!tokens.get(index).word("for")) {
                continue;
            }
            int cursor = index + 1;
            while (cursor < tokens.size() && (tokens.get(cursor).word("no")
                    || tokens.get(cursor).word("key"))) {
                cursor++;
            }
            if (cursor < tokens.size()
                    && (tokens.get(cursor).word("update") || tokens.get(cursor).word("share"))) {
                throw rejected("row-locking SELECT clauses are not allowed");
            }
        }
    }

    private List<Token> tokenize(String sql) {
        List<Token> tokens = new ArrayList<>();
        int index = 0;
        while (index < sql.length()) {
            char current = sql.charAt(index);
            if (Character.isWhitespace(current)) {
                index++;
                continue;
            }
            if (current == '-' && hasNext(sql, index, '-')) {
                index = skipLineComment(sql, index + 2);
                continue;
            }
            if (current == '/' && hasNext(sql, index, '*')) {
                index = skipBlockComment(sql, index + 2);
                continue;
            }
            if (current == '\'') {
                index = skipStringLiteral(sql, index);
                continue;
            }
            if (current == '"') {
                QuotedToken quoted = quotedIdentifier(sql, index);
                tokens.add(new Token(TokenType.QUOTED_IDENTIFIER, quoted.value()));
                index = quoted.nextIndex();
                continue;
            }
            if (current == '$') {
                String delimiter = dollarDelimiter(sql, index);
                if (delimiter != null) {
                    int end = sql.indexOf(delimiter, index + delimiter.length());
                    if (end < 0) {
                        throw rejected("query has an unterminated dollar-quoted string");
                    }
                    index = end + delimiter.length();
                    continue;
                }
            }
            if (isIdentifierStart(current)) {
                int start = index++;
                while (index < sql.length() && isIdentifierPart(sql.charAt(index))) {
                    index++;
                }
                tokens.add(new Token(TokenType.WORD, sql.substring(start, index)));
                continue;
            }
            tokens.add(new Token(TokenType.SYMBOL, String.valueOf(current)));
            index++;
        }
        return List.copyOf(tokens);
    }

    private int skipLineComment(String sql, int index) {
        int newline = sql.indexOf('\n', index);
        return newline < 0 ? sql.length() : newline + 1;
    }

    private int skipBlockComment(String sql, int index) {
        int depth = 1;
        while (index < sql.length()) {
            if (sql.charAt(index) == '/' && hasNext(sql, index, '*')) {
                depth++;
                index += 2;
                continue;
            }
            if (sql.charAt(index) == '*' && hasNext(sql, index, '/')) {
                depth--;
                index += 2;
                if (depth == 0) {
                    return index;
                }
                continue;
            }
            index++;
        }
        throw rejected("query has an unterminated block comment");
    }

    private int skipStringLiteral(String sql, int quoteIndex) {
        boolean escapeSyntax = quoteIndex > 0
                && (sql.charAt(quoteIndex - 1) == 'e' || sql.charAt(quoteIndex - 1) == 'E')
                && (quoteIndex == 1 || !isIdentifierPart(sql.charAt(quoteIndex - 2)));
        int index = quoteIndex + 1;
        while (index < sql.length()) {
            char current = sql.charAt(index);
            if (escapeSyntax && current == '\\') {
                index += 2;
                continue;
            }
            if (current == '\'') {
                if (index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    index += 2;
                    continue;
                }
                return index + 1;
            }
            index++;
        }
        throw rejected("query has an unterminated string literal");
    }

    private QuotedToken quotedIdentifier(String sql, int quoteIndex) {
        StringBuilder value = new StringBuilder();
        int index = quoteIndex + 1;
        while (index < sql.length()) {
            char current = sql.charAt(index);
            if (current == '"') {
                if (index + 1 < sql.length() && sql.charAt(index + 1) == '"') {
                    value.append('"');
                    index += 2;
                    continue;
                }
                return new QuotedToken(value.toString(), index + 1);
            }
            value.append(current);
            index++;
        }
        throw rejected("query has an unterminated quoted identifier");
    }

    private String dollarDelimiter(String sql, int start) {
        int end = sql.indexOf('$', start + 1);
        if (end < 0) {
            return null;
        }
        String tag = sql.substring(start + 1, end);
        if (!tag.isEmpty()) {
            if (!(Character.isLetter(tag.charAt(0)) || tag.charAt(0) == '_')) {
                return null;
            }
            for (int index = 1; index < tag.length(); index++) {
                char character = tag.charAt(index);
                if (!(Character.isLetterOrDigit(character) || character == '_')) {
                    return null;
                }
            }
        }
        return sql.substring(start, end + 1);
    }

    private boolean hasNext(String value, int index, char expected) {
        return index + 1 < value.length() && value.charAt(index + 1) == expected;
    }

    private boolean isIdentifierStart(char value) {
        return Character.isLetter(value) || value == '_';
    }

    private boolean isIdentifierPart(char value) {
        return Character.isLetterOrDigit(value) || value == '_' || value == '$';
    }

    private IllegalArgumentException rejected(String reason) {
        return new IllegalArgumentException("AI-generated subset SQL was rejected: " + reason + ".");
    }

    private enum TokenType {
        WORD,
        QUOTED_IDENTIFIER,
        SYMBOL
    }

    private record Token(TokenType type, String value) {
        private Token {
            value = value == null ? "" : value;
        }

        String normalized() {
            return value.toLowerCase(Locale.ROOT);
        }

        boolean identifier() {
            return type == TokenType.WORD || type == TokenType.QUOTED_IDENTIFIER;
        }

        boolean word(String expected) {
            return type == TokenType.WORD && normalized().equals(expected);
        }

        boolean symbol(String expected) {
            return type == TokenType.SYMBOL && value.equals(expected);
        }
    }

    private record QuotedToken(String value, int nextIndex) {
    }
}
