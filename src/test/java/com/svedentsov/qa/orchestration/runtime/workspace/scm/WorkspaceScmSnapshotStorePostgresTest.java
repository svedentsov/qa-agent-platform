package com.svedentsov.qa.orchestration.runtime.workspace.scm;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class WorkspaceScmSnapshotStorePostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("qa_agent_platform")
        .withUsername("qa")
        .withPassword("qa");

    @Test
    void storesExactSnapshotOnceAndDatabaseRejectsMutation() throws Exception {
        UUID boardId = UUID.randomUUID();
        UUID workspaceId = UUID.randomUUID();
        try (Connection connection = jdbcConnection()) {
            apply(connection, "V300__Create_agent_runtime_task_board.sql");
            apply(connection, "V315__Create_agent_task_workspaces.sql");
            apply(connection, "V357__Create_workspace_scm_snapshots.sql");
            seedWorkspace(connection, boardId, workspaceId);
        }

        String r2dbcUrl = "r2dbc:postgresql://" + postgres.getUsername() + ":" + postgres.getPassword()
            + "@" + postgres.getHost() + ":" + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)
            + "/" + postgres.getDatabaseName();
        WorkspaceScmSnapshotStore store = new WorkspaceScmSnapshotStore(
            DatabaseClient.create(ConnectionFactories.get(r2dbcUrl)),
            new ObjectMapper(),
            namespace -> UUID.randomUUID()
        );
        WorkspaceScmSnapshot snapshot = snapshot(workspaceId);

        UUID first = store.append(snapshot).block(Duration.ofSeconds(10));
        UUID repeated = store.append(snapshot).block(Duration.ofSeconds(10));

        assertThat(first).isNotNull().isEqualTo(repeated);
        try (Connection connection = jdbcConnection()) {
            assertThat(count(connection, snapshot.snapshotHash())).isEqualTo(1);
            assertThatThrownBy(() -> execute(connection,
                "UPDATE agent_task_workspace_scm_snapshots SET upstream_reason='TAMPERED' "
                    + "WHERE snapshot_id='" + first + "'"))
                .isInstanceOf(SQLException.class)
                .satisfies(error -> assertThat(((SQLException) error).getSQLState()).isEqualTo("23514"));
        }

        WorkspaceScmSnapshot tampered = new WorkspaceScmSnapshot(
            snapshot.workspaceId(), snapshot.repoRoot(), snapshot.worktreePath(), snapshot.baseCommit(),
            "e".repeat(40), snapshot.upstreamRef(), snapshot.upstreamConfigured(), snapshot.uncommittedChanges(),
            snapshot.unpushedCommits(), snapshot.diffHash(), snapshot.gitVersion(), snapshot.observedAt(),
            snapshot.snapshotHash()
        );
        assertThatThrownBy(() -> store.append(tampered).block(Duration.ofSeconds(10)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Отпечаток снимка Git");
    }

    private WorkspaceScmSnapshot snapshot(UUID workspaceId) {
        Instant observedAt = Instant.parse("2026-07-11T12:00:00Z");
        WorkspaceScmSnapshot draft = new WorkspaceScmSnapshot(
            workspaceId, "/repo", "/repo/wt", "a".repeat(40), "b".repeat(40), "origin/main",
            WorkspaceGitFact.known(true, "UPSTREAM_FOUND", observedAt),
            WorkspaceGitFact.known(false, "WORKTREE_CLEAN", observedAt),
            WorkspaceGitFact.known(false, "ALL_COMMITS_PUSHED", observedAt),
            "c".repeat(64), "git version 2.50.0", observedAt, ""
        );
        return new WorkspaceScmSnapshot(
            draft.workspaceId(), draft.repoRoot(), draft.worktreePath(), draft.baseCommit(), draft.headCommit(),
            draft.upstreamRef(), draft.upstreamConfigured(), draft.uncommittedChanges(), draft.unpushedCommits(),
            draft.diffHash(), draft.gitVersion(), draft.observedAt(), draft.computedHash()
        );
    }

    private void seedWorkspace(Connection connection, UUID boardId, UUID workspaceId) throws SQLException {
        try (PreparedStatement board = connection.prepareStatement("""
            INSERT INTO agent_runtime_task_boards(id, tenant_id, project_id, workspace_id, session_id, name)
            VALUES (?, 'tenant-a', ?, ?, ?, 'scm board')
            """)) {
            board.setObject(1, boardId);
            board.setObject(2, UUID.randomUUID());
            board.setString(3, workspaceId.toString());
            board.setObject(4, UUID.randomUUID());
            board.executeUpdate();
        }
        try (PreparedStatement workspace = connection.prepareStatement("""
            INSERT INTO agent_task_workspaces(
                id, task_board_id, task_title, status, repo_root, worktree_path, base_ref, branch_name,
                runtime_mode_id, runtime_mode_fingerprint, runtime_profile_status, runtime_profile_json
            ) VALUES (?, ?, 'scm store', 'READY', '/repo', '/repo/wt', 'HEAD', 'agent/scm',
                      'AGENT_DEFAULT', 'profile-v1', 'FROZEN', '{}')
            """)) {
            workspace.setObject(1, workspaceId);
            workspace.setObject(2, boardId);
            workspace.executeUpdate();
        }
    }

    private void apply(Connection connection, String migration) throws Exception {
        String sql = Files.readString(
            Path.of("src/main/resources/db/migration", migration),
            StandardCharsets.UTF_8
        );
        execute(connection, sql);
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private long count(Connection connection, String snapshotHash) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT COUNT(*) FROM agent_task_workspace_scm_snapshots WHERE snapshot_hash=?")) {
            statement.setString(1, snapshotHash);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }
}
