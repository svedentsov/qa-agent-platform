package com.svedentsov.qa.orchestration.runtime.source;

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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class SourceRegistryMigrationPostgresSmokeTest {

    private static final String MIGRATION = "/db/migration/V321__Create_agent_source_registry.sql";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform")
            .withUsername("qa")
            .withPassword("qa");

    @Test
    void migrationIsReentrantAndDatabaseEnforcesVersionAndBindingInvariants() throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        )) {
            createPrerequisites(connection);
            applyMigration(connection);
            applyMigration(connection);

            assertRelationExists(connection, "agent_sources");
            assertRelationExists(connection, "agent_source_versions");
            assertRelationExists(connection, "agent_session_artifact_bindings");
            assertRelationExists(connection, "idx_agent_session_bindings_active_branch");

            UUID sessionId = UUID.randomUUID();
            UUID sourceA = UUID.randomUUID();
            UUID sourceB = UUID.randomUUID();
            UUID versionA = UUID.randomUUID();
            UUID versionB = UUID.randomUUID();

            execute(connection, "INSERT INTO chat_sessions(session_id) VALUES ('" + sessionId + "')");
            insertSource(connection, sourceA, "owner-a", "guide-a.pdf");
            insertSource(connection, sourceB, "owner-b", "guide-b.pdf");
            insertVersion(connection, sourceA, versionA, "a".repeat(64), "s3://qa-fixtures/a.pdf");
            insertVersion(connection, sourceB, versionB, "b".repeat(64), "s3://qa-fixtures/b.pdf");

            execute(connection, """
                    UPDATE agent_sources
                    SET current_version_id = '%s'
                    WHERE source_id = '%s'
                    """.formatted(versionA, sourceA));

            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_source_versions
                    SET content_hash = '%s'
                    WHERE version_id = '%s'
                    """.formatted("c".repeat(64), versionA)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("immutable");

            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_source_versions
                    SET status = 'READY', ready_at = now(), updated_at = now()
                    WHERE version_id = '%s'
                    """.formatted(versionA)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("invalid agent source version status transition");

            execute(connection, lifecycleUpdate(versionA, "EXTRACTING", false));
            execute(connection, lifecycleUpdate(versionA, "INDEXING", false));
            execute(connection, lifecycleUpdate(versionA, "READY", true));

            assertThatThrownBy(() -> execute(connection, """
                    UPDATE agent_source_versions
                    SET status = 'QUARANTINED', updated_at = now()
                    WHERE version_id = '%s'
                    """.formatted(versionB)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_agent_source_versions_failure_state");
            execute(connection, """
                    UPDATE agent_source_versions
                    SET status = 'QUARANTINED',
                        failure_code = 'SOURCE_GONE',
                        failure_message = 'Raw object is unavailable',
                        updated_at = now()
                    WHERE version_id = '%s'
                    """.formatted(versionB));
            assertThat(status(connection, versionB)).isEqualTo("QUARANTINED");

            UUID branchId = UUID.randomUUID();
            UUID turnId = UUID.randomUUID();
            execute(connection, insertBinding(sessionId, branchId, turnId, sourceA, versionA, "owner-a"));

            assertThatThrownBy(() -> execute(
                    connection,
                    insertBinding(sessionId, branchId, UUID.randomUUID(), sourceA, versionB, "owner-a")
            ))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("fk_agent_session_artifact_binding_version");

            assertThatThrownBy(() -> execute(
                    connection,
                    insertBinding(sessionId, branchId, UUID.randomUUID(), sourceA, versionA, "other-owner")
            ))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("binding ACL snapshot does not match current agent source scope");

            execute(connection, """
                    UPDATE agent_sources
                    SET owner_id = 'owner-a-restricted', updated_at = now()
                    WHERE source_id = '%s'
                    """.formatted(sourceA));
            assertThat(bindingOwner(connection, turnId)).isEqualTo("owner-a");

            assertThatThrownBy(() -> execute(
                    connection,
                    insertBinding(sessionId, branchId, UUID.randomUUID(), sourceA, versionA, "owner-a")
            ))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("binding ACL snapshot does not match current agent source scope");
            execute(connection, insertBinding(
                    sessionId,
                    branchId,
                    UUID.randomUUID(),
                    sourceA,
                    versionA,
                    "owner-a-restricted"
            ));

            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_sources(
                        source_id, owner_id, access_scope, display_name, normalized_name
                    ) VALUES (
                        gen_random_uuid(), 'owner-c', 'TENANT', 'invalid.pdf', 'invalid.pdf'
                    )
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_agent_sources_scope_reference");

            assertThat(count(connection, "agent_session_artifact_bindings")).isEqualTo(2);
            assertThat(status(connection, versionA)).isEqualTo("READY");
        }
    }

    private void createPrerequisites(Connection connection) throws SQLException {
        execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
        execute(connection, """
                CREATE TABLE IF NOT EXISTS chat_sessions
                (
                    session_id UUID PRIMARY KEY
                )
                """);
    }

    private void insertSource(Connection connection, UUID sourceId, String ownerId, String name) throws SQLException {
        execute(connection, """
                INSERT INTO agent_sources(
                    source_id, owner_id, access_scope, display_name, normalized_name
                ) VALUES (
                    '%s', '%s', 'OWNER', '%s', '%s'
                )
                """.formatted(sourceId, ownerId, name, name));
    }

    private void insertVersion(
            Connection connection,
            UUID sourceId,
            UUID versionId,
            String contentHash,
            String storageUri
    ) throws SQLException {
        execute(connection, """
                INSERT INTO agent_source_versions(
                    version_id,
                    source_id,
                    version_number,
                    content_hash,
                    storage_uri,
                    mime_type,
                    content_size_bytes
                ) VALUES (
                    '%s', '%s', 1, '%s', '%s', 'application/pdf', 42
                )
                """.formatted(versionId, sourceId, contentHash, storageUri));
    }

    private String lifecycleUpdate(UUID versionId, String status, boolean ready) {
        return """
                UPDATE agent_source_versions
                SET status = '%s', updated_at = now(), ready_at = %s
                WHERE version_id = '%s'
                """.formatted(status, ready ? "now()" : "NULL", versionId);
    }

    private String insertBinding(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID sourceId,
            UUID versionId,
            String ownerId
    ) {
        return """
                INSERT INTO agent_session_artifact_bindings(
                    session_id,
                    branch_id,
                    turn_id,
                    source_id,
                    version_id,
                    owner_id,
                    access_scope,
                    binding_type,
                    alias_at_bind_time,
                    bound_by
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s', 'OWNER', 'EXPLICIT', 'guide.pdf', 'USER'
                )
                """.formatted(sessionId, branchId, turnId, sourceId, versionId, ownerId);
    }

    private String bindingOwner(Connection connection, UUID turnId) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT owner_id
                     FROM agent_session_artifact_bindings
                     WHERE turn_id = '%s'
                     """.formatted(turnId))) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private String status(Connection connection, UUID versionId) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT status
                     FROM agent_source_versions
                     WHERE version_id = '%s'
                     """.formatted(versionId))) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private int count(Connection connection, String relation) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + relation)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private void assertRelationExists(Connection connection, String relation) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT to_regclass('public." + relation + "') IS NOT NULL"
             )) {
            assertThat(result.next()).isTrue();
            assertThat(result.getBoolean(1)).as("relation %s exists", relation).isTrue();
        }
    }

    private void applyMigration(Connection connection) throws SQLException {
        for (String statement : splitStatements(resource())) {
            execute(connection, statement);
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
            if (!singleQuoted
                    && index + 1 < sql.length()
                    && sql.charAt(index) == '$'
                    && sql.charAt(index + 1) == '$') {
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

    private String resource() {
        try (InputStream stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).as("migration resource %s", MIGRATION).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + MIGRATION, error);
        }
    }
}
