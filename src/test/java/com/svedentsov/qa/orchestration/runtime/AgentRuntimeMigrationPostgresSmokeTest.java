package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class AgentRuntimeMigrationPostgresSmokeTest {

    private static final List<String> RUNTIME_MIGRATIONS = List.of(
            "V300__Create_agent_runtime_task_board.sql",
            "V301__Create_agent_runtime_update_proposals.sql",
            "V302__Add_agent_session_memory_vector_indexes.sql",
            "V303__Create_agent_runtime_trajectories.sql",
            "V304__Create_agent_session_lifecycle.sql",
            "V333__Expand_agent_runtime_trajectory_statuses.sql"
    );

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void runtimeMigrationsApplyOnCleanAndExistingSchema() throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        )) {
            createPrerequisiteVectorStore(connection);

            applyRuntimeMigrations(connection);
            assertRuntimeSchema(connection);

            applyRuntimeMigrations(connection);
            assertRuntimeSchema(connection);
            assertSingleConstraint(connection, "chk_agent_runtime_tasks_status");
            assertSingleConstraint(connection, "chk_agent_runtime_tasks_capability_profile");
            assertSingleConstraint(connection, "chk_agent_runtime_update_proposals_type");
            assertSingleConstraint(connection, "chk_agent_runtime_update_proposals_status");
            assertSingleConstraint(connection, "chk_agent_runtime_trajectories_status");
            assertSingleConstraint(connection, "chk_agent_session_lifecycle_status");
            assertTrajectoryStatusesAccepted(connection);
        }
    }

    private void createPrerequisiteVectorStore(Connection connection) throws SQLException {
        execute(connection, """
                CREATE TABLE IF NOT EXISTS vector_store
                (
                    id UUID PRIMARY KEY,
                    metadata JSONB NOT NULL DEFAULT '{}'::jsonb
                )
                """);
    }

    private void applyRuntimeMigrations(Connection connection) throws SQLException {
        for (String migration : RUNTIME_MIGRATIONS) {
            for (String statement : splitStatements(migration(migration))) {
                execute(connection, statement);
            }
        }
    }

    private void assertRuntimeSchema(Connection connection) throws SQLException {
        assertRelationExists(connection, "agent_runtime_task_boards");
        assertRelationExists(connection, "agent_runtime_tasks");
        assertRelationExists(connection, "agent_runtime_task_leases");
        assertRelationExists(connection, "agent_runtime_update_proposals");
        assertRelationExists(connection, "agent_runtime_trajectories");
        assertRelationExists(connection, "agent_session_lifecycle");
        assertRelationExists(connection, "idx_agent_runtime_task_boards_scope");
        assertRelationExists(connection, "idx_agent_runtime_tasks_board_status");
        assertRelationExists(connection, "idx_agent_runtime_update_proposals_session_status");
        assertRelationExists(connection, "idx_vector_store_agent_session_memory_session");
        assertRelationExists(connection, "idx_agent_runtime_trajectories_session_created");
        assertRelationExists(connection, "idx_agent_session_lifecycle_status_updated");
    }

    private void assertRelationExists(Connection connection, String name) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT to_regclass('public." + name + "') IS NOT NULL")) {
            assertThat(result.next()).isTrue();
            assertThat(result.getBoolean(1))
                    .as("relation %s exists", name)
                    .isTrue();
        }
    }

    private void assertSingleConstraint(Connection connection, String name) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COUNT(*) FROM pg_constraint WHERE conname = '" + name + "'"
             )) {
            assertThat(result.next()).isTrue();
            assertThat(result.getInt(1))
                    .as("constraint %s count", name)
                    .isEqualTo(1);
        }
    }

    private void assertTrajectoryStatusesAccepted(Connection connection) throws SQLException {
        List<String> statuses = new ArrayList<>();
        for (AgentRuntimeStatus status : AgentRuntimeStatus.values()) {
            statuses.add(status.name());
        }
        statuses.add("FALLBACK");
        statuses.add("RECOVERABLE_FAILURE");
        for (String status : statuses) {
            execute(connection, """
                    INSERT INTO agent_runtime_trajectories (id, session_id, assistant_message_id, status)
                    VALUES ('%s', '%s', '%s', '%s')
                    """.formatted(
                    java.util.UUID.randomUUID(),
                    java.util.UUID.randomUUID(),
                    java.util.UUID.randomUUID(),
                    status
            ));
        }
    }

    private void execute(Connection connection, String statementText) throws SQLException {
        String sql = statementText == null ? "" : statementText.trim();
        if (sql.isBlank()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean dollarQuoted = false;
        boolean singleQuoted = false;
        for (int index = 0; index < sql.length(); index++) {
            if (!singleQuoted && index + 1 < sql.length() && sql.charAt(index) == '$' && sql.charAt(index + 1) == '$') {
                dollarQuoted = !dollarQuoted;
                current.append("$$");
                index++;
                continue;
            }
            char currentChar = sql.charAt(index);
            if (!dollarQuoted && currentChar == '\'') {
                current.append(currentChar);
                if (singleQuoted && index + 1 < sql.length() && sql.charAt(index + 1) == '\'') {
                    current.append('\'');
                    index++;
                    continue;
                }
                singleQuoted = !singleQuoted;
                continue;
            }
            if (currentChar == ';' && !dollarQuoted && !singleQuoted) {
                statements.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(currentChar);
        }
        if (!current.isEmpty()) {
            statements.add(current.toString());
        }
        return statements;
    }

    private String migration(String name) {
        String path = "/db/migration/" + name;
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            assertThat(stream)
                    .as("migration resource %s", path)
                    .isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Не удалось прочитать миграцию " + path, error);
        }
    }
}
