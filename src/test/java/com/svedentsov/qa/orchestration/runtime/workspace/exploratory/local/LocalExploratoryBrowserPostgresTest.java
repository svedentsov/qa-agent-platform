package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.ExploratoryBrowserReceiptLedger.AppendCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local.ExploratoryBrowserReceiptLedger.Operation;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.AllowedOrigin;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserActionKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserScheme;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserSessionClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.OpenSessionRequest;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryHashing;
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
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.ZERO_SHA256;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class LocalExploratoryBrowserPostgresTest {

    private static final Instant NOW = Instant.parse("2026-07-13T10:00:00Z");
    private static final Scope SCOPE = new Scope(
            UUID.fromString("91000000-0000-0000-0000-000000000001"),
            UUID.fromString("91000000-0000-0000-0000-000000000002"),
            UUID.fromString("91000000-0000-0000-0000-000000000003"));

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void appendIsExactReplayOnlyAndTheReceiptSourceIsImmutable() throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ExploratoryHashing hashing = new ExploratoryHashing(mapper);
        LocalBrowserReceiptCodec codec = new LocalBrowserReceiptCodec(mapper);
        OpenSessionRequest request = request(hashing);
        BrowserSessionClaim claim = claim(codec, request,
                LocalBrowserReceiptCodec.stableReceiptId(
                        Operation.OPEN, SCOPE.workspaceId(), request.idempotencyKey()));
        AppendCommand command = codec.encode(Operation.OPEN, request, claim, claim.openedAt());

        try (Connection connection = connection()) {
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V367__Create_exploratory_ui_journey.sql");
            apply(connection, "V391__Create_local_j4_browser_receipts.sql");
            seedWorkspace(connection);

            assertEquals(0, publicExecuteGrants(connection));
            assertTrue(append(connection, command));
            assertFalse(append(connection, command));
            assertEquals(1, count(connection));
            AppendCommand changedTimestamp = new AppendCommand(
                    command.operation(), command.receiptId(), command.workspaceId(),
                    command.journeyId(), command.runId(), command.sessionId(),
                    command.idempotencyKey(), command.requestHash(), command.requestJson(),
                    command.claimHash(), command.claimJson(), command.documentHash(),
                    command.createdAt().plusMillis(1));
            assertSqlState(() -> append(connection, changedTimestamp), "23505");

            UUID conflictingId = UUID.fromString("92000000-0000-0000-0000-000000000099");
            BrowserSessionClaim conflictingClaim = claim(codec, request, conflictingId);
            AppendCommand conflict = codec.encode(
                    Operation.OPEN, request, conflictingClaim, conflictingClaim.openedAt());
            assertSqlState(() -> append(connection, conflict), "23505");

            assertSqlState(() -> directInsert(connection, conflict), "42501");
            assertSqlState(() -> execute(connection, """
                    UPDATE agent_j4_local_browser_receipts
                    SET created_at = created_at
                    """), "23514");
            assertSqlState(() -> execute(connection,
                    "DELETE FROM agent_j4_local_browser_receipts"), "23514");
            assertSqlState(() -> execute(connection,
                    "TRUNCATE agent_j4_local_browser_receipts"), "23514");
        }
    }

    private OpenSessionRequest request(ExploratoryHashing hashing) {
        OpenSessionRequest draft = new OpenSessionRequest(
                SCOPE,
                UUID.fromString("93000000-0000-0000-0000-000000000001"),
                UUID.fromString("93000000-0000-0000-0000-000000000002"),
                UUID.fromString("93000000-0000-0000-0000-000000000003"),
                sha("plan"), sha("action-plan"), "http://127.0.0.1:8080/",
                Duration.ofMinutes(5), NOW.plus(Duration.ofMinutes(5)),
                List.of(new AllowedOrigin(BrowserScheme.HTTP, "127.0.0.1", 8080, false)),
                List.of(BrowserActionKind.READ_PAGE), true, true, true, true,
                "j4-open-postgres-test-key", NOW, ZERO_SHA256);
        return new OpenSessionRequest(
                draft.scope(), draft.journeyId(), draft.planId(), draft.runId(), draft.planHash(),
                draft.actionPlanHash(), draft.startUri(), draft.timebox(), draft.expiresAt(),
                draft.allowedOrigins(), draft.allowedActions(), draft.freshProfileRequired(),
                draft.isolatedStorageRequired(), draft.networkMutationsBlocked(),
                draft.downloadsBlocked(), draft.idempotencyKey(), draft.requestedAt(),
                hashing.openRequestHash(draft));
    }

    private BrowserSessionClaim claim(
            LocalBrowserReceiptCodec codec,
            OpenSessionRequest request,
            UUID receiptId
    ) {
        BrowserSessionClaim draft = new BrowserSessionClaim(
                UUID.fromString("94000000-0000-0000-0000-000000000001"),
                UUID.fromString("94000000-0000-0000-0000-000000000002"),
                request.requestHash(), request.planHash(), "postgres-test-browser",
                true, true, true, true, NOW.plusSeconds(1), request.expiresAt(),
                receiptId.toString(), sha("placeholder:" + receiptId));
        return new BrowserSessionClaim(
                draft.sessionId(), draft.isolationId(), draft.requestHash(), draft.planHash(),
                draft.provider(), draft.freshProfile(), draft.isolatedStorage(),
                draft.networkMutationsBlocked(), draft.downloadsBlocked(), draft.openedAt(),
                draft.expiresAt(), draft.serverReceiptId(),
                codec.claimHash(Operation.OPEN, receiptId, request.requestHash(), draft));
    }

    private boolean append(Connection connection, AppendCommand command) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT stored_receipt_id, created_new
                FROM append_j4_local_browser_receipt(
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setString(1, command.operation().name());
            statement.setObject(2, command.receiptId());
            statement.setObject(3, command.workspaceId());
            statement.setObject(4, command.journeyId());
            statement.setObject(5, command.runId());
            statement.setObject(6, command.sessionId());
            statement.setString(7, command.idempotencyKey());
            statement.setString(8, command.requestHash());
            statement.setString(9, command.requestJson());
            statement.setString(10, command.claimHash());
            statement.setString(11, command.claimJson());
            statement.setString(12, command.documentHash());
            statement.setObject(13, OffsetDateTime.ofInstant(command.createdAt(), ZoneOffset.UTC));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(command.receiptId(), result.getObject(1, UUID.class));
                return result.getBoolean(2);
            }
        }
    }

    private void directInsert(Connection connection, AppendCommand command) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO agent_j4_local_browser_receipts(
                    receipt_id, operation, workspace_id, journey_id, run_id, session_id,
                    idempotency_key, request_hash, request_json, claim_hash, claim_json,
                    document_hash, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, command.receiptId());
            statement.setString(2, command.operation().name());
            statement.setObject(3, command.workspaceId());
            statement.setObject(4, command.journeyId());
            statement.setObject(5, command.runId());
            statement.setObject(6, command.sessionId());
            statement.setString(7, command.idempotencyKey());
            statement.setString(8, command.requestHash());
            statement.setString(9, command.requestJson());
            statement.setString(10, command.claimHash());
            statement.setString(11, command.claimJson());
            statement.setString(12, command.documentHash());
            statement.setObject(13, OffsetDateTime.ofInstant(command.createdAt(), ZoneOffset.UTC));
            statement.executeUpdate();
        }
    }

    private void seedWorkspace(Connection connection) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement(
                "INSERT INTO agent_runtime_task_boards(id, name) VALUES (?, 'ORCH-414-local')")) {
            board.setObject(1, SCOPE.taskBoardId());
            board.executeUpdate();
        }
        try (PreparedStatement task = connection.prepareStatement(
                "INSERT INTO agent_runtime_tasks(id, board_id, status) VALUES (?, ?, 'RUNNING')")) {
            task.setObject(1, SCOPE.taskId());
            task.setObject(2, SCOPE.taskBoardId());
            task.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
                INSERT INTO agent_task_workspaces(
                    id, task_board_id, task_id, status, repo_root, worktree_path,
                    base_ref, branch_name, runtime_mode_id, runtime_mode_fingerprint,
                    runtime_profile_status, runtime_profile_json
                ) VALUES (?, ?, ?, 'READY', '/repo', '/worktree', 'main',
                    'codex/orch-414-local', 'safe', 'fingerprint', 'READY', '{}')
                """)) {
            workspace.setObject(1, SCOPE.workspaceId());
            workspace.setObject(2, SCOPE.taskBoardId());
            workspace.setObject(3, SCOPE.taskId());
            workspace.executeUpdate();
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
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private long count(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COUNT(*) FROM agent_j4_local_browser_receipts")) {
            assertTrue(result.next());
            return result.getLong(1);
        }
    }

    private long publicExecuteGrants(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT COUNT(*)
                FROM information_schema.routine_privileges
                WHERE routine_schema = 'public'
                  AND grantee = 'PUBLIC'
                  AND privilege_type = 'EXECUTE'
                  AND routine_name IN (
                    'append_j4_local_browser_receipt',
                    'guard_j4_local_browser_receipt_insert'
                  )
                """)) {
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getLong(1);
            }
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private void assertSqlState(SqlRunnable action, String expected) {
        SQLException error = assertThrows(SQLException.class, action::run);
        assertEquals(expected, error.getSQLState());
    }

    private static String sha(String value) {
        return LocalBrowserReceiptCodec.sha256(value);
    }

    @FunctionalInterface
    private interface SqlRunnable {
        void run() throws SQLException;
    }
}
