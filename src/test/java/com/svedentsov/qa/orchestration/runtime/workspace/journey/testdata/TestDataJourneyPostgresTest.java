package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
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
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@Testcontainers
class TestDataJourneyPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void lifecycleIsAppendOnlyScopedIdempotentAndCannotSucceedBeforeVerifiedCleanup() throws Exception {
        UUID workspaceId = UUID.randomUUID();
        UUID boardId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Scope scope = new Scope(workspaceId, boardId, taskId, "tenant-a", projectId, sessionId);

        try (Connection connection = connection()) {
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V369__Create_test_data_journey.sql");
            seedScope(connection, scope);
        }

        PostgresTestDataJourneyRepository repository = repository();
        TestDataJourneyFixture fixture = new TestDataJourneyFixture(scope, repository);
        TestDataJourneyService service = fixture.service();
        TestDataPlan plan = service.prepare(fixture.planCommand(
            UUID.randomUUID(), scope, TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, "pg-plan")).block();
        ProvisionedDataset provision = service.provision(fixture.provisionCommand(
            plan, UUID.randomUUID(), Optional.empty(), "pg-provision")).block();
        IssuedDataset issued = service.issue(fixture.issueCommand(plan, provision, "pg-issue")).block();

        LifecycleDecision beforeCleanup = service.assess(new AssessCommand(
            UUID.randomUUID(), plan, Optional.of(provision), Optional.of(issued), Optional.empty(),
            TestDataJourneyFixture.REQUESTER, "pg-decision-before-cleanup",
            TestDataJourneyFixture.BASE.plusSeconds(25))).block();

        assertThat(beforeCleanup.status()).isEqualTo(DecisionStatus.UNKNOWN);
        assertThat(beforeCleanup.reasons()).contains(DecisionReason.CLEANUP_CONFIRMATION_MISSING);
        try (Connection connection = connection()) {
            assertThat(count(connection,
                "lifecycle_state = 'SUCCEEDED' AND plan_id = '" + plan.envelope().planId() + "'"))
                .isZero();
        }

        CleanupRecord cleanup = service.cleanup(fixture.cleanupCommand(
            plan, provision, issued, "pg-cleanup")).block();
        LifecycleDecision success = service.assess(new AssessCommand(
            UUID.randomUUID(), plan, Optional.of(provision), Optional.of(issued), Optional.of(cleanup),
            TestDataJourneyFixture.REQUESTER, "pg-decision-success",
            TestDataJourneyFixture.BASE.plusSeconds(40))).block();

        assertThat(success.status()).isEqualTo(DecisionStatus.SUCCEEDED);
        assertThat(success.envelope().cleanupStatus()).isEqualTo(CleanupStatus.DELETED);
        assertThat(repository.append(plan).block()).isEqualTo(plan);

        try (Connection connection = connection()) {
            assertThat(count(connection, "plan_id = '" + plan.envelope().planId() + "'"))
                .isEqualTo(6);
            assertThat(count(connection,
                "plan_id = '" + plan.envelope().planId() + "' "
                    + "AND document_hash <> encode(digest(convert_to(document_json, 'UTF8'), 'sha256'), 'hex')"))
                .isZero();
            assertThat(count(connection,
                "plan_id = '" + plan.envelope().planId() + "' AND document_kind = 'CLEANUP' "
                    + "AND (cleanup_status <> 'DELETED' OR approval_receipt_hash IS NULL)"))
                .isZero();
            assertThat(successParentIsCleanup(connection, success.envelope().documentId())).isTrue();
            assertSqlState(() -> execute(connection,
                "UPDATE agent_test_data_lifecycle_documents SET lifecycle_state = 'SUCCEEDED' "
                    + "WHERE document_id = '" + beforeCleanup.envelope().documentId() + "'"), "23514");
            assertSqlState(() -> execute(connection,
                "DELETE FROM agent_test_data_lifecycle_documents WHERE document_id = '"
                    + cleanup.envelope().documentId() + "'"), "23514");
            assertSqlState(() -> execute(connection, """
                INSERT INTO agent_test_data_lifecycle_documents(
                    document_id, workspace_id, task_board_id, task_id, tenant_id, project_id, session_id,
                    plan_id, parent_document_id, document_kind, lifecycle_state, strategy, source_class,
                    sensitivity, approval_required, lifecycle_hash, previous_hash, evidence_receipt_hash,
                    approval_receipt_hash, retention_expires_at, privacy_status, constraints_status,
                    quality_status, cleanup_status, idempotency_key, document_hash, document_json, created_at
                )
                SELECT gen_random_uuid(), workspace_id, task_board_id, task_id, tenant_id, project_id, session_id,
                       plan_id, document_id, 'DECISION', 'SUCCEEDED', strategy, source_class, sensitivity,
                       TRUE, repeat('a', 64), lifecycle_hash, repeat('b', 64), repeat('c', 64),
                       retention_expires_at, 'PASSED', 'PASSED', 'PASSED', 'DELETED',
                       'direct-false-success', repeat('d', 64), document_json, created_at
                FROM agent_test_data_lifecycle_documents
                WHERE document_id = '%s'
                """.formatted(issued.envelope().documentId())), "23514");
        }

        Throwable replayConflict = catchThrowable(() -> service.prepare(fixture.planCommand(
            UUID.randomUUID(), scope, TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, "pg-plan")).block());
        assertFailure(replayConflict, TestDataFailureCode.IDEMPOTENCY_CONFLICT);

        Scope wrongScope = new Scope(
            workspaceId, boardId, taskId, "another-tenant", projectId, sessionId);
        Throwable scopeMismatch = catchThrowable(() -> service.prepare(fixture.planCommand(
            UUID.randomUUID(), wrongScope, TestDataStrategy.SYNTHETIC, DataSourceClass.NONE,
            DataSensitivity.INTERNAL, "pg-wrong-scope")).block());
        assertFailure(scopeMismatch, TestDataFailureCode.APPROVAL_SCOPE_MISMATCH);
    }

    private PostgresTestDataJourneyRepository repository() {
        String url = "r2dbc:postgresql://" + postgres.getUsername() + ":" + postgres.getPassword()
            + "@" + postgres.getHost() + ":" + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
            + "/" + postgres.getDatabaseName();
        return new PostgresTestDataJourneyRepository(
            DatabaseClient.create(ConnectionFactories.get(url)),
            new ObjectMapper().findAndRegisterModules());
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws IOException, SQLException {
        String path = "/db/migration/" + migration;
        String sql;
        try (var stream = getClass().getResourceAsStream(path)) {
            if (stream == null) {
                throw new IOException("Не найдена миграция " + path);
            }
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        execute(connection, sql);
    }

    private void seedScope(Connection connection, Scope scope) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name
                ) VALUES (?, ?, ?, ?, ?, 'J6 board')
                """)) {
            board.setObject(1, scope.taskBoardId());
            board.setString(2, scope.tenantId());
            board.setObject(3, scope.projectId());
            board.setString(4, scope.workspaceId().toString());
            board.setObject(5, scope.sessionId());
            board.executeUpdate();
        }
        try (PreparedStatement task = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(id, board_id, status, assigned_agent, capability_profile)
                VALUES (?, ?, 'QUEUED', 'test-data-ops-orchestrator', 'TASK_WORKER')
                """)) {
            task.setObject(1, scope.taskId());
            task.setObject(2, scope.taskBoardId());
            task.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_id, task_title, status, repo_root, worktree_path,
                    base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json
                ) VALUES (?, ?, ?, 'J6', 'READY', '/repo', '/repo/j6', 'HEAD', 'agent/j6',
                          'AGENT_DEFAULT', 'profile-v1', 'FROZEN', '{}')
                """)) {
            workspace.setObject(1, scope.workspaceId());
            workspace.setObject(2, scope.taskBoardId());
            workspace.setObject(3, scope.taskId());
            workspace.executeUpdate();
        }
    }

    private long count(Connection connection, String where) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                 "SELECT COUNT(*) FROM agent_test_data_lifecycle_documents WHERE " + where)) {
            result.next();
            return result.getLong(1);
        }
    }

    private boolean successParentIsCleanup(Connection connection, UUID decisionId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT parent.document_kind = 'CLEANUP'
                   AND parent.cleanup_status = 'DELETED'
                   AND parent.approval_receipt_hash IS NOT NULL
                FROM agent_test_data_lifecycle_documents decision
                JOIN agent_test_data_lifecycle_documents parent
                  ON parent.document_id = decision.parent_document_id
                WHERE decision.document_id = ? AND decision.lifecycle_state = 'SUCCEEDED'
                """)) {
            statement.setObject(1, decisionId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(SqlAction action, String expected) {
        Throwable error = catchThrowable(action::run);
        assertThat(error).isInstanceOf(SQLException.class);
        assertThat(((SQLException) error).getSQLState()).isEqualTo(expected);
    }

    private void assertFailure(Throwable error, TestDataFailureCode expected) {
        assertThat(error).isInstanceOf(TestDataJourneyException.class);
        assertThat(((TestDataJourneyException) error).code()).isEqualTo(expected);
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws SQLException;
    }
}
