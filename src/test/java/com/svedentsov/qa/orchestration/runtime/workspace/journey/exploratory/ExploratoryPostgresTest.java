package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class ExploratoryPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void exactReplayEvidenceChainFindingsAndHumanReviewAreDurable() throws Exception {
        ExploratoryTestFixtures.InMemoryRepository memory = new ExploratoryTestFixtures.InMemoryRepository();
        ExploratoryJourneyService service = new ExploratoryJourneyService(
            new ExploratoryTestFixtures.FakeBrowser(),
            new ExploratoryTestFixtures.FakeBrowserVerifier(),
            new ExploratoryTestFixtures.FakeHumanVerifier(),
            memory,
            ExploratoryTestFixtures.HASHING);
        ExplorationPlan plan = service.prepare(ExploratoryTestFixtures.prepareCommand(
            ExploratorySafetyPolicy.POLICY_VERSION)).block();
        ExplorationRun run = service.run(new RunCommand(
            UUID.fromString("70000000-0000-0000-0000-000000000001"), plan,
            List.of(ExploratoryTestFixtures.action(1)), ExploratoryTestFixtures.NOW)).block();
        FindingPackage findings = service.recordFindings(new FindingCommand(
            UUID.fromString("70000000-0000-0000-0000-000000000002"), run,
            List.of(ExploratoryTestFixtures.finding(run)), ExploratoryTestFixtures.NOW.plusSeconds(50))).block();
        VerifiedHumanReview review = service.reviewFindings(
            run, findings, ExploratoryTestFixtures.reviewClaim(findings)).block();

        try (Connection connection = connection()) {
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V367__Create_exploratory_ui_journey.sql");
            seedWorkspace(connection, plan.scope());

            ExploratoryHashing.EncodedDocument encodedPlan = ExploratoryTestFixtures.HASHING.encode(plan);
            assertTrue(appendPlan(connection, plan, encodedPlan));
            assertFalse(appendPlan(connection, plan, encodedPlan));
            assertSqlState(() -> appendPlan(
                connection, plan, UUID.randomUUID(), encodedPlan), "23505");

            ExploratoryHashing.EncodedDocument encodedRun = ExploratoryTestFixtures.HASHING.encode(run);
            assertTrue(appendRun(connection, run, encodedRun));
            assertFalse(appendRun(connection, run, encodedRun));
            assertCompletedWithoutEvidenceRejected(connection, run, encodedRun);
            assertRawBrowserInputRejected(connection, run, encodedRun);

            ExploratoryHashing.EncodedDocument encodedFindings = ExploratoryTestFixtures.HASHING.encode(findings);
            assertTrue(appendFindings(connection, findings, encodedFindings));
            assertFalse(appendFindings(connection, findings, encodedFindings));

            ExploratoryHashing.EncodedDocument encodedReview = ExploratoryTestFixtures.HASHING.encode(review);
            assertTrue(appendReview(connection, review, encodedReview));
            assertFalse(appendReview(connection, review, encodedReview));

            assertEquals(1, count(connection, "agent_exploratory_plans"));
            assertEquals(1, count(connection, "agent_exploratory_runs"));
            assertEquals(1, count(connection, "agent_exploratory_findings"));
            assertEquals(1, count(connection, "agent_exploratory_human_reviews"));
            assertSqlState(() -> execute(connection,
                "UPDATE agent_exploratory_runs SET state = 'POLICY_STOPPED' WHERE run_id = '"
                    + run.runId() + "'"), "23514");
            assertSqlState(() -> execute(connection,
                "DELETE FROM agent_exploratory_human_reviews WHERE review_id = '"
                    + review.claim().reviewId() + "'"), "23514");
        }
    }

    private boolean appendPlan(
        Connection connection,
        ExplorationPlan plan,
        ExploratoryHashing.EncodedDocument encoded
    ) throws SQLException {
        return appendPlan(connection, plan, plan.planId(), encoded);
    }

    private boolean appendPlan(
        Connection connection,
        ExplorationPlan plan,
        UUID planId,
        ExploratoryHashing.EncodedDocument encoded
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash, created_new FROM append_agent_exploratory_plan(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, plan.journeyId());
            statement.setObject(2, planId);
            statement.setObject(3, plan.scope().workspaceId());
            statement.setObject(4, plan.scope().taskBoardId());
            statement.setObject(5, plan.scope().taskId());
            statement.setString(6, plan.idempotencyKey());
            statement.setString(7, plan.policyVersion());
            statement.setString(8, plan.planHash());
            statement.setString(9, encoded.documentHash());
            statement.setString(10, encoded.json());
            statement.setObject(11, OffsetDateTime.ofInstant(plan.createdAt(), ZoneOffset.UTC));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(plan.planHash(), result.getString(1).trim());
                return result.getBoolean(2);
            }
        }
    }

    private boolean appendRun(
        Connection connection,
        ExplorationRun run,
        ExploratoryHashing.EncodedDocument encoded
    ) throws SQLException {
        return appendRun(connection, run.runId(), run.idempotencyKey(), run.runHash(), encoded.json(),
            encoded.documentHash(), run);
    }

    private boolean appendRun(
        Connection connection,
        UUID runId,
        String idempotencyKey,
        String runHash,
        String json,
        String documentHash,
        ExplorationRun source
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash, created_new FROM append_agent_exploratory_run(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, runId);
            statement.setObject(2, source.journeyId());
            statement.setObject(3, source.scope().workspaceId());
            statement.setObject(4, source.planId());
            statement.setString(5, idempotencyKey);
            statement.setString(6, source.state().name());
            statement.setString(7, source.planHash());
            statement.setString(8, source.actionPlanHash());
            statement.setString(9, source.traceHash());
            statement.setInt(10, source.trace().size());
            statement.setString(11, runHash);
            statement.setString(12, documentHash);
            statement.setString(13, json);
            statement.setObject(14, OffsetDateTime.ofInstant(source.startedAt(), ZoneOffset.UTC));
            statement.setObject(15, OffsetDateTime.ofInstant(source.finishedAt(), ZoneOffset.UTC));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(runHash, result.getString(1).trim());
                return result.getBoolean(2);
            }
        }
    }

    private void assertCompletedWithoutEvidenceRejected(
        Connection connection,
        ExplorationRun run,
        ExploratoryHashing.EncodedDocument encoded
    ) throws Exception {
        UUID badRunId = UUID.fromString("70000000-0000-0000-0000-000000000099");
        String badRunHash = ExploratoryTestFixtures.sha("bad-run");
        String badKey = ExploratoryHashing.runKey(
            badRunId, run.scope(), run.journeyId(), run.planHash());
        ObjectNode json = (ObjectNode) ExploratoryTestFixtures.MAPPER.readTree(encoded.json());
        json.put("runId", badRunId.toString());
        json.put("runHash", badRunHash);
        json.put("idempotencyKey", badKey);
        ArrayNode trace = (ArrayNode) json.get("trace");
        for (int index = 0; index < trace.size(); index++) {
            ((ArrayNode) trace.get(index).at("/receipt/claim/artifacts")).removeAll();
        }
        String document = ExploratoryTestFixtures.MAPPER.writeValueAsString(json);
        String documentHash = ExploratoryTestFixtures.sha(document);

        assertSqlState(() -> appendRun(
            connection, badRunId, badKey, badRunHash, document, documentHash, run), "23514");
    }

    private void assertRawBrowserInputRejected(
        Connection connection,
        ExplorationRun run,
        ExploratoryHashing.EncodedDocument encoded
    ) throws Exception {
        UUID badRunId = UUID.fromString("70000000-0000-0000-0000-000000000098");
        String badRunHash = ExploratoryTestFixtures.sha("raw-input-run");
        String badKey = ExploratoryHashing.runKey(
            badRunId, run.scope(), run.journeyId(), run.planHash());
        ObjectNode json = (ObjectNode) ExploratoryTestFixtures.MAPPER.readTree(encoded.json());
        json.put("runId", badRunId.toString());
        json.put("runHash", badRunHash);
        json.put("idempotencyKey", badKey);
        ((ObjectNode) json.at("/trace/0/intent/input")).put("raw", "forbidden-test-value");
        String document = ExploratoryTestFixtures.MAPPER.writeValueAsString(json);
        String documentHash = ExploratoryTestFixtures.sha(document);

        assertSqlState(() -> appendRun(
            connection, badRunId, badKey, badRunHash, document, documentHash, run), "23514");
    }

    private boolean appendFindings(
        Connection connection,
        FindingPackage findings,
        ExploratoryHashing.EncodedDocument encoded
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash, created_new FROM append_agent_exploratory_findings(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, findings.packageId());
            statement.setObject(2, findings.journeyId());
            statement.setObject(3, findings.runId());
            statement.setObject(4, findings.scope().workspaceId());
            statement.setString(5, findings.idempotencyKey());
            statement.setString(6, findings.state().name());
            statement.setString(7, findings.runHash());
            statement.setString(8, findings.traceHash());
            statement.setString(9, findings.packageHash());
            statement.setString(10, encoded.documentHash());
            statement.setString(11, encoded.json());
            statement.setObject(12, OffsetDateTime.ofInstant(findings.createdAt(), ZoneOffset.UTC));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(findings.packageHash(), result.getString(1).trim());
                return result.getBoolean(2);
            }
        }
    }

    private boolean appendReview(
        Connection connection,
        VerifiedHumanReview review,
        ExploratoryHashing.EncodedDocument encoded
    ) throws SQLException {
        HumanReviewClaim claim = review.claim();
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_hash, created_new FROM append_agent_exploratory_human_review(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, claim.reviewId());
            statement.setObject(2, claim.packageId());
            statement.setObject(3, claim.journeyId());
            statement.setObject(4, claim.runId());
            statement.setObject(5, claim.scope().workspaceId());
            statement.setString(6, review.idempotencyKey());
            statement.setString(7, claim.packageHash());
            statement.setString(8, claim.runHash());
            statement.setString(9, review.reviewHash());
            statement.setString(10, claim.serverReceiptId());
            statement.setString(11, encoded.documentHash());
            statement.setString(12, encoded.json());
            statement.setObject(13, OffsetDateTime.ofInstant(claim.reviewedAt(), ZoneOffset.UTC));
            statement.setObject(14, OffsetDateTime.ofInstant(review.verifiedAt(), ZoneOffset.UTC));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(review.reviewHash(), result.getString(1).trim());
                return result.getBoolean(2);
            }
        }
    }

    private void seedWorkspace(Connection connection, Scope scope) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement(
            "INSERT INTO agent_runtime_task_boards(id, name) VALUES (?, 'ORCH-414')")) {
            board.setObject(1, scope.taskBoardId());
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
                ) VALUES (?, ?, ?, 'READY', '/repo', '/worktree', 'main', 'codex/orch-414',
                    'safe', 'fingerprint', 'READY', '{}')
                """)) {
            workspace.setObject(1, scope.workspaceId());
            workspace.setObject(2, scope.taskBoardId());
            workspace.setObject(3, scope.taskId());
            workspace.executeUpdate();
        }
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

    private Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private long count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertTrue(result.next());
            return result.getLong(1);
        }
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
