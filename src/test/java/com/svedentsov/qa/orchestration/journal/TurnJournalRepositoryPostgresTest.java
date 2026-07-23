package com.svedentsov.qa.orchestration.journal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class TurnJournalRepositoryPostgresTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(60);
    private static final String OWNER = "journal-owner";

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("turn_journal")
            .withUsername("qa")
            .withPassword("qa");

    private TurnJournalRepository repository;
    private TurnJournalWriter writer;
    private TurnJournalQueryService query;
    private TurnJournalMaintenanceService maintenance;

    @BeforeAll
    static void migrate() throws SQLException {
        try (Connection connection = connection()) {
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
                    CREATE TABLE agent_chat_branches(
                        branch_id UUID PRIMARY KEY,
                        session_id UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
                        branch_kind VARCHAR(24) NOT NULL DEFAULT 'DEFAULT',
                        parent_branch_id UUID,
                        fork_point_turn_id UUID,
                        active BOOLEAN NOT NULL DEFAULT TRUE,
                        UNIQUE(session_id, branch_id)
                    )
                    """);
            execute(connection, """
                    CREATE TABLE chat_messages(
                        id UUID PRIMARY KEY,
                        session_id UUID NOT NULL REFERENCES chat_sessions(session_id) ON DELETE CASCADE,
                        branch_id UUID,
                        turn_id UUID,
                        task_id UUID,
                        parent_id UUID,
                        role VARCHAR(50) NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                        UNIQUE(session_id, id)
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_runtime_native_runs(
                        run_id UUID PRIMARY KEY,
                        session_id UUID NOT NULL,
                        branch_id UUID NOT NULL,
                        turn_id UUID NOT NULL,
                        task_id UUID NOT NULL,
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now()
                    )
                    """);
            execute(connection, """
                    CREATE TABLE agent_runtime_native_events(
                        event_id UUID PRIMARY KEY,
                        run_id UUID NOT NULL,
                        session_id UUID NOT NULL,
                        branch_id UUID NOT NULL,
                        turn_id UUID NOT NULL,
                        task_id UUID NOT NULL,
                        sequence BIGINT NOT NULL,
                        event_type VARCHAR(40) NOT NULL,
                        outcome_status VARCHAR(32),
                        payload JSONB NOT NULL DEFAULT '{}'::jsonb,
                        payload_hash VARCHAR(64) GENERATED ALWAYS AS (
                            encode(digest(payload::text, 'sha256'), 'hex')
                        ) STORED,
                        created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                        UNIQUE(run_id, sequence)
                    )
                    """);
            applyMigration(connection, "/db/migration/V343__Create_assistant_event_stream_journal.sql");
            seedLegacyPendingStream(connection);
            applyMigration(connection, "/db/migration/V344__Create_atomic_agent_turn_commit_outbox.sql");
            seedLegacyAgentTurnCommit(connection);
            applyMigration(connection, "/db/migration/V345__Create_conversation_projection_outbox.sql");
            claimLegacyAssistantProjection(connection);
            seedLegacyNativeTranscript(connection);
            applyMigration(connection, "/db/migration/V346__Create_canonical_turn_journal.sql");
            applyMigration(connection, "/db/migration/V346__Create_canonical_turn_journal.sql");
            applyMigration(connection, "/db/migration/V381__Allow_chat_deletion_with_execution_history.sql");
            applyMigration(connection, "/db/migration/V439__Allow_terminal_turn_message_deletion.sql");
            applyMigration(connection, "/db/migration/V382__Allow_canonical_journal_for_regenerated_chat_branch.sql");
            applyMigration(connection, "/db/migration/V383__Reuse_user_projection_for_regenerated_chat_branch.sql");
        }
    }

    @BeforeEach
    void setUp() {
        PostgresqlConnectionFactory factory = new PostgresqlConnectionFactory(
                PostgresqlConnectionConfiguration.builder()
                        .host(postgres.getHost())
                        .port(postgres.getFirstMappedPort())
                        .database(postgres.getDatabaseName())
                        .username(postgres.getUsername())
                        .password(postgres.getPassword())
                        .build());
        repository = new TurnJournalRepository(DatabaseClient.create(factory));
        writer = new TurnJournalWriter(
                repository,
                TransactionalOperator.create(new R2dbcTransactionManager(factory)),
                new ObjectMapper().findAndRegisterModules());
        query = new TurnJournalQueryService(repository);
        maintenance = new TurnJournalMaintenanceService(repository);
    }

    @Test
    void v1RowsRemainReadableAndPendingAndExhaustiveStatusesUseCanonicalSemantics() throws SQLException {
        try (Connection connection = connection()) {
            assertThat(stringValue(connection, """
                    SELECT resolution_status FROM turn_journal_legacy_v1_backfill
                     WHERE legacy_event_id = '20000000-0000-0000-0000-000000000005'
                    """)).isEqualTo("V1_READ_ONLY");
            assertThat(stringValue(connection, """
                    SELECT envelope_json::text FROM assistant_turn_event_journal
                     WHERE event_id = '20000000-0000-0000-0000-000000000005'
                    """)).isEqualTo("{\"legacy\": true}");
            assertThat(stringValue(connection, """
                    SELECT terminal_at::text FROM assistant_event_streams
                     WHERE stream_id = '20000000-0000-0000-0000-000000000003'
                    """)).isNull();

            execute(connection, """
                    UPDATE assistant_event_streams
                       SET status = 'BUDGET_EXHAUSTED', terminal_at = now()
                     WHERE stream_id = '20000000-0000-0000-0000-000000000003'
                    """);
            execute(connection, """
                    UPDATE assistant_event_streams
                       SET status = 'RESUME_PENDING', terminal_at = NULL
                     WHERE stream_id = '20000000-0000-0000-0000-000000000003'
                    """);
            assertThatThrownBy(() -> execute(connection, """
                    UPDATE turn_journal_legacy_v1_backfill SET terminal = FALSE
                     WHERE legacy_event_id = '20000000-0000-0000-0000-000000000005'
                    """))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("immutable");
            assertThat(stringValue(connection, """
                    SELECT status FROM conversation_projection_outbox
                     WHERE event_key = 'ASSISTANT_TURN_COMMITTED_V1:40000000-0000-0000-0000-000000000006'
                    """)).isEqualTo("DEAD_LETTER");
            assertThat(stringValue(connection, """
                    SELECT last_error_code FROM conversation_projection_outbox
                     WHERE event_key = 'ASSISTANT_TURN_COMMITTED_V1:40000000-0000-0000-0000-000000000006'
                    """)).isEqualTo("LEGACY_CANONICAL_JOURNAL_UNAVAILABLE");
            assertThat(longValue(connection, """
                    SELECT count(*) FROM conversation_projection_inbox
                     WHERE event_id = '40000000-0000-0000-0000-000000000008'
                       AND status = 'PROCESSING'
                    """)).isZero();
            assertThat(longValue(connection, """
                    SELECT count(*)
                      FROM turn_journal_events event
                     WHERE event.journal_id = (
                         SELECT source.journal_id FROM turn_journal_events source
                          WHERE source.source_native_event_id =
                                '30000000-0000-0000-0000-000000000006'
                     )
                    """)).isEqualTo(2);
            assertThat(stringValue(connection, """
                    SELECT event_kind || ':' || visibility || ':' ||
                           (envelope_json -> 'payload' ->> 'legacyApproximate')
                      FROM turn_journal_events
                     WHERE source_native_event_id = '30000000-0000-0000-0000-000000000006'
                    """)).isEqualTo("RUN_STARTED:INTERNAL:true");
        }
    }

    @Test
    void deletingChatCascadesJournalAndProjectionWithoutCreatingRetentionTombstones() throws SQLException {
        Coordinates ids = coordinates();
        seedCoordinates(ids);

        TurnJournalWriter.AppendResult accepted = writer.append(command(
                ids,
                ids.turn(),
                "chat-delete-turn-accepted",
                TurnJournalAppendCommand.Kind.TURN_ACCEPTED,
                null,
                null,
                null,
                TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("requestFingerprint", "d".repeat(64)),
                Instant.now(),
                null
        )).block(TIMEOUT);
        assertThat(accepted).isNotNull();

        try (Connection connection = connection()) {
            assertThat(longValue(connection, "SELECT count(*) FROM turn_journal_heads WHERE journal_id = '"
                    + ids.journal() + "'"))
                    .isEqualTo(1);
            assertThat(longValue(connection, "SELECT count(*) FROM turn_journal_events WHERE journal_id = '"
                    + ids.journal() + "'"))
                    .isEqualTo(1);
            assertThat(longValue(connection, "SELECT count(*) FROM conversation_projection_outbox WHERE session_id = '"
                    + ids.session() + "'"))
                    .isEqualTo(1);

            assertThatThrownBy(() -> execute(connection, "DELETE FROM turn_journal_heads WHERE journal_id = '"
                    + ids.journal() + "'"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("retention requires a resolved terminal");

            execute(connection, "DELETE FROM chat_sessions WHERE session_id = '" + ids.session() + "'");

            assertThat(longValue(connection, "SELECT count(*) FROM chat_sessions WHERE session_id = '"
                    + ids.session() + "'"))
                    .isZero();
            assertThat(longValue(connection, "SELECT count(*) FROM turn_journal_heads WHERE journal_id = '"
                    + ids.journal() + "'"))
                    .isZero();
            assertThat(longValue(connection, "SELECT count(*) FROM turn_journal_events WHERE journal_id = '"
                    + ids.journal() + "'"))
                    .isZero();
            assertThat(longValue(connection, "SELECT count(*) FROM conversation_projection_outbox WHERE session_id = '"
                    + ids.session() + "'"))
                    .isZero();
            assertThat(longValue(connection, "SELECT count(*) FROM turn_journal_cursor_tombstones WHERE journal_id = '"
                    + ids.journal() + "'"))
                    .isZero();
        }
    }

    @Test
    void regenerationForkCanOpenCanonicalJournalForItsExactInheritedUserTurn() throws SQLException {
        Coordinates ids = coordinates();
        UUID parentBranch = UUID.randomUUID();
        Coordinates original = new Coordinates(
                UUID.randomUUID(), ids.session(), parentBranch, ids.turn(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID());
        try (Connection connection = connection()) {
            execute(connection, "INSERT INTO chat_sessions(session_id, user_name) VALUES ('%s', '%s')"
                    .formatted(ids.session(), OWNER));
            execute(connection, """
                    INSERT INTO agent_chat_branches(
                        branch_id, session_id, branch_kind, active
                    ) VALUES ('%s', '%s', 'DEFAULT', FALSE)
                    """.formatted(parentBranch, ids.session()));
            execute(connection, """
                    INSERT INTO chat_messages(id, session_id, branch_id, turn_id, role)
                    VALUES ('%s', '%s', '%s', '%s', 'USER')
                    """.formatted(ids.turn(), ids.session(), parentBranch, ids.turn()));
        }

        TurnJournalWriter.AppendResult originalAccepted = writer.append(command(
                original,
                original.journal(),
                "original-turn-accepted",
                TurnJournalAppendCommand.Kind.TURN_ACCEPTED,
                null,
                null,
                null,
                TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("requestFingerprint", "d".repeat(64)),
                Instant.now().minusSeconds(1)
        )).block(TIMEOUT);
        assertThat(originalAccepted).isNotNull();

        try (Connection connection = connection()) {
            execute(connection, """
                    INSERT INTO agent_chat_branches(
                        branch_id, session_id, branch_kind, parent_branch_id,
                        fork_point_turn_id, active
                    ) VALUES ('%s', '%s', 'FORK', '%s', '%s', TRUE)
                    """.formatted(ids.branch(), ids.session(), parentBranch, ids.turn()));
        }

        TurnJournalWriter.AppendResult accepted = writer.append(command(
                ids,
                ids.journal(),
                "regeneration-turn-accepted",
                TurnJournalAppendCommand.Kind.TURN_ACCEPTED,
                null,
                null,
                null,
                TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("requestFingerprint", "e".repeat(64)),
                Instant.now()
        )).block(TIMEOUT);

        assertThat(accepted).isNotNull();
        try (Connection connection = connection()) {
            assertThat(longValue(connection, "SELECT count(*) FROM turn_journal_heads WHERE journal_id = '"
                    + ids.journal() + "' AND branch_id = '" + ids.branch() + "' AND turn_id = '"
                    + ids.turn() + "'"))
                    .isEqualTo(1);
            assertThat(longValue(connection, """
                    SELECT count(*) FROM conversation_projection_outbox
                     WHERE event_key = 'USER_TURN_ACCEPTED_V1:%s'
                       AND branch_id = '%s'
                    """.formatted(ids.turn(), parentBranch)))
                    .isEqualTo(1);
        }
    }

    @Test
    void atomicJournalIsGaplessIdempotentConcurrentTerminalAndRetentionSafe() throws SQLException {
        Coordinates ids = coordinates();
        seedCoordinates(ids);
        Instant base = Instant.now().minusSeconds(600).truncatedTo(java.time.temporal.ChronoUnit.MICROS);

        TurnJournalAppendCommand accepted = command(
                ids, ids.turn(), "turn-accepted", TurnJournalAppendCommand.Kind.TURN_ACCEPTED,
                null, null, null, TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("requestFingerprint", "a".repeat(64)), base);
        TurnJournalWriter.AppendResult first = writer.append(accepted).block(TIMEOUT);
        assertThat(first).isNotNull();
        assertThat(first.sequence()).isZero();
        assertThat(first.payloadHash()).hasSize(64);

        // A retry may have a new wall-clock timestamp; the stored occurrence remains authoritative.
        TurnJournalAppendCommand acceptedRetry = command(
                ids, ids.turn(), "turn-accepted", TurnJournalAppendCommand.Kind.TURN_ACCEPTED,
                null, null, null, TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("requestFingerprint", "a".repeat(64)), base.plusSeconds(99));
        assertThat(writer.append(acceptedRetry).block(TIMEOUT))
                .extracting(TurnJournalWriter.AppendResult::eventId,
                        TurnJournalWriter.AppendResult::occurredAt)
                .containsExactly(ids.turn(), base);

        TurnJournalAppendCommand conflictingRetry = command(
                ids, ids.turn(), "turn-accepted", TurnJournalAppendCommand.Kind.TURN_ACCEPTED,
                null, null, null, TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("requestFingerprint", "b".repeat(64)), base);
        assertThatThrownBy(() -> writer.append(conflictingRetry).block(TIMEOUT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("idempotency key");

        assertMalformedEnvelopeRejected(ids);
        assertEventMutationRejected(ids.turn());

        assertNativeWithoutAcceptedHeadRollsBack();
        insertNativeEvent(ids, ids.nativeEvent(), 1, "RUN_STARTED", null, base.plusSeconds(1));
        insertNativeEvent(
                ids, ids.pendingNativeEvent(), 2, "OBSERVATION_COMMITTED",
                "PENDING_APPROVAL", base.plusSeconds(2));
        TurnJournalQueryService.Replay nativeReplay = query.replayTrusted(
                ids.journal(), -1, 100).block(TIMEOUT);
        assertThat(nativeReplay.events()).hasSize(3);
        assertThat(nativeReplay.events().get(1).kind())
                .isEqualTo(TurnJournalQueryService.EventKind.RUN_STARTED);
        assertThat(nativeReplay.events().get(2).kind())
                .isEqualTo(TurnJournalQueryService.EventKind.CHECKPOINT_COMMITTED);
        assertThat(nativeReplay.events().get(2).outcome()).isEqualTo(TurnOutcome.PENDING_APPROVAL);
        assertThat(nativeReplay.events().get(2).terminal()).isFalse();
        assertThat(nativeReplay.terminalOutcome()).isNull();

        List<TurnJournalWriter.AppendResult> concurrent = Flux.range(0, 50)
                .flatMap(index -> writer.append(command(
                        ids, UUID.randomUUID(), "checkpoint-" + index,
                        TurnJournalAppendCommand.Kind.CHECKPOINT_COMMITTED,
                        null, null, null,
                        index % 2 == 0
                                ? TurnJournalAppendCommand.Visibility.PUBLIC
                                : TurnJournalAppendCommand.Visibility.INTERNAL,
                        Map.of("index", index), base.plusSeconds(10L + index))), 50)
                .collectList()
                .block(TIMEOUT);
        assertThat(concurrent).hasSize(50);

        // An approval response can be committed and later superseded by a distinct final assistant.
        TurnJournalWriter.AppendResult approvalAssistant = writer.append(command(
                ids, UUID.randomUUID(), "approval-assistant",
                TurnJournalAppendCommand.Kind.ASSISTANT_COMMITTED,
                TurnOutcome.PENDING_APPROVAL, null, null,
                TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("phase", "approval"), base.plusSeconds(70), ids.approvalAssistant())).block(TIMEOUT);
        assertThat(approvalAssistant.terminal()).isFalse();
        TurnJournalWriter.AppendResult finalAssistant = writer.append(command(
                ids, UUID.randomUUID(), "final-assistant",
                TurnJournalAppendCommand.Kind.ASSISTANT_COMMITTED,
                TurnOutcome.SUCCEEDED, null, null,
                TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("phase", "resumed-final"), base.plusSeconds(71), ids.finalAssistant())).block(TIMEOUT);
        assertThat(finalAssistant.sequence()).isEqualTo(54);

        UUID terminalEventId = UUID.randomUUID();
        TurnJournalWriter.AppendResult terminal = writer.append(command(
                ids, terminalEventId, "turn-terminal", TurnJournalAppendCommand.Kind.TURN_TERMINAL,
                TurnOutcome.SUCCEEDED, null, null, TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("resolved", true), base.plusSeconds(72), ids.finalAssistant())).block(TIMEOUT);
        assertThat(terminal.sequence()).isEqualTo(55);
        assertThat(terminal.terminal()).isTrue();

        TurnJournalQueryService.Replay trusted = query.replayTrusted(ids.journal(), -1, 1000).block(TIMEOUT);
        assertThat(trusted).isNotNull();
        assertThat(trusted.events()).hasSize(56);
        assertThat(trusted.events()).extracting(TurnJournalQueryService.Event::sequence)
                .containsExactlyElementsOf(java.util.stream.LongStream.range(0, 56).boxed().toList());
        assertThat(trusted.events().stream().filter(TurnJournalQueryService.Event::terminal)).hasSize(1);
        assertThat(trusted.assistantMessageId()).isEqualTo(ids.finalAssistant());
        assertThat(trusted.terminalOutcome()).isEqualTo(TurnOutcome.SUCCEEDED);

        TurnJournalQueryService.Replay publicReplay = query.replay(
                ids.journal(), OWNER, -1, 1000).block(TIMEOUT);
        assertThat(publicReplay.events())
                .allMatch(event -> event.visibility() == TurnJournalQueryService.Visibility.PUBLIC)
                .hasSizeLessThan(trusted.events().size());
        assertThat(query.replay(ids.journal(), "another-owner", -1, 10).blockOptional(TIMEOUT)).isEmpty();
        assertThat(query.resume(ids.turn(), OWNER, 1000).block(TIMEOUT).state())
                .isEqualTo(TurnJournalQueryService.ReplayState.ACTIVE);

        assertThat(maintenance.retainResolvedProjectedBefore(Instant.now(), 100).block(TIMEOUT)).isZero();
        completeConversationProjections(ids);
        try (Connection connection = connection()) {
            assertThat(longValue(connection, "SELECT fully_projected_sequence FROM turn_journal_heads"
                    + " WHERE journal_id = '" + ids.journal() + "'")).isEqualTo(55);
        }
        assertThat(maintenance.retainResolvedProjectedBefore(Instant.now(), 100).block(TIMEOUT)).isEqualTo(1);

        TurnJournalQueryService.Replay gone = query.resume(ids.turn(), OWNER, 100).block(TIMEOUT);
        assertThat(gone.state()).isEqualTo(TurnJournalQueryService.ReplayState.GONE);
        assertThat(gone.state().httpStatusHint()).isEqualTo(410);
        assertThat(gone.lastSequence()).isEqualTo(55);
        assertThat(gone.events()).isEmpty();
        assertThat(query.resume(ids.turn(), "another-owner", 100).blockOptional(TIMEOUT)).isEmpty();
        assertThat(query.replayTrusted(ids.journal(), -1, 100).block(TIMEOUT).state())
                .isEqualTo(TurnJournalQueryService.ReplayState.GONE);
        assertThatThrownBy(() -> writer.append(accepted).block(TIMEOUT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("gone");

        try (Connection connection = connection()) {
            assertThat(longValue(connection, "SELECT count(*) FROM turn_journal_events WHERE journal_id = '"
                    + ids.journal() + "'")).isZero();
            assertThat(longValue(connection, "SELECT count(*) FROM turn_journal_event_cursor_tombstones"
                    + " WHERE journal_id = '" + ids.journal() + "'")).isEqualTo(56);
            assertThat(longValue(connection, "SELECT count(*) FROM conversation_projection_outbox"
                    + " WHERE turn_id = '" + ids.turn() + "'")).isEqualTo(3);
        }

        TurnJournalAppendCommand secondTerminal = command(
                ids, UUID.randomUUID(), "another-terminal", TurnJournalAppendCommand.Kind.TURN_TERMINAL,
                TurnOutcome.FAILED, null, null, TurnJournalAppendCommand.Visibility.PUBLIC,
                Map.of("resolved", false), base.plusSeconds(73), ids.finalAssistant());
        assertThatThrownBy(() -> writer.append(secondTerminal).block(TIMEOUT))
                .isInstanceOf(IllegalStateException.class);
    }

    private void assertMalformedEnvelopeRejected(Coordinates ids) throws SQLException {
        try (Connection connection = connection()) {
            connection.setAutoCommit(false);
            try {
                execute(connection, """
                        UPDATE turn_journal_heads
                           SET next_sequence = next_sequence + 1,
                               updated_at = GREATEST(clock_timestamp(), updated_at + interval '1 microsecond'),
                               optimistic_version = optimistic_version + 1
                         WHERE journal_id = '%s'
                        """.formatted(ids.journal()));
                assertThatThrownBy(() -> execute(connection, """
                        INSERT INTO turn_journal_events(
                            event_id, journal_id, command_id, sequence, idempotency_key, event_kind,
                            session_id, branch_id, turn_id, task_id, visibility, terminal,
                            envelope_json, occurred_at
                        ) VALUES (
                            '%s', '%s', '%s', 1, 'malformed', 'CHECKPOINT_COMMITTED',
                            '%s', '%s', '%s', '%s', 'PUBLIC', FALSE, '{}'::jsonb, now()
                        )
                        """.formatted(
                        UUID.randomUUID(), ids.journal(), ids.journal(), ids.session(), ids.branch(),
                        ids.turn(), ids.task())))
                        .isInstanceOf(SQLException.class);
            } finally {
                connection.rollback();
                connection.setAutoCommit(true);
            }
        }
    }

    private void assertEventMutationRejected(UUID eventId) throws SQLException {
        try (Connection connection = connection()) {
            assertThatThrownBy(() -> execute(connection,
                    "DELETE FROM turn_journal_events WHERE event_id = '" + eventId + "'"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");
            assertThatThrownBy(() -> execute(connection,
                    "UPDATE turn_journal_events SET visibility = 'INTERNAL' WHERE event_id = '"
                            + eventId + "'"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("append-only");
        }
    }

    private static void assertNativeWithoutAcceptedHeadRollsBack() throws SQLException {
        UUID eventId = UUID.randomUUID();
        try (Connection connection = connection()) {
            assertThatThrownBy(() -> execute(connection, """
                    INSERT INTO agent_runtime_native_events(
                        event_id, run_id, session_id, branch_id, turn_id, task_id,
                        sequence, event_type, payload
                    ) VALUES ('%s', '%s', '%s', '%s', '%s', '%s', 1, 'RUN_STARTED', '{}'::jsonb)
                    """.formatted(eventId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                    UUID.randomUUID(), UUID.randomUUID())))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("accepted-turn journal");
            assertThat(longValue(connection, "SELECT count(*) FROM agent_runtime_native_events"
                    + " WHERE event_id = '" + eventId + "'")).isZero();
        }
    }

    private static TurnJournalAppendCommand command(
            Coordinates ids,
            UUID eventId,
            String idempotencyKey,
            TurnJournalAppendCommand.Kind kind,
            TurnOutcome outcome,
            UUID causation,
            UUID source,
            TurnJournalAppendCommand.Visibility visibility,
            Map<String, Object> payload,
            Instant occurredAt
    ) {
        return command(ids, eventId, idempotencyKey, kind, outcome, causation, source,
                visibility, payload, occurredAt, null);
    }

    private static TurnJournalAppendCommand command(
            Coordinates ids,
            UUID eventId,
            String idempotencyKey,
            TurnJournalAppendCommand.Kind kind,
            TurnOutcome outcome,
            UUID causation,
            UUID source,
            TurnJournalAppendCommand.Visibility visibility,
            Map<String, Object> payload,
            Instant occurredAt,
            UUID assistantMessageId
    ) {
        boolean accepted = kind == TurnJournalAppendCommand.Kind.TURN_ACCEPTED;
        return new TurnJournalAppendCommand(
                ids.journal(), eventId, ids.journal(), ids.session(), ids.branch(), ids.turn(),
                accepted ? null : ids.task(), accepted ? null : ids.run(), assistantMessageId,
                OWNER, idempotencyKey,
                kind, outcome, causation, source, visibility, payload, occurredAt);
    }

    private static Coordinates coordinates() {
        return new Coordinates(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID());
    }

    private static void seedCoordinates(Coordinates ids) throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, "INSERT INTO chat_sessions(session_id, user_name) VALUES ('%s', '%s')"
                    .formatted(ids.session(), OWNER));
            execute(connection, "INSERT INTO agent_chat_branches(branch_id, session_id) VALUES ('%s', '%s')"
                    .formatted(ids.branch(), ids.session()));
            execute(connection, """
                    INSERT INTO chat_messages(id, session_id, branch_id, turn_id, task_id, role)
                    VALUES ('%s', '%s', '%s', '%s', '%s', 'USER')
                    """.formatted(ids.turn(), ids.session(), ids.branch(), ids.turn(), ids.task()));
            insertAssistant(connection, ids.approvalAssistant(), ids);
            insertAssistant(connection, ids.finalAssistant(), ids);
            execute(connection, """
                    INSERT INTO agent_runtime_native_runs(run_id, session_id, branch_id, turn_id, task_id)
                    VALUES ('%s', '%s', '%s', '%s', '%s')
                    """.formatted(ids.run(), ids.session(), ids.branch(), ids.turn(), ids.task()));
        }
    }

    private static void insertNativeEvent(
            Coordinates ids,
            UUID eventId,
            long sequence,
            String eventType,
            String outcome,
            Instant createdAt
    ) throws SQLException {
        try (Connection connection = connection();
             var statement = connection.prepareStatement("""
                     INSERT INTO agent_runtime_native_events(
                         event_id, run_id, session_id, branch_id, turn_id, task_id,
                         sequence, event_type, outcome_status, payload, created_at
                     ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, '{}'::jsonb, ?)
                     """)) {
            statement.setObject(1, eventId);
            statement.setObject(2, ids.run());
            statement.setObject(3, ids.session());
            statement.setObject(4, ids.branch());
            statement.setObject(5, ids.turn());
            statement.setObject(6, ids.task());
            statement.setLong(7, sequence);
            statement.setString(8, eventType);
            statement.setString(9, outcome);
            statement.setObject(10, java.time.OffsetDateTime.ofInstant(createdAt, java.time.ZoneOffset.UTC));
            statement.executeUpdate();
        }
    }

    private static void completeConversationProjections(Coordinates ids) throws SQLException {
        try (Connection connection = connection()) {
            execute(connection, """
                    INSERT INTO conversation_projection_inbox(
                        event_id, consumer_name, status, attempt_count,
                        completed_at, created_at, updated_at
                    )
                    SELECT event_id, 'conversation-message-index-v1', 'COMPLETED', 1,
                           now(), now(), now()
                      FROM conversation_projection_outbox
                     WHERE payload_json ->> 'canonicalJournalId' = '%s'
                    """.formatted(ids.journal()));
            execute(connection, """
                    INSERT INTO conversation_projection_inbox(
                        event_id, consumer_name, status, attempt_count,
                        completed_at, created_at, updated_at
                    )
                    SELECT event_id, 'conversation-trajectory-v1', 'COMPLETED', 1,
                           now(), now(), now()
                      FROM conversation_projection_outbox
                     WHERE payload_json ->> 'canonicalJournalId' = '%s'
                       AND event_type = 'ASSISTANT_TURN_COMMITTED_V1'
                    """.formatted(ids.journal()));
            publishProjection(connection, "USER_TURN_ACCEPTED_V1:" + ids.turn());
            publishProjection(connection, "ASSISTANT_TURN_COMMITTED_V1:" + ids.approvalAssistant());
            publishProjection(connection, "ASSISTANT_TURN_COMMITTED_V1:" + ids.finalAssistant());
        }
    }

    private static void publishProjection(Connection connection, String eventKey) throws SQLException {
        try (var statement = connection.prepareStatement("""
                UPDATE conversation_projection_outbox
                   SET status = 'PUBLISHED', published_at = now(), updated_at = now()
                 WHERE event_key = ?
                """)) {
            statement.setString(1, eventKey);
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
    }

    private static void insertAssistant(Connection connection, UUID assistantId, Coordinates ids)
            throws SQLException {
        execute(connection, """
                INSERT INTO chat_messages(
                    id, session_id, branch_id, turn_id, task_id, parent_id, role
                ) VALUES ('%s', '%s', '%s', '%s', '%s', '%s', 'ASSISTANT')
                """.formatted(assistantId, ids.session(), ids.branch(), ids.turn(), ids.task(), ids.turn()));
    }

    private static void seedLegacyPendingStream(Connection connection) throws SQLException {
        execute(connection, """
                INSERT INTO chat_sessions(session_id, user_name)
                VALUES ('20000000-0000-0000-0000-000000000001', 'legacy-owner')
                """);
        execute(connection, """
                INSERT INTO assistant_event_streams(
                    stream_id, command_id, session_id, owner_user_id, request_fingerprint,
                    status, next_sequence, terminal_at
                ) VALUES (
                    '20000000-0000-0000-0000-000000000003',
                    '20000000-0000-0000-0000-000000000004',
                    '20000000-0000-0000-0000-000000000001',
                    'legacy-owner', '%s', 'PENDING_APPROVAL', 1, now()
                )
                """.formatted("c".repeat(64)));
        execute(connection, """
                INSERT INTO assistant_turn_event_journal(
                    event_id, stream_id, sequence, schema_version, event_type,
                    provenance, envelope_json, terminal
                ) VALUES (
                    '20000000-0000-0000-0000-000000000005',
                    '20000000-0000-0000-0000-000000000003', 0, 1, 'completed',
                    'LEGACY', '{"legacy":true}'::jsonb, TRUE
                )
                """);
    }

    private static void seedLegacyAgentTurnCommit(Connection connection) throws SQLException {
        execute(connection, """
                INSERT INTO chat_sessions(session_id, user_name)
                VALUES ('40000000-0000-0000-0000-000000000001', 'legacy-commit-owner')
                """);
        execute(connection, """
                INSERT INTO agent_chat_branches(branch_id, session_id)
                VALUES (
                    '40000000-0000-0000-0000-000000000002',
                    '40000000-0000-0000-0000-000000000001'
                )
                """);
        execute(connection, """
                INSERT INTO chat_messages(id, session_id, branch_id, turn_id, task_id, role)
                VALUES (
                    '40000000-0000-0000-0000-000000000003',
                    '40000000-0000-0000-0000-000000000001',
                    '40000000-0000-0000-0000-000000000002',
                    '40000000-0000-0000-0000-000000000003',
                    '40000000-0000-0000-0000-000000000004', 'USER'
                )
                """);
        execute(connection, """
                INSERT INTO chat_messages(
                    id, session_id, branch_id, turn_id, task_id, parent_id, role
                ) VALUES (
                    '40000000-0000-0000-0000-000000000006',
                    '40000000-0000-0000-0000-000000000001',
                    '40000000-0000-0000-0000-000000000002',
                    '40000000-0000-0000-0000-000000000003',
                    '40000000-0000-0000-0000-000000000004',
                    '40000000-0000-0000-0000-000000000003', 'ASSISTANT'
                )
                """);
        execute(connection, """
                INSERT INTO agent_turn_commits(
                    turn_id, session_id, branch_id, task_id, assistant_message_id,
                    outcome, evidence_manifest_hash
                ) VALUES (
                    '40000000-0000-0000-0000-000000000003',
                    '40000000-0000-0000-0000-000000000001',
                    '40000000-0000-0000-0000-000000000002',
                    '40000000-0000-0000-0000-000000000004',
                    '40000000-0000-0000-0000-000000000006',
                    'SUCCEEDED', '%s'
                )
                """.formatted("d".repeat(64)));
    }

    private static void claimLegacyAssistantProjection(Connection connection) throws SQLException {
        execute(connection, """
                UPDATE conversation_projection_outbox
                   SET event_id = '40000000-0000-0000-0000-000000000008',
                       status = 'CLAIMED',
                       claimed_by = 'legacy-worker',
                       claim_token = '40000000-0000-0000-0000-000000000009',
                       claimed_at = now(),
                       lease_expires_at = now() + interval '5 minutes',
                       attempt_count = 1,
                       updated_at = now()
                 WHERE event_key = 'ASSISTANT_TURN_COMMITTED_V1:40000000-0000-0000-0000-000000000006'
                """);
        execute(connection, """
                INSERT INTO conversation_projection_inbox(
                    event_id, consumer_name, status, claim_token,
                    claimed_at, lease_expires_at, attempt_count
                ) VALUES (
                    '40000000-0000-0000-0000-000000000008',
                    'conversation-trajectory-v1', 'PROCESSING',
                    '40000000-0000-0000-0000-000000000010',
                    now(), now() + interval '5 minutes', 1
                )
                """);
    }

    private static void seedLegacyNativeTranscript(Connection connection) throws SQLException {
        execute(connection, """
                INSERT INTO chat_sessions(session_id, user_name)
                VALUES ('30000000-0000-0000-0000-000000000001', 'legacy-native-owner')
                """);
        execute(connection, """
                INSERT INTO agent_chat_branches(branch_id, session_id)
                VALUES (
                    '30000000-0000-0000-0000-000000000002',
                    '30000000-0000-0000-0000-000000000001'
                )
                """);
        execute(connection, """
                INSERT INTO chat_messages(id, session_id, branch_id, turn_id, task_id, role)
                VALUES (
                    '30000000-0000-0000-0000-000000000003',
                    '30000000-0000-0000-0000-000000000001',
                    '30000000-0000-0000-0000-000000000002',
                    '30000000-0000-0000-0000-000000000003',
                    '30000000-0000-0000-0000-000000000004', 'USER'
                )
                """);
        execute(connection, """
                INSERT INTO agent_runtime_native_runs(
                    run_id, session_id, branch_id, turn_id, task_id, created_at
                ) VALUES (
                    '30000000-0000-0000-0000-000000000005',
                    '30000000-0000-0000-0000-000000000001',
                    '30000000-0000-0000-0000-000000000002',
                    '30000000-0000-0000-0000-000000000003',
                    '30000000-0000-0000-0000-000000000004', now() - interval '2 days'
                )
                """);
        execute(connection, """
                INSERT INTO agent_runtime_native_events(
                    event_id, run_id, session_id, branch_id, turn_id, task_id,
                    sequence, event_type, payload, created_at
                ) VALUES (
                    '30000000-0000-0000-0000-000000000006',
                    '30000000-0000-0000-0000-000000000005',
                    '30000000-0000-0000-0000-000000000001',
                    '30000000-0000-0000-0000-000000000002',
                    '30000000-0000-0000-0000-000000000003',
                    '30000000-0000-0000-0000-000000000004',
                    1, 'RUN_STARTED', '{"status":"RUNNING"}'::jsonb,
                    now() - interval '2 days'
                )
                """);
    }

    private static Connection connection() throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void applyMigration(Connection connection, String path) throws SQLException {
        try (InputStream stream = TurnJournalRepositoryPostgresTest.class.getResourceAsStream(path)) {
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

    private static String stringValue(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static long longValue(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private record Coordinates(
            UUID journal,
            UUID session,
            UUID branch,
            UUID turn,
            UUID task,
            UUID run,
            UUID nativeEvent,
            UUID pendingNativeEvent,
            UUID approvalAssistant,
            UUID finalAssistant
    ) {
    }
}
