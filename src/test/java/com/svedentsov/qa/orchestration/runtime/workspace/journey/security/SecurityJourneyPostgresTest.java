package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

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
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class SecurityJourneyPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void exactReplayApprovalExecutionAndAssessmentRemainDurableAndImmutable() throws Exception {
        SecurityJourneySnapshot planned = SecurityJourneyTestFixtures.planned(false);
        SecurityJourneySnapshot approved = SecurityJourneyTestFixtures.approved(false);
        SecurityJourneySnapshot executed = executed(approved);

        try (Connection connection = connection()) {
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V368__Create_openapi_rbac_security_journey.sql");
            seedWorkspace(connection, planned.scope().workspaceId());

            assertTrue(append(connection, planned, planned.snapshotHash()));
            assertFalse(append(connection, planned, planned.snapshotHash()));
            assertSqlState(() -> append(connection, planned, SecurityJourneyTestFixtures.sha("changed")), "23505");

            assertTrue(append(connection, approved, approved.snapshotHash()));
            assertFalse(append(connection, approved, approved.snapshotHash()));
            assertTrue(append(connection, executed, executed.snapshotHash()));
            assertFalse(append(connection, executed, executed.snapshotHash()));

            assertEquals(3, count(connection));
            assertFalse(booleanQuery(connection, """
                SELECT workspace_security_journey_transition_allowed(
                    'PLANNED', 'EXECUTED', 1
                )
                """));
            assertSqlState(() -> execute(connection, """
                UPDATE agent_workspace_security_journey_states
                SET assessment_status = 'PASSED'
                WHERE journey_id = '%s' AND sequence = 3
                """.formatted(executed.journeyId())), "23514");
            assertSqlState(() -> execute(connection, """
                DELETE FROM agent_workspace_security_journey_states
                WHERE journey_id = '%s' AND sequence = 1
                """.formatted(executed.journeyId())), "23514");
        }
    }

    private SecurityJourneySnapshot executed(SecurityJourneySnapshot approved) {
        VerifiedSecurityExecutionReceipt receipt = SecurityJourneyTestFixtures.receipt(
            approved, "", false, List.of()
        );
        SecurityAssessment assessment = new SecurityAssessmentEvaluator(
            new SecurityJourneyProperties()
        ).evaluate(approved, receipt);
        ExecuteCommand command = new ExecuteCommand(
            approved,
            UUID.fromString("41500000-0000-0000-0000-000000000004"),
            receipt.receiptId(), "j5-execute-1", SecurityJourneyTestFixtures.NOW.plusSeconds(6)
        );
        SecurityJourneySnapshot draft = new SecurityJourneySnapshot(
            approved.journeyId(), approved.scope(), 3, JourneyStage.EXECUTED,
            approved.snapshotHash(), approved.sources(), approved.ruleModel(), approved.plan(),
            approved.generatedTests(), approved.environment(), approved.approval(),
            Optional.of(receipt), Optional.of(assessment), command.idempotencyKey(),
            SecurityJourneyHashing.executeCommandHash(command), receipt.verifiedAt(), NO_HASH
        );
        SecurityJourneySnapshot result = SecurityJourneyTestFixtures.withHash(draft);
        SecurityJourneyIntegrity.requireSnapshot(result);
        return result;
    }

    private boolean append(
        Connection connection,
        SecurityJourneySnapshot snapshot,
        String snapshotHash
    ) throws SQLException {
        SecurityJourneyCodec.Encoded encoded = new SecurityJourneyCodec(
            SecurityJourneyTestFixtures.MAPPER
        ).encode(snapshot);
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT stored_hash, stored_sequence, created_new
            FROM append_workspace_security_journey_state(
                ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
            )
            """)) {
            statement.setObject(1, snapshot.journeyId());
            statement.setLong(2, snapshot.sequence());
            statement.setString(3, snapshot.scope().tenantId());
            statement.setString(4, snapshot.scope().projectId());
            statement.setObject(5, snapshot.scope().workspaceId());
            statement.setString(6, snapshot.scope().scopeHash());
            statement.setString(7, snapshot.stage().name());
            statement.setString(8, snapshot.previousSnapshotHash());
            statement.setString(9, snapshot.sources().bundleHash());
            statement.setString(10, snapshot.ruleModel().modelHash());
            statement.setString(11, snapshot.plan().status().name());
            statement.setString(12, snapshot.plan().planHash());
            setNullable(statement, 13, snapshot.generatedTests().map(GeneratedTestBundle::bundleHash));
            statement.setString(14, snapshot.environment().environmentClass().name());
            statement.setString(15, snapshot.environment().environmentHash());
            statement.setInt(16, snapshot.plan().dangerousScenarioIds().size());
            setNullable(statement, 17, snapshot.approval().map(DangerousActionApproval::approvalHash));
            setNullable(statement, 18, snapshot.executionReceipt()
                .map(VerifiedSecurityExecutionReceipt::receiptHash));
            setNullable(statement, 19, snapshot.assessment().map(SecurityAssessment::assessmentHash));
            setNullable(statement, 20, snapshot.assessment().map(item -> item.status().name()));
            statement.setString(21, snapshot.lastIdempotencyKey());
            statement.setString(22, snapshot.lastCommandHash());
            statement.setString(23, snapshotHash);
            statement.setString(24, encoded.hash());
            statement.setString(25, encoded.json());
            statement.setObject(26, OffsetDateTime.ofInstant(snapshot.createdAt(), ZoneOffset.UTC));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(snapshot.snapshotHash(), result.getString(1).trim());
                assertEquals(snapshot.sequence(), result.getLong(2));
                return result.getBoolean(3);
            }
        }
    }

    private void setNullable(
        PreparedStatement statement,
        int index,
        Optional<String> value
    ) throws SQLException {
        if (value.isPresent()) {
            statement.setString(index, value.orElseThrow());
        } else {
            statement.setNull(index, Types.VARCHAR);
        }
    }

    private void seedWorkspace(Connection connection, UUID workspaceId) throws SQLException {
        UUID boardId = UUID.fromString("41500000-0000-0000-0000-000000000010");
        UUID taskId = UUID.fromString("41500000-0000-0000-0000-000000000011");
        try (PreparedStatement board = connection.prepareStatement(
            "INSERT INTO agent_runtime_task_boards(id, name) VALUES (?, 'ORCH-415')")) {
            board.setObject(1, boardId);
            board.executeUpdate();
        }
        try (PreparedStatement task = connection.prepareStatement(
            "INSERT INTO agent_runtime_tasks(id, board_id, status) VALUES (?, ?, 'RUNNING')")) {
            task.setObject(1, taskId);
            task.setObject(2, boardId);
            task.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
            INSERT INTO agent_task_workspaces(
                id, task_board_id, task_id, status, repo_root, worktree_path,
                base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                runtime_profile_status, runtime_profile_json
            ) VALUES (?, ?, ?, 'READY', '/repo', '/worktree', 'main', 'local-operator/orch-415',
                'safe', 'fingerprint', 'READY', '{}')
            """)) {
            workspace.setObject(1, workspaceId);
            workspace.setObject(2, boardId);
            workspace.setObject(3, taskId);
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
        return DriverManager.getConnection(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        );
    }

    private long count(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                 "SELECT COUNT(*) FROM agent_workspace_security_journey_states")) {
            assertTrue(result.next());
            return result.getLong(1);
        }
    }

    private boolean booleanQuery(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {
            assertTrue(result.next());
            return result.getBoolean(1);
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
