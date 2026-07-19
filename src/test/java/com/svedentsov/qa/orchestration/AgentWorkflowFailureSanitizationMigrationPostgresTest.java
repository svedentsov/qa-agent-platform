package com.svedentsov.qa.orchestration;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class AgentWorkflowFailureSanitizationMigrationPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void migrationRedactsOnlyLegacyGeneratedAssistantFailures() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        )) {
            createChatMessages(connection);
            UUID assistantId = UUID.randomUUID();
            UUID userId = UUID.randomUUID();
            String raw = "Ошибка агентского сценария: R2DBC commit; internal=/srv/secret";
            insert(connection, assistantId, "ASSISTANT", raw, "FAILED", """
                    [{"event":"workflow_failed","details":{"message":%s}}]
                    """.formatted(jsonString(raw)));
            insert(connection, userId, "USER", raw, "FAILED", null);

            executeMigration(connection);
            executeMigration(connection);

            StoredMessage assistant = find(connection, assistantId);
            assertThat(assistant.content())
                    .isEqualTo("Не удалось завершить агентский сценарий. Повторите попытку позже.")
                    .doesNotContain("R2DBC", "/srv/secret");
            assertThat(assistant.workflowTrace())
                    .contains("Не удалось завершить агентский сценарий")
                    .doesNotContain("R2DBC", "/srv/secret");

            StoredMessage user = find(connection, userId);
            assertThat(user.content()).isEqualTo(raw);
        }
    }

    private void createChatMessages(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS chat_messages");
            statement.execute("""
                    CREATE TABLE chat_messages (
                        id UUID PRIMARY KEY,
                        role VARCHAR(50) NOT NULL,
                        content TEXT NOT NULL,
                        runtime_status VARCHAR(64),
                        workflow_trace JSONB
                    )
                    """);
        }
    }

    private void insert(
            Connection connection,
            UUID id,
            String role,
            String content,
            String status,
            String workflowTrace
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO chat_messages (id, role, content, runtime_status, workflow_trace)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb))
                """)) {
            statement.setObject(1, id);
            statement.setString(2, role);
            statement.setString(3, content);
            statement.setString(4, status);
            statement.setString(5, workflowTrace);
            statement.executeUpdate();
        }
    }

    private void executeMigration(Connection connection) throws SQLException, IOException {
        try (var stream = getClass().getResourceAsStream(
                "/db/migration/V334__Sanitize_legacy_agent_workflow_failures.sql"
        )) {
            assertThat(stream).isNotNull();
            String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }
    }

    private StoredMessage find(Connection connection, UUID id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT content, workflow_trace::text
                FROM chat_messages
                WHERE id = ?
                """)) {
            statement.setObject(1, id);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new StoredMessage(result.getString(1), result.getString(2));
            }
        }
    }

    private String jsonString(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    private record StoredMessage(String content, String workflowTrace) {
    }
}
