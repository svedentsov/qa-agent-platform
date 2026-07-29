package com.svedentsov.qa.orchestration.runtime.source;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class ChatDeletionBindingCascadeMigrationPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("chat_binding_cascade")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void createSchema() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, "CREATE TABLE chat_sessions(session_id UUID PRIMARY KEY)");
            execute(connection, """
                    CREATE TABLE agent_session_artifact_bindings(
                        binding_id UUID PRIMARY KEY,
                        session_id UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
                        branch_id UUID NOT NULL,
                        turn_id UUID NOT NULL,
                        source_id UUID NOT NULL,
                        version_id UUID NOT NULL,
                        owner_id VARCHAR(255) NOT NULL,
                        tenant_id VARCHAR(120),
                        project_id UUID,
                        space_id UUID,
                        access_scope VARCHAR(20) NOT NULL,
                        binding_type VARCHAR(20) NOT NULL,
                        alias_at_bind_time VARCHAR(1024) NOT NULL,
                        bound_by VARCHAR(20) NOT NULL,
                        bound_by_actor_id VARCHAR(255),
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_session_artifact_binding_origins(
                        binding_id UUID NOT NULL
                            REFERENCES agent_session_artifact_bindings(binding_id) ON DELETE RESTRICT,
                        origin_type VARCHAR(32) NOT NULL,
                        origin_id UUID NOT NULL,
                        PRIMARY KEY (binding_id, origin_type, origin_id)
                    )
                    """);
            execute(connection, """
                    CREATE OR REPLACE FUNCTION reject_agent_session_binding_identity_mutation()
                    RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        RETURN NEW;
                    END $$;
                    CREATE TRIGGER trg_agent_session_binding_identity_immutable
                        BEFORE UPDATE ON agent_session_artifact_bindings
                        FOR EACH ROW
                        EXECUTE FUNCTION reject_agent_session_binding_identity_mutation()
                    """);
            execute(connection, """
                    CREATE OR REPLACE FUNCTION reject_agent_session_binding_origin_mutation()
                    RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'agent session binding origins are append-only'
                            USING ERRCODE = '23514';
                    END $$;
                    CREATE TRIGGER trg_agent_session_binding_origin_append_only
                        BEFORE UPDATE OR DELETE ON agent_session_artifact_binding_origins
                        FOR EACH ROW
                        EXECUTE FUNCTION reject_agent_session_binding_origin_mutation()
                    """);
            applyMigration(connection);
        }
    }

    @BeforeEach
    void clearTables() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, "TRUNCATE agent_session_artifact_binding_origins, "
                    + "agent_session_artifact_bindings, chat_sessions CASCADE");
        }
    }

    @Test
    void wholeChatDeleteCascadesButDirectLineageDeletesRemainForbidden() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID bindingId = UUID.randomUUID();
        try (Connection connection = connection()) {
            insertFixture(connection, sessionId, bindingId);

            assertThatThrownBy(() -> execute(connection, """
                    DELETE FROM agent_session_artifact_binding_origins
                     WHERE binding_id = '%s'
                    """.formatted(bindingId)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");

            assertThatThrownBy(() -> execute(connection, """
                    DELETE FROM agent_session_artifact_bindings
                     WHERE binding_id = '%s'
                    """.formatted(bindingId)))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");

            execute(connection, """
                    DELETE FROM chat_sessions
                     WHERE session_id = '%s'
                    """.formatted(sessionId));

            assertThat(count(connection, "chat_sessions")).isZero();
            assertThat(count(connection, "agent_session_artifact_bindings")).isZero();
            assertThat(count(connection, "agent_session_artifact_binding_origins")).isZero();
        }
    }

    private static void insertFixture(Connection connection, UUID sessionId, UUID bindingId) throws SQLException {
        execute(connection, "INSERT INTO chat_sessions(session_id) VALUES ('" + sessionId + "')");
        execute(connection, """
                INSERT INTO agent_session_artifact_bindings(
                    binding_id, session_id, branch_id, turn_id, source_id, version_id,
                    owner_id, access_scope, binding_type, alias_at_bind_time, bound_by
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s',
                    'owner', 'OWNER', 'EXPLICIT', 'fixture.txt', 'USER'
                )
                """.formatted(
                bindingId,
                sessionId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID()
        ));
        execute(connection, """
                INSERT INTO agent_session_artifact_binding_origins(binding_id, origin_type, origin_id)
                VALUES ('%s', 'FILE_METADATA', '%s')
                """.formatted(bindingId, UUID.randomUUID()));
    }

    private static long count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM " + table)) {
            result.next();
            return result.getLong(1);
        }
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void applyMigration(Connection connection) throws SQLException {
        String path = "/db/migration/V490__Allow_chat_deletion_with_source_binding_origins.sql";
        try (InputStream stream = ChatDeletionBindingCascadeMigrationPostgresTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + path);
            }
            execute(connection, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
