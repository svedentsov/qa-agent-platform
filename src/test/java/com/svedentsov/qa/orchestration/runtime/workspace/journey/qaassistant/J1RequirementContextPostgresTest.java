package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceQaAssistantContextVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.AcceptanceCriterion;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementJourneyContracts.Requirement;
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

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J1RequirementContextContracts.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class J1RequirementContextPostgresTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void approvedAndManualInputsProduceScopedImmutableVerifiedSnapshots() throws Exception {
        AssistantScope scope = new AssistantScope(
                "tenant-j1", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        UUID boardId = UUID.randomUUID();
        UUID workspaceTaskId = UUID.randomUUID();
        UUID approvedId = UUID.randomUUID();
        UUID unusableId = UUID.randomUUID();
        try (Connection connection = connection()) {
            prepareSchema(connection);
            seedWorkspace(connection, scope, boardId, workspaceTaskId);
            seedRequirements(connection, scope.projectId(), approvedId, unusableId);
        }

        DatabaseClient database = databaseClient();
        J1RequirementContextCodec codec =
                new J1RequirementContextCodec(new ObjectMapper().findAndRegisterModules());
        PostgresJ1RequirementContextRepository repository =
                new PostgresJ1RequirementContextRepository(database, codec);

        var options = repository.approvedRequirements(scope).collectList().block(WAIT);
        assertThat(options).hasSize(2);
        var usableOption = options.stream().filter(ApprovedRequirementOption::canUse)
                .findFirst().orElseThrow();
        var unusableOption = options.stream().filter(option -> !option.canUse())
                .findFirst().orElseThrow();
        assertThat(usableOption.requirementId()).isEqualTo(approvedId);
        assertThat(unusableOption.requirementId()).isEqualTo(unusableId);
        assertThat(unusableOption.unavailableReason()).contains("критерии приёмки");

        Requirement approved = new Requirement(
                approvedId,
                "Вход пользователя",
                "Пользователь может войти с действующими данными.",
                List.of(new AcceptanceCriterion(
                        "AC-LOGIN-1", "Верные данные открывают кабинет", true)),
                List.of("После пяти ошибок вход временно блокируется"),
                List.of(),
                List.of("tms-requirement:" + approvedId, "Описание задачи QA-42",
                        "Регламент аутентификации"));
        CreateCommand selectedCommand = command(
                scope, SourceKind.APPROVED_REQUIREMENT, approvedId,
                approved, codec, "j1-approved-pg-1");

        CaptureView selected = repository.create(selectedCommand).block(WAIT);
        CaptureView replay = repository.create(command(
                scope, SourceKind.APPROVED_REQUIREMENT, approvedId,
                approved, codec, "j1-approved-pg-1")).block(WAIT);

        assertThat(selected).isNotNull();
        assertThat(selected.createdNew()).isTrue();
        assertThat(replay).isNotNull();
        assertThat(replay.captureId()).isEqualTo(selected.captureId());
        assertThat(replay.createdNew()).isFalse();
        assertThat(selected.contextClaim().kind()).isEqualTo(ContextKind.REQUIREMENT_SNAPSHOT);

        var verified = new WorkspaceQaAssistantContextVerifier(database)
                .verify(scope, List.of(selected.contextClaim())).block(WAIT);
        assertThat(verified).hasSize(1);
        assertThat(verified.getFirst().evidence().verified()).isTrue();

        Requirement manual = new Requirement(
                UUID.randomUUID(),
                "Восстановление доступа",
                "Пользователь может запросить одноразовую ссылку восстановления.",
                List.of(new AcceptanceCriterion(
                        "AC-001", "Ссылка отправляется для существующей учётной записи", true)),
                List.of("Ссылка действует пятнадцать минут"),
                List.of("Как уведомлять о повторном запросе?"),
                List.of("Обсуждение команды QA от 2026-07-13"));
        CaptureView manualCapture = repository.create(command(
                scope, SourceKind.MANUAL_INPUT, null,
                manual, codec, "j1-manual-pg-1")).block(WAIT);
        assertThat(manualCapture).isNotNull();
        assertThat(manualCapture.sourceKind()).isEqualTo(SourceKind.MANUAL_INPUT);
        assertThat(manualCapture.sourceRequirementId()).isNull();

        try (Connection connection = connection()) {
            assertThat(count(connection, "agent_j1_requirement_context_captures")).isEqualTo(2);
            assertThat(countWhere(connection, "agent_task_workspace_execution_artifacts",
                    "artifact_type = 'qa.context.requirement-snapshot'"))
                    .isEqualTo(2);
            assertThat(countWhere(connection, "agent_task_workspace_step_receipts",
                    "capability_id = 'qa.context.requirement-snapshot.capture' "
                            + "AND receipt_digest <> encode(digest(convert_to(receipt_json, 'UTF8'), 'sha256'), 'hex')"))
                    .isZero();
            assertThat(countWhere(connection, "agent_task_workspace_evidence_receipts",
                    "evidence_kind = 'CONTEXT' AND integrity = 'VERIFIED' "
                            + "AND result_status = 'PASSED'"))
                    .isEqualTo(2);
            assertSqlState(() -> execute(connection, """
                    UPDATE agent_j1_requirement_context_captures
                    SET requested_by = 'attacker'
                    WHERE capture_id = '%s'
                    """.formatted(selected.captureId())), "23514");
        }

        AssistantScope wrongScope = new AssistantScope(
                scope.tenantId(), scope.projectId(), UUID.randomUUID(), scope.workspaceId());
        assertThatThrownBy(() -> repository.find(wrongScope, selected.captureId()).block(WAIT))
                .hasMessageContaining("J1_REQUIREMENT_CAPTURE_NOT_FOUND_OR_UNVERIFIED");

        Requirement changed = new Requirement(
                approvedId, "Подменённый заголовок", approved.statement(),
                List.of(), List.of(), List.of(), approved.sourceReferences());
        assertThatThrownBy(() -> repository.create(command(
                scope, SourceKind.APPROVED_REQUIREMENT, approvedId,
                changed, codec, "j1-approved-tampered")).block(WAIT))
                .hasMessageContaining("approved requirement snapshot differs");

        Requirement noCriteria = new Requirement(
                unusableId, "Требование без критериев",
                "Утверждено, но ещё не нормализовано.",
                List.of(), List.of(), List.of(),
                List.of("tms-requirement:" + unusableId));
        assertThatThrownBy(() -> repository.create(command(
                scope, SourceKind.APPROVED_REQUIREMENT, unusableId,
                noCriteria, codec, "j1-approved-without-criteria")).block(WAIT))
                .hasMessageContaining("no normalized acceptance metadata");

        Requirement conflictingManual = new Requirement(
                UUID.randomUUID(), "Другое требование", "Другой текст требования.",
                List.of(), List.of(), List.of(), List.of());
        assertThatThrownBy(() -> repository.create(command(
                scope, SourceKind.MANUAL_INPUT, null,
                conflictingManual, codec, "j1-approved-pg-1")).block(WAIT))
                .hasMessageContaining("idempotency key is bound to different input");

        try (Connection connection = connection()) {
            assertThat(count(connection, "agent_j1_requirement_context_captures")).isEqualTo(2);
            assertThat(countWhere(connection, "agent_task_workspace_runs",
                    "execution_kind = 'CONTEXT_CAPTURE'"))
                    .isEqualTo(2);
        }
    }

    private CreateCommand command(
            AssistantScope scope,
            SourceKind sourceKind,
            UUID sourceRequirementId,
            Requirement requirement,
            J1RequirementContextCodec codec,
            String idempotencyKey
    ) {
        var canonical = codec.encode(requirement);
        return new CreateCommand(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                scope, sourceKind, sourceRequirementId, requirement,
                canonical.payloadJson(), canonical.payloadHash(),
                "qa-user", idempotencyKey);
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
        apply(connection, "V387__Create_durable_change_set_context_capture.sql");
        execute(connection, """
                CREATE TABLE requirements (
                    id UUID PRIMARY KEY,
                    project_id UUID NOT NULL,
                    title VARCHAR(500) NOT NULL,
                    description TEXT,
                    type VARCHAR(50) NOT NULL DEFAULT 'FUNCTIONAL',
                    priority VARCHAR(20) NOT NULL DEFAULT 'MEDIUM',
                    source_type VARCHAR(30),
                    source_reference VARCHAR(1000),
                    status VARCHAR(20) NOT NULL,
                    metadata TEXT,
                    approved_by VARCHAR(255),
                    approved_at TIMESTAMP WITH TIME ZONE,
                    updated_at TIMESTAMP WITH TIME ZONE
                )
                """);
        apply(connection, "V405__Create_j1_requirement_context_capture.sql");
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
                ) VALUES (?, ?, ?, ?, ?, 'J1 requirement context board')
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
                ) VALUES (?, ?, ?, 'J1 requirement context', 'READY', '/repo', '/repo/j1',
                          'HEAD', 'agent/j1-context', 'AGENT_DEFAULT',
                          'profile-v1', 'FROZEN', '{}')
                """)) {
            workspace.setObject(1, scope.workspaceId());
            workspace.setObject(2, boardId);
            workspace.setObject(3, taskId);
            workspace.executeUpdate();
        }
    }

    private void seedRequirements(
            Connection connection,
            UUID projectId,
            UUID approvedId,
            UUID unusableId
    ) throws SQLException {
        insertRequirement(connection, approvedId, projectId,
                "Вход пользователя",
                "Пользователь может войти с действующими данными.",
                "HIGH", "Описание задачи QA-42", "APPROVED", "product-owner", true,
                """
                {"schemaVersion":"j1-approved-requirement-metadata-v1",
                 "acceptanceCriteria":[
                   {"criterionId":"AC-LOGIN-1","statement":"Верные данные открывают кабинет","verifiable":true}
                 ],
                 "businessRules":["После пяти ошибок вход временно блокируется"],
                 "openQuestions":[],
                 "sourceReferences":["Регламент аутентификации"]}
                """);
        insertRequirement(connection, unusableId, projectId,
                "Требование без критериев", "Утверждено, но ещё не нормализовано.",
                "MEDIUM", "", "APPROVED", "product-owner", true, null);
        insertRequirement(connection, UUID.randomUUID(), projectId,
                "Черновик", "Не должен быть доступен.",
                "LOW", "", "DRAFT", null, false, null);
        insertRequirement(connection, UUID.randomUUID(), UUID.randomUUID(),
                "Чужой проект", "Не должен быть доступен.",
                "LOW", "", "APPROVED", "product-owner", true, null);
    }

    private void insertRequirement(
            Connection connection,
            UUID id,
            UUID projectId,
            String title,
            String description,
            String priority,
            String sourceReference,
            String status,
            String approvedBy,
            boolean approved,
            String metadata
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO requirements(
                    id, project_id, title, description, type, priority,
                    source_type, source_reference, status, metadata, approved_by,
                    approved_at, updated_at
                ) VALUES (?, ?, ?, ?, 'FUNCTIONAL', ?, 'MANUAL', ?, ?, ?, ?,
                          CASE WHEN ? THEN clock_timestamp() ELSE NULL END,
                          clock_timestamp())
                """)) {
            statement.setObject(1, id);
            statement.setObject(2, projectId);
            statement.setString(3, title);
            statement.setString(4, description);
            statement.setString(5, priority);
            statement.setString(6, sourceReference);
            statement.setString(7, status);
            statement.setString(8, metadata);
            statement.setString(9, approvedBy);
            statement.setBoolean(10, approved);
            statement.executeUpdate();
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
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + migration);
            }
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
