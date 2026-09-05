package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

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

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class QaAssistantPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void scopePlanAndOfficialProgressSurviveReconnectAsAnImmutableJournal() throws Exception {
        QaAssistantTestFixtures.InMemoryRepository memory =
            new QaAssistantTestFixtures.InMemoryRepository();
        QaAssistantTestFixtures.FakeLauncher launcher =
            new QaAssistantTestFixtures.FakeLauncher();
        QaAssistantService service = QaAssistantTestFixtures.service(memory, launcher);
        AssistantSessionSnapshot ready = QaAssistantTestFixtures.ready(
            service, QaIntent.J5_API_ACCESS_SECURITY
        );
        AssistantSessionSnapshot running = service.startRun(
            QaAssistantTestFixtures.startCommand(ready, true, true)
        ).block();
        launcher.finished = true;
        service.synchronizeRun(new SynchronizeRunCommand(
            running.scope(), running.activeRun().orElseThrow().runId(),
            "j8-sync", QaAssistantTestFixtures.NOW.plusSeconds(20)
        )).block();
        List<AssistantSessionSnapshot> snapshots = memory.history
            .get(QaAssistantTestFixtures.scope().sessionId());

        try (Connection connection = connection()) {
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V371__Create_qa_assistant_journal.sql");
            seedWorkspace(connection, QaAssistantTestFixtures.scope());

            for (AssistantSessionSnapshot snapshot : snapshots) {
                assertTrue(append(connection, snapshot, snapshot.snapshotHash()));
                assertFalse(append(connection, snapshot, snapshot.snapshotHash()));
            }
            assertEquals(4, count(connection));
            assertSqlState(() -> append(
                connection, snapshots.getFirst(), QaAssistantTestFixtures.sha("changed")
            ), "23505");
            assertSqlState(() -> append(
                connection, snapshots.getFirst(), snapshots.getFirst().snapshotHash(),
                "another-tenant"
            ), "23505");
            assertFalse(booleanQuery(connection, """
                SELECT agent_qa_assistant_transition_allowed(
                    'AWAITING_CLARIFICATION', 'RUNNING', 'RUN_STARTED'
                )
                """));
            assertSqlState(() -> execute(connection, """
                UPDATE agent_qa_assistant_journal
                SET state = 'PLANNING'
                WHERE session_id = '%s' AND sequence = 4
                """.formatted(QaAssistantTestFixtures.scope().sessionId())), "23514");
            assertSqlState(() -> execute(connection, """
                DELETE FROM agent_qa_assistant_journal
                WHERE session_id = '%s' AND sequence = 1
                """.formatted(QaAssistantTestFixtures.scope().sessionId())), "23514");
        }
    }

    private boolean append(
        Connection connection,
        AssistantSessionSnapshot snapshot,
        String snapshotHash
    ) throws SQLException {
        return append(connection, snapshot, snapshotHash, snapshot.scope().tenantId());
    }

    private boolean append(
        Connection connection,
        AssistantSessionSnapshot snapshot,
        String snapshotHash,
        String tenantId
    ) throws SQLException {
        QaAssistantCodec.Encoded encoded = new QaAssistantCodec(
            QaAssistantTestFixtures.MAPPER
        ).encode(snapshot);
        try (PreparedStatement statement = connection.prepareStatement("""
            SELECT stored_hash, stored_sequence, created_new
            FROM append_agent_qa_assistant_journal(
                ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
            )
            """)) {
            statement.setObject(1, snapshot.scope().sessionId());
            statement.setLong(2, snapshot.sequence());
            statement.setString(3, tenantId);
            statement.setObject(4, snapshot.scope().projectId());
            statement.setObject(5, snapshot.scope().workspaceId());
            statement.setString(6, snapshot.scope().scopeHash());
            statement.setString(7, snapshot.intent().name());
            statement.setString(8, snapshot.state().name());
            statement.setString(9, snapshot.eventType().name());
            statement.setString(10, snapshot.previousSnapshotHash());
            setOptional(statement, 11, snapshot.latestPlan().map(AssistantPlan::planHash));
            setOptional(statement, 12, snapshot.latestPlan().map(item -> item.status().name()));
            setOptional(statement, 13, snapshot.latestPlan().map(item -> item.risk().name()));
            setOptionalUuid(statement, 14, snapshot.activeRun().map(AssistantRun::runId));
            setOptional(statement, 15, snapshot.activeRun().map(item -> item.status().name()));
            setOptional(statement, 16, snapshot.activeRun()
                .flatMap(AssistantRun::outcome).map(Enum::name));
            setOptional(statement, 17, snapshot.activeRun().map(AssistantRun::runHash));
            statement.setString(18, snapshot.lastIdempotencyKey());
            statement.setString(19, snapshot.lastCommandHash());
            statement.setString(20, snapshotHash);
            statement.setString(21, encoded.hash());
            statement.setString(22, encoded.json());
            statement.setObject(23, OffsetDateTime.ofInstant(snapshot.createdAt(), ZoneOffset.UTC));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(snapshot.snapshotHash(), result.getString(1).trim());
                assertEquals(snapshot.sequence(), result.getLong(2));
                return result.getBoolean(3);
            }
        }
    }

    private void setOptional(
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

    private void setOptionalUuid(
        PreparedStatement statement,
        int index,
        Optional<UUID> value
    ) throws SQLException {
        if (value.isPresent()) {
            statement.setObject(index, value.orElseThrow());
        } else {
            statement.setNull(index, Types.OTHER);
        }
    }

    private void seedWorkspace(Connection connection, AssistantScope scope) throws SQLException {
        UUID boardId = UUID.fromString("41800000-0000-0000-0000-000000000010");
        UUID taskId = UUID.fromString("41800000-0000-0000-0000-000000000011");
        try (PreparedStatement board = connection.prepareStatement("""
            INSERT INTO agent_runtime_task_boards(
                id, tenant_id, project_id, workspace_id, session_id, name
            ) VALUES (?, ?, ?, ?, ?, 'ORCH-418')
            """)) {
            board.setObject(1, boardId);
            board.setString(2, scope.tenantId());
            board.setObject(3, scope.projectId());
            board.setString(4, scope.workspaceId().toString());
            board.setObject(5, scope.sessionId());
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
            ) VALUES (?, ?, ?, 'READY', '/repo', '/worktree', 'main', 'local-operator/orch-418',
                'safe', 'fingerprint', 'READY', '{}')
            """)) {
            workspace.setObject(1, scope.workspaceId());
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
                 "SELECT COUNT(*) FROM agent_qa_assistant_journal")) {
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
