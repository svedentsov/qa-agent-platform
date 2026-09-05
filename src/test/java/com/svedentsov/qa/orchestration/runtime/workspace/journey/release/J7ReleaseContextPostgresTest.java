package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityMigrationTestSupport;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers(disabledWithoutDocker = true)
class J7ReleaseContextPostgresTest {

    private static final DockerImageName PGVECTOR_IMAGE = DockerImageName
        .parse("pgvector/pgvector:pg16")
        .asCompatibleSubstituteFor("postgres");

    private static final String TENANT = "tenant-j7";
    private static final String RELEASE_ID = "release-2026-07";
    private static final String RELEASE_VERSION = "2026.07.1";
    private static final String CANDIDATE_ID = "candidate-17";
    private static final String ENVIRONMENT = "staging";
    private static final String REQUESTED_BY = "qa-lead";
    private static final String IDEMPOTENCY_KEY = "j7-release-context-17";
    private static final String BASE_COMMIT = "1".repeat(40);
    private static final String HEAD_COMMIT = "2".repeat(40);
    private static final UUID PRE_V331_SESSION_ID = UUID.fromString("56f57f61-a69e-4b61-9371-31b2cb74b3e5");

    private static final Map<String, SourceSpec> SOURCE_SPECS = Map.of(
        "J1_REQUIREMENTS", new SourceSpec(
            "J1_REQUIREMENTS_TO_TESTS", "verify-requirements",
            List.of("j1.coverage-matrix", "j1.tms-publish-receipt")),
        "J2_REGRESSION", new SourceSpec(
            "J2_IMPACT_REGRESSION", "resolve-diff",
            List.of("j2.regression-plan", "j2.ci-run-receipt")),
        "J3_DEFECT_RETEST", new SourceSpec(
            "J3_FAILURE_TRIAGE", "verify-retest",
            List.of("j3.root-cause", "j3.retest-receipt")),
        "J5_SECURITY", new SourceSpec(
            "J5_SECURITY_REVIEW", "verify-security",
            List.of("j5.security-findings", "j5.security-sandbox-receipt")),
        "J6_TEST_DATA", new SourceSpec(
            "J6_TEST_DATA", "verify-test-data",
            List.of("j6.lifecycle-decision", "j6.cleanup-receipt"))
    );

    private static final SourceSpec HISTORICAL_J4_SOURCE = new SourceSpec(
        "J4_EXPLORATORY_UI", "browser-action-trace",
        List.of("j4.browser-artifacts", "j4.findings"));

    @Container
    final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(PGVECTOR_IMAGE)
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @BeforeEach
    void provisionRuntimeRoleBeforeFlyway() throws SQLException {
        try (Connection connection = DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
    }

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void capturesFiveExactSourceRunsAndRejectsReplayConflictsAndUntrustedInputs() throws Exception {
        migrate();
        Instant fixtureStart = Instant.now().minus(Duration.ofHours(2))
            .truncatedTo(ChronoUnit.SECONDS);

        try (Connection connection = connection()) {
            Scope scope = new Scope(
                UUID.randomUUID(), UUID.randomUUID(), TENANT,
                UUID.randomUUID(), UUID.randomUUID());
            seedProject(connection, scope.projectId());
            seedWorkspace(connection, scope);

            ChangeSetProof changeSet = seedChangeSetProof(connection, scope, fixtureStart);
            LinkedHashMap<String, UUID> sourceRuns = new LinkedHashMap<>();
            int sourceIndex = 1;
            for (String source : orderedSources()) {
                SourceSpec spec = SOURCE_SPECS.get(source);
                String inputJson = source.equals("J2_REGRESSION")
                    ? j2Input(changeSet)
                    : json(Map.of("source", source, "schemaVersion", "source-fixture-v1"));
                SourceRun run = seedSourceRun(
                    connection, scope, source, spec, inputJson,
                    fixtureStart.plus(Duration.ofMinutes(sourceIndex * 5L)), spec.artifactTypes());
                sourceRuns.put(source, run.runId());
                sourceIndex++;
            }

            CaptureCommand command = CaptureCommand.fresh(scope.workspaceId());
            UUID createdCaptureId = capture(
                connection, command, scope, sourceRuns, ENVIRONMENT, IDEMPOTENCY_KEY);

            assertThat(createdCaptureId).isEqualTo(command.captureId());
            assertStoredCapture(connection, scope, command, sourceRuns, changeSet);

            CaptureCommand replayIds = CaptureCommand.fresh(scope.workspaceId());
            UUID replayedCaptureId = capture(
                connection, replayIds, scope, sourceRuns, ENVIRONMENT, IDEMPOTENCY_KEY);
            assertThat(replayedCaptureId).isEqualTo(command.captureId());
            assertNoReplayDuplicates(connection, command, replayIds);

            assertSqlState(() -> capture(
                connection, CaptureCommand.fresh(scope.workspaceId()), scope,
                sourceRuns, "production", IDEMPOTENCY_KEY), "23505");

            LinkedHashMap<String, UUID> incomplete = new LinkedHashMap<>(sourceRuns);
            incomplete.remove("J6_TEST_DATA");
            assertSqlState(() -> capture(
                connection, CaptureCommand.fresh(scope.workspaceId()), scope,
                incomplete, ENVIRONMENT, "j7-incomplete"), "22023");

            Scope foreignScope = new Scope(
                UUID.randomUUID(), UUID.randomUUID(), TENANT,
                scope.projectId(), scope.sessionId());
            seedProject(connection, foreignScope.projectId());
            seedWorkspace(connection, foreignScope);
            SourceSpec j6 = SOURCE_SPECS.get("J6_TEST_DATA");
            SourceRun foreignJ6 = seedSourceRun(
                connection, foreignScope, "J6_TEST_DATA", j6,
                json(Map.of("source", "foreign-j6")),
                fixtureStart.plus(Duration.ofMinutes(45)), j6.artifactTypes());
            LinkedHashMap<String, UUID> foreignRunSelection = new LinkedHashMap<>(sourceRuns);
            foreignRunSelection.put("J6_TEST_DATA", foreignJ6.runId());
            assertSqlState(() -> capture(
                connection, CaptureCommand.fresh(scope.workspaceId()), scope,
                foreignRunSelection, ENVIRONMENT, "j7-foreign-source"), "55001");

            SourceRun incompleteJ6 = seedSourceRun(
                connection, scope, "J6_TEST_DATA", j6,
                json(Map.of("source", "incomplete-j6")),
                fixtureStart.plus(Duration.ofMinutes(50)),
                List.of("j6.lifecycle-decision"));
            LinkedHashMap<String, UUID> corruptedSelection = new LinkedHashMap<>(sourceRuns);
            corruptedSelection.put("J6_TEST_DATA", incompleteJ6.runId());
            assertSqlState(() -> capture(
                connection, CaptureCommand.fresh(scope.workspaceId()), scope,
                corruptedSelection, ENVIRONMENT, "j7-incomplete-source-run"), "55001");

            Scope wrongCommandScope = new Scope(
                scope.workspaceId(), scope.boardId(), "other-tenant",
                scope.projectId(), scope.sessionId());
            assertSqlState(() -> capture(
                connection, CaptureCommand.fresh(scope.workspaceId()), wrongCommandScope,
                sourceRuns, ENVIRONMENT, "j7-wrong-scope"), "42501");

            assertAppendOnly(connection, command);
        }
    }

    @Test
    void preservesHistoricalJ4RowsWhileV873AcceptsFiveAndRejectsJ4OrSix() throws Exception {
        resetAndMigrateTo(872);
        Instant fixtureStart = Instant.now().minus(Duration.ofHours(2))
            .truncatedTo(ChronoUnit.SECONDS);
        UUID historicalCaptureId;
        Scope historicalScope = new Scope(
            UUID.randomUUID(), UUID.randomUUID(), TENANT,
            UUID.randomUUID(), UUID.randomUUID());
        LinkedHashMap<String, UUID> historicalSourceRuns = new LinkedHashMap<>();

        try (Connection connection = connection()) {
            seedProject(connection, historicalScope.projectId());
            seedWorkspace(connection, historicalScope);
            ChangeSetProof changeSet = seedChangeSetProof(connection, historicalScope, fixtureStart);
            int sourceIndex = 1;
            for (String source : historicalSources()) {
                SourceSpec spec = "J4_EXPLORATORY_UI".equals(source)
                    ? HISTORICAL_J4_SOURCE : SOURCE_SPECS.get(source);
                String inputJson = source.equals("J2_REGRESSION")
                    ? j2Input(changeSet)
                    : json(Map.of("source", source, "schemaVersion", "historical-fixture-v1"));
                SourceRun run = seedSourceRun(
                    connection, historicalScope, source, spec, inputJson,
                    fixtureStart.plus(Duration.ofMinutes(sourceIndex * 5L)), spec.artifactTypes());
                historicalSourceRuns.put(source, run.runId());
                sourceIndex++;
            }

            CaptureCommand historical = CaptureCommand.fresh(historicalScope.workspaceId());
            historicalCaptureId = capture(
                connection, historical, historicalScope, historicalSourceRuns,
                ENVIRONMENT, "j7-historical-j4");
            assertThat(historicalCaptureId).isEqualTo(historical.captureId());
        }

        migrate();

        try (Connection connection = connection()) {
            LinkedHashMap<String, UUID> fiveSources = new LinkedHashMap<>(historicalSourceRuns);
            fiveSources.remove("J4_EXPLORATORY_UI");
            CaptureCommand current = CaptureCommand.fresh(historicalScope.workspaceId());
            UUID currentCaptureId = capture(
                connection, current, historicalScope,
                fiveSources, ENVIRONMENT, "j7-current-five");
            assertThat(currentCaptureId).isNotNull();

            LinkedHashMap<String, UUID> j4Request = new LinkedHashMap<>(fiveSources);
            j4Request.remove("J6_TEST_DATA");
            j4Request.put("J4_EXPLORATORY_UI", historicalSourceRuns.get("J4_EXPLORATORY_UI"));
            assertSqlState(() -> capture(
                connection, CaptureCommand.fresh(historicalScope.workspaceId()),
                historicalScope, j4Request, ENVIRONMENT, "j7-new-j4"), "22023");

            assertSqlState(() -> capture(
                connection, CaptureCommand.fresh(historicalScope.workspaceId()),
                historicalScope, historicalSourceRuns, ENVIRONMENT, "j7-new-six"), "22023");

            assertThat(count(connection,
                "SELECT COUNT(*) FROM agent_j7_release_context_captures WHERE capture_id = ?",
                historicalCaptureId)).isEqualTo(1);
            assertThat(count(connection,
                "SELECT COUNT(*) FROM agent_j7_release_context_source_runs WHERE capture_id = ?",
                historicalCaptureId)).isEqualTo(6);
        }
    }

    private void assertStoredCapture(
        Connection connection,
        Scope scope,
        CaptureCommand command,
        Map<String, UUID> sourceRuns,
        ChangeSetProof changeSet
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT source_revision, change_set_artifact_id, change_set_evidence_id,
                       change_set_content_hash, source_runs_json::text,
                       candidate_artifact_id, quality_artifact_id
                FROM agent_j7_release_context_captures
                WHERE capture_id = ?
                """)) {
            statement.setObject(1, command.captureId());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString("source_revision")).isEqualTo(HEAD_COMMIT);
                assertThat(result.getObject("change_set_artifact_id", UUID.class))
                    .isEqualTo(changeSet.artifactId());
                assertThat(result.getObject("change_set_evidence_id", UUID.class))
                    .isEqualTo(changeSet.evidenceId());
                assertThat(result.getString("change_set_content_hash").trim())
                    .isEqualTo(changeSet.contentHash());
                assertThat(result.getString("source_runs_json"))
                    .contains(sourceRuns.values().stream().map(UUID::toString).toArray(String[]::new));
                assertThat(result.getObject("candidate_artifact_id", UUID.class))
                    .isEqualTo(command.candidateArtifactId());
                assertThat(result.getObject("quality_artifact_id", UUID.class))
                    .isEqualTo(command.qualityArtifactId());
                assertThat(result.next()).isFalse();
            }
        }

        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_task_workspace_execution_artifacts
            WHERE run_id = ? AND artifact_type IN (
                'qa.context.release-candidate', 'qa.context.quality-evidence')
            """, command.runId())).isEqualTo(2);
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_task_workspace_step_receipts WHERE run_id = ?",
            command.runId())).isEqualTo(2);
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_task_workspace_evidence_receipts WHERE run_id = ?",
            command.runId())).isEqualTo(2);
        assertThat(scalar(connection, """
            SELECT payload_json::jsonb ->> 'sourceRevision'
            FROM agent_task_workspace_execution_artifacts
            WHERE run_id = ? AND artifact_type = 'qa.context.release-candidate'
            """, command.runId())).isEqualTo(HEAD_COMMIT);
        assertThat(Long.parseLong(scalar(connection, """
            SELECT jsonb_array_length(payload_json::jsonb -> 'sourceRuns')
            FROM agent_task_workspace_execution_artifacts
            WHERE run_id = ? AND artifact_type = 'qa.context.quality-evidence'
            """, command.runId()))).isEqualTo(5L);
        assertThat(count(connection, """
            SELECT COUNT(*)
            FROM agent_task_workspace_execution_artifacts artifact
            JOIN agent_task_workspace_step_receipts receipt
              ON receipt.run_id = artifact.run_id
             AND receipt.step_id = artifact.step_id
             AND receipt.task_id = artifact.task_id
             AND receipt.output_hash = artifact.content_hash
            JOIN agent_task_workspace_evidence_receipts evidence
              ON evidence.execution_receipt_id = receipt.receipt_id
             AND evidence.workspace_id = artifact.workspace_id
             AND evidence.run_id = artifact.run_id
             AND evidence.step_id = artifact.step_id
             AND evidence.task_id = artifact.task_id
             AND evidence.content_hash = artifact.content_hash
             AND evidence.source_receipt_digest = receipt.receipt_digest
            WHERE artifact.run_id = ?
              AND artifact.workspace_id = ?
              AND artifact.tenant_id = ?
              AND artifact.project_id = ?
              AND artifact.session_id = ?
              AND evidence.evidence_kind = 'CONTEXT'
              AND evidence.origin = 'EXECUTION_RECEIPT'
              AND evidence.integrity = 'VERIFIED'
              AND evidence.result_status = 'PASSED'
            """, command.runId(), scope.workspaceId(), scope.tenantId(),
            scope.projectId(), scope.sessionId())).isEqualTo(2);

        LinkedHashMap<String, UUID> actualBindings = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT binding.journey_source, binding.source_run_id,
                       binding.route_journey, terminal.run_status,
                       binding.run_receipt_set_hash,
                       agent_j7_source_run_receipt_set_hash(binding.source_run_id)
                FROM agent_j7_release_context_source_runs binding
                JOIN agent_task_workspace_step_events terminal
                  ON terminal.event_id = binding.terminal_event_id
                WHERE binding.capture_id = ?
                ORDER BY binding.journey_source
                """)) {
            statement.setObject(1, command.captureId());
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    String source = result.getString(1);
                    actualBindings.put(source, result.getObject(2, UUID.class));
                    assertThat(result.getString(3)).isEqualTo(SOURCE_SPECS.get(source).route());
                    assertThat(result.getString(4)).isEqualTo("SUCCEEDED");
                    assertThat(result.getString(5).trim()).isEqualTo(result.getString(6).trim());
                }
            }
        }
        assertThat(actualBindings).containsExactlyEntriesOf(sourceRuns);
    }

    private void assertNoReplayDuplicates(
        Connection connection,
        CaptureCommand command,
        CaptureCommand replayIds
    )
        throws SQLException {
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_j7_release_context_captures
            WHERE workspace_id = ? AND idempotency_key = ?
            """, command.workspaceId(), IDEMPOTENCY_KEY)).isEqualTo(1);
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_j7_release_context_captures
            WHERE capture_id IN (?, ?)
            """, command.captureId(), replayIds.captureId())).isEqualTo(1);
        assertThat(count(connection, """
            SELECT COUNT(*) FROM agent_task_workspace_runs WHERE id IN (?, ?)
            """, command.runId(), replayIds.runId())).isEqualTo(1);
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_j7_release_context_source_runs WHERE capture_id = ?",
            command.captureId())).isEqualTo(5);
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_task_workspace_runs WHERE id = ?",
            command.runId())).isEqualTo(1);
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_task_workspace_execution_artifacts WHERE run_id = ?",
            command.runId())).isEqualTo(2);
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_task_workspace_step_receipts WHERE run_id = ?",
            command.runId())).isEqualTo(2);
        assertThat(count(connection,
            "SELECT COUNT(*) FROM agent_task_workspace_evidence_receipts WHERE run_id = ?",
            command.runId())).isEqualTo(2);
    }

    private void assertAppendOnly(Connection connection, CaptureCommand command) {
        assertSqlState(() -> execute(connection,
            "UPDATE agent_j7_release_context_captures SET environment = 'changed' "
                + "WHERE capture_id = '" + command.captureId() + "'"), "23514");
        assertSqlState(() -> execute(connection,
            "DELETE FROM agent_j7_release_context_captures WHERE capture_id = '"
                + command.captureId() + "'"), "23514");
        assertSqlState(() -> execute(connection,
            "UPDATE agent_j7_release_context_source_runs SET bound_at = clock_timestamp() "
                + "WHERE capture_id = '" + command.captureId() + "'"), "23514");
        assertSqlState(() -> execute(connection,
            "DELETE FROM agent_j7_release_context_source_runs WHERE capture_id = '"
                + command.captureId() + "'"), "23514");
    }

    private ChangeSetProof seedChangeSetProof(
        Connection connection,
        Scope scope,
        Instant startedAt
    ) throws Exception {
        UUID artifactId = UUID.randomUUID();
        UUID evidenceId = UUID.randomUUID();
        String inputJson = json(Map.of(
            "capture", "verified-change-set",
            "schemaVersion", "change-set-input-v1"));
        String inputHash = sha256(inputJson);
        Instant observedAt = startedAt.plusSeconds(1);
        String observedAtValue = observedAt.toString();
        String evidenceHash = scalar(connection,
            "SELECT workspace_change_set_capture_evidence_hash(?, ?, ?, ?)",
            inputHash, BASE_COMMIT, HEAD_COMMIT, observedAtValue).trim();
        String payload = json(linkedMap(
            "schemaVersion", "qa-context-change-set-v1",
            "repositoryId", "qa-agent-platform",
            "baseRef", "main",
            "baseCommit", BASE_COMMIT,
            "headRef", "HEAD",
            "headCommit", HEAD_COMMIT,
            "observedAt", observedAtValue,
            "evidenceHash", evidenceHash));
        ArtifactFixture artifact = new ArtifactFixture(
            artifactId, "qa.context.change-set", payload, sha256(payload), utf8Size(payload));
        ExecutionFixture execution = seedExecution(
            connection, scope, "CONTEXT_CAPTURE", "CONTEXT_CAPTURE",
            "capture-change-set", inputJson, List.of(artifact), "CONTEXT",
            evidenceId, startedAt, false);
        return new ChangeSetProof(
            artifactId, evidenceId, artifact.contentHash(), execution.verifiedAt());
    }

    private SourceRun seedSourceRun(
        Connection connection,
        Scope scope,
        String source,
        SourceSpec spec,
        String inputJson,
        Instant startedAt,
        List<String> storedArtifactTypes
    ) throws Exception {
        List<ArtifactFixture> artifacts = new ArrayList<>();
        for (String type : storedArtifactTypes) {
            String payload = json(Map.of(
                "artifactType", type,
                "schemaVersion", "source-artifact-v1",
                "source", source));
            artifacts.add(new ArtifactFixture(
                UUID.randomUUID(), type, payload, sha256(payload), utf8Size(payload)));
        }
        ExecutionFixture execution = seedExecution(
            connection, scope, spec.route(), "ROUTE", spec.stepKey(), inputJson,
            artifacts, "CHECK", UUID.randomUUID(), startedAt, true);
        return new SourceRun(execution.runId());
    }

    private ExecutionFixture seedExecution(
        Connection connection,
        Scope scope,
        String route,
        String executionKind,
        String stepKey,
        String inputJson,
        List<ArtifactFixture> artifacts,
        String evidenceKind,
        UUID evidenceId,
        Instant startedAt,
        boolean sourceRun
    ) throws Exception {
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID receiptId = UUID.randomUUID();
        long fencingToken = 1L;
        Instant artifactAt = startedAt.plusSeconds(1);
        Instant verifiedAt = startedAt.plusSeconds(2);
        Instant terminalAt = startedAt.plusSeconds(3);
        String inputHash = sha256(inputJson);
        String emptyObjectHash = sha256("{}");

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_runs(
                    id, workspace_id, board_id, route_id, route_journey,
                    route_schema_version, route_definition_id, route_definition_version,
                    route_definition_hash, route_snapshot_hash, route_snapshot_json,
                    runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash,
                    runtime_profile_json, idempotency_key, plan_hash, plan_json,
                    tenant_id, project_id, session_id, created_by, started_at,
                    execution_kind)
                VALUES (?, ?, ?, ?, ?, 1, ?, 1, ?, ?, '{}', 'DETERMINISTIC',
                        'postgres-j7-fixture-v1', ?, '{}', ?, ?, '{}', ?, ?, ?,
                        'postgres-j7-fixture', ?, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, runId);
            statement.setObject(index++, scope.workspaceId());
            statement.setObject(index++, scope.boardId());
            statement.setObject(index++, UUID.randomUUID());
            statement.setString(index++, route);
            statement.setString(index++, "fixture." + route.toLowerCase().replace('_', '-'));
            statement.setString(index++, sha256("definition:" + route));
            statement.setString(index++, emptyObjectHash);
            statement.setString(index++, emptyObjectHash);
            statement.setString(index++, "fixture:" + runId);
            statement.setString(index++, emptyObjectHash);
            statement.setString(index++, scope.tenantId());
            statement.setObject(index++, scope.projectId());
            statement.setObject(index++, scope.sessionId());
            statement.setTimestamp(index++, Timestamp.from(startedAt));
            statement.setString(index, executionKind);
            statement.executeUpdate();
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile,
                    input_payload, failure_count, claim_version, trace_id,
                    created_at, updated_at)
                VALUES (?, ?, 'SUCCEEDED', 'postgres-j7-source', 'TASK_WORKER',
                        ?, 0, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, taskId);
            statement.setObject(2, scope.boardId());
            statement.setString(3, inputJson);
            statement.setLong(4, fencingToken);
            statement.setString(5, "j7-source:" + runId);
            statement.setTimestamp(6, Timestamp.from(startedAt));
            statement.setTimestamp(7, Timestamp.from(verifiedAt));
            statement.executeUpdate();
        }

        String capabilityId = sourceRun ? "qa.journey.source.verify" : "qa.context.change-set.capture";
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_run_steps(
                    id, run_id, step_key, queue_task_id, capability_id,
                    capability_version, capability_type, assigned_agent,
                    capability_profile, input_payload_json, input_hash, trace_id,
                    created_at)
                VALUES (?, ?, ?, ?, ?, '1', 'TOOL_AGENT', 'postgres-j7-source',
                        'TASK_WORKER', ?, ?, ?, ?)
                """)) {
            statement.setObject(1, stepId);
            statement.setObject(2, runId);
            statement.setString(3, stepKey);
            statement.setObject(4, taskId);
            statement.setString(5, capabilityId);
            statement.setString(6, inputJson);
            statement.setString(7, inputHash);
            statement.setString(8, "j7-source:" + runId);
            statement.setTimestamp(9, Timestamp.from(startedAt));
            statement.executeUpdate();
        }

        for (ArtifactFixture artifact : artifacts) {
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO agent_task_workspace_execution_artifacts(
                        artifact_id, workspace_id, board_id, run_id, step_id, task_id,
                        tenant_id, project_id, session_id, artifact_type, content_hash,
                        content_size, payload_json, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {
                statement.setObject(1, artifact.artifactId());
                statement.setObject(2, scope.workspaceId());
                statement.setObject(3, scope.boardId());
                statement.setObject(4, runId);
                statement.setObject(5, stepId);
                statement.setObject(6, taskId);
                statement.setString(7, scope.tenantId());
                statement.setObject(8, scope.projectId());
                statement.setObject(9, scope.sessionId());
                statement.setString(10, artifact.artifactType());
                statement.setString(11, artifact.contentHash());
                statement.setLong(12, artifact.contentSize());
                statement.setString(13, artifact.payloadJson());
                statement.setTimestamp(14, Timestamp.from(artifactAt));
                statement.executeUpdate();
            }
        }

        List<Map<String, Object>> claims = artifacts.stream()
            .<Map<String, Object>>map(artifact -> linkedMap(
                "artifactId", artifact.artifactId(),
                "artifactType", artifact.artifactType(),
                "contentHash", artifact.contentHash(),
                "size", artifact.contentSize(),
                "verificationId", "postgres-j7-fixture:" + artifact.artifactId()))
            .toList();
        String claimsJson = json(claims);
        String outputHash = artifacts.getFirst().contentHash();
        String receiptJson = json(linkedMap(
            "schemaVersion", "1.0",
            "receiptId", receiptId,
            "workspaceId", scope.workspaceId(),
            "boardId", scope.boardId(),
            "runId", runId,
            "stepId", stepId,
            "taskId", taskId,
            "tenantId", scope.tenantId(),
            "projectId", scope.projectId(),
            "sessionId", scope.sessionId(),
            "workerId", "postgres-j7-source",
            "fencingToken", fencingToken,
            "capabilityId", capabilityId,
            "capabilityVersion", "1",
            "inputHash", inputHash,
            "outputHash", outputHash,
            "outcome", "SUCCEEDED",
            "exitCode", 0,
            "artifacts", claims,
            "verifierId", "postgres-j7-source-verifier-v1",
            "verificationEvidenceHash", outputHash,
            "verifiedAt", verifiedAt.toString()));
        String receiptDigest = sha256(receiptJson);

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_receipts(
                    receipt_id, run_id, step_id, task_id, board_id, worker_id,
                    fencing_token, capability_id, capability_version, input_hash,
                    output_hash, outcome, exit_code, artifacts_json, verifier_id,
                    verification_evidence_hash, verified_at, receipt_digest,
                    receipt_json, created_at)
                VALUES (?, ?, ?, ?, ?, 'postgres-j7-source', ?, ?, '1', ?, ?,
                        'SUCCEEDED', 0, ?, 'postgres-j7-source-verifier-v1', ?,
                        ?, ?, ?, ?)
                """)) {
            statement.setObject(1, receiptId);
            statement.setObject(2, runId);
            statement.setObject(3, stepId);
            statement.setObject(4, taskId);
            statement.setObject(5, scope.boardId());
            statement.setLong(6, fencingToken);
            statement.setString(7, capabilityId);
            statement.setString(8, inputHash);
            statement.setString(9, outputHash);
            statement.setString(10, claimsJson);
            statement.setString(11, outputHash);
            statement.setTimestamp(12, Timestamp.from(verifiedAt));
            statement.setString(13, receiptDigest);
            statement.setString(14, receiptJson);
            statement.setTimestamp(15, Timestamp.from(verifiedAt));
            statement.executeUpdate();
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_evidence_receipts(
                    id, workspace_id, run_id, step_id, task_id, worker_id,
                    fencing_token, execution_receipt_id, evidence_kind, origin,
                    integrity, result_status, content_hash, source_receipt_digest,
                    observed_at, verified_at, idempotency_key, created_at)
                VALUES (?, ?, ?, ?, ?, 'postgres-j7-source', ?, ?, ?,
                        'EXECUTION_RECEIPT', 'VERIFIED', 'PASSED', ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, evidenceId);
            statement.setObject(2, scope.workspaceId());
            statement.setObject(3, runId);
            statement.setObject(4, stepId);
            statement.setObject(5, taskId);
            statement.setLong(6, fencingToken);
            statement.setObject(7, receiptId);
            statement.setString(8, evidenceKind);
            statement.setString(9, outputHash);
            statement.setString(10, receiptDigest);
            statement.setTimestamp(11, Timestamp.from(verifiedAt));
            statement.setTimestamp(12, Timestamp.from(verifiedAt));
            statement.setString(13, "j7-source-evidence:" + evidenceId);
            statement.setTimestamp(14, Timestamp.from(verifiedAt));
            statement.executeUpdate();
        }

        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_events(
                    event_id, run_id, step_id, event_type, run_status, step_status,
                    receipt_id, details_json, created_at)
                VALUES (?, ?, ?, 'SOURCE_STEP_SUCCEEDED', NULL, 'SUCCEEDED', ?, '{}', ?),
                       (?, ?, NULL, 'SOURCE_RUN_SUCCEEDED', 'SUCCEEDED', NULL, NULL, '{}', ?)
                """)) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, runId);
            statement.setObject(3, stepId);
            statement.setObject(4, receiptId);
            statement.setTimestamp(5, Timestamp.from(verifiedAt));
            statement.setObject(6, UUID.randomUUID());
            statement.setObject(7, runId);
            statement.setTimestamp(8, Timestamp.from(terminalAt));
            statement.executeUpdate();
        }
        return new ExecutionFixture(runId, verifiedAt);
    }

    private UUID capture(
        Connection connection,
        CaptureCommand command,
        Scope scope,
        Map<String, UUID> sourceRuns,
        String environment,
        String idempotencyKey
    ) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT capture_id
                FROM create_agent_j7_release_context_capture(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?::jsonb, ?, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, command.captureId());
            statement.setObject(index++, command.runId());
            statement.setObject(index++, command.candidateStepId());
            statement.setObject(index++, command.candidateTaskId());
            statement.setObject(index++, command.candidateArtifactId());
            statement.setObject(index++, command.candidateReceiptId());
            statement.setObject(index++, command.candidateEvidenceId());
            statement.setObject(index++, command.qualityStepId());
            statement.setObject(index++, command.qualityTaskId());
            statement.setObject(index++, command.qualityArtifactId());
            statement.setObject(index++, command.qualityReceiptId());
            statement.setObject(index++, command.qualityEvidenceId());
            statement.setObject(index++, command.workspaceId());
            statement.setString(index++, scope.tenantId());
            statement.setObject(index++, scope.projectId());
            statement.setObject(index++, scope.sessionId());
            statement.setString(index++, RELEASE_ID);
            statement.setString(index++, RELEASE_VERSION);
            statement.setString(index++, CANDIDATE_ID);
            statement.setString(index++, environment);
            statement.setString(index++, json(sourceRuns));
            statement.setString(index++, REQUESTED_BY);
            statement.setString(index, idempotencyKey);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                UUID captureId = result.getObject(1, UUID.class);
                assertThat(result.next()).isFalse();
                return captureId;
            }
        }
    }

    private String j2Input(ChangeSetProof proof) throws Exception {
        Map<String, Object> reference = linkedMap(
            "schemaVersion", 1,
            "kind", "CHANGE_SET",
            "artifactRef", proof.artifactId().toString(),
            "artifactId", proof.artifactId().toString(),
            "artifactType", "qa.context.change-set",
            "contentHash", proof.contentHash(),
            "evidenceId", proof.evidenceId().toString(),
            "evidenceSource", "workspace-evidence-receipt",
            "verifiedAt", proof.verifiedAt().toString());
        return json(Map.of(
            "workspaceJourneyAuthority", Map.of("contextReferences", List.of(reference))));
    }

    private void seedWorkspace(Connection connection, Scope scope) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name)
                VALUES (?, ?, ?, ?, ?, 'J7 release context PostgreSQL test')
                """)) {
            statement.setObject(1, scope.boardId());
            statement.setString(2, scope.tenantId());
            statement.setObject(3, scope.projectId());
            statement.setString(4, scope.workspaceId().toString());
            statement.setObject(5, scope.sessionId());
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_title, status, repo_root, worktree_path,
                    base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json, created_by)
                VALUES (?, ?, 'J7 release context', 'READY', '/repo', '/worktree',
                        'main', 'local-operator/j7-release-context', 'DETERMINISTIC',
                        'postgres-j7-fixture-v1', 'FROZEN', '{}', 'qa-lead')
                """)) {
            statement.setObject(1, scope.workspaceId());
            statement.setObject(2, scope.boardId());
            statement.executeUpdate();
        }
    }

    private void seedProject(Connection connection, UUID projectId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO test_case_projects(id, name, created_by)
                VALUES (?, 'J7 PostgreSQL fixture project', 'j7-test')
                ON CONFLICT (id) DO NOTHING
                """)) {
            statement.setObject(1, projectId);
            statement.executeUpdate();
        }
    }

    private void migrate() {
        PushQualityMigrationTestSupport.migrateAllPending(flyway(null));
    }

    private void migrateTo(int version) {
        PushQualityMigrationTestSupport.migrateAllPending(flyway(version));
    }

    private void resetAndMigrateTo(int version) {
        migrateTo(330);
        seedPreV331Session();
        migrateTo(version);
    }

    private Flyway flyway(Integer target) {
        var configuration = Flyway.configure()
            .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
            .locations("classpath:db/migration");
        if (target != null) {
            configuration.target(Integer.toString(target));
        }
        return configuration.load();
    }

    private void seedPreV331Session() {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement("""
                 INSERT INTO chat_sessions(session_id, user_name, chat_name, created_at, updated_at)
                 VALUES (?, 'migration-gate-user', 'pre-v331-session', now(), now())
                 """)) {
            statement.setObject(1, PRE_V331_SESSION_ID);
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not seed the required pre-V331 migration state", exception);
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private long count(Connection connection, String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            setParameters(statement, parameters);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private String scalar(Connection connection, String sql, Object... parameters)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            setParameters(statement, parameters);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private void setParameters(PreparedStatement statement, Object... parameters)
        throws SQLException {
        for (int index = 0; index < parameters.length; index++) {
            statement.setObject(index + 1, parameters[index]);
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

    private String json(Object value) throws Exception {
        return mapper.writeValueAsString(value);
    }

    private LinkedHashMap<String, Object> linkedMap(Object... entries) {
        LinkedHashMap<String, Object> value = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            value.put((String) entries[index], entries[index + 1]);
        }
        return value;
    }

    private String sha256(String value) throws Exception {
        return java.util.HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private long utf8Size(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }

    private List<String> orderedSources() {
        return List.of(
            "J1_REQUIREMENTS", "J2_REGRESSION", "J3_DEFECT_RETEST",
            "J5_SECURITY", "J6_TEST_DATA");
    }

    private List<String> historicalSources() {
        return List.of(
            "J1_REQUIREMENTS", "J2_REGRESSION", "J3_DEFECT_RETEST",
            "J4_EXPLORATORY_UI", "J5_SECURITY", "J6_TEST_DATA");
    }

    private record Scope(
        UUID workspaceId,
        UUID boardId,
        String tenantId,
        UUID projectId,
        UUID sessionId
    ) {
    }

    private record SourceSpec(String route, String stepKey, List<String> artifactTypes) {
    }

    private record ArtifactFixture(
        UUID artifactId,
        String artifactType,
        String payloadJson,
        String contentHash,
        long contentSize
    ) {
    }

    private record ExecutionFixture(UUID runId, Instant verifiedAt) {
    }

    private record SourceRun(UUID runId) {
    }

    private record ChangeSetProof(
        UUID artifactId,
        UUID evidenceId,
        String contentHash,
        Instant verifiedAt
    ) {
    }

    private record CaptureCommand(
        UUID captureId,
        UUID runId,
        UUID candidateStepId,
        UUID candidateTaskId,
        UUID candidateArtifactId,
        UUID candidateReceiptId,
        UUID candidateEvidenceId,
        UUID qualityStepId,
        UUID qualityTaskId,
        UUID qualityArtifactId,
        UUID qualityReceiptId,
        UUID qualityEvidenceId,
        UUID workspaceId
    ) {
        private static CaptureCommand fresh(UUID workspaceId) {
            return new CaptureCommand(
                UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), workspaceId);
        }
    }

    @FunctionalInterface
    private interface SqlCall {
        void run() throws Exception;
    }
}
