package com.svedentsov.qa.orchestration.runtime.branch;

import com.svedentsov.qa.chat.domain.ChatSessionRepository;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Testcontainers(disabledWithoutDocker = true)
class AgentChatBranchPostgresIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String[] MIGRATIONS = {
            "/db/migration/V321__Create_agent_source_registry.sql",
            "/db/migration/V322__Create_agent_source_ingestion_outbox.sql",
            "/db/migration/V323__Create_agent_source_legacy_origin_lineage.sql",
            "/db/migration/V326__Create_agent_source_file_upload_receipts.sql",
            "/db/migration/V328__Create_agent_chat_branches_and_binding_guards.sql",
            "/db/migration/V331__Persist_agent_chat_branch_turn_lineage.sql",
            "/db/migration/V431__Support_exclusive_chat_prompt_edit_forks.sql"
    };

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_branch")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient database;
    private static TransactionalOperator transactions;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = jdbcConnection()) {
            execute(connection, "CREATE EXTENSION IF NOT EXISTS pgcrypto");
            execute(connection, """
                    CREATE TABLE chat_sessions(
                        session_id UUID PRIMARY KEY,
                        user_name VARCHAR(255) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                        updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            execute(connection, """
                    CREATE TABLE chat_messages(
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        session_id UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
                        parent_id UUID,
                        role VARCHAR(50) NOT NULL,
                        content TEXT NOT NULL DEFAULT '',
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            execute(connection, "ALTER TABLE chat_messages ADD CONSTRAINT fk_test_parent FOREIGN KEY (parent_id) REFERENCES chat_messages(id)");
            for (String migration : MIGRATIONS) {
                execute(connection, resource(migration));
            }
        }

        PostgresqlConnectionFactory factory = new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                        .host(postgres.getHost())
                        .port(postgres.getFirstMappedPort())
                        .database(postgres.getDatabaseName())
                        .username(postgres.getUsername())
                        .password(postgres.getPassword())
                        .build()
        );
        database = DatabaseClient.create(factory);
        transactions = TransactionalOperator.create(new R2dbcTransactionManager(factory));
    }

    @Test
    void forkSwitchReloadAndLateAssistantRemainDurableWithoutInactiveSourceLeakage() {
        UUID session = UUID.randomUUID();
        UUID turn = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        seedSession(session);
        seedUser(session, turn, "initial question");
        UUID defaultBranch = AgentRuntimeCorrelationIds.defaultBranchIdForSession(session);
        UUID originalAssistant = UUID.randomUUID();
        seedAssistant(session, originalAssistant, turn, defaultBranch, "first answer");
        seedBinding(session, defaultBranch, turn, source, version, "OWNER", "policy-v1.txt");

        AgentChatBranchService firstProcess = service();
        UUID fork = firstProcess.forkForRegeneration(session, turn, "alice")
                .as(transactions::transactional)
                .block(TIMEOUT);
        assertThat(fork).isNotNull().isNotEqualTo(defaultBranch);
        assertThat(count("""
                SELECT count(*) FROM agent_chat_branches
                WHERE session_id = '%s' AND active = TRUE
                """.formatted(session))).isEqualTo(1);
        assertThat(count("""
                SELECT count(*) FROM agent_session_artifact_bindings
                WHERE session_id = '%s' AND branch_id = '%s' AND turn_id = '%s'
                  AND source_id = '%s' AND version_id = '%s' AND binding_type = 'INHERITED'
                  AND owner_id = 'alice' AND access_scope = 'OWNER' AND alias_at_bind_time = 'policy-v1.txt'
                """.formatted(session, fork, turn, source, version))).isEqualTo(1);

        // A run accepted on the now inactive default branch may finish and persist its exact
        // branch/turn coordinates, but it must not steal active selection back from the fork.
        UUID lateAssistant = UUID.randomUUID();
        seedAssistant(session, lateAssistant, turn, defaultBranch, "late first-branch answer");
        assertThat(queryUuid("""
                SELECT branch_id FROM chat_messages WHERE id = '%s'
                """.formatted(lateAssistant))).isEqualTo(defaultBranch);
        assertThat(queryUuid("""
                SELECT branch_id FROM agent_chat_branches
                WHERE session_id = '%s' AND active = TRUE
                """.formatted(session))).isEqualTo(fork);

        AgentChatBranchService restartedProcess = service();
        assertThat(restartedProcess.findActiveBranchId(session).block(TIMEOUT)).isEqualTo(fork);

        UUID switched = restartedProcess.switchToAssistant(session, originalAssistant)
                .as(transactions::transactional)
                .block(TIMEOUT);
        assertThat(switched).isEqualTo(defaultBranch);
        assertThat(count("""
                SELECT count(*) FROM agent_chat_branches
                WHERE session_id = '%s' AND active = TRUE
                """.formatted(session))).isEqualTo(1);

        UUID followUp = UUID.randomUUID();
        seedUser(session, followUp, "follow-up after switch");
        assertThat(queryUuid("SELECT branch_id FROM chat_messages WHERE id = '%s'".formatted(followUp)))
                .isEqualTo(defaultBranch);
        assertThat(count("""
                SELECT count(*)
                  FROM agent_session_artifact_bindings binding
                  JOIN agent_chat_branches active_branch
                    ON active_branch.session_id = binding.session_id
                   AND active_branch.branch_id = binding.branch_id
                   AND active_branch.active = TRUE
                 WHERE binding.session_id = '%s'
                   AND binding.branch_id = '%s'
                """.formatted(session, fork))).isZero();
    }

    @Test
    void selectorMasksAssistantFromAnotherSession() {
        UUID sessionA = UUID.randomUUID();
        UUID sessionB = UUID.randomUUID();
        UUID turnA = UUID.randomUUID();
        UUID turnB = UUID.randomUUID();
        UUID assistantB = UUID.randomUUID();
        seedSession(sessionA);
        seedSession(sessionB);
        seedUser(sessionA, turnA, "a");
        seedUser(sessionB, turnB, "b");
        seedAssistant(
                sessionB,
                assistantB,
                turnB,
                AgentRuntimeCorrelationIds.defaultBranchIdForSession(sessionB),
                "foreign"
        );

        StepVerifier.create(service().switchToAssistant(sessionA, assistantB)
                        .as(transactions::transactional))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResourceNotFoundException.class);
                    assertThat(error.getMessage()).doesNotContain(assistantB.toString());
                })
                .verify(TIMEOUT);
    }

    @Test
    void newlyCreatedEmptySessionImmediatelyOwnsExactlyOneActiveDefaultBranch() {
        UUID session = UUID.randomUUID();

        seedSession(session);

        assertThat(count("""
                SELECT count(*)
                  FROM agent_chat_branches
                 WHERE session_id = '%s'
                   AND branch_id = agent_default_branch_id('%s')
                   AND branch_kind = 'DEFAULT'
                   AND active = TRUE
                """.formatted(session, session))).isEqualTo(1);
    }

    private static AgentChatBranchService service() {
        ChatSessionRepository sessions = mock(ChatSessionRepository.class);
        SecurityContextAccessor security = mock(SecurityContextAccessor.class);
        when(security.getCurrentUsername()).thenReturn(Mono.just("alice"));
        when(sessions.findById(any(UUID.class))).thenAnswer(invocation -> Mono.just(
                ChatSession.builder()
                        .sessionId(invocation.getArgument(0))
                        .userName("alice")
                        .build()
        ));
        return new AgentChatBranchService(
                new AgentChatBranchRepository(database),
                sessions,
                security
        );
    }

    private static void seedSession(UUID session) {
        sql("INSERT INTO chat_sessions(session_id, user_name) VALUES ('%s', 'alice')".formatted(session));
    }

    private static void seedUser(UUID session, UUID turn, String content) {
        sql("""
                INSERT INTO chat_messages(id, session_id, role, content, created_at)
                VALUES ('%s', '%s', 'USER', '%s', clock_timestamp())
                """.formatted(turn, session, content.replace("'", "''")));
    }

    private static void seedAssistant(
            UUID session,
            UUID assistant,
            UUID turn,
            UUID branch,
            String content
    ) {
        sql("""
                INSERT INTO chat_messages(
                    id, session_id, parent_id, branch_id, turn_id, role, content, created_at
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', 'ASSISTANT', '%s', clock_timestamp()
                )
                """.formatted(
                assistant,
                session,
                turn,
                branch,
                turn,
                content.replace("'", "''")
        ));
    }

    private static void seedBinding(
            UUID session,
            UUID branch,
            UUID turn,
            UUID source,
            UUID version,
            String scope,
            String alias
    ) {
        sql("""
                INSERT INTO agent_sources(
                    source_id, owner_id, access_scope, display_name, normalized_name, aliases
                ) VALUES (
                    '%s', 'alice', '%s', '%s', '%s', '[]'
                )
                """.formatted(source, scope, alias, alias));
        sql("""
                INSERT INTO agent_source_versions(
                    version_id, source_id, version_number, content_hash, storage_uri,
                    mime_type, content_size_bytes, status, ready_at
                ) VALUES (
                    '%s', '%s', 1, '%s', 'file:///fixtures/%s',
                    'text/plain', 10, 'READY', now()
                )
                """.formatted(version, source, "a".repeat(64), version));
        sql("UPDATE agent_sources SET current_version_id = '%s' WHERE source_id = '%s'"
                .formatted(version, source));
        sql("""
                INSERT INTO agent_session_artifact_bindings(
                    binding_id, session_id, branch_id, turn_id, source_id, version_id,
                    owner_id, access_scope, binding_type, alias_at_bind_time,
                    bound_by, bound_by_actor_id, active
                ) VALUES (
                    '%s', '%s', '%s', '%s', '%s', '%s',
                    'alice', '%s', 'EXPLICIT', '%s', 'USER', 'alice', TRUE
                )
                """.formatted(
                UUID.randomUUID(), session, branch, turn, source, version, scope, alias
        ));
    }

    private static long count(String query) {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(query)) {
            result.next();
            return result.getLong(1);
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    private static UUID queryUuid(String query) {
        try (Connection connection = jdbcConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(query)) {
            result.next();
            return result.getObject(1, UUID.class);
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void sql(String statement) {
        try (Connection connection = jdbcConnection()) {
            execute(connection, statement);
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    private static Connection jdbcConnection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()
        );
    }

    private static String resource(String path) {
        try (InputStream stream = AgentChatBranchPostgresIntegrationTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing migration " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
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
