package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class AgentContextPacketDurabilityPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void v330KeepsLegacyRowsNullableAndMakesPacketAndDelegationIdentityImmutable() throws Exception {
        try (Connection connection = connection()) {
            apply(connection, "V305__Create_agent_async_delegations.sql");
            apply(connection, "V330__Persist_signed_background_context_packets.sql");

            UUID legacyHandle = UUID.randomUUID();
            execute(connection, """
                    INSERT INTO agent_async_delegations(handle_id, status)
                    VALUES ('%s', 'RUNNING')
                    """.formatted(legacyHandle));
            execute(connection, """
                    UPDATE agent_async_delegations SET status = 'FAILED', updated_at = NOW()
                    WHERE handle_id = '%s'
                    """.formatted(legacyHandle));

            UUID handleId = UUID.randomUUID();
            UUID parentId = UUID.randomUUID();
            UUID childId = UUID.randomUUID();
            UUID sessionId = UUID.randomUUID();
            Instant expiresAt = Instant.parse("2027-07-10T12:00:00Z");
            String packetJson = """
                    {
                      "schemaVersion":"1.0",
                      "keyId":"runtime-key-1",
                      "expiresAt":"%s",
                      "integritySignature":"signed-value",
                      "allowScopeExpansion":false
                    }
                    """.formatted(expiresAt);
            execute(connection, """
                    INSERT INTO agent_async_delegations(
                        handle_id, parent_execution_id, child_execution_id, session_id,
                        target, status, context_packet_json, context_packet_digest,
                        context_packet_key_id, context_packet_expires_at,
                        context_packet_schema_version
                    ) VALUES (
                        '%s', '%s', '%s', '%s', 'read-only-checklist', 'RUNNING',
                        '%s'::jsonb, '%s', 'runtime-key-1', '%s'::timestamptz, '1.0'
                    )
                    """.formatted(
                    handleId, parentId, childId, sessionId, sqlLiteral(packetJson),
                    "a".repeat(64), expiresAt
            ));

            execute(connection, """
                    UPDATE agent_async_delegations
                    SET status = 'SUCCEEDED', result_summary_preview = 'done', updated_at = NOW()
                    WHERE handle_id = '%s'
                    """.formatted(handleId));
            assertThat(value(connection, """
                    SELECT status FROM agent_async_delegations WHERE handle_id = '%s'
                    """.formatted(handleId))).isEqualTo("SUCCEEDED");

            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_async_delegations
                    SET context_packet_json = jsonb_set(context_packet_json, '{keyId}', '"tampered"')
                    WHERE handle_id = '%s'
                    """.formatted(handleId)))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");

            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_async_delegations SET session_id = '%s' WHERE handle_id = '%s'
                    """.formatted(UUID.randomUUID(), handleId)))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");

            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_async_delegations(
                        handle_id, status, context_packet_json, context_packet_digest,
                        context_packet_key_id, context_packet_expires_at,
                        context_packet_schema_version
                    ) VALUES (
                        '%s', 'RUNNING',
                        '{"schemaVersion":"1.0","keyId":"runtime-key-1","expiresAt":"%s","integritySignature":"x","allowScopeExpansion":false,"secret":"must-not-persist"}'::jsonb,
                        '%s', 'runtime-key-1', '%s'::timestamptz, '1.0'
                    )
                    """.formatted(UUID.randomUUID(), expiresAt, "b".repeat(64), expiresAt)))
                    .isInstanceOf(SQLException.class)
                    .extracting(error -> ((SQLException) error).getSQLState())
                    .isEqualTo("23514");
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws SQLException {
        for (String statement : splitStatements(resource(migration))) {
            execute(connection, statement);
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        if (sql == null || sql.isBlank()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private String value(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private String resource(String name) {
        String path = "/db/migration/" + name;
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot read migration " + path, error);
        }
    }

    private List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        for (int index = 0; index < sql.length(); index++) {
            if (!singleQuoted && index + 1 < sql.length()
                    && sql.charAt(index) == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            char character = sql.charAt(index);
            if (!dollarQuoted && character == '\'') {
                current.append(character);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (character == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(character);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString());
        }
        return statements;
    }

    private String sqlLiteral(String value) {
        return value.replace("'", "''");
    }
}
