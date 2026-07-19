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
class AgentProviderFailureSanitizationMigrationPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void migrationRedactsOnlyGeneratedProviderFailureAssistantTurns() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        )) {
            createChatMessages(connection);
            UUID providerStatusId = UUID.randomUUID();
            UUID controlledStopStatusId = UUID.randomUUID();
            UUID nullStatusEmptyTraceId = UUID.randomUUID();
            UUID nullStatusJsonNullTraceId = UUID.randomUUID();
            UUID userId = UUID.randomUUID();
            String rawRationale = "Планировщик модели не вернул безопасное действие: 500 POST "
                    + "http://localhost:11434/api/chat raw tool arguments={secret-payload}.";
            String prefix = "Агентский режим активен, но среда выполнения не смогла выбрать безопасный инструментальный сценарий для этого хода: ";
            String suffix = " Выберите конкретного агента, добавьте проектный контекст или задайте прямой вопрос в чат.";
            String raw = prefix + rawRationale;
            String rawWithSuffix = raw + suffix;
            insert(connection, providerStatusId, "ASSISTANT", rawWithSuffix, "PROVIDER_ERROR", """
                    [{"event":"agent_runtime_decision","details":{"rationale":%s}},
                     {"event":"agent_runtime_final_answer","details":{"answer":%s,"rationale":%s}}]
                    """.formatted(jsonString(rawRationale), jsonString(rawWithSuffix), jsonString(rawRationale)));
            insert(connection, controlledStopStatusId, "ASSISTANT", raw, "CONTROLLED_STOP", """
                    {"rationale":%s,"answer":%s}
                    """.formatted(jsonString(rawRationale), jsonString(raw)));
            insert(connection, nullStatusEmptyTraceId, "ASSISTANT", rawWithSuffix, null, "[]");
            insert(connection, nullStatusJsonNullTraceId, "ASSISTANT", raw, null, "null");
            insert(connection, userId, "USER", raw, "PROVIDER_ERROR", null);

            executeMigration(connection);
            executeMigration(connection);

            StoredMessage provider = find(connection, providerStatusId);
            assertSanitized(provider);
            assertThat(provider.workflowTrace())
                    .contains("Не удалось получить ответ от модели")
                    .doesNotContain("localhost", "secret-payload", "500 POST");

            StoredMessage controlledStop = find(connection, controlledStopStatusId);
            assertSanitized(controlledStop);
            assertThat(controlledStop.workflowTrace())
                    .contains("Провайдер планировщика модели завершился ошибкой")
                    .doesNotContain("localhost", "secret-payload", "500 POST");

            StoredMessage emptyTrace = find(connection, nullStatusEmptyTraceId);
            assertSanitized(emptyTrace);
            assertThat(emptyTrace.workflowTrace()).isEqualTo("[]");

            StoredMessage jsonNullTrace = find(connection, nullStatusJsonNullTraceId);
            assertSanitized(jsonNullTrace);
            assertThat(jsonNullTrace.workflowTrace()).isEqualTo("null");

            StoredMessage user = find(connection, userId);
            assertThat(user.content()).isEqualTo(raw);
            assertThat(user.runtimeStatus()).isEqualTo("PROVIDER_ERROR");
        }
    }

    private void assertSanitized(StoredMessage message) {
        assertThat(message.content())
                .isEqualTo("Не удалось получить ответ от модели. Повторите попытку позже.")
                .doesNotContain("localhost", "secret-payload", "500 POST");
        assertThat(message.runtimeStatus()).isEqualTo("PROVIDER_ERROR");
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
                "/db/migration/V336__Sanitize_legacy_agent_provider_failures.sql"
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
                SELECT content, runtime_status, workflow_trace::text
                FROM chat_messages
                WHERE id = ?
                """)) {
            statement.setObject(1, id);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new StoredMessage(result.getString(1), result.getString(2), result.getString(3));
            }
        }
    }

    private String jsonString(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    private record StoredMessage(String content, String runtimeStatus, String workflowTrace) {
    }
}
