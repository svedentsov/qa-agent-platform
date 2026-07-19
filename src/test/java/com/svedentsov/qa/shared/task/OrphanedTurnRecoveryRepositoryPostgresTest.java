package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.orchestration.journal.TurnJournalIdentity;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class OrphanedTurnRecoveryRepositoryPostgresTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("orphan_recovery")
            .withUsername("qa")
            .withPassword("qa");

    private OrphanedTurnRecoveryRepository repository;

    @BeforeAll
    static void createSchema() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, """
                    CREATE TABLE chat_sessions(
                        session_id UUID PRIMARY KEY,
                        user_name TEXT NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE async_tasks(
                        id UUID PRIMARY KEY,
                        session_id UUID NOT NULL,
                        status TEXT NOT NULL,
                        error_message TEXT,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL,
                        actor_user_id UUID
                    )
                    """);
            execute(connection, """
                    CREATE TABLE chat_messages(
                        id UUID PRIMARY KEY,
                        session_id UUID NOT NULL,
                        branch_id UUID,
                        turn_id UUID,
                        task_id UUID,
                        parent_id UUID,
                        role TEXT NOT NULL,
                        content TEXT,
                        interaction_mode TEXT,
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            execute(connection, """
                    CREATE TABLE turn_journal_heads(
                        journal_id UUID PRIMARY KEY,
                        command_id UUID NOT NULL,
                        session_id UUID NOT NULL,
                        branch_id UUID NOT NULL,
                        turn_id UUID NOT NULL,
                        task_id UUID,
                        runtime_run_id UUID,
                        assistant_message_id UUID,
                        owner_user_id TEXT NOT NULL,
                        status TEXT NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE assistant_event_streams(
                        stream_id UUID PRIMARY KEY,
                        command_id UUID NOT NULL,
                        session_id UUID NOT NULL,
                        owner_user_id TEXT NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            execute(connection, """
                    CREATE TABLE assistant_turn_event_journal(
                        event_id UUID PRIMARY KEY,
                        stream_id UUID NOT NULL,
                        sequence BIGINT NOT NULL,
                        event_type TEXT NOT NULL,
                        envelope_json JSONB NOT NULL
                    )
                    """);
        }
    }

    @BeforeEach
    void setUp() throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, """
                    TRUNCATE assistant_turn_event_journal, assistant_event_streams,
                             turn_journal_heads, chat_messages, async_tasks, chat_sessions
                    """);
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
        repository = new OrphanedTurnRecoveryRepository(DatabaseClient.create(factory));
    }

    @Test
    void terminalOldTaskCannotCaptureFreshRetryStreamInSameSession() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID retryBranchId = UUID.randomUUID();
        UUID oldTaskId = UUID.randomUUID();
        UUID retryTaskId = UUID.randomUUID();
        UUID retryClientTurnId = UUID.randomUUID();

        try (Connection connection = connection()) {
            seedSessionAndUserTurn(connection, sessionId, turnId, retryBranchId);
            seedTask(connection, oldTaskId, sessionId, "FAILED", "now() - interval '3 minutes'");
            seedTask(connection, retryTaskId, sessionId, "RUNNING", "now()");
            seedStream(connection, retryClientTurnId, sessionId, retryTaskId, "now()");
            seedOpenHead(connection, retryClientTurnId, sessionId, retryBranchId, turnId, "now()");
        }

        assertThat(repository.findForTask(oldTaskId).blockOptional(TIMEOUT)).isEmpty();
        assertThat(repository.findOutstanding(200).collectList().block(TIMEOUT))
                .isEqualTo(List.of());
    }

    @Test
    void exactRunStartedTaskCorrelationRemainsRecoverable() throws SQLException {
        UUID sessionId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID clientTurnId = UUID.randomUUID();

        try (Connection connection = connection()) {
            seedSessionAndUserTurn(connection, sessionId, turnId, branchId);
            seedTask(connection, taskId, sessionId, "FAILED", "now()");
            seedStream(connection, clientTurnId, sessionId, taskId, "now()");
            seedOpenHead(connection, clientTurnId, sessionId, branchId, turnId, "now()");
        }

        OrphanedTurnRecoveryCandidate candidate = repository.findForTask(taskId).block(TIMEOUT);

        assertThat(candidate).isNotNull();
        assertThat(candidate.taskId()).isEqualTo(taskId);
        assertThat(candidate.clientTurnId()).isEqualTo(clientTurnId);
        assertThat(candidate.journalId())
                .isEqualTo(TurnJournalIdentity.canonicalIdForClientTurn(clientTurnId));
    }

    private static void seedSessionAndUserTurn(
            Connection connection,
            UUID sessionId,
            UUID turnId,
            UUID branchId
    ) throws SQLException {
        execute(connection, "INSERT INTO chat_sessions(session_id, user_name) VALUES ('"
                + sessionId + "', 'qa-owner')");
        execute(connection, """
                INSERT INTO chat_messages(
                    id, session_id, branch_id, turn_id, role, content, interaction_mode
                ) VALUES ('%s', '%s', '%s', '%s', 'USER', 'retry me', 'AGENT')
                """.formatted(turnId, sessionId, branchId, turnId));
    }

    private static void seedTask(
            Connection connection,
            UUID taskId,
            UUID sessionId,
            String status,
            String timestampExpression
    ) throws SQLException {
        execute(connection, """
                INSERT INTO async_tasks(id, session_id, status, created_at, updated_at)
                VALUES ('%s', '%s', '%s', %s, %s)
                """.formatted(taskId, sessionId, status, timestampExpression, timestampExpression));
    }

    private static void seedStream(
            Connection connection,
            UUID clientTurnId,
            UUID sessionId,
            UUID taskId,
            String timestampExpression
    ) throws SQLException {
        execute(connection, """
                INSERT INTO assistant_event_streams(
                    stream_id, command_id, session_id, owner_user_id, created_at
                ) VALUES ('%s', '%s', '%s', '%s', %s)
                """.formatted(clientTurnId, clientTurnId, sessionId, UUID.randomUUID(), timestampExpression));
        execute(connection, """
                INSERT INTO assistant_turn_event_journal(
                    event_id, stream_id, sequence, event_type, envelope_json
                ) VALUES (
                    '%s', '%s', 0, 'run_started',
                    jsonb_build_object('payload', jsonb_build_object('runId', '%s'))
                )
                """.formatted(UUID.randomUUID(), clientTurnId, taskId));
    }

    private static void seedOpenHead(
            Connection connection,
            UUID clientTurnId,
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            String timestampExpression
    ) throws SQLException {
        UUID journalId = TurnJournalIdentity.canonicalIdForClientTurn(clientTurnId);
        execute(connection, """
                INSERT INTO turn_journal_heads(
                    journal_id, command_id, session_id, branch_id, turn_id,
                    owner_user_id, status, created_at
                ) VALUES ('%s', '%s', '%s', '%s', '%s', 'qa-owner', 'OPEN', %s)
                """.formatted(
                journalId,
                journalId,
                sessionId,
                branchId,
                turnId,
                timestampExpression
        ));
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        );
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
