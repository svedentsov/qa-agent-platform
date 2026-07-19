package com.svedentsov.qa.orchestration.runtime.workspace.verification;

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
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class WorkspaceVerificationPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void manualEvidenceConcurrencyCasAndNewerRetestAreEnforcedByDatabase() throws Exception {
        UUID boardId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        UUID legacyCheckId = UUID.randomUUID();
        UUID legacyDefectId = UUID.randomUUID();
        UUID sourceRunId = UUID.randomUUID();
        UUID sourceReceiptId = UUID.randomUUID();
        Instant sourceStartedAt = Instant.now().minusSeconds(120);
        Instant sourceVerifiedAt = Instant.now().minusSeconds(60);

        try (Connection connection = connection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V316__Add_agent_task_workspace_routes.sql");
            apply(connection, "V341__Fence_agent_runtime_task_leases.sql");
            apply(connection, "V359__Create_durable_workspace_execution.sql");
            execute(connection, "ALTER TABLE agent_task_workspace_checks "
                + "ADD COLUMN IF NOT EXISTS integrity_status VARCHAR(80) NOT NULL DEFAULT 'VERIFIED_CURRENT_PATH', "
                + "ADD COLUMN IF NOT EXISTS excluded_from_execution_metrics BOOLEAN NOT NULL DEFAULT FALSE");
            seedBoardAndWorkspace(connection, boardId, workspaceId);
            seedLegacyVerificationRows(connection, workspaceId, legacyCheckId, legacyDefectId);
            apply(connection, "V362__Create_workspace_verification_state_machines.sql");
            assertLegacyVerificationBackfill(connection, legacyCheckId, legacyDefectId);
            seedExecution(connection, boardId, workspaceId, sourceRunId, sourceReceiptId,
                sourceStartedAt, sourceVerifiedAt, 'a');
        }

        UUID manualCheckId = UUID.randomUUID();
        int contenders = 16;
        ExecutorService executor = Executors.newFixedThreadPool(contenders);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int index = 0; index < contenders; index++) {
                results.add(executor.submit(() -> {
                    start.await();
                    try (Connection connection = connection()) {
                        return manualCheck(connection, manualCheckId, workspaceId, "manual-check-1");
                    }
                }));
            }
            start.countDown();
            for (Future<String> result : results) {
                assertThat(result.get()).isEqualTo("UNKNOWN:MANUAL_NOTE:MANUAL_UNVERIFIED");
            }
        } finally {
            executor.shutdownNow();
        }

        try (Connection connection = connection()) {
            assertThat(count(connection, "agent_task_workspace_checks", "id = '" + manualCheckId + "'"))
                .isEqualTo(1);
            assertThat(count(connection, "agent_task_workspace_verification_events",
                "entity_type = 'CHECK' AND entity_id = '" + manualCheckId + "'"))
                .isEqualTo(1);
            assertSqlState(() -> manualCheck(
                connection, UUID.randomUUID(), workspaceId, "manual-check-1"), "23505");
        }

        ExecutorService casExecutor = Executors.newFixedThreadPool(12);
        CountDownLatch casStart = new CountDownLatch(1);
        try {
            List<Future<String>> transitions = new ArrayList<>();
            for (int index = 0; index < 12; index++) {
                String key = "manual-ready-" + index;
                transitions.add(casExecutor.submit(() -> {
                    casStart.await();
                    try (Connection connection = connection()) {
                        try {
                            return transitionCheck(connection, manualCheckId, 0, "READY", null, key);
                        } catch (SQLException error) {
                            return error.getSQLState();
                        }
                    }
                }));
            }
            casStart.countDown();
            List<String> values = new ArrayList<>();
            for (Future<String> transition : transitions) {
                values.add(transition.get());
            }
            assertThat(values.stream().filter("READY:1"::equals).count()).isEqualTo(1);
            assertThat(values.stream().filter("40001"::equals).count()).isEqualTo(11);
        } finally {
            casExecutor.shutdownNow();
        }

        try (Connection connection = connection()) {
            assertSqlState(() -> transitionCheck(
                connection, manualCheckId, 1, "PASSED", null, "manual-pass-forbidden"), "55000");

            UUID checkEvidenceId = UUID.randomUUID();
            acceptEvidence(connection, checkEvidenceId, sourceReceiptId, "CHECK", "source-check-evidence");
            assertSqlState(() -> transitionCheck(
                connection, manualCheckId, 1, "PASSED", checkEvidenceId, "manual-pass-with-evidence-forbidden"),
                "55000");
            UUID verifiedCheckId = UUID.randomUUID();
            assertThat(verifiedCheck(connection, verifiedCheckId, checkEvidenceId)).isEqualTo("PASSED:VERIFIED");
            assertSqlState(() -> execute(connection,
                "UPDATE agent_task_workspace_evidence_receipts SET content_hash = '" + "f".repeat(64)
                    + "' WHERE id = '" + checkEvidenceId + "'"), "23514");

            UUID findingEvidenceId = UUID.randomUUID();
            acceptEvidence(connection, findingEvidenceId, sourceReceiptId, "FINDING", "source-finding-evidence");
            UUID manualFindingId = UUID.randomUUID();
            assertThat(manualFinding(connection, manualFindingId, workspaceId)).isEqualTo("UNKNOWN:MANUAL_OBSERVATION");
            assertSqlState(() -> transitionFinding(
                connection, manualFindingId, 0, "READY", findingEvidenceId,
                "manual-finding-with-evidence-forbidden"), "55000");
            UUID findingId = UUID.randomUUID();
            assertThat(verifiedFinding(connection, findingId, findingEvidenceId)).isEqualTo("READY:0");
            assertThat(transitionFinding(connection, findingId, findingEvidenceId)).isEqualTo("PASSED:1");

            UUID defectId = UUID.randomUUID();
            assertThat(openDefect(connection, defectId, findingId)).isEqualTo("OPEN:0");
            assertThat(linkFix(connection, defectId)).isEqualTo("FIXED:1");

            UUID retestRunId = UUID.randomUUID();
            UUID retestExecutionRunId = UUID.randomUUID();
            UUID retestExecutionReceiptId = UUID.randomUUID();
            Instant retestStartedAt = Instant.now().plusSeconds(10);
            Instant retestVerifiedAt = Instant.now().plusSeconds(20);
            seedExecution(connection, boardId, workspaceId, retestExecutionRunId, retestExecutionReceiptId,
                retestStartedAt, retestVerifiedAt, 'b');
            assertThat(startRetest(connection, retestRunId, defectId, retestExecutionRunId)).isEqualTo("READY:0");
            assertThat(transitionRetest(connection, retestRunId)).isEqualTo("RUNNING:1");

            UUID retestEvidenceId = UUID.randomUUID();
            acceptEvidence(connection, retestEvidenceId, retestExecutionReceiptId,
                "RETEST_RUN", "retest-evidence");
            assertThat(completeRetest(connection, retestRunId, retestEvidenceId)).isEqualTo("PASSED:2");
            assertThat(closeDefect(connection, defectId, retestRunId)).isEqualTo("CLOSED:5");

            assertThat(count(connection, "agent_task_workspace_verification_events",
                "entity_type = 'DEFECT' AND entity_id = '" + defectId + "'"))
                .isGreaterThanOrEqualTo(5);
        }
    }

    private String manualCheck(Connection connection, UUID checkId, UUID workspaceId, String key) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT status, evidence_origin, evidence_integrity
                FROM record_workspace_manual_check(?, ?, 'MANUAL', 'Наблюдение оператора', 'qa-user', ?)
                """)) {
            statement.setObject(1, checkId); statement.setObject(2, workspaceId); statement.setString(3, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1) + ":" + result.getString(2) + ":" + result.getString(3);
            }
        }
    }

    private String transitionCheck(
        Connection connection, UUID checkId, long version, String target, UUID evidenceId, String key
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT status, version FROM transition_workspace_check(?, ?, ?, ?, 'test transition', ?)
                """)) {
            statement.setObject(1, checkId); statement.setLong(2, version); statement.setString(3, target);
            if (evidenceId == null) statement.setNull(4, Types.OTHER); else statement.setObject(4, evidenceId);
            statement.setString(5, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1) + ":" + result.getLong(2);
            }
        }
    }

    private void acceptEvidence(
        Connection connection, UUID evidenceId, UUID executionReceiptId, String kind, String key
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT id FROM accept_workspace_execution_evidence(?, ?, ?, ?)")) {
            statement.setObject(1, evidenceId); statement.setObject(2, executionReceiptId);
            statement.setString(3, kind); statement.setString(4, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getObject(1, UUID.class)).isEqualTo(evidenceId);
            }
        }
    }

    private String verifiedCheck(Connection connection, UUID checkId, UUID evidenceId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT status, evidence_integrity
                FROM record_workspace_verified_check(?, ?, 'BACKEND_TEST', 'Проверенный результат', ?)
                """)) {
            statement.setObject(1, checkId); statement.setObject(2, evidenceId);
            statement.setString(3, "verified-check-" + checkId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1) + ":" + result.getString(2);
            }
        }
    }

    private String verifiedFinding(Connection connection, UUID findingId, UUID evidenceId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT status, version FROM record_workspace_verified_finding(
                    ?, ?, 'FUNCTIONAL_FAILURE', 'HIGH', 'Подтверждаемая находка', ?)
                """)) {
            statement.setObject(1, findingId); statement.setObject(2, evidenceId);
            statement.setString(3, "finding-create-" + findingId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1) + ":" + result.getLong(2);
            }
        }
    }

    private String manualFinding(Connection connection, UUID findingId, UUID workspaceId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT status, evidence_origin FROM record_workspace_manual_finding(
                    ?, ?, 'MANUAL_OBSERVATION', 'MEDIUM', 'Наблюдение оператора', 'qa-user', ?)
                """)) {
            statement.setObject(1, findingId); statement.setObject(2, workspaceId);
            statement.setString(3, "manual-finding-" + findingId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1) + ":" + result.getString(2);
            }
        }
    }

    private String transitionFinding(Connection connection, UUID findingId, UUID evidenceId) throws SQLException {
        return transitionFinding(
            connection, findingId, 0, "PASSED", evidenceId, "finding-confirm-" + findingId);
    }

    private String transitionFinding(
        Connection connection,
        UUID findingId,
        long version,
        String target,
        UUID evidenceId,
        String key
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT status, version FROM transition_workspace_finding(
                    ?, ?, ?, ?, 'Подтверждено', ?)
                """)) {
            statement.setObject(1, findingId); statement.setLong(2, version); statement.setString(3, target);
            statement.setObject(4, evidenceId); statement.setString(5, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1) + ":" + result.getLong(2);
            }
        }
    }

    private String openDefect(Connection connection, UUID defectId, UUID findingId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT status, version FROM open_verified_workspace_defect(?, ?, 'HIGH', ?)")) {
            statement.setObject(1, defectId); statement.setObject(2, findingId);
            statement.setString(3, "defect-open-" + defectId);
            return stateAndVersion(statement);
        }
    }

    private String linkFix(Connection connection, UUID defectId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT status, version FROM link_workspace_defect_fix(?, 0, 'commit:fix-403', ?)")) {
            statement.setObject(1, defectId); statement.setString(2, "defect-fix-" + defectId);
            return stateAndVersion(statement);
        }
    }

    private String startRetest(Connection connection, UUID retestId, UUID defectId, UUID runId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT status, version FROM start_workspace_retest_run(?, ?, ?, 1, ?)")) {
            statement.setObject(1, retestId); statement.setObject(2, defectId); statement.setObject(3, runId);
            statement.setString(4, "retest-start-" + retestId);
            return stateAndVersion(statement);
        }
    }

    private String transitionRetest(Connection connection, UUID retestId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT status, version FROM transition_workspace_retest_run(
                    ?, 0, 'RUNNING', 'worker started', ?)
                """)) {
            statement.setObject(1, retestId); statement.setString(2, "retest-running-" + retestId);
            return stateAndVersion(statement);
        }
    }

    private String completeRetest(Connection connection, UUID retestId, UUID evidenceId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT status, version FROM complete_workspace_retest_run(?, 1, ?, ?)")) {
            statement.setObject(1, retestId); statement.setObject(2, evidenceId);
            statement.setString(3, "retest-complete-" + retestId);
            return stateAndVersion(statement);
        }
    }

    private String closeDefect(Connection connection, UUID defectId, UUID retestId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT status, version FROM close_verified_workspace_defect(?, 4, ?, ?)")) {
            statement.setObject(1, defectId); statement.setObject(2, retestId);
            statement.setString(3, "defect-close-" + defectId);
            return stateAndVersion(statement);
        }
    }

    private String stateAndVersion(PreparedStatement statement) throws SQLException {
        try (ResultSet result = statement.executeQuery()) {
            assertThat(result.next()).isTrue();
            return result.getString(1) + ":" + result.getLong(2);
        }
    }

    private void seedBoardAndWorkspace(Connection connection, UUID boardId, UUID workspaceId) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(id, tenant_id, project_id, workspace_id, session_id, name)
                VALUES (?, 'tenant-a', ?, ?, ?, 'verification board')
                """)) {
            board.setObject(1, boardId); board.setObject(2, UUID.randomUUID());
            board.setString(3, workspaceId.toString()); board.setObject(4, UUID.randomUUID()); board.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_title, status, repo_root, worktree_path, base_ref, branch_name,
                    runtime_mode_id, runtime_mode_fingerprint, runtime_profile_status, runtime_profile_json
                ) VALUES (?, ?, 'verification', 'READY', '/repo', '/repo/wt', 'HEAD', 'agent/test',
                          'AGENT_DEFAULT', 'fp', 'FROZEN', '{}')
                """)) {
            workspace.setObject(1, workspaceId); workspace.setObject(2, boardId); workspace.executeUpdate();
        }
    }

    private void seedLegacyVerificationRows(
        Connection connection,
        UUID workspaceId,
        UUID checkId,
        UUID defectId
    ) throws SQLException {
        try (PreparedStatement check = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_checks(id, workspace_id, check_type, status, summary)
                VALUES (?, ?, 'LEGACY_MANUAL', 'PASSED', 'Старый ручной успех')
                """)) {
            check.setObject(1, checkId); check.setObject(2, workspaceId); check.executeUpdate();
        }
        try (PreparedStatement defect = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_defects(
                    id, workspace_id, severity, status, retest_status, observed, expected)
                VALUES (?, ?, 'HIGH', 'RETEST_PASSED', 'RETEST_PASSED', 'Наблюдалось', 'Ожидалось')
                """)) {
            defect.setObject(1, defectId); defect.setObject(2, workspaceId); defect.executeUpdate();
        }
    }

    private void assertLegacyVerificationBackfill(
        Connection connection,
        UUID checkId,
        UUID defectId
    ) throws SQLException {
        try (PreparedStatement check = connection.prepareStatement("""
                SELECT status, evidence_origin, evidence_integrity, excluded_from_execution_metrics
                FROM agent_task_workspace_checks WHERE id = ?
                """)) {
            check.setObject(1, checkId);
            try (ResultSet result = check.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isEqualTo("UNKNOWN");
                assertThat(result.getString(2)).isEqualTo("MANUAL_NOTE");
                assertThat(result.getString(3)).isEqualTo("MANUAL_UNVERIFIED");
                assertThat(result.getBoolean(4)).isTrue();
            }
        }
        try (PreparedStatement defect = connection.prepareStatement("""
                SELECT status, retest_status, evidence_integrity
                FROM agent_task_workspace_defects WHERE id = ?
                """)) {
            defect.setObject(1, defectId);
            try (ResultSet result = defect.executeQuery()) {
                assertThat(result.next()).isTrue();
                assertThat(result.getString(1)).isEqualTo("RETEST_UNKNOWN");
                assertThat(result.getString(2)).isEqualTo("RETEST_UNKNOWN");
                assertThat(result.getString(3)).isEqualTo("LEGACY_UNVERIFIED");
            }
        }
    }

    private void seedExecution(
        Connection connection,
        UUID boardId,
        UUID workspaceId,
        UUID runId,
        UUID receiptId,
        Instant startedAt,
        Instant verifiedAt,
        char hashCharacter
    ) throws SQLException {
        UUID taskId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        String inputHash = String.valueOf(hashCharacter).repeat(64);
        String outputHash = hashCharacter == 'a' ? "c".repeat(64) : "d".repeat(64);
        try (PreparedStatement task = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile, input_payload, claim_version
                ) VALUES (?, ?, 'SUCCEEDED', 'verification-agent', 'TASK_WORKER', '{}', 1)
                """)) {
            task.setObject(1, taskId); task.setObject(2, boardId); task.executeUpdate();
        }
        try (PreparedStatement run = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_runs(
                    id, workspace_id, board_id, route_id,
                    route_journey, route_schema_version, route_definition_id, route_definition_version,
                    route_definition_hash, route_snapshot_hash, route_snapshot_json,
                    runtime_mode_id, runtime_mode_fingerprint, runtime_profile_hash, runtime_profile_json,
                    idempotency_key, plan_hash, plan_json,
                    tenant_id, project_id, session_id, created_by, started_at
                ) VALUES (?, ?, ?, ?, 'J3_FAILURE_TRIAGE', 1, 'workspace.j3.failure-triage', 1,
                          ?, ?, '{}', 'AGENT_DEFAULT', 'fp', ?, '{}',
                          ?, ?, '{}', 'tenant-a', ?, ?, 'qa-user', ?)
                """)) {
            run.setObject(1, runId); run.setObject(2, workspaceId); run.setObject(3, boardId);
            run.setObject(4, UUID.randomUUID()); run.setString(5, "e".repeat(64));
            run.setString(6, "e".repeat(64)); run.setString(7, "e".repeat(64));
            run.setString(8, "seed-run-" + runId); run.setString(9, "e".repeat(64));
            run.setObject(10, UUID.randomUUID()); run.setObject(11, UUID.randomUUID());
            run.setObject(12, OffsetDateTime.ofInstant(startedAt, ZoneOffset.UTC)); run.executeUpdate();
        }
        try (PreparedStatement step = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_run_steps(
                    id, run_id, step_key, queue_task_id, capability_id, capability_version,
                    capability_type, assigned_agent, capability_profile, input_payload_json, input_hash
                ) VALUES (?, ?, ?, ?, 'qa.verification', '1', 'RUNTIME_ACTION',
                          'verification-agent', 'TASK_WORKER', '{}', ?)
                """)) {
            step.setObject(1, stepId); step.setObject(2, runId); step.setString(3, "step-" + stepId);
            step.setObject(4, taskId); step.setString(5, inputHash); step.executeUpdate();
        }
        try (PreparedStatement receipt = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_step_receipts(
                    receipt_id, run_id, step_id, task_id, board_id, worker_id, fencing_token,
                    capability_id, capability_version, input_hash, output_hash, outcome, exit_code,
                    artifacts_json, verifier_id, verification_evidence_hash, verified_at,
                    receipt_digest, receipt_json
                ) VALUES (?, ?, ?, ?, ?, 'worker-403', 1, 'qa.verification', '1', ?, ?, 'SUCCEEDED', 0,
                          '[]', 'verifier-403', ?, ?, ?, '{}')
                """)) {
            receipt.setObject(1, receiptId); receipt.setObject(2, runId); receipt.setObject(3, stepId);
            receipt.setObject(4, taskId); receipt.setObject(5, boardId); receipt.setString(6, inputHash);
            receipt.setString(7, outputHash); receipt.setString(8, "f".repeat(64));
            receipt.setObject(9, OffsetDateTime.ofInstant(verifiedAt, ZoneOffset.UTC));
            receipt.setString(10, (hashCharacter == 'a' ? "1" : "2").repeat(64)); receipt.executeUpdate();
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

    @FunctionalInterface
    private interface SqlAction {
        void run() throws SQLException;
    }
}
