package com.svedentsov.qa.orchestration.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantEventPayload;
import com.svedentsov.qa.assistant.contract.AssistantTurnOutcome;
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
import reactor.test.StepVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class AssistantEventJournalRepositoryPostgresTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("assistant_stream")
            .withUsername("qa")
            .withPassword("qa");

    @BeforeAll
    static void migrate() throws Exception {
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
            statement.execute("""
                    CREATE TABLE chat_sessions (
                        session_id UUID PRIMARY KEY,
                        user_name VARCHAR(255) NOT NULL DEFAULT 'qa-owner'
                    )
                    """);
            statement.execute(Files.readString(Path.of(
                    "src/main/resources/db/migration/V343__Create_assistant_event_stream_journal.sql"
            )));
            statement.execute("""
                    ALTER TABLE assistant_turn_event_journal
                        ADD COLUMN technical_diagnostics JSONB
                    """);
            statement.execute("""
                    CREATE TABLE turn_journal_cursor_tombstones (
                        journal_id UUID PRIMARY KEY,
                        command_id UUID NOT NULL,
                        session_id UUID NOT NULL,
                        owner_user_id VARCHAR(255) NOT NULL
                    )
                    """);
            statement.execute(Files.readString(Path.of(
                    "src/main/resources/db/migration/V347__Retain_assistant_stream_projection_safely.sql"
            )));
        }
    }

    @Test
    void appendReplayOwnershipAndTerminalCasAreEnforcedByPostgres() throws Exception {
        UUID sessionId = UUID.randomUUID();
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.prepareStatement("INSERT INTO chat_sessions(session_id) VALUES (?)")) {
            statement.setObject(1, sessionId);
            statement.executeUpdate();
        }
        PostgresqlConnectionFactory factory = new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                        .host(postgres.getHost()).port(postgres.getFirstMappedPort())
                        .database(postgres.getDatabaseName()).username(postgres.getUsername())
                        .password(postgres.getPassword()).build()
        );
        AssistantEventJournalRepository repository = new AssistantEventJournalRepository(
                DatabaseClient.create(factory),
                TransactionalOperator.create(new R2dbcTransactionManager(factory)),
                new ObjectMapper().findAndRegisterModules(),
                namespace -> UUID.randomUUID(),
                java.time.Instant::now
        );
        UUID streamId = UUID.randomUUID();
        UUID commandId = UUID.randomUUID();

        assertThat(repository.isSessionOwnedBy(sessionId, "qa-owner").block()).isTrue();
        assertThat(repository.isSessionOwnedBy(sessionId, "another-owner").block()).isFalse();
        assertThat(repository.isSessionOwnedBy(UUID.randomUUID(), "qa-owner").block()).isFalse();

        AssistantStreamCursor cursor = repository.create(
                streamId, commandId, sessionId, "qa-owner", "a".repeat(64)
        ).block();
        AssistantStreamRegistration retry = repository.createOrLoad(
                UUID.randomUUID(), commandId, sessionId, "qa-owner", "a".repeat(64)
        ).block();
        assertThat(retry.created()).isFalse();
        assertThat(retry.cursor().streamId()).isEqualTo(streamId);
        StepVerifier.create(repository.createOrLoad(
                        UUID.randomUUID(), commandId, sessionId, "qa-owner", "b".repeat(64)
                ))
                .verifyComplete();
        AssistantJournalEvent first = repository.append(
                cursor, sessionId, "REAL", "content", new AssistantEventPayload.Content("one"),
                false, AssistantTurnOutcome.PARTIAL
        ).block();
        AssistantJournalEvent terminal = repository.append(
                cursor, sessionId, "REAL", "completed",
                new AssistantEventPayload.Completed("done", AssistantTurnOutcome.SUCCEEDED),
                true, AssistantTurnOutcome.SUCCEEDED
        ).block();

        assertThat(first.sequence()).isZero();
        assertThat(terminal.sequence()).isOne();
        assertThat(repository.after(streamId, -1).collectList().block())
                .extracting(AssistantJournalEvent::eventId)
                .containsExactly(first.eventId(), terminal.eventId());
        StepVerifier.create(repository.cursor(first.eventId(), "another-user", sessionId)).verifyComplete();
        StepVerifier.create(repository.cursor(first.eventId(), "qa-owner", sessionId))
                .assertNext(resolved -> assertThat(resolved.streamId()).isEqualTo(streamId))
                .verifyComplete();
        StepVerifier.create(repository.append(
                        cursor, sessionId, "REAL", "content", new AssistantEventPayload.Content("late"),
                        false, AssistantTurnOutcome.PARTIAL
                ))
                .expectError(AssistantStreamNotWritableException.class)
                .verify();
    }

    @Test
    void retentionDeletesOnlyTerminalProjectionWithExactCanonicalTombstone() throws Exception {
        UUID sessionId = UUID.randomUUID();
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.prepareStatement("INSERT INTO chat_sessions(session_id) VALUES (?)")) {
            statement.setObject(1, sessionId);
            statement.executeUpdate();
        }
        PostgresqlConnectionFactory factory = new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                        .host(postgres.getHost()).port(postgres.getFirstMappedPort())
                        .database(postgres.getDatabaseName()).username(postgres.getUsername())
                        .password(postgres.getPassword()).build()
        );
        AssistantEventJournalRepository repository = new AssistantEventJournalRepository(
                DatabaseClient.create(factory),
                TransactionalOperator.create(new R2dbcTransactionManager(factory)),
                new ObjectMapper().findAndRegisterModules(),
                namespace -> UUID.randomUUID(),
                Instant::now
        );
        UUID retainedCommand = UUID.randomUUID();
        UUID retainedStream = retainedCommand;
        AssistantStreamCursor retained = repository.create(
                retainedStream, retainedCommand, sessionId, "qa-owner", "c".repeat(64)
        ).block();
        repository.append(
                retained, sessionId, "TURN_JOURNAL", "completed",
                new AssistantEventPayload.Completed("done", AssistantTurnOutcome.SUCCEEDED),
                true, AssistantTurnOutcome.SUCCEEDED
        ).block();

        UUID activeCommand = UUID.randomUUID();
        UUID activeStream = activeCommand;
        repository.create(activeStream, activeCommand, sessionId, "qa-owner", "d".repeat(64)).block();

        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var statement = connection.prepareStatement("""
                     INSERT INTO turn_journal_cursor_tombstones
                         (journal_id, command_id, session_id, owner_user_id)
                     VALUES (?, ?, ?, 'qa-owner'), (?, ?, ?, 'qa-owner')
                     """)) {
            statement.setObject(1, retainedCommand);
            statement.setObject(2, retainedCommand);
            statement.setObject(3, sessionId);
            statement.setObject(4, activeCommand);
            statement.setObject(5, activeCommand);
            statement.setObject(6, sessionId);
            statement.executeUpdate();
        }

        assertThat(repository.deleteCanonicallyRetainedBefore(Instant.now().plusSeconds(1), 100).block())
                .isEqualTo(1);
        StepVerifier.create(repository.findByCommand(retainedCommand)).verifyComplete();
        StepVerifier.create(repository.findByCommand(activeCommand))
                .assertNext(cursor -> assertThat(cursor.terminal()).isFalse())
                .verifyComplete();
    }
}
