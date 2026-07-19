package com.svedentsov.qa.orchestration.runtime.workspace.readiness;

import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class WorkspaceMergeReadinessPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void decisionIsReproducibleFailClosedTamperProofAndNeverEnablesAutomaticMerge() throws Exception {
        UUID boardId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        Instant base = Instant.parse("2026-07-11T10:00:00Z");

        RunSeed primary;
        try (Connection connection = connection()) {
            applyMigrations(connection);
            seedBoardAndWorkspace(connection, boardId, workspaceId);
            primary = seedSuccessfulRun(
                connection,
                boardId,
                workspaceId,
                "J2_IMPACT_REGRESSION",
                "workspace.j2.impact-regression",
                List.of("j2.resolved-diff", "j2.ci-run-receipt"),
                base,
                base.plusSeconds(30)
            );
            recordVerifiedCheck(connection, primary);
            insertScmSnapshot(
                connection, workspaceId, base.plusSeconds(40), "1".repeat(40), "2".repeat(64),
                "TRUE", "FALSE", "FALSE", true
            );
        }

        UUID firstDecisionId = UUID.randomUUID();
        DecisionRow first;
        try (Connection connection = connection()) {
            first = assess(connection, firstDecisionId, workspaceId, primary.runId(), "readiness-primary");
            assertThat(first.status()).isEqualTo("READY");
            assertThat(first.readyForManualMerge()).isTrue();
            assertThat(first.automaticMergeEnabled()).isFalse();
            assertThat(first.automaticMergePolicy()).isEqualTo("DISABLED_UNTIL_GA");
            assertThat(first.reasons()).isEmpty();
            assertThat(first.snapshotJson()).contains("\"automaticMergeEnabled\": false");
            assertRepositoryMapping(firstDecisionId);

            DecisionRow repeated = assess(
                connection, UUID.randomUUID(), workspaceId, primary.runId(), "readiness-primary-repeat");
            assertThat(repeated.decisionId()).isEqualTo(firstDecisionId);
            assertThat(repeated.inputFingerprint()).isEqualTo(first.inputFingerprint());
            assertThat(repeated.decisionHash()).isEqualTo(first.decisionHash());
            assertThat(count(connection,
                "agent_task_workspace_merge_readiness_decisions",
                "run_id = '" + primary.runId() + "'"))
                .isEqualTo(1);

            assertSqlState(() -> execute(connection,
                "UPDATE agent_task_workspace_merge_readiness_decisions SET status = 'BLOCKED' "
                    + "WHERE decision_id = '" + firstDecisionId + "'"), "23514");
        }

        RunSeed uiRun;
        try (Connection connection = connection()) {
            uiRun = seedSuccessfulRun(
                connection,
                boardId,
                workspaceId,
                "J4_EXPLORATORY_UI",
                "workspace.j4.exploratory-ui",
                List.of("j4.browser-action-trace"),
                base.plusSeconds(50),
                base.plusSeconds(80)
            );
            recordVerifiedCheck(connection, uiRun);
            insertScmSnapshot(
                connection, workspaceId, base.plusSeconds(90), "3".repeat(40), "4".repeat(64),
                "TRUE", "FALSE", "FALSE", true
            );

            DecisionRow uiDecision = assess(
                connection, UUID.randomUUID(), workspaceId, uiRun.runId(), "readiness-ui");
            assertThat(uiDecision.status()).isEqualTo("UNKNOWN");
            assertThat(uiDecision.readyForManualMerge()).isFalse();
            assertThat(uiDecision.automaticMergeEnabled()).isFalse();
            assertThat(uiDecision.reasons()).contains("UI_EVIDENCE_MISSING");

            DecisionRow changedInputs = assess(
                connection, UUID.randomUUID(), workspaceId, primary.runId(), "readiness-primary");
            assertThat(changedInputs.status()).isEqualTo("READY");
            assertThat(changedInputs.decisionId()).isNotEqualTo(firstDecisionId);
            assertThat(changedInputs.inputFingerprint()).isNotEqualTo(first.inputFingerprint());
            assertThat(count(connection,
                "agent_task_workspace_merge_readiness_decisions",
                "run_id = '" + primary.runId() + "'"))
                .isEqualTo(2);

            seedOpenDefectAndRetest(connection, workspaceId, primary.runId(), uiRun.runId());
            DecisionRow blocked = assess(
                connection, UUID.randomUUID(), workspaceId, primary.runId(), "readiness-primary");
            assertThat(blocked.status()).isEqualTo("BLOCKED");
            assertThat(blocked.readyForManualMerge()).isFalse();
            assertThat(blocked.reasons()).contains("DEFECT_OPEN", "RETEST_INCOMPLETE");

            recordManualUnknownCheck(connection, workspaceId);
            DecisionRow checkUnknown = assess(
                connection, UUID.randomUUID(), workspaceId, primary.runId(), "readiness-primary");
            assertThat(checkUnknown.status()).isEqualTo("UNKNOWN");
            assertThat(checkUnknown.reasons()).contains("CHECK_UNKNOWN", "DEFECT_OPEN", "RETEST_INCOMPLETE");

            UUID badSnapshotId = insertScmSnapshot(
                connection, workspaceId, base.plusSeconds(100), "5".repeat(40), "6".repeat(64),
                "UNKNOWN", "FALSE", "FALSE", false
            );
            DecisionRow unknown = assess(
                connection, UUID.randomUUID(), workspaceId, primary.runId(), "readiness-primary");
            assertThat(unknown.status()).isEqualTo("UNKNOWN");
            assertThat(unknown.readyForManualMerge()).isFalse();
            assertThat(unknown.automaticMergeEnabled()).isFalse();
            assertThat(unknown.reasons())
                .contains("CHECK_UNKNOWN", "SCM_FACT_UNKNOWN", "SCM_SNAPSHOT_HASH_INVALID");

            assertSqlState(() -> execute(connection,
                "UPDATE agent_task_workspace_scm_snapshots SET upstream_reason = 'TAMPERED' "
                    + "WHERE snapshot_id = '" + badSnapshotId + "'"), "23514");
            assertThat(count(connection,
                "agent_task_workspace_merge_readiness_decisions",
                "automatic_merge_enabled = TRUE"))
                .isZero();
        }
    }

    private void applyMigrations(Connection connection) throws IOException, SQLException {
        execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
        apply(connection, "V300__Create_agent_runtime_task_board.sql");
        apply(connection, "V315__Create_agent_task_workspaces.sql");
        apply(connection, "V316__Add_agent_task_workspace_routes.sql");
        apply(connection, "V341__Fence_agent_runtime_task_leases.sql");
        apply(connection, "V357__Create_workspace_scm_snapshots.sql");
        apply(connection, "V359__Create_durable_workspace_execution.sql");
        execute(connection, "ALTER TABLE agent_task_workspace_checks "
            + "ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(80) NOT NULL DEFAULT 'VERIFIED_CURRENT_PATH', "
            + "ADD COLUMN IF NOT EXISTS excluded_from_execution_metrics BOOLEAN NOT NULL DEFAULT FALSE");
        apply(connection, "V362__Create_workspace_verification_state_machines.sql");
        apply(connection, "V365__Create_workspace_merge_readiness_decisions.sql");
    }

    private void seedBoardAndWorkspace(Connection connection, UUID boardId, UUID workspaceId) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(id, tenant_id, project_id, workspace_id, session_id, name)
                VALUES (?, 'tenant-a', ?, ?, ?, 'readiness board')
                """)) {
            board.setObject(1, boardId); board.setObject(2, UUID.randomUUID());
            board.setString(3, workspaceId.toString()); board.setObject(4, UUID.randomUUID()); board.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_title, status, repo_root, worktree_path, base_ref, branch_name,
                    runtime_mode_id, runtime_mode_fingerprint, runtime_profile_status, runtime_profile_json
                ) VALUES (?, ?, 'readiness', 'READY', '/repo', '/repo/wt', 'HEAD', 'agent/readiness',
                          'AGENT_DEFAULT', 'profile-v1', 'FROZEN', '{}')
                """)) {
            workspace.setObject(1, workspaceId); workspace.setObject(2, boardId); workspace.executeUpdate();
        }
    }

    private RunSeed seedSuccessfulRun(
        Connection connection,
        UUID boardId,
        UUID workspaceId,
        String journey,
        String definitionId,
        List<String> requiredEvidence,
        Instant startedAt,
        Instant terminalAt
    ) throws SQLException {
        UUID runId = UUID.randomUUID();
        UUID routeId = UUID.randomUUID();
        String requiredJson = requiredEvidence.stream()
            .map(value -> "\"" + value + "\"")
            .collect(java.util.stream.Collectors.joining(","));
        String routeJson = """
            {"routeId":"%s","workspaceId":"%s","status":"FROZEN",
             "definition":{"integrity":"VERIFIED","journey":"%s","schemaVersion":1,
               "definitionId":"%s","definitionVersion":1,"definitionHash":"%s"},
              "steps":[],"environment":{"profileCompatible":true},
              "completionGate":{"profileCompatible":true,"requiredEvidenceIds":[%s],
                "allStepsRequired":true,"requiresChecks":true,"executionReceiptRequired":true,"failClosed":true,
                "requiresCodexBrowserUiProof":%s}}
            """.formatted(
                routeId, workspaceId, journey, definitionId, "d".repeat(64), requiredJson,
                journey.equals("J4_EXPLORATORY_UI")).trim();
        String profileJson = "{\"runtimeModeId\":\"AGENT_DEFAULT\",\"fingerprint\":\"profile-v1\"}";
        String planJson = "{\"schemaVersion\":\"1.0\",\"runId\":\"" + runId + "\"}";

        try (PreparedStatement run = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_runs(
                    id, workspace_id, board_id, route_id,
                    route_journey, route_schema_version, route_definition_id, route_definition_version,
                    route_definition_hash, route_snapshot_hash, route_snapshot_json,
                    runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
                    idempotency_key, plan_hash, plan_json,
                    tenant_id, project_id, session_id, created_by, started_at
                ) VALUES (?, ?, ?, ?, ?, 1, ?, 1, ?, ?, ?,
                          'AGENT_DEFAULT', 'profile-v1', ?, ?, ?, ?, ?,
                          'tenant-a', ?, ?, 'qa-user', ?)
                """)) {
            int index = 1;
            run.setObject(index++, runId); run.setObject(index++, workspaceId); run.setObject(index++, boardId);
            run.setObject(index++, routeId); run.setString(index++, journey); run.setString(index++, definitionId);
            run.setString(index++, "d".repeat(64)); run.setString(index++, sha256(routeJson));
            run.setString(index++, routeJson); run.setString(index++, sha256(profileJson));
            run.setString(index++, profileJson); run.setString(index++, "run-" + runId);
            run.setString(index++, sha256(planJson)); run.setString(index++, planJson);
            run.setObject(index++, UUID.randomUUID()); run.setObject(index++, UUID.randomUUID());
            run.setObject(index, OffsetDateTime.ofInstant(startedAt, ZoneOffset.UTC)); run.executeUpdate();
        }

        UUID firstReceiptId = null;
        for (int artifactIndex = 0; artifactIndex < requiredEvidence.size(); artifactIndex++) {
            String artifactType = requiredEvidence.get(artifactIndex);
            UUID taskId = UUID.randomUUID();
            UUID stepId = UUID.randomUUID();
            UUID receiptId = UUID.randomUUID();
            if (firstReceiptId == null) {
                firstReceiptId = receiptId;
            }
            String inputHash = sha256("input:" + runId + ":" + artifactIndex);
            String outputHash = sha256("output:" + runId + ":" + artifactIndex);
            String artifactJson = "[{\"artifactId\":\"" + UUID.randomUUID()
                + "\",\"artifactType\":\"" + artifactType + "\",\"contentHash\":\""
                + sha256("artifact:" + runId + ":" + artifactIndex)
                + "\",\"size\":10,\"verificationId\":\"verified-" + artifactIndex + "\"}]";
            String receiptJson = "{\"artifacts\":" + artifactJson + "}";
            seedTask(connection, boardId, taskId);
            try (PreparedStatement step = connection.prepareStatement("""
                    INSERT INTO agent_task_workspace_run_steps(
                        id, run_id, step_key, queue_task_id, capability_id, capability_version,
                        capability_type, assigned_agent, capability_profile, input_payload_json, input_hash
                    ) VALUES (?, ?, ?, ?, 'qa.readiness', '1', 'RUNTIME_ACTION',
                              'readiness-agent', 'TASK_WORKER', '{}', ?)
                    """)) {
                step.setObject(1, stepId); step.setObject(2, runId);
                step.setString(3, "required-step-" + artifactIndex); step.setObject(4, taskId);
                step.setString(5, inputHash); step.executeUpdate();
            }
            try (PreparedStatement receipt = connection.prepareStatement("""
                    INSERT INTO agent_task_workspace_step_receipts(
                        receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
                        capability_id, capability_version, input_hash, output_hash, outcome, exit_code,
                        artifacts_json, verifier_id, verification_evidence_hash, verified_at,
                        receipt_digest, receipt_json
                    ) VALUES (?, ?, ?, ?, ?, 'worker-405', 1, 'qa.readiness', '1', ?, ?, 'SUCCEEDED', 0,
                              ?, 'verifier-405', ?, ?, ?, ?)
                    """)) {
                int index = 1;
                receipt.setObject(index++, receiptId); receipt.setObject(index++, runId);
                receipt.setObject(index++, stepId); receipt.setObject(index++, taskId);
                receipt.setObject(index++, boardId); receipt.setString(index++, inputHash);
                receipt.setString(index++, outputHash); receipt.setString(index++, artifactJson);
                receipt.setString(index++, sha256("verification:" + receiptId));
                receipt.setObject(index++, OffsetDateTime.ofInstant(startedAt.plusSeconds(10), ZoneOffset.UTC));
                receipt.setString(index++, sha256(receiptJson)); receipt.setString(index, receiptJson);
                receipt.executeUpdate();
            }
            try (PreparedStatement event = connection.prepareStatement("""
                    INSERT INTO agent_task_workspace_step_events(
                        event_id, run_id, step_id, event_type, step_status, receipt_id, details_json, created_at)
                    VALUES (?, ?, ?, 'STEP_SUCCEEDED', 'SUCCEEDED', ?, '{}', ?)
                    """)) {
                event.setObject(1, UUID.randomUUID()); event.setObject(2, runId); event.setObject(3, stepId);
                event.setObject(4, receiptId);
                event.setObject(5, OffsetDateTime.ofInstant(startedAt.plusSeconds(20 + artifactIndex), ZoneOffset.UTC));
                event.executeUpdate();
            }
        }
        try (PreparedStatement event = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_events(
                    event_id, run_id, event_type, run_status, details_json, created_at)
                VALUES (?, ?, 'RUN_SUCCEEDED', 'SUCCEEDED', '{}', ?)
                """)) {
            event.setObject(1, UUID.randomUUID()); event.setObject(2, runId);
            event.setObject(3, OffsetDateTime.ofInstant(terminalAt, ZoneOffset.UTC)); event.executeUpdate();
        }
        return new RunSeed(runId, firstReceiptId);
    }

    private void seedTask(Connection connection, UUID boardId, UUID taskId) throws SQLException {
        try (PreparedStatement task = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile, input_payload, claim_version
                ) VALUES (?, ?, 'SUCCEEDED', 'readiness-agent', 'TASK_WORKER', '{}', 1)
                """)) {
            task.setObject(1, taskId); task.setObject(2, boardId); task.executeUpdate();
        }
    }

    private void recordVerifiedCheck(Connection connection, RunSeed run) throws SQLException {
        UUID evidenceId = UUID.randomUUID();
        try (PreparedStatement evidence = connection.prepareStatement(
            "SELECT id FROM accept_workspace_execution_evidence(?, ?, 'CHECK', ?)")) {
            evidence.setObject(1, evidenceId); evidence.setObject(2, run.firstReceiptId());
            evidence.setString(3, "readiness-check-evidence-" + run.runId());
            assertThat(evidence.executeQuery().next()).isTrue();
        }
        try (PreparedStatement check = connection.prepareStatement("""
                SELECT status FROM record_workspace_verified_check(
                    ?, ?, 'MERGE_READINESS', 'Проверка готовности выполнена', ?)
                """)) {
            check.setObject(1, UUID.randomUUID()); check.setObject(2, evidenceId);
            check.setString(3, "readiness-check-" + run.runId());
            try (ResultSet result = check.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isEqualTo("PASSED");
            }
        }
    }

    private void seedOpenDefectAndRetest(
        Connection connection,
        UUID workspaceId,
        UUID sourceRunId,
        UUID executionRunId
    ) throws SQLException {
        UUID defectId = UUID.randomUUID();
        try (PreparedStatement defect = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_defects(
                    id, workspace_id, severity, status, evidence_origin, evidence_integrity, version)
                VALUES (?, ?, 'HIGH', 'OPEN', 'LEGACY_UNVERIFIED', 'LEGACY_UNVERIFIED', 0)
                """)) {
            defect.setObject(1, defectId); defect.setObject(2, workspaceId); defect.executeUpdate();
        }
        try (PreparedStatement retest = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_retest_runs(
                    id, workspace_id, defect_id, source_run_id, execution_run_id,
                    fix_reference, status, version)
                VALUES (?, ?, ?, ?, ?, 'commit:pending-fix', 'READY', 0)
                """)) {
            retest.setObject(1, UUID.randomUUID()); retest.setObject(2, workspaceId);
            retest.setObject(3, defectId); retest.setObject(4, sourceRunId);
            retest.setObject(5, executionRunId); retest.executeUpdate();
        }
    }

    private void recordManualUnknownCheck(Connection connection, UUID workspaceId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT status FROM record_workspace_manual_check(
                    ?, ?, 'MANUAL_REVIEW', 'Требуется дополнительная проверка', 'qa-user', ?)
                """)) {
            statement.setObject(1, UUID.randomUUID()); statement.setObject(2, workspaceId);
            statement.setString(3, "manual-unknown-" + UUID.randomUUID());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isEqualTo("UNKNOWN");
            }
        }
    }

    private UUID insertScmSnapshot(
        Connection connection,
        UUID workspaceId,
        Instant observedAt,
        String headCommit,
        String diffHash,
        String upstreamStatus,
        String uncommittedStatus,
        String unpushedStatus,
        boolean validHash
    ) throws SQLException {
        UUID snapshotId = UUID.randomUUID();
        String baseCommit = "0".repeat(40);
        String upstreamRef = "origin/main";
        String gitVersion = "git version 2.50.0";
        String upstreamReason = upstreamStatus.equals("UNKNOWN") ? "REMOTE_NOT_OBSERVED" : "UPSTREAM_OBSERVED";
        String snapshotHash = validHash
            ? scmHash(
                workspaceId.toString(), "/repo", "/repo/wt", baseCommit, headCommit, upstreamRef,
                upstreamStatus, upstreamReason, "", uncommittedStatus, "WORKTREE_OBSERVED", "",
                unpushedStatus, "PUSH_STATE_OBSERVED", "", diffHash, gitVersion, observedAt.toString())
            : "f".repeat(64);
        String snapshotJson = """
            {"workspaceId":"%s","repoRoot":"/repo","worktreePath":"/repo/wt",
             "baseCommit":"%s","headCommit":"%s","upstreamRef":"%s",
             "upstreamConfigured":{"status":"%s","reasonCode":"%s","detail":"","observedAt":"%s"},
             "uncommittedChanges":{"status":"%s","reasonCode":"WORKTREE_OBSERVED","detail":"","observedAt":"%s"},
             "unpushedCommits":{"status":"%s","reasonCode":"PUSH_STATE_OBSERVED","detail":"","observedAt":"%s"},
             "diffHash":"%s","gitVersion":"%s","observedAt":"%s","snapshotHash":"%s"}
            """.formatted(
                workspaceId, baseCommit, headCommit, upstreamRef, upstreamStatus, upstreamReason, observedAt,
                uncommittedStatus, observedAt, unpushedStatus, observedAt,
                diffHash, gitVersion, observedAt, snapshotHash).trim();
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_scm_snapshots(
                    snapshot_id, workspace_id, snapshot_hash, repo_root, worktree_path,
                    base_commit, head_commit, upstream_ref, upstream_status, upstream_reason,
                    uncommitted_status, uncommitted_reason, unpushed_status, unpushed_reason,
                    diff_hash, git_version, snapshot_json, observed_at)
                VALUES (?, ?, ?, '/repo', '/repo/wt', ?, ?, ?, ?, ?, ?, 'WORKTREE_OBSERVED',
                        ?, 'PUSH_STATE_OBSERVED', ?, ?, ?::JSONB, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, snapshotId); statement.setObject(index++, workspaceId);
            statement.setString(index++, snapshotHash); statement.setString(index++, baseCommit);
            statement.setString(index++, headCommit); statement.setString(index++, upstreamRef);
            statement.setString(index++, upstreamStatus); statement.setString(index++, upstreamReason);
            statement.setString(index++, uncommittedStatus); statement.setString(index++, unpushedStatus);
            statement.setString(index++, diffHash); statement.setString(index++, gitVersion);
            statement.setString(index++, snapshotJson);
            statement.setObject(index, OffsetDateTime.ofInstant(observedAt, ZoneOffset.UTC));
            statement.executeUpdate();
        }
        return snapshotId;
    }

    private DecisionRow assess(
        Connection connection,
        UUID decisionId,
        UUID workspaceId,
        UUID runId,
        String key
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT decision_id, status, ready_for_manual_merge, automatic_merge_enabled,
                       automatic_merge_policy, reason_codes_csv, input_fingerprint,
                       decision_hash, snapshot_json::TEXT
                FROM assess_workspace_merge_readiness(?, ?, ?, ?, 'qa-user')
                """)) {
            statement.setObject(1, decisionId); statement.setObject(2, workspaceId);
            statement.setObject(3, runId); statement.setString(4, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new DecisionRow(
                    result.getObject(1, UUID.class), result.getString(2), result.getBoolean(3),
                    result.getBoolean(4), result.getString(5), result.getString(6),
                    result.getString(7), result.getString(8), result.getString(9)
                );
            }
        }
    }

    private void assertRepositoryMapping(UUID decisionId) {
        String url = "r2dbc:postgresql://" + postgres.getUsername() + ":" + postgres.getPassword()
            + "@" + postgres.getHost() + ":" + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
            + "/" + postgres.getDatabaseName();
        PostgresWorkspaceMergeReadinessRepository repository = new PostgresWorkspaceMergeReadinessRepository(
            DatabaseClient.create(ConnectionFactories.get(url)));

        MergeReadinessDecision mapped = repository.findById(decisionId).block(Duration.ofSeconds(10));

        assertThat(mapped).isNotNull();
        assertThat(mapped.status()).isEqualTo(MergeReadinessStatus.READY);
        assertThat(mapped.automaticMergeEnabled()).isFalse();
        assertThat(mapped.executionVersion().routeDefinitionId()).isEqualTo("workspace.j2.impact-regression");
        assertThat(mapped.scmVersion()).isPresent();
    }

    private String scmHash(Object... values) {
        StringBuilder canonical = new StringBuilder();
        for (Object value : values) {
            String part = value == null ? "" : String.valueOf(value);
            canonical.append(part.length()).append(':').append(part).append(';');
        }
        return sha256(canonical.toString());
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private long count(Connection connection, String table, String where) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table + " WHERE " + where)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private void assertSqlState(SqlAction action, String expectedState) {
        assertThatThrownBy(action::run)
            .isInstanceOf(SQLException.class)
            .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo(expectedState));
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void apply(Connection connection, String migration) throws IOException, SQLException {
        String path = "/db/migration/" + migration;
        try (var stream = getClass().getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private record RunSeed(UUID runId, UUID firstReceiptId) {
    }

    private record DecisionRow(
        UUID decisionId,
        String status,
        boolean readyForManualMerge,
        boolean automaticMergeEnabled,
        String automaticMergePolicy,
        String reasons,
        String inputFingerprint,
        String decisionHash,
        String snapshotJson
    ) {
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws SQLException;
    }
}
