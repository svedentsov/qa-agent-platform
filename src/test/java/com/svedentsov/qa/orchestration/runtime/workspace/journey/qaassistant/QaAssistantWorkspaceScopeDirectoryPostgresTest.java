package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class QaAssistantWorkspaceScopeDirectoryPostgresTest {

    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final UUID PROJECT_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000001");
    private static final UUID SESSION_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000002");
    private static final UUID COMPLETE_BOARD_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000010");
    private static final UUID COMPLETE_TASK_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000011");
    private static final UUID COMPLETE_WORKSPACE_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000012");
    private static final UUID OTHER_BOARD_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000020");
    private static final UUID OTHER_TASK_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000021");
    private static final UUID MISMATCHED_WORKSPACE_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000022");
    private static final UUID INCOMPLETE_BOARD_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000030");
    private static final UUID INCOMPLETE_TASK_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000031");
    private static final UUID INCOMPLETE_WORKSPACE_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000032");
    private static final UUID UNLINKED_WORKSPACE_ID = UUID.fromString(
        "41900000-0000-4000-8000-000000000040");

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void listsAndResolvesOnlyCompleteConsistentBoardTaskScopes() throws Exception {
        try (Connection connection = connection()) {
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");

            insertBoard(connection, COMPLETE_BOARD_ID, "tenant-419", PROJECT_ID, SESSION_ID);
            insertTask(connection, COMPLETE_TASK_ID, COMPLETE_BOARD_ID);
            insertWorkspace(connection, COMPLETE_WORKSPACE_ID, COMPLETE_BOARD_ID,
                COMPLETE_TASK_ID, "Полная рабочая задача");

            insertBoard(connection, OTHER_BOARD_ID, "tenant-419", PROJECT_ID, SESSION_ID);
            insertTask(connection, OTHER_TASK_ID, OTHER_BOARD_ID);
            insertWorkspace(connection, MISMATCHED_WORKSPACE_ID, COMPLETE_BOARD_ID,
                OTHER_TASK_ID, "Задача из другой доски");

            insertBoard(connection, INCOMPLETE_BOARD_ID, null, PROJECT_ID, SESSION_ID);
            insertTask(connection, INCOMPLETE_TASK_ID, INCOMPLETE_BOARD_ID);
            insertWorkspace(connection, INCOMPLETE_WORKSPACE_ID, INCOMPLETE_BOARD_ID,
                INCOMPLETE_TASK_ID, "Доска без организации");

            insertWorkspace(connection, UNLINKED_WORKSPACE_ID, null, null,
                "Окружение без доски и задачи");
        }

        QaAssistantWorkspaceScopeDirectory directory =
            new QaAssistantWorkspaceScopeDirectory(databaseClient());
        List<QaAssistantWorkspaceScopeDirectory.WorkspaceScopeOption> options =
            directory.list().collectList().block(WAIT);

        assertEquals(1, options.size());
        QaAssistantWorkspaceScopeDirectory.WorkspaceScopeOption option = options.get(0);
        assertEquals(COMPLETE_WORKSPACE_ID, option.workspaceId());
        assertEquals("tenant-419", option.tenantId());
        assertEquals(PROJECT_ID, option.projectId());
        assertEquals(SESSION_ID, option.sessionId());
        assertEquals("Полная рабочая задача", option.taskTitle());

        QaAssistantContracts.AssistantScope resolved =
            directory.resolve(COMPLETE_WORKSPACE_ID).block(WAIT);
        assertEquals(option.scope(), resolved);
        assertUnresolvable(directory, MISMATCHED_WORKSPACE_ID);
        assertUnresolvable(directory, INCOMPLETE_WORKSPACE_ID);
        assertUnresolvable(directory, UNLINKED_WORKSPACE_ID);
    }

    private void assertUnresolvable(
        QaAssistantWorkspaceScopeDirectory directory,
        UUID workspaceId
    ) {
        RuntimeException failure = assertThrows(RuntimeException.class, () ->
            directory.resolve(workspaceId).block(WAIT));
        assertTrue(hasMessage(failure, "QA_ASSISTANT_WORKSPACE_SCOPE_NOT_FOUND"));
    }

    private boolean hasMessage(Throwable failure, String expected) {
        Throwable current = failure;
        while (current != null) {
            if (current.getMessage() != null && current.getMessage().contains(expected)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private void insertBoard(
        Connection connection,
        UUID boardId,
        String tenantId,
        UUID projectId,
        UUID sessionId
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            INSERT INTO agent_runtime_task_boards(
                id, tenant_id, project_id, workspace_id, session_id, name
            ) VALUES (?, ?, ?, NULL, ?, 'QA assistant scope test')
            """)) {
            statement.setObject(1, boardId);
            if (tenantId == null) statement.setNull(2, Types.VARCHAR);
            else statement.setString(2, tenantId);
            if (projectId == null) statement.setNull(3, Types.OTHER);
            else statement.setObject(3, projectId);
            if (sessionId == null) statement.setNull(4, Types.OTHER);
            else statement.setObject(4, sessionId);
            statement.executeUpdate();
        }
    }

    private void insertTask(Connection connection, UUID taskId, UUID boardId)
        throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            INSERT INTO agent_runtime_tasks(id, board_id, status)
            VALUES (?, ?, 'SUCCEEDED')
            """)) {
            statement.setObject(1, taskId);
            statement.setObject(2, boardId);
            statement.executeUpdate();
        }
    }

    private void insertWorkspace(
        Connection connection,
        UUID workspaceId,
        UUID boardId,
        UUID taskId,
        String title
    ) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
            INSERT INTO agent_task_workspaces(
                id, task_board_id, task_id, task_title, status, repo_root,
                worktree_path, base_ref, branch_name, runtime_mode_id,
                runtime_mode_fingerprint, runtime_profile_status,
                runtime_profile_json
            ) VALUES (?, ?, ?, ?, 'READY', '/repo', ?, 'main', ?,
                'AGENT_DEFAULT', 'scope-test', 'FROZEN', '{}')
            """)) {
            statement.setObject(1, workspaceId);
            if (boardId == null) statement.setNull(2, Types.OTHER);
            else statement.setObject(2, boardId);
            if (taskId == null) statement.setNull(3, Types.OTHER);
            else statement.setObject(3, taskId);
            statement.setString(4, title);
            statement.setString(5, "/worktrees/" + workspaceId);
            statement.setString(6, "local-operator/" + workspaceId);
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

    private void apply(Connection connection, String migration) throws Exception {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(
            "db/migration/" + migration)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + migration);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
