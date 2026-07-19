package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WorkspaceChangeSetCapturePostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final UUID projectId = UUID.fromString("10000000-0000-0000-0000-000000000387");
    private final UUID sessionId = UUID.fromString("20000000-0000-0000-0000-000000000387");

    @BeforeAll
    void migrateSchemaOnce() throws Exception {
        try (Connection connection = connection()) {
            migrate(connection);
        }
    }

    @Test
    void captureIsIdempotentFencedAtomicAndDoesNotChangePrimaryWorkspaceLifecycle() throws Exception {
        UUID boardId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        UUID captureId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();

        try (Connection connection = connection()) {
            seed(connection, boardId, workspaceId);

            StartRow started = start(connection, captureId, runId, stepId, taskId,
                    workspaceId, "qa-user", "capture-1");
            assertThat(started.createdNew()).isTrue();
            StartRow replay = start(connection, UUID.randomUUID(), UUID.randomUUID(),
                    UUID.randomUUID(), UUID.randomUUID(), workspaceId, "qa-user", "capture-1");
            assertThat(replay.captureId()).isEqualTo(captureId);
            assertThat(replay.createdNew()).isFalse();
            assertSqlState(() -> start(connection, UUID.randomUUID(), UUID.randomUUID(),
                    UUID.randomUUID(), UUID.randomUUID(), workspaceId, "other-user", "capture-1"),
                    "23505");

            assertThat(text(connection,
                    "SELECT status FROM agent_task_workspaces WHERE id = ?", workspaceId))
                    .isEqualTo("READY");
            assertThat(value(connection,
                    "SELECT last_run_id FROM agent_task_workspaces WHERE id = ?", workspaceId))
                    .isNull();
            assertThat(text(connection,
                    "SELECT execution_kind FROM agent_task_workspace_runs WHERE id = ?", runId))
                    .isEqualTo("CONTEXT_CAPTURE");
            assertThat(count(connection, "agent_task_workspace_completion_outbox")).isZero();

            long fencingToken = claim(connection, taskId, "capture-worker");
            String inputHash = text(connection, """
                    SELECT request_hash FROM agent_task_workspace_change_set_captures
                    WHERE capture_id = ?
                    """, captureId);
            String repositoryId = text(connection, """
                    SELECT repository_id FROM agent_task_workspace_change_set_captures
                    WHERE capture_id = ?
                    """, captureId);
            assertThat(repositoryId).isEqualTo("local:" + sha256("/repo"));
            Instant observedAt = Instant.now();
            Instant verifiedAt = observedAt.plusSeconds(1);
            String baseCommit = "a".repeat(40);
            String headCommit = "b".repeat(40);

            UUID tamperedArtifact = UUID.randomUUID();
            String tamperedPayload = changeSetPayload(
                    repositoryId, baseCommit, headCommit, observedAt, "c".repeat(64));
            storeArtifact(connection, tamperedArtifact, workspaceId, boardId, runId, stepId,
                    taskId, tamperedPayload, verifiedAt.plusSeconds(1));
            Receipt tampered = receipt(
                    tamperedArtifact, workspaceId, boardId, runId, stepId, taskId,
                    inputHash, tamperedPayload, fencingToken, verifiedAt);
            assertSqlState(() -> complete(connection, tampered), "42501");
            assertThat(text(connection,
                    "SELECT status FROM agent_runtime_tasks WHERE id = ?", taskId))
                    .isEqualTo("RUNNING");

            String evidenceHash = WorkspaceChangeSetCaptureHashing.evidenceHash(
                    inputHash, baseCommit, headCommit, observedAt);
            String payload = changeSetPayload(
                    repositoryId, baseCommit, headCommit, observedAt, evidenceHash);

            Instant excessiveClockSkewObservedAt = observedAt.plusMillis(1);
            String excessiveClockSkewEvidenceHash = WorkspaceChangeSetCaptureHashing.evidenceHash(
                    inputHash, baseCommit, headCommit, excessiveClockSkewObservedAt);
            String excessiveClockSkewPayload = changeSetPayload(
                    repositoryId, baseCommit, headCommit, excessiveClockSkewObservedAt,
                    excessiveClockSkewEvidenceHash);
            UUID excessiveClockSkewArtifact = UUID.randomUUID();
            storeArtifact(connection, excessiveClockSkewArtifact, workspaceId, boardId,
                    runId, stepId, taskId, excessiveClockSkewPayload,
                    verifiedAt.plusSeconds(31));
            Receipt excessiveClockSkew = receipt(
                    excessiveClockSkewArtifact, workspaceId, boardId, runId, stepId,
                    taskId, inputHash, excessiveClockSkewPayload, fencingToken, verifiedAt);
            assertSqlState(() -> complete(connection, excessiveClockSkew), "42501");

            UUID artifactId = UUID.randomUUID();
            storeArtifact(connection, artifactId, workspaceId, boardId, runId, stepId,
                    taskId, payload, verifiedAt.plusSeconds(1));
            Receipt exact = receipt(
                    artifactId, workspaceId, boardId, runId, stepId, taskId,
                    inputHash, payload, fencingToken, verifiedAt);
            CompletionRow completed = complete(connection, exact);

            assertThat(completed.acceptedNew()).isTrue();
            assertThat(completed.stepStatus()).isEqualTo("SUCCEEDED");
            assertThat(completed.runStatus()).isEqualTo("SUCCEEDED");
            assertThat(completed.outboxEventId()).isNull();
            assertThat(count(connection, "agent_task_workspace_step_receipts")).isEqualTo(1);
            assertThat(countWhere(connection, "agent_task_workspace_evidence_receipts",
                    "evidence_kind = 'CONTEXT' AND integrity = 'VERIFIED'")).isEqualTo(1);
            assertThat(count(connection, "agent_task_workspace_completion_outbox")).isZero();
            assertThat(text(connection,
                    "SELECT status FROM agent_task_workspaces WHERE id = ?", workspaceId))
                    .isEqualTo("READY");
            assertThat(value(connection,
                    "SELECT last_run_id FROM agent_task_workspaces WHERE id = ?", workspaceId))
                    .isNull();

            CompletionRow completionReplay = complete(connection, exact);
            assertThat(completionReplay.acceptedNew()).isFalse();
            assertThat(countWhere(connection, "agent_task_workspace_evidence_receipts",
                    "evidence_kind = 'CONTEXT'")).isEqualTo(1);
        }
    }

    @Test
    void expiredCaptureLeaseIsRecoveredOnceUnderRaceWithoutTouchingUnrelatedTask() throws Exception {
        UUID boardId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        UUID captureId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID stepId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID unrelatedTaskId = UUID.randomUUID();

        try (Connection setup = connection()) {
            seed(setup, boardId, workspaceId);
            start(setup, captureId, runId, stepId, taskId,
                    workspaceId, "qa-user", "capture-recovery");
            assertThat(claim(setup, taskId, "dead-capture-worker")).isEqualTo(1L);
            expireLease(setup, taskId);
            insertUnrelatedExpiredTask(setup, boardId, unrelatedTaskId);
        }

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<UUID> recoveredFirst;
        List<UUID> recoveredSecond;
        try {
            Future<List<UUID>> first = executor.submit(() -> recoverAfterBarrier(ready, start));
            Future<List<UUID>> second = executor.submit(() -> recoverAfterBarrier(ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            recoveredFirst = first.get(10, TimeUnit.SECONDS);
            recoveredSecond = second.get(10, TimeUnit.SECONDS);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }

        assertThat(java.util.stream.Stream.concat(
                        recoveredFirst.stream(), recoveredSecond.stream()).toList())
                .containsExactly(taskId);

        try (Connection verification = connection()) {
            assertThat(text(verification,
                    "SELECT status FROM agent_runtime_tasks WHERE id = ?", taskId))
                    .isEqualTo("QUEUED");
            assertThat(((Number) value(verification,
                    "SELECT COUNT(*) FROM agent_runtime_task_leases WHERE task_id = ?",
                    taskId)).longValue()).isZero();
            assertThat(((Number) value(verification, """
                    SELECT COUNT(*) FROM agent_task_workspace_step_events
                    WHERE run_id = ? AND event_type = 'CONTEXT_CAPTURE_REQUEUED'
                    """, runId)).longValue()).isEqualTo(1L);

            assertThat(text(verification,
                    "SELECT status FROM agent_runtime_tasks WHERE id = ?", unrelatedTaskId))
                    .isEqualTo("RUNNING");
            assertThat(value(verification,
                    "SELECT task_id FROM agent_runtime_task_leases WHERE task_id = ?",
                    unrelatedTaskId)).isEqualTo(unrelatedTaskId);
            assertThat(claim(verification, taskId, "replacement-capture-worker")).isEqualTo(2L);
        }
    }

    private void migrate(Connection connection) throws Exception {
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
        apply(connection, "V386__Correct_durable_workspace_terminal_outcome_priority.sql");
        apply(connection, "V387__Create_durable_change_set_context_capture.sql");
    }

    private void seed(Connection connection, UUID boardId, UUID workspaceId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(
                    id, tenant_id, project_id, workspace_id, session_id, name)
                VALUES (?, 'tenant-a', ?, ?, ?, 'context capture board')
                """)) {
            statement.setObject(1, boardId);
            statement.setObject(2, projectId);
            statement.setString(3, workspaceId.toString());
            statement.setObject(4, sessionId);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_title, status, repo_root, worktree_path,
                    base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json, created_by)
                VALUES (?, ?, 'context capture', 'READY', '  /repo  ', '/repo/worktree',
                        'main', 'agent/context', 'AGENT_DEFAULT', 'fp', 'FROZEN', '{}', 'qa-user')
                """)) {
            statement.setObject(1, workspaceId);
            statement.setObject(2, boardId);
            statement.executeUpdate();
        }
    }

    private StartRow start(
            Connection connection,
            UUID captureId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            UUID workspaceId,
            String actor,
            String key
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT capture_id, created_new
                FROM start_agent_task_workspace_change_set_capture(
                    ?, ?, ?, ?, ?, 'tenant-a', ?, ?, 'main', 'HEAD', ?, ?)
                """)) {
            statement.setObject(1, captureId);
            statement.setObject(2, runId);
            statement.setObject(3, stepId);
            statement.setObject(4, taskId);
            statement.setObject(5, workspaceId);
            statement.setObject(6, projectId);
            statement.setObject(7, sessionId);
            statement.setString(8, actor);
            statement.setString(9, key);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new StartRow(result.getObject(1, UUID.class), result.getBoolean(2));
            }
        }
    }

    private long claim(Connection connection, UUID taskId, String worker) throws SQLException {
        long token;
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE agent_runtime_tasks
                SET status = 'RUNNING', claim_version = claim_version + 1,
                    updated_at = clock_timestamp()
                WHERE id = ? AND status = 'QUEUED'
                RETURNING claim_version
                """)) {
            statement.setObject(1, taskId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                token = result.getLong(1);
            }
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_leases(
                    task_id, worker_id, claimed_at, heartbeat_at, expires_at, fencing_token)
                VALUES (?, ?, clock_timestamp(), clock_timestamp(),
                        clock_timestamp() + interval '5 minutes', ?)
                """)) {
            statement.setObject(1, taskId);
            statement.setString(2, worker);
            statement.setLong(3, token);
            statement.executeUpdate();
        }
        return token;
    }

    private void expireLease(Connection connection, UUID taskId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE agent_runtime_task_leases
                SET expires_at = clock_timestamp() - interval '1 minute',
                    heartbeat_at = clock_timestamp() - interval '2 minutes'
                WHERE task_id = ?
                """)) {
            statement.setObject(1, taskId);
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
    }

    private void insertUnrelatedExpiredTask(
            Connection connection,
            UUID boardId,
            UUID taskId
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_tasks(
                    id, board_id, status, assigned_agent, capability_profile,
                    input_payload, failure_count, claim_version, trace_id,
                    created_at, updated_at)
                VALUES (?, ?, 'RUNNING', 'workspace-context-capture', 'TASK_WORKER',
                        '{}', 0, 1, 'unrelated-stale-task',
                        clock_timestamp(), clock_timestamp())
                """)) {
            statement.setObject(1, taskId);
            statement.setObject(2, boardId);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_leases(
                    task_id, worker_id, claimed_at, heartbeat_at, expires_at, fencing_token)
                VALUES (?, 'unrelated-worker', clock_timestamp() - interval '3 minutes',
                        clock_timestamp() - interval '2 minutes',
                        clock_timestamp() - interval '1 minute', 1)
                """)) {
            statement.setObject(1, taskId);
            statement.executeUpdate();
        }
    }

    private List<UUID> recoverAfterBarrier(
            CountDownLatch ready,
            CountDownLatch start
    ) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Recovery race did not start");
        }
        try (Connection connection = connection()) {
            return recover(connection, 10);
        }
    }

    private List<UUID> recover(Connection connection, int limit) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT task_id
                FROM recover_stale_agent_task_workspace_change_set_captures(?)
                """)) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                java.util.ArrayList<UUID> recovered = new java.util.ArrayList<>();
                while (result.next()) {
                    recovered.add(result.getObject(1, UUID.class));
                }
                return List.copyOf(recovered);
            }
        }
    }

    private void storeArtifact(
            Connection connection,
            UUID artifactId,
            UUID workspaceId,
            UUID boardId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            String payload,
            Instant createdAt
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_task_workspace_execution_artifacts(
                    artifact_id, workspace_id, board_id, run_id, step_id, task_id,
                    tenant_id, project_id, session_id, artifact_type,
                    content_hash, content_size, payload_json, created_at)
                VALUES (?, ?, ?, ?, ?, ?, 'tenant-a', ?, ?, 'qa.context.change-set',
                        ?, ?, ?, ?)
                """)) {
            statement.setObject(1, artifactId);
            statement.setObject(2, workspaceId);
            statement.setObject(3, boardId);
            statement.setObject(4, runId);
            statement.setObject(5, stepId);
            statement.setObject(6, taskId);
            statement.setObject(7, projectId);
            statement.setObject(8, sessionId);
            statement.setString(9, sha256(payload));
            statement.setLong(10, payload.getBytes(StandardCharsets.UTF_8).length);
            statement.setString(11, payload);
            statement.setObject(12, java.time.OffsetDateTime.ofInstant(
                    createdAt, java.time.ZoneOffset.UTC));
            statement.executeUpdate();
        }
    }

    private Receipt receipt(
            UUID artifactId,
            UUID workspaceId,
            UUID boardId,
            UUID runId,
            UUID stepId,
            UUID taskId,
            String inputHash,
            String payload,
            long fencingToken,
            Instant verifiedAt
    ) throws Exception {
        String outputHash = sha256(payload);
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("schemaVersion", "1.0");
        value.put("receiptId", UUID.randomUUID());
        value.put("workspaceId", workspaceId);
        value.put("boardId", boardId);
        value.put("runId", runId);
        value.put("stepId", stepId);
        value.put("taskId", taskId);
        value.put("tenantId", "tenant-a");
        value.put("projectId", projectId);
        value.put("sessionId", sessionId);
        value.put("workerId", "capture-worker");
        value.put("fencingToken", fencingToken);
        value.put("capabilityId", "qa.context.capture");
        value.put("capabilityVersion", "1");
        value.put("inputHash", inputHash);
        value.put("outputHash", outputHash);
        value.put("outcome", "SUCCEEDED");
        value.put("exitCode", 0);
        value.put("artifacts", List.of(Map.of(
                "artifactId", artifactId,
                "artifactType", "qa.context.change-set",
                "contentHash", outputHash,
                "size", payload.getBytes(StandardCharsets.UTF_8).length,
                "verificationId", "workspace-artifact:" + artifactId)));
        value.put("verifierId", "workspace-execution-artifact-store-v1");
        value.put("verificationEvidenceHash", "e".repeat(64));
        value.put("verifiedAt", verifiedAt.toString());
        String json = mapper.writeValueAsString(value);
        return new Receipt(sha256(json), json);
    }

    private CompletionRow complete(Connection connection, Receipt receipt) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT accepted_new, step_status, run_status, outbox_event_id
                FROM complete_agent_task_workspace_change_set_capture_step(?, ?)
                """)) {
            statement.setString(1, receipt.digest());
            statement.setString(2, receipt.json());
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return new CompletionRow(
                        result.getBoolean(1), result.getString(2), result.getString(3),
                        result.getObject(4, UUID.class));
            }
        }
    }

    private String changeSetPayload(
            String repositoryId,
            String baseCommit,
            String headCommit,
            Instant observedAt,
            String evidenceHash
    ) throws Exception {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("schemaVersion", "qa-context-change-set-v1");
        value.put("repositoryId", repositoryId);
        value.put("baseRef", "main");
        value.put("baseCommit", baseCommit);
        value.put("headRef", "HEAD");
        value.put("headCommit", headCommit);
        value.put("observedAt", observedAt.toString());
        value.put("evidenceHash", evidenceHash);
        return mapper.writeValueAsString(value);
    }

    private void apply(Connection connection, String migration) throws IOException, SQLException {
        try (var input = getClass().getResourceAsStream("/db/migration/" + migration)) {
            if (input == null) {
                throw new IOException("Missing migration " + migration);
            }
            execute(connection, new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private long count(Connection connection, String table) throws SQLException {
        return countWhere(connection, table, "TRUE");
    }

    private long countWhere(Connection connection, String table, String predicate) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COUNT(*) FROM " + table + " WHERE " + predicate)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private Object value(Connection connection, String sql, UUID id) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, id);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1);
            }
        }
    }

    private String text(Connection connection, String sql, UUID id) throws SQLException {
        Object value = value(connection, sql, id);
        return value == null ? null : value.toString();
    }

    private String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private void assertSqlState(SqlAction action, String expected) {
        org.assertj.core.api.Assertions.assertThatThrownBy(action::run)
                .isInstanceOf(SQLException.class)
                .satisfies(error -> assertThat(((SQLException) error).getSQLState())
                        .isEqualTo(expected));
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws Exception;
    }

    private record StartRow(UUID captureId, boolean createdNew) {
    }

    private record Receipt(String digest, String json) {
    }

    private record CompletionRow(
            boolean acceptedNew,
            String stepStatus,
            String runStatus,
            UUID outboxEventId
    ) {
    }
}
