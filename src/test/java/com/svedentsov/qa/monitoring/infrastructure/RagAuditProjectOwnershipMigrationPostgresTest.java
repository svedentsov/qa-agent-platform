package com.svedentsov.qa.monitoring.infrastructure;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class RagAuditProjectOwnershipMigrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_rag_scope")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void preservesHistoricalNullsAndRejectsNewUnscopedRows() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            createBaseline(connection);

            UUID legacyAuditId = UUID.randomUUID();
            UUID legacyFeedbackId = UUID.randomUUID();
            insertAudit(connection, legacyAuditId, null);
            insertFeedback(connection, legacyFeedbackId, null);

            executeMigration(connection);

            assertThat(count(connection, "SELECT count(*) FROM rag_audit_log WHERE project_id IS NULL"))
                    .isOne();
            assertThat(count(connection, "SELECT count(*) FROM feedback_log WHERE project_id IS NULL"))
                    .isOne();

            UUID projectId = UUID.randomUUID();
            insertProject(connection, projectId);
            insertAudit(connection, UUID.randomUUID(), projectId);
            insertFeedback(connection, UUID.randomUUID(), projectId);

            assertThatThrownBy(() -> insertAudit(connection, UUID.randomUUID(), null))
                    .isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo("23502"));
            assertThatThrownBy(() -> insertFeedback(connection, UUID.randomUUID(), null))
                    .isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo("23502"));

            UUID unknownProject = UUID.randomUUID();
            assertThatThrownBy(() -> insertAudit(connection, UUID.randomUUID(), unknownProject))
                    .isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo("23503"));
            assertThatThrownBy(() -> insertFeedback(connection, UUID.randomUUID(), unknownProject))
                    .isInstanceOfSatisfying(SQLException.class,
                            error -> assertThat(error.getSQLState()).isEqualTo("23503"));
        }
    }

    private static void createBaseline(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE test_case_projects (id UUID PRIMARY KEY)");
            statement.execute("""
                    CREATE TABLE rag_audit_log (
                        id UUID PRIMARY KEY,
                        request_id TEXT,
                        project_id UUID
                    )
                    """);
            statement.execute("""
                    CREATE TABLE feedback_log (
                        id UUID PRIMARY KEY,
                        request_id TEXT,
                        project_id UUID
                    )
                    """);
        }
    }

    private static void executeMigration(Connection connection) throws IOException, SQLException {
        String migration;
        try (InputStream input = RagAuditProjectOwnershipMigrationTest.class
                .getResourceAsStream("/db/migration/V882__Require_project_scope_for_new_rag_audit_records.sql")) {
            if (input == null) {
                throw new IOException("Migration resource is missing");
            }
            migration = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(migration);
        }
    }

    private static void insertProject(Connection connection, UUID projectId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO test_case_projects(id) VALUES (?)")) {
            statement.setObject(1, projectId);
            statement.executeUpdate();
        }
    }

    private static void insertAudit(Connection connection, UUID id, UUID projectId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO rag_audit_log(id, project_id) VALUES (?, ?)")) {
            statement.setObject(1, id);
            bindProject(statement, projectId);
            statement.executeUpdate();
        }
    }

    private static void insertFeedback(Connection connection, UUID id, UUID projectId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO feedback_log(id, project_id) VALUES (?, ?)")) {
            statement.setObject(1, id);
            bindProject(statement, projectId);
            statement.executeUpdate();
        }
    }

    private static void bindProject(PreparedStatement statement, UUID projectId) throws SQLException {
        if (projectId == null) {
            statement.setNull(2, Types.OTHER);
        } else {
            statement.setObject(2, projectId);
        }
    }

    private static long count(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }
}
