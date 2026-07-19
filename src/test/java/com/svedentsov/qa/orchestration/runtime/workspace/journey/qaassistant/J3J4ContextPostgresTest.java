package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceQaAssistantContextVerifier;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AuthoritativeRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunBinding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunLocator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunOutcome;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunPurpose;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.OfficialRunOption;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.RunStatus;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.SourceRun;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextKind;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers(disabledWithoutDocker = true)
class J3J4ContextPostgresTest {

    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final DockerImageName POSTGRES_16_WITH_VECTOR = DockerImageName
            .parse("pgvector/pgvector:pg16")
            .asCompatibleSubstituteFor("postgres");

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>(POSTGRES_16_WITH_VECTOR)
                    .withDatabaseName("qa_agent_j3_j4_context")
                    .withUsername("qa")
                    .withPassword("qa");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @BeforeAll
    static void migrateCompleteSchema() {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
    }

    @Test
    void j3CaptureSurvivesRestartAndRejectsConflictsForeignScopeAndTampering()
            throws Exception {
        AssistantScope scope = new AssistantScope(
                "tenant-j3-context", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        UUID boardId = UUID.randomUUID();
        UUID captureId = UUID.randomUUID();
        Instant startedAt = Instant.now().minus(Duration.ofMinutes(10))
                .truncatedTo(ChronoUnit.SECONDS);
        Instant completedAt = startedAt.plusSeconds(90);
        SourceFixture fixture;
        try (Connection connection = connection()) {
            seedWorkspace(connection, scope, boardId, "J3 context capture");
            fixture = seedFailedOfficialRun(connection, scope.projectId(), startedAt, completedAt);
        }

        OfficialRunOption option = new OfficialRunOption(
                "tms:" + fixture.runId(), "Failed checkout run", "Local TMS",
                RunStatus.FAILED, "test", "main", startedAt, completedAt,
                1, 0, 1, true, "");
        RunLocator locator = new RunLocator(
                J3RunContextContracts.PROVIDER, scope.projectId().toString(),
                "local-tms", captureId.toString(), 1);
        RunBinding binding = new RunBinding(
                hash("j3-scope"), RunPurpose.ORIGINAL, "1".repeat(40),
                hash("j3-selected-tests"), hash("j3-configuration"),
                hash("j3-source"), hash("j3-binding"));
        AuthoritativeRun authoritativeRun = new AuthoritativeRun(
                locator, binding, List.of(fixture.testCaseId().toString()), List.of(),
                RunOutcome.FAILED, 1, fixture.digest(), List.of(),
                startedAt, completedAt, completedAt.plusSeconds(1));
        SourceRun source = new SourceRun(
                option, fixture.runId(), fixture.digest(), authoritativeRun);
        String payload = mapper.writeValueAsString(linkedMap(
                "schemaVersion", J3RunContextContracts.ARTIFACT_SCHEMA,
                "authoritativeRun", authoritativeRun));
        J3RunContextContracts.CreateCommand command = j3Command(
                captureId, scope, source, payload, "qa-requester", "j3-context-replay-1");

        DatabaseClient database = databaseClient();
        PostgresJ3RunContextRepository firstRepository =
                new PostgresJ3RunContextRepository(database, mapper);
        J3RunContextContracts.CaptureView created = firstRepository.create(command).block(WAIT);

        assertThat(created).isNotNull();
        assertThat(created.captureId()).isEqualTo(captureId);
        assertThat(created.contextClaim()).isPresent();
        assertThat(created.contextClaim().orElseThrow().kind())
                .isEqualTo(ContextKind.TEST_RUN_RECEIPT);
        assertThat(new WorkspaceQaAssistantContextVerifier(database)
                .verify(scope, List.of(created.contextClaim().orElseThrow())).block(WAIT))
                .singleElement()
                .satisfies(context -> assertThat(context.evidence().verified()).isTrue());

        PostgresJ3RunContextRepository restartedRepository =
                new PostgresJ3RunContextRepository(databaseClient(), mapper.copy());
        J3RunContextContracts.CaptureView afterRestart =
                restartedRepository.find(scope, captureId).block(WAIT);
        J3RunContextContracts.CaptureView replay =
                restartedRepository.create(command).block(WAIT);
        AuthoritativeRun officialAfterRestart =
                restartedRepository.findOfficial(locator).block(WAIT);

        assertThat(afterRestart).isEqualTo(created);
        assertThat(replay).isEqualTo(created);
        assertThat(officialAfterRestart).isEqualTo(authoritativeRun);

        UUID conflictCaptureId = UUID.randomUUID();
        AuthoritativeRun conflictOfficial = new AuthoritativeRun(
                new RunLocator(J3RunContextContracts.PROVIDER, scope.projectId().toString(),
                        "local-tms", conflictCaptureId.toString(), 1),
                binding, authoritativeRun.executedTestIds(), authoritativeRun.observations(),
                authoritativeRun.outcome(), authoritativeRun.exitCode(), fixture.digest(),
                authoritativeRun.evidence(), startedAt, completedAt, completedAt.plusSeconds(1));
        SourceRun conflictSource = new SourceRun(
                option, fixture.runId(), fixture.digest(), conflictOfficial);
        String conflictPayload = mapper.writeValueAsString(linkedMap(
                "schemaVersion", J3RunContextContracts.ARTIFACT_SCHEMA,
                "authoritativeRun", conflictOfficial));
        J3RunContextContracts.CreateCommand conflict = j3Command(
                conflictCaptureId, scope, conflictSource, conflictPayload,
                "another-requester", command.idempotencyKey());
        assertThatThrownBy(() -> restartedRepository.create(conflict).block(WAIT))
                .hasMessageContaining("idempotency key is bound to different input");

        UUID tamperedCaptureId = UUID.randomUUID();
        AuthoritativeRun tamperedOfficial = new AuthoritativeRun(
                new RunLocator(J3RunContextContracts.PROVIDER, scope.projectId().toString(),
                        "local-tms", tamperedCaptureId.toString(), 1),
                binding, authoritativeRun.executedTestIds(), authoritativeRun.observations(),
                authoritativeRun.outcome(), authoritativeRun.exitCode(), fixture.digest(),
                authoritativeRun.evidence(), startedAt, completedAt, completedAt.plusSeconds(1));
        SourceRun tamperedSource = new SourceRun(
                option, fixture.runId(), fixture.digest(), tamperedOfficial);
        String alteredPayload = mapper.writeValueAsString(linkedMap(
                "schemaVersion", "tampered-schema",
                "authoritativeRun", tamperedOfficial));
        J3RunContextContracts.CreateCommand tampered = j3Command(
                tamperedCaptureId, scope, tamperedSource, alteredPayload,
                "qa-requester", "j3-context-tampered");
        assertThatThrownBy(() -> restartedRepository.create(tampered).block(WAIT))
                .hasMessageContaining("payload is not bound to the selected run");

        AssistantScope foreignScope = new AssistantScope(
                scope.tenantId(), scope.projectId(), UUID.randomUUID(), scope.workspaceId());
        assertThatThrownBy(() -> restartedRepository.find(foreignScope, captureId).block(WAIT))
                .hasMessageContaining("J3_RUN_CONTEXT_CAPTURE_NOT_FOUND");

        try (Connection connection = connection()) {
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_j3_run_context_captures WHERE capture_id = ?",
                    captureId)).isEqualTo(1);
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_task_workspace_runs WHERE id = ?",
                    command.runId())).isEqualTo(1);
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_task_workspace_execution_artifacts WHERE run_id = ?",
                    command.runId())).isEqualTo(1);
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_task_workspace_step_receipts WHERE run_id = ?",
                    command.runId())).isEqualTo(1);
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_task_workspace_evidence_receipts WHERE run_id = ?",
                    command.runId())).isEqualTo(1);
            assertSqlState(() -> execute(connection,
                    "UPDATE agent_j3_run_context_captures SET requested_by = 'attacker' "
                            + "WHERE capture_id = '" + captureId + "'"), "23514");
            assertSqlState(() -> execute(connection,
                    "UPDATE agent_task_workspace_execution_artifacts "
                            + "SET payload_json = '{\"tampered\":true}' "
                            + "WHERE artifact_id = '" + command.artifactId() + "'"), "23514");
            assertSqlState(() -> execute(connection,
                    "DELETE FROM agent_j3_run_context_captures WHERE capture_id = '"
                            + captureId + "'"), "23514");
        }
    }

    @Test
    void j4CaptureSurvivesRestartAndRejectsConflictsForeignScopeAndUnsafeTargets()
            throws Exception {
        AssistantScope scope = new AssistantScope(
                "tenant-j4-context", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        UUID boardId = UUID.randomUUID();
        try (Connection connection = connection()) {
            seedWorkspace(connection, scope, boardId, "J4 context capture");
        }

        J4ExplorationContextContracts.CreateCommand command = j4Command(
                scope, "Inspect checkout accessibility", "http://localhost:8080/checkout",
                "http://localhost:8080", "j4-context-replay-1");
        DatabaseClient database = databaseClient();
        PostgresJ4ExplorationContextRepository firstRepository =
                new PostgresJ4ExplorationContextRepository(database, mapper);
        J4ExplorationContextContracts.CaptureView created =
                firstRepository.create(command).block(WAIT);

        assertThat(created).isNotNull();
        assertThat(created.contextClaims())
                .extracting(claim -> claim.kind())
                .containsExactly(ContextKind.EXPLORATION_CHARTER, ContextKind.ALLOWED_ENVIRONMENT);
        assertThat(new WorkspaceQaAssistantContextVerifier(database)
                .verify(scope, created.contextClaims()).block(WAIT))
                .hasSize(2)
                .allMatch(context -> context.evidence().verified());

        PostgresJ4ExplorationContextRepository restartedRepository =
                new PostgresJ4ExplorationContextRepository(databaseClient(), mapper.copy());
        J4ExplorationContextContracts.CaptureView afterRestart =
                restartedRepository.find(scope, created.captureId()).block(WAIT);
        J4ExplorationContextContracts.CaptureView replay =
                restartedRepository.create(command).block(WAIT);

        assertThat(afterRestart).isEqualTo(created);
        assertThat(replay).isEqualTo(created);

        J4ExplorationContextContracts.CreateCommand conflict = j4Command(
                scope, "A different objective", command.startUrl(), command.allowedOrigin(),
                command.idempotencyKey());
        assertThatThrownBy(() -> restartedRepository.create(conflict).block(WAIT))
                .hasMessageContaining("idempotency key is bound to different input");

        J4ExplorationContextContracts.CreateCommand unsafe = j4Command(
                scope, command.objective(), "https://user:secret@example.test/checkout",
                "https://example.test", "j4-context-unsafe-target");
        assertThatThrownBy(() -> restartedRepository.create(unsafe).block(WAIT))
                .hasMessageContaining("target or actions are unsafe");

        AssistantScope foreignScope = new AssistantScope(
                "another-tenant", scope.projectId(), scope.sessionId(), scope.workspaceId());
        assertThatThrownBy(() -> restartedRepository
                .find(foreignScope, created.captureId()).block(WAIT))
                .hasMessageContaining("J4_EXPLORATION_CONTEXT_CAPTURE_NOT_FOUND");

        try (Connection connection = connection()) {
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_j4_exploration_context_captures "
                            + "WHERE capture_id = ?", created.captureId())).isEqualTo(1);
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_task_workspace_execution_artifacts WHERE run_id = ?",
                    command.runId())).isEqualTo(2);
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_task_workspace_step_receipts WHERE run_id = ?",
                    command.runId())).isEqualTo(2);
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_task_workspace_run_steps "
                            + "WHERE run_id = ? AND capability_version = '2' "
                            + "AND input_payload_json::JSONB ->> 'schemaVersion' = "
                            + "'j4-context-input-v2'",
                    command.runId())).isEqualTo(2);
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_task_workspace_step_receipts "
                            + "WHERE run_id = ? AND capability_version = '2' "
                            + "AND receipt_json::JSONB ->> 'capabilityVersion' = '2'",
                    command.runId())).isEqualTo(2);
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_task_workspace_runs "
                            + "WHERE id = ? AND route_schema_version = 2 "
                            + "AND route_definition_version = 2",
                    command.runId())).isEqualTo(1);
            assertThat(count(connection,
                    "SELECT COUNT(*) FROM agent_task_workspace_evidence_receipts WHERE run_id = ?",
                    command.runId())).isEqualTo(2);
            assertSqlState(() -> execute(connection,
                    "UPDATE agent_j4_exploration_context_captures SET objective = 'attacker' "
                            + "WHERE capture_id = '" + created.captureId() + "'"), "23514");
            assertSqlState(() -> execute(connection,
                    "UPDATE agent_task_workspace_evidence_receipts SET integrity = 'UNVERIFIED' "
                            + "WHERE id = '" + command.charterEvidenceId() + "'"), "23514");
            assertSqlState(() -> execute(connection,
                    "DELETE FROM agent_j4_exploration_context_captures WHERE capture_id = '"
                            + created.captureId() + "'"), "23514");
        }
    }

    @Test
    void j3HumanPauseRequiresExactScopeAndAnotherUserAndKeepsOneImmutableDecision()
            throws Exception {
        AssistantScope scope = new AssistantScope(
                "tenant-j3-pause", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        UUID boardId = UUID.randomUUID();
        PauseExecution execution;
        PausePayload payload;
        try (Connection connection = connection()) {
            seedWorkspace(connection, scope, boardId, "J3 durable human pause");
            execution = seedPauseExecution(connection, scope, boardId);
            payload = pausePayload(scope, execution);

            AssistantScope foreignScope = new AssistantScope(
                    "foreign-tenant", scope.projectId(), scope.sessionId(), scope.workspaceId());
            PausePayload foreign = pausePayload(foreignScope, execution);
            assertSqlState(() -> registerPause(connection, foreign), "55000");

            assertThat(registerPause(connection, payload)).isEqualTo(payload.pauseId());
            assertThat(waitForPause(connection, payload, execution))
                    .containsExactly("WAITING_APPROVAL", "PENDING");

            assertSqlState(() -> decidePause(
                    connection, UUID.randomUUID(), payload, UUID.randomUUID(),
                    "APPROVED", "qa-reviewer", hash("wrong approval reason"),
                    payload.draftHash(), "j3-wrong-approval"), "55000");
            assertSqlState(() -> decidePause(
                    connection, UUID.randomUUID(), payload, payload.approvalId(),
                    "APPROVED", "qa-requester", hash("self approval reason"),
                    payload.draftHash(), "j3-self-approval"), "42501");
            assertSqlState(() -> decidePause(
                    connection, UUID.randomUUID(), payload, payload.approvalId(),
                    "APPROVED", "qa-reviewer", hash("tampered evidence reason"),
                    hash("another draft"), "j3-tampered-evidence"), "42501");

            UUID decisionId = UUID.randomUUID();
            String reasonHash = hash("Reviewed exact draft");
            assertThat(decidePause(
                    connection, decisionId, payload, payload.approvalId(),
                    "APPROVED", "qa-reviewer", reasonHash,
                    payload.draftHash(), "j3-exact-decision"))
                    .isEqualTo(decisionId);
            assertThat(decidePause(
                    connection, decisionId, payload, payload.approvalId(),
                    "APPROVED", "qa-reviewer", reasonHash,
                    payload.draftHash(), "j3-exact-decision"))
                    .isEqualTo(decisionId);
            assertSqlState(() -> decidePause(
                    connection, UUID.randomUUID(), payload, payload.approvalId(),
                    "REJECTED", "qa-reviewer", reasonHash,
                    payload.draftHash(), "j3-conflicting-decision"), "23505");
        }

        PostgresJ3JourneyPauseRepository restartedRepository =
                new PostgresJ3JourneyPauseRepository(databaseClient(), mapper.copy());
        assertThat(restartedRepository.belongsToScope(
                payload.pauseId(), scope.workspaceId(), scope.tenantId(),
                scope.projectId(), scope.sessionId()).block(WAIT)).isTrue();
        assertThat(restartedRepository.belongsToScope(
                payload.pauseId(), scope.workspaceId(), "foreign-tenant",
                scope.projectId(), scope.sessionId()).block(WAIT)).isFalse();

        try (Connection restartedConnection = connection()) {
            assertThat(scalar(restartedConnection, """
                    SELECT decision || ':' || decided_by
                    FROM agent_j3_journey_pause_decisions
                    WHERE pause_id = ?
                    """, payload.pauseId())).isEqualTo("APPROVED:qa-reviewer");
            assertThat(scalar(restartedConnection,
                    "SELECT status FROM agent_runtime_tasks WHERE id = ?",
                    execution.taskId())).isEqualTo("QUEUED");
            assertThat(count(restartedConnection,
                    "SELECT COUNT(*) FROM agent_j3_journey_pause_decisions WHERE pause_id = ?",
                    payload.pauseId())).isEqualTo(1);
            assertSqlState(() -> execute(restartedConnection,
                    "UPDATE agent_j3_journey_pause_decisions SET decision = 'REJECTED' "
                            + "WHERE pause_id = '" + payload.pauseId() + "'"), "23514");
            assertSqlState(() -> execute(restartedConnection,
                    "DELETE FROM agent_j3_journey_pause_decisions WHERE pause_id = '"
                            + payload.pauseId() + "'"), "23514");
            assertSqlState(() -> execute(restartedConnection,
                    "UPDATE agent_j3_journey_pauses SET requested_by = 'attacker' "
                            + "WHERE pause_id = '" + payload.pauseId() + "'"), "23514");
        }
    }

    private J3RunContextContracts.CreateCommand j3Command(
            UUID captureId,
            AssistantScope scope,
            SourceRun source,
            String payload,
            String requestedBy,
            String idempotencyKey
    ) {
        return new J3RunContextContracts.CreateCommand(
                captureId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                scope, source, payload, requestedBy, idempotencyKey);
    }

    private J4ExplorationContextContracts.CreateCommand j4Command(
            AssistantScope scope,
            String objective,
            String startUrl,
            String allowedOrigin,
            String idempotencyKey
    ) {
        return new J4ExplorationContextContracts.CreateCommand(
                UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(),
                scope, objective, startUrl, allowedOrigin,
                List.of("Page has an accessible name", "Checkout total is visible"),
                List.of("Stop before any write", "Stop on origin change"),
                20,
                List.of("READ_PAGE", "ACCESSIBILITY_SCAN", "TAKE_SCREENSHOT"),
                "Local read-only browser", J4ExplorationContextContracts.POLICY_VERSION,
                new J4ExplorationContextContracts.DeploymentProof(
                        "a".repeat(40), "b".repeat(64)),
                "qa-requester", idempotencyKey);
    }

    private SourceFixture seedFailedOfficialRun(
            Connection connection,
            UUID projectId,
            Instant startedAt,
            Instant completedAt
    ) throws SQLException {
        UUID testCaseId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO test_case_projects(id, name, status, created_by)
                VALUES (?, 'J3 PostgreSQL project', 'ACTIVE', 'postgres-fixture')
                """)) {
            statement.setObject(1, projectId);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO test_cases(
                    id, project_id, source_id, title, type, priority, status,
                    steps, expected_result, automated, created_by)
                VALUES (?, ?, NULL, 'Checkout reports a declined payment', 'NEGATIVE',
                        'HIGH', 'ACTIVE', '["submit checkout"]'::jsonb,
                        'Decline is explained', true, 'postgres-fixture')
                """)) {
            statement.setObject(1, testCaseId);
            statement.setObject(2, projectId);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO test_runs(
                    id, project_id, name, type, status, actual_start_date,
                    actual_end_date, total_cases, passed_count, failed_count,
                    not_run_count, environment, configuration, branch,
                    created_by, completed_by, completed_at)
                VALUES (?, ?, 'Failed checkout run', 'AUTOMATED', 'COMPLETED', ?, ?,
                        0, 0, 0, 0, 'test', '{"commitHash":"1111111111111111111111111111111111111111"}'::jsonb,
                        'main', 'postgres-fixture', 'postgres-fixture', ?)
                """)) {
            statement.setObject(1, runId);
            statement.setObject(2, projectId);
            statement.setTimestamp(3, Timestamp.from(startedAt));
            statement.setTimestamp(4, Timestamp.from(completedAt));
            statement.setTimestamp(5, Timestamp.from(completedAt));
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO test_run_results(
                    id, test_run_id, test_case_id, status, actual_result,
                    started_at, completed_at, duration_seconds, automated_log,
                    stack_trace, executed_by, executed_at)
                VALUES (?, ?, ?, 'FAILED', 'Payment service returned HTTP 500', ?, ?, 90,
                        'request-id=j3-pg', 'CheckoutError: payment unavailable',
                        'postgres-fixture', ?)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, runId);
            statement.setObject(3, testCaseId);
            statement.setTimestamp(4, Timestamp.from(startedAt));
            statement.setTimestamp(5, Timestamp.from(completedAt));
            statement.setTimestamp(6, Timestamp.from(completedAt));
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE test_runs
                SET total_cases = 1, passed_count = 0, failed_count = 1,
                    blocked_count = 0, skipped_count = 0, not_run_count = 0
                WHERE id = ?
                """)) {
            statement.setObject(1, runId);
            statement.executeUpdate();
        }
        String digest = scalar(connection,
                "SELECT j3_official_completed_run_digest(?)", runId).trim();
        return new SourceFixture(runId, testCaseId, digest);
    }

    private PauseExecution seedPauseExecution(
            Connection connection,
            AssistantScope scope,
            UUID boardId
    ) throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        String emptyHash = "0".repeat(64);
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile,
                    input_payload, failure_count, claim_version, trace_id)
                VALUES (?, ?, 'RUNNING', 'j3-worker', 'TASK_WORKER', '{}', 0, 1, ?)
                """)) {
            statement.setObject(1, taskId);
            statement.setObject(2, boardId);
            statement.setString(3, "j3-pause:" + runId);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_runs(
                    id, workspace_id, board_id, route_id, route_journey,
                    route_schema_version, route_definition_id, route_definition_version,
                    route_definition_hash, route_snapshot_hash, route_snapshot_json,
                    runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash,
                    runtime_profile_json, idempotency_key, plan_hash, plan_json,
                    tenant_id, project_id, session_id, created_by, execution_kind)
                VALUES (?, ?, ?, ?, 'J3_FAILURE_TRIAGE', 1, 'j3.failure-to-defect', 1,
                        ?, ?, '{}', 'DETERMINISTIC', 'postgres-j3-pause-v1', ?, '{}',
                        ?, ?, '{}', ?, ?, ?, 'qa-requester', 'ROUTE')
                """)) {
            int index = 1;
            statement.setObject(index++, runId);
            statement.setObject(index++, scope.workspaceId());
            statement.setObject(index++, boardId);
            statement.setObject(index++, UUID.randomUUID());
            statement.setString(index++, emptyHash);
            statement.setString(index++, emptyHash);
            statement.setString(index++, emptyHash);
            statement.setString(index++, "j3-pause:" + runId);
            statement.setString(index++, emptyHash);
            statement.setString(index++, scope.tenantId());
            statement.setObject(index++, scope.projectId());
            statement.setObject(index, scope.sessionId());
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_run_steps(
                    id, run_id, step_key, queue_task_id, capability_id,
                    capability_version, capability_type, assigned_agent,
                    capability_profile, input_payload_json, input_hash, trace_id)
                VALUES (?, ?, 'DEFECT_DRAFT_APPROVAL', ?, 'qa.defect.create', '1',
                        'TOOL_AGENT', 'j3-worker', 'TASK_WORKER', '{}', ?, ?)
                """)) {
            statement.setObject(1, stepId);
            statement.setObject(2, runId);
            statement.setObject(3, taskId);
            statement.setString(4, emptyHash);
            statement.setString(5, "j3-pause:" + runId);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_leases(
                    task_id, worker_id, claimed_at, heartbeat_at, expires_at, fencing_token)
                VALUES (?, 'j3-worker', clock_timestamp(), clock_timestamp(),
                        clock_timestamp() + interval '10 minutes', 1)
                """)) {
            statement.setObject(1, taskId);
            statement.executeUpdate();
        }
        return new PauseExecution(runId, stepId, taskId);
    }

    private PausePayload pausePayload(
            AssistantScope scope,
            PauseExecution execution
    ) throws Exception {
        UUID pauseId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        UUID approvalId = UUID.randomUUID();
        UUID titleArtifactId = UUID.randomUUID();
        UUID descriptionArtifactId = UUID.randomUUID();
        String scopeHash = hash("scope:" + scope.tenantId() + ':' + scope.projectId()
                + ':' + scope.sessionId() + ':' + scope.workspaceId());
        String snapshotHash = hash("snapshot:" + pauseId);
        String draftHash = hash("draft:" + pauseId);
        String title = "Checkout returns an internal error";
        String description = "The checkout request fails with HTTP 500 under the captured conditions.";
        String snapshotJson = mapper.writeValueAsString(linkedMap(
                "journeyId", execution.runId(),
                "stage", "REPRODUCED",
                "snapshotHash", snapshotHash,
                "scope", linkedMap(
                        "tenantId", scope.tenantId(),
                        "projectId", scope.projectId(),
                        "workspaceId", scope.workspaceId(),
                        "scopeHash", scopeHash)));
        String draftJson = mapper.writeValueAsString(linkedMap(
                "draftHash", draftHash,
                "scopeHash", scopeHash,
                "trackerProject", scope.projectId(),
                "issueType", "BUG",
                "titleArtifact", linkedMap(
                        "artifactId", titleArtifactId,
                        "mediaType", "text/plain",
                        "contentHash", hash(title)),
                "descriptionArtifact", linkedMap(
                        "artifactId", descriptionArtifactId,
                        "mediaType", "text/markdown",
                        "contentHash", hash(description))));
        String targetJson = mapper.writeValueAsString(linkedMap(
                "schemaVersion", "j3-human-pause-target-v1",
                "workspaceId", scope.workspaceId(),
                "runId", execution.runId(),
                "stepId", execution.stepId(),
                "requestId", requestId,
                "approvalId", approvalId,
                "phase", "DEFECT_DRAFT",
                "scopeHash", scopeHash,
                "snapshotHash", snapshotHash,
                "draftHash", draftHash));
        return new PausePayload(
                pauseId, requestId, approvalId, titleArtifactId, descriptionArtifactId,
                scope, execution, snapshotHash, snapshotJson,
                hash(targetJson), targetJson, draftHash, draftJson, title, description);
    }

    private UUID registerPause(Connection connection, PausePayload payload) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT pause_id FROM register_j3_journey_pause(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DEFECT_DRAFT',
                    ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, payload.pauseId());
            statement.setObject(index++, payload.titleArtifactId());
            statement.setObject(index++, payload.descriptionArtifactId());
            statement.setObject(index++, payload.scope().workspaceId());
            statement.setObject(index++, payload.execution().runId());
            statement.setObject(index++, payload.execution().stepId());
            statement.setObject(index++, payload.requestId());
            statement.setObject(index++, payload.approvalId());
            statement.setString(index++, payload.scope().tenantId());
            statement.setObject(index++, payload.scope().projectId());
            statement.setObject(index++, payload.scope().sessionId());
            statement.setString(index++, payload.snapshotHash());
            statement.setString(index++, payload.snapshotJson());
            statement.setString(index++, payload.targetHash());
            statement.setString(index++, payload.targetJson());
            statement.setString(index++, payload.draftHash());
            statement.setString(index++, payload.draftJson());
            statement.setString(index++, payload.title());
            statement.setString(index, payload.description());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1, UUID.class);
            }
        }
    }

    private List<String> waitForPause(
            Connection connection,
            PausePayload payload,
            PauseExecution execution
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT task_status, decision_state
                FROM wait_j3_journey_pause(?, ?, 'j3-worker', 1)
                """)) {
            statement.setObject(1, payload.pauseId());
            statement.setObject(2, execution.taskId());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return List.of(result.getString(1), result.getString(2));
            }
        }
    }

    private UUID decidePause(
            Connection connection,
            UUID decisionId,
            PausePayload payload,
            UUID approvalId,
            String decision,
            String actor,
            String reasonHash,
            String evidenceHash,
            String idempotencyKey
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT decision_id FROM decide_j3_journey_pause(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, decisionId);
            statement.setObject(2, payload.pauseId());
            statement.setObject(3, approvalId);
            statement.setString(4, decision);
            statement.setString(5, actor);
            statement.setString(6, reasonHash);
            statement.setString(7, evidenceHash);
            statement.setNull(8, Types.OTHER);
            statement.setNull(9, Types.VARCHAR);
            statement.setNull(10, Types.VARCHAR);
            statement.setString(11, idempotencyKey);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1, UUID.class);
            }
        }
    }

    private void seedWorkspace(
            Connection connection,
            AssistantScope scope,
            UUID boardId,
            String title
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name)
                VALUES (?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, boardId);
            statement.setString(2, scope.tenantId());
            statement.setObject(3, scope.projectId());
            statement.setString(4, scope.workspaceId().toString());
            statement.setObject(5, scope.sessionId());
            statement.setString(6, title);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_title, status, repo_root, worktree_path,
                    base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json, created_by)
                VALUES (?, ?, ?, 'READY', '/repo', '/worktree', 'main',
                        'codex/context-postgres', 'DETERMINISTIC',
                        'postgres-context-fixture-v1', 'FROZEN', '{}', 'qa-requester')
                """)) {
            statement.setObject(1, scope.workspaceId());
            statement.setObject(2, boardId);
            statement.setString(3, title);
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

    private long count(Connection connection, String sql, Object parameter) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, parameter);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private String scalar(Connection connection, String sql, Object parameter)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, parameter);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(SqlCall call, String expectedSqlState) {
        SQLException error = assertThrows(SQLException.class, call::run);
        assertThat(error.getSQLState()).isEqualTo(expectedSqlState);
    }

    private String hash(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private LinkedHashMap<String, Object> linkedMap(Object... values) {
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) {
            result.put((String) values[index], values[index + 1]);
        }
        return result;
    }

    private record SourceFixture(UUID runId, UUID testCaseId, String digest) {
    }

    private record PauseExecution(UUID runId, UUID stepId, UUID taskId) {
    }

    private record PausePayload(
            UUID pauseId,
            UUID requestId,
            UUID approvalId,
            UUID titleArtifactId,
            UUID descriptionArtifactId,
            AssistantScope scope,
            PauseExecution execution,
            String snapshotHash,
            String snapshotJson,
            String targetHash,
            String targetJson,
            String draftHash,
            String draftJson,
            String title,
            String description
    ) {
    }

    @FunctionalInterface
    private interface SqlCall {
        void run() throws SQLException;
    }
}
