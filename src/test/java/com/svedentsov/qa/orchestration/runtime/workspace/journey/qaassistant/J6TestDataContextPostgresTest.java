package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.FieldType;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceQaAssistantContextVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.CreateCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.FieldDefinition;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.TestDataStrategy;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class J6TestDataContextPostgresTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void captureIsScopedReplayableAndProducesThreeStrictVerifiedContexts() throws Exception {
        AssistantScope scope = new AssistantScope(
                "tenant-j6", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        UUID boardId = UUID.randomUUID();
        UUID workspaceTaskId = UUID.randomUUID();
        try (Connection connection = connection()) {
            prepareSchema(connection);
            seedWorkspace(connection, scope, boardId, workspaceTaskId);
        }

        DatabaseClient database = databaseClient();
        PostgresJ6TestDataContextRepository repository =
                new PostgresJ6TestDataContextRepository(
                        database, new ObjectMapper().findAndRegisterModules());
        CreateCommand command = command(scope, "j6-pg-capture-1",
                "Данные для проверки оформления заказа");

        var created = repository.create(command).block(WAIT);
        var replay = repository.create(command).block(WAIT);

        assertThat(created).isNotNull();
        assertThat(replay).isEqualTo(created);
        assertThat(created.contextClaims())
                .extracting(claim -> claim.kind())
                .containsExactly(
                        ContextKind.DATA_SCHEMA,
                        ContextKind.PRIVACY_POLICY,
                        ContextKind.ALLOWED_ENVIRONMENT);

        var verified = new WorkspaceQaAssistantContextVerifier(database)
                .verify(scope, created.contextClaims()).block(WAIT);
        assertThat(verified).hasSize(3);
        assertThat(verified).allMatch(context -> context.evidence().verified());

        try (Connection connection = connection()) {
            assertThat(count(connection, "agent_j6_test_data_context_captures")).isEqualTo(1);
            assertThat(countWhere(connection, "agent_task_workspace_execution_artifacts",
                    "run_id = '" + command.runId() + "'"))
                    .isEqualTo(3);
            assertThat(countWhere(connection, "agent_task_workspace_execution_artifacts",
                    "run_id = '" + command.runId() + "' AND payload_json::text LIKE '%ENCRYPTED_TEST%'"))
                    .isZero();
            assertThat(countWhere(connection, "agent_task_workspace_execution_artifacts",
                    "run_id = '" + command.runId() + "' AND payload_json::text LIKE '%DATABASE_TEST%'"))
                    .isEqualTo(2);
            assertThat(countWhere(connection, "agent_task_workspace_step_receipts",
                    "run_id = '" + command.runId() + "' AND receipt_digest <> "
                            + "encode(digest(convert_to(receipt_json, 'UTF8'), 'sha256'), 'hex')"))
                    .isZero();
            assertThat(countWhere(connection, "agent_task_workspace_evidence_receipts",
                    "run_id = '" + command.runId() + "' AND integrity = 'VERIFIED' "
                            + "AND evidence_kind = 'CONTEXT'"))
                    .isEqualTo(3);
            assertSqlState(() -> execute(connection, """
                    UPDATE agent_j6_test_data_context_captures
                    SET purpose = 'Подмена'
                    WHERE capture_id = '%s'
                    """.formatted(created.captureId())), "23514");
            assertThat(columnExists(connection,
                    "agent_j6_local_encryption_keys", "key_material")).isFalse();
            assertThat(columnExists(connection,
                    "agent_j6_local_encryption_keys", "key_id")).isTrue();
        }

        AssistantScope wrongScope = new AssistantScope(
                scope.tenantId(), scope.projectId(), UUID.randomUUID(), scope.workspaceId());
        assertThatThrownBy(() -> repository.find(wrongScope, created.captureId()).block(WAIT))
                .hasMessageContaining("J6_CONTEXT_CAPTURE_NOT_FOUND_OR_UNVERIFIED");

        CreateCommand conflict = command(scope, command.idempotencyKey(),
                "Другое назначение набора");
        assertThatThrownBy(() -> repository.create(conflict).block(WAIT))
                .hasMessageContaining("idempotency key is bound to different input");
    }

    private CreateCommand command(AssistantScope scope, String key, String purpose) {
        return new CreateCommand(
                UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(),
                scope, purpose, TestDataStrategy.SYNTHETIC, 25, 43_200L,
                List.of(
                        new FieldDefinition("record_id", FieldType.UUID, true, false),
                        new FieldDefinition("display_name", FieldType.STRING, true, true)),
                "checkout-api-test", "j6-local-isolated",
                "Локальное изолированное хранилище синтетических данных",
                10_000, 604_800L, 21_600L, "qa-user", key);
    }

    private void prepareSchema(Connection connection) throws Exception {
        execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
        apply(connection, "V300__Create_agent_runtime_task_board.sql");
        apply(connection, "V315__Create_agent_task_workspaces.sql");
        apply(connection, "V316__Add_agent_task_workspace_routes.sql");
        apply(connection, "V341__Fence_agent_runtime_task_leases.sql");
        apply(connection, "V358__Version_workspace_route_definitions.sql");
        apply(connection, "V359__Create_durable_workspace_execution.sql");
        execute(connection, "ALTER TABLE agent_task_workspace_checks "
                + "ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(80) NOT NULL "
                + "DEFAULT 'VERIFIED_CURRENT_PATH', "
                + "ADD COLUMN IF NOT EXISTS excluded_from_execution_metrics BOOLEAN "
                + "NOT NULL DEFAULT FALSE");
        apply(connection, "V362__Create_workspace_verification_state_machines.sql");
        apply(connection, "V369__Create_test_data_journey.sql");
        apply(connection, "V387__Create_durable_change_set_context_capture.sql");
        apply(connection, "V395__Operationalize_local_j6_test_data_lifecycle.sql");
        apply(connection, "V399__Create_j6_test_data_context_capture.sql");
        apply(connection, "V403__Externalize_j6_encryption_key.sql");
        apply(connection, "V891__Canonicalize_j6_test_data_storage_class.sql");
    }

    private void seedWorkspace(
            Connection connection,
            AssistantScope scope,
            UUID boardId,
            UUID taskId
    ) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name
                ) VALUES (?, ?, ?, ?, ?, 'J6 context board')
                """)) {
            board.setObject(1, boardId);
            board.setString(2, scope.tenantId());
            board.setObject(3, scope.projectId());
            board.setString(4, scope.workspaceId().toString());
            board.setObject(5, scope.sessionId());
            board.executeUpdate();
        }
        try (PreparedStatement task = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile
                ) VALUES (?, ?, 'SUCCEEDED', 'qa-assistant', 'TASK_WORKER')
                """)) {
            task.setObject(1, taskId);
            task.setObject(2, boardId);
            task.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_id, task_title, status,
                    repo_root, worktree_path, base_ref, branch_name,
                    runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json
                ) VALUES (?, ?, ?, 'J6 context', 'READY', '/repo', '/repo/j6',
                          'HEAD', 'agent/j6-context', 'AGENT_DEFAULT',
                          'profile-v1', 'FROZEN', '{}')
                """)) {
            workspace.setObject(1, scope.workspaceId());
            workspace.setObject(2, boardId);
            workspace.setObject(3, taskId);
            workspace.executeUpdate();
        }
    }

    private DatabaseClient databaseClient() {
        String url = "r2dbc:postgresql://" + postgres.getUsername() + ":"
                + postgres.getPassword() + "@" + postgres.getHost() + ":"
                + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
                + "/" + postgres.getDatabaseName();
        return DatabaseClient.create(ConnectionFactories.get(url));
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
                "db/migration/" + migration)) {
            if (stream == null) throw new IllegalStateException("Missing migration " + migration);
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private long count(Connection connection, String table) throws SQLException {
        return countWhere(connection, table, "TRUE");
    }

    private long countWhere(Connection connection, String table, String where) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COUNT(*) FROM " + table + " WHERE " + where)) {
            result.next();
            return result.getLong(1);
        }
    }

    private boolean columnExists(Connection connection, String table, String column)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT EXISTS (
                    SELECT 1 FROM information_schema.columns
                    WHERE table_schema = 'public' AND table_name = ? AND column_name = ?
                )
                """)) {
            statement.setString(1, table);
            statement.setString(2, column);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getBoolean(1);
            }
        }
    }

    private void assertSqlState(SqlAction action, String expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(SQLException.class)
                .extracting(error -> ((SQLException) error).getSQLState())
                .isEqualTo(expected);
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws SQLException;
    }
}
