package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import org.junit.jupiter.api.Test;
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
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class ReleasePostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void decisionsRemainReproducibleAndTemporaryPermissionCannotRewriteNoGo() throws Exception {
        ReleaseGateAssessment go = assessment(
            UUID.fromString("85000000-0000-0000-0000-000000000001"),
            UUID.fromString("85000000-0000-0000-0000-000000000002"),
            ReleaseTestFixtures.completePorts());
        EvidenceKind failedKind = EvidenceKind.J2_CI_RECEIPT;
        List<ReleaseEvidencePort> noGoPorts = ReleaseTestFixtures.ports(Map.of(
            failedKind,
            ReleaseTestFixtures.SignalOverride.of(
                failedKind, SignalState.FAIL, SignalSeverity.HIGH)));
        ReleaseTestFixtures.InMemoryRepository memory = new ReleaseTestFixtures.InMemoryRepository();
        ReleaseGateService service = ReleaseTestFixtures.service(noGoPorts, memory);
        AssessCommand noGoCommand = new AssessCommand(
            UUID.fromString("85000000-0000-0000-0000-000000000003"),
            UUID.fromString("85000000-0000-0000-0000-000000000004"),
            ReleaseTestFixtures.scope(), ReleaseTestFixtures.AS_OF, ReleaseGatePolicy.POLICY_VERSION);
        ReleaseGateAssessment noGo = service.assess(noGoCommand).block();
        VerifiedDecisionReview review = service.review(
            noGo, ReleaseTestFixtures.reviewClaim(noGo)).block();
        VerifiedReleaseException exception = service.authorizeException(
            noGo, ReleaseTestFixtures.exceptionClaim(noGo)).block();

        try (Connection connection = connection()) {
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V370__Create_release_gate_journey.sql");
            seedWorkspace(connection, ReleaseTestFixtures.scope());

            assertTrue(appendAssessment(connection, go));
            assertFalse(appendAssessment(connection, go));
            assertSqlState(() -> appendAssessment(
                connection, go, go.snapshot().snapshotId(), UUID.randomUUID()), "23505");

            assertTrue(appendAssessment(connection, noGo));
            assertEquals("NO_GO", decisionOutcome(connection, noGo.decision().decisionId()));

            assertTrue(appendReview(connection, review));
            assertFalse(appendReview(connection, review));

            assertTrue(appendException(connection, exception));
            assertFalse(appendException(connection, exception));
            assertEquals("NO_GO", decisionOutcome(connection, noGo.decision().decisionId()));
            assertEquals("NO_GO", scalar(connection,
                "SELECT original_outcome FROM agent_release_gate_exceptions"));
            assertEquals("CONDITIONALLY_AUTHORIZED", scalar(connection,
                "SELECT disposition FROM agent_release_gate_exceptions"));

            UUID otherExceptionId = UUID.fromString("85000000-0000-0000-0000-000000000099");
            String otherKey = "j7-exception:" + noGo.snapshot().scope().workspaceId() + ":"
                + noGo.decision().decisionId() + ":" + otherExceptionId + ":"
                + noGo.decision().decisionHash().substring(0, 16);
            assertSqlState(() -> appendException(
                connection, exception, otherExceptionId, otherKey, "GO"), "23514");

            assertSqlState(() -> execute(connection,
                "UPDATE agent_release_gate_decisions SET outcome = 'GO' WHERE decision_id = '"
                    + noGo.decision().decisionId() + "'"), "23514");
            assertSqlState(() -> execute(connection,
                "DELETE FROM agent_release_evidence_snapshots WHERE snapshot_id = '"
                    + go.snapshot().snapshotId() + "'"), "23514");
        }
    }

    private ReleaseGateAssessment assessment(
        UUID snapshotId,
        UUID decisionId,
        List<ReleaseEvidencePort> ports
    ) {
        ReleaseGateService service = ReleaseTestFixtures.service(
            ports, new ReleaseTestFixtures.InMemoryRepository());
        return service.assess(new AssessCommand(
            snapshotId, decisionId, ReleaseTestFixtures.scope(), ReleaseTestFixtures.AS_OF,
            ReleaseGatePolicy.POLICY_VERSION)).block();
    }

    private boolean appendAssessment(Connection connection, ReleaseGateAssessment assessment)
        throws SQLException {
        return appendAssessment(
            connection, assessment, assessment.snapshot().snapshotId(), assessment.decision().decisionId());
    }

    private boolean appendAssessment(
        Connection connection,
        ReleaseGateAssessment assessment,
        UUID snapshotId,
        UUID decisionId
    ) throws SQLException {
        ReleaseEvidenceSnapshot snapshot = assessment.snapshot();
        ReleaseGateDecision decision = assessment.decision();
        ReleaseScope scope = snapshot.scope();
        ReleaseHashing.EncodedDocument snapshotDocument = ReleaseTestFixtures.HASHING.encode(snapshot);
        ReleaseHashing.EncodedDocument decisionDocument = ReleaseTestFixtures.HASHING.encode(decision);
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_snapshot_hash, stored_decision_hash, created_new
                FROM append_agent_release_gate_assessment(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, snapshotId);
            statement.setObject(index++, decisionId);
            statement.setObject(index++, scope.workspaceId());
            statement.setObject(index++, scope.taskBoardId());
            statement.setObject(index++, scope.taskId());
            statement.setString(index++, scope.tenantId());
            statement.setObject(index++, scope.projectId());
            statement.setString(index++, scope.releaseId());
            statement.setString(index++, scope.releaseVersion());
            statement.setString(index++, scope.candidateId());
            statement.setString(index++, scope.environment());
            statement.setString(index++, scope.sourceRevision());
            statement.setString(index++, snapshot.policyVersion());
            statement.setObject(index++, time(snapshot.asOf()));
            statement.setInt(index++, snapshot.issues().size());
            statement.setInt(index++, snapshot.contradictions().size());
            statement.setString(index++, snapshot.idempotencyKey());
            statement.setString(index++, snapshot.snapshotHash());
            statement.setString(index++, snapshotDocument.documentHash());
            statement.setString(index++, snapshotDocument.json());
            statement.setString(index++, decision.idempotencyKey());
            statement.setString(index++, decision.outcome().name());
            statement.setInt(index++, decision.blockingSignalIds().size());
            statement.setInt(index++, decision.waivableBlockingSignalIds().size());
            statement.setString(index++, decision.decisionHash());
            statement.setString(index++, decisionDocument.documentHash());
            statement.setString(index++, decisionDocument.json());
            statement.setObject(index, time(decision.decidedAt()));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(snapshot.snapshotHash(), result.getString(1).trim());
                assertEquals(decision.decisionHash(), result.getString(2).trim());
                return result.getBoolean(3);
            }
        }
    }

    private boolean appendReview(Connection connection, VerifiedDecisionReview review) throws SQLException {
        DecisionReviewClaim claim = review.claim();
        ReleaseHashing.EncodedDocument document = ReleaseTestFixtures.HASHING.encode(review);
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash, created_new FROM append_agent_release_gate_review(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, claim.reviewId());
            statement.setObject(index++, claim.decisionId());
            statement.setObject(index++, claim.scope().workspaceId());
            statement.setString(index++, review.idempotencyKey());
            statement.setString(index++, claim.reviewedOutcome().name());
            statement.setString(index++, claim.disposition().name());
            statement.setString(index++, claim.reviewerSubject());
            statement.setString(index++, claim.authorityRole().name());
            statement.setString(index++, claim.serverReceiptId());
            statement.setString(index++, claim.decisionHash());
            statement.setString(index++, claim.snapshotHash());
            statement.setString(index++, review.reviewHash());
            statement.setString(index++, document.documentHash());
            statement.setString(index++, document.json());
            statement.setObject(index++, time(claim.reviewedAt()));
            statement.setObject(index, time(review.verifiedAt()));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(review.reviewHash(), result.getString(1).trim());
                return result.getBoolean(2);
            }
        }
    }

    private boolean appendException(Connection connection, VerifiedReleaseException exception)
        throws SQLException {
        return appendException(
            connection, exception, exception.claim().request().exceptionId(),
            exception.idempotencyKey(), exception.claim().request().originalOutcome().name());
    }

    private boolean appendException(
        Connection connection,
        VerifiedReleaseException exception,
        UUID exceptionId,
        String idempotencyKey,
        String originalOutcome
    ) throws SQLException {
        ReleaseExceptionRequest request = exception.claim().request();
        ReleaseHashing.EncodedDocument document = ReleaseTestFixtures.HASHING.encode(exception);
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash, created_new FROM append_agent_release_gate_exception(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            int index = 1;
            statement.setObject(index++, exceptionId);
            statement.setObject(index++, request.decisionId());
            statement.setObject(index++, request.snapshotId());
            statement.setObject(index++, request.scope().workspaceId());
            statement.setString(index++, idempotencyKey);
            statement.setString(index++, originalOutcome);
            statement.setString(index++, exception.disposition().name());
            statement.setString(index++, request.type().name());
            statement.setInt(index++, request.targetedSignalIds().size());
            statement.setInt(index++, exception.claim().signatures().size());
            statement.setString(index++, request.decisionHash());
            statement.setString(index++, request.snapshotHash());
            statement.setString(index++, request.payloadHash());
            statement.setString(index++, exception.verificationHash());
            statement.setString(index++, document.documentHash());
            statement.setString(index++, document.json());
            statement.setObject(index++, time(request.validFrom()));
            statement.setObject(index++, time(request.expiresAt()));
            statement.setObject(index, time(exception.verifiedAt()));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(exception.verificationHash(), result.getString(1).trim());
                return result.getBoolean(2);
            }
        }
    }

    private void seedWorkspace(Connection connection, ReleaseScope scope) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
                INSERT INTO agent_runtime_task_boards(id, tenant_id, project_id, name)
                VALUES (?, ?, ?, 'ORCH-417')
                """)) {
            board.setObject(1, scope.taskBoardId());
            board.setString(2, scope.tenantId());
            board.setObject(3, scope.projectId());
            board.executeUpdate();
        }
        try (PreparedStatement task = connection.prepareStatement(
            "INSERT INTO agent_runtime_tasks(id, board_id, status) VALUES (?, ?, 'RUNNING')")) {
            task.setObject(1, scope.taskId());
            task.setObject(2, scope.taskBoardId());
            task.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_id, status, repo_root, worktree_path,
                    base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json
                ) VALUES (?, ?, ?, 'READY_FOR_REVIEW', '/repo', '/worktree', 'main',
                    'codex/orch-417', 'safe', 'fingerprint', 'READY', '{}')
                """)) {
            workspace.setObject(1, scope.workspaceId());
            workspace.setObject(2, scope.taskBoardId());
            workspace.setObject(3, scope.taskId());
            workspace.executeUpdate();
        }
    }

    private String decisionOutcome(Connection connection, UUID decisionId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT outcome FROM agent_release_gate_decisions WHERE decision_id = ?")) {
            statement.setObject(1, decisionId);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getString(1);
            }
        }
    }

    private String scalar(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertTrue(result.next());
            return result.getString(1);
        }
    }

    private void apply(Connection connection, String migration) throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
            "db/migration/" + migration)) {
            if (stream == null) throw new IllegalStateException("Missing migration " + migration);
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private OffsetDateTime time(java.time.Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(SqlCall call, String expected) {
        SQLException error = assertThrows(SQLException.class, call::run);
        assertEquals(expected, error.getSQLState());
    }

    @FunctionalInterface
    private interface SqlCall {
        void run() throws Exception;
    }
}
