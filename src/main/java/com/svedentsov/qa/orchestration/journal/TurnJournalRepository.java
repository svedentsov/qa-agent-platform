package com.svedentsov.qa.orchestration.journal;

import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** PostgreSQL persistence boundary for the canonical journal and its retention cursor. */
@Repository
class TurnJournalRepository {

    private final DatabaseClient databaseClient;

    TurnJournalRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    Mono<Void> ensureHead(TurnJournalAppendCommand command) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                INSERT INTO turn_journal_heads(
                    journal_id, command_id, session_id, branch_id, turn_id,
                    task_id, runtime_run_id, assistant_message_id, owner_user_id,
                    created_at, updated_at
                ) VALUES (
                    :journalId, :commandId, :sessionId, :branchId, :turnId,
                    :taskId, :runtimeRunId, :assistantMessageId, :ownerUserId,
                    :occurredAt, :occurredAt
                )
                ON CONFLICT DO NOTHING
                """)
                .bind("journalId", command.journalId())
                .bind("commandId", command.commandId())
                .bind("sessionId", command.sessionId())
                .bind("branchId", command.branchId())
                .bind("turnId", command.turnId())
                .bind("ownerUserId", command.ownerUserId())
                .bind("occurredAt", command.occurredAt());
        spec = bindNullable(spec, "taskId", command.taskId(), UUID.class);
        spec = bindNullable(spec, "runtimeRunId", command.runtimeRunId(), UUID.class);
        spec = bindNullable(spec, "assistantMessageId", command.assistantMessageId(), UUID.class);
        return spec.fetch().rowsUpdated().then();
    }

    Mono<TurnJournalHead> findHead(UUID journalId) {
        return databaseClient.sql("""
                SELECT journal_id, command_id, session_id, branch_id, turn_id,
                       task_id, runtime_run_id, assistant_message_id, owner_user_id,
                       status, next_sequence, fully_projected_sequence,
                       terminal_outcome, optimistic_version
                  FROM turn_journal_heads
                 WHERE journal_id = :journalId
                """)
                .bind("journalId", Objects.requireNonNull(journalId, "journalId"))
                .map((row, metadata) -> mapHead(row))
                .one();
    }

    Mono<TurnJournalHead> findOwnedHead(UUID journalId, String ownerUserId) {
        return databaseClient.sql("""
                SELECT journal_id, command_id, session_id, branch_id, turn_id,
                       task_id, runtime_run_id, assistant_message_id, owner_user_id,
                       status, next_sequence, fully_projected_sequence,
                       terminal_outcome, optimistic_version
                  FROM turn_journal_heads
                 WHERE journal_id = :journalId AND owner_user_id = :ownerUserId
                """)
                .bind("journalId", Objects.requireNonNull(journalId, "journalId"))
                .bind("ownerUserId", requireText(ownerUserId, "ownerUserId"))
                .map((row, metadata) -> mapHead(row))
                .one();
    }

    Mono<StoredTurnJournalEvent> findByIdempotency(UUID journalId, String idempotencyKey) {
        return databaseClient.sql("""
                SELECT event_id, journal_id, sequence, idempotency_key, event_kind,
                       session_id, branch_id, turn_id, task_id, runtime_run_id,
                       assistant_message_id, outcome, causation_native_event_id,
                       source_native_event_id, visibility, terminal,
                       envelope_json, payload_hash, occurred_at
                  FROM turn_journal_events
                 WHERE journal_id = :journalId AND idempotency_key = :idempotencyKey
                """)
                .bind("journalId", Objects.requireNonNull(journalId, "journalId"))
                .bind("idempotencyKey", requireText(idempotencyKey, "idempotencyKey"))
                .map((row, metadata) -> mapEvent(row))
                .one();
    }

    Mono<TurnJournalReservation> reserve(
            TurnJournalAppendCommand command,
            long expectedVersion
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                UPDATE turn_journal_heads
                   SET task_id = COALESCE(task_id, :taskId),
                       runtime_run_id = COALESCE(runtime_run_id, :runtimeRunId),
                       assistant_message_id = CASE
                           WHEN :terminal THEN COALESCE(assistant_message_id, :assistantMessageId)
                           ELSE assistant_message_id
                       END,
                       next_sequence = next_sequence + 1,
                       status = CASE WHEN :terminal THEN 'TERMINAL' ELSE status END,
                       terminal_event_id = CASE WHEN :terminal THEN :eventId ELSE terminal_event_id END,
                       terminal_outcome = CASE WHEN :terminal THEN :outcome ELSE terminal_outcome END,
                       terminal_at = CASE WHEN :terminal THEN :occurredAt ELSE terminal_at END,
                       updated_at = GREATEST(clock_timestamp(), updated_at + INTERVAL '1 microsecond'),
                       optimistic_version = optimistic_version + 1
                 WHERE journal_id = :journalId
                   AND optimistic_version = :expectedVersion
                   AND status = 'OPEN'
                   AND (task_id IS NULL OR task_id IS NOT DISTINCT FROM :taskId)
                   AND (runtime_run_id IS NULL OR runtime_run_id IS NOT DISTINCT FROM :runtimeRunId)
                   AND (NOT :terminal OR assistant_message_id IS NULL
                        OR assistant_message_id IS NOT DISTINCT FROM :assistantMessageId)
                RETURNING next_sequence - 1 AS sequence, optimistic_version,
                          task_id, runtime_run_id, assistant_message_id
                """)
                .bind("terminal", command.terminal())
                .bind("eventId", command.eventId())
                .bind("occurredAt", command.occurredAt())
                .bind("journalId", command.journalId())
                .bind("expectedVersion", expectedVersion);
        spec = bindNullable(spec, "taskId", command.taskId(), UUID.class);
        spec = bindNullable(spec, "runtimeRunId", command.runtimeRunId(), UUID.class);
        spec = bindNullable(spec, "assistantMessageId", command.assistantMessageId(), UUID.class);
        spec = bindNullable(spec, "outcome", command.outcome() == null ? null : command.outcome().name(), String.class);
        return spec.map((row, metadata) -> new TurnJournalReservation(
                        require(row, "sequence", Long.class),
                        require(row, "optimistic_version", Long.class),
                        row.get("task_id", UUID.class),
                        row.get("runtime_run_id", UUID.class),
                        row.get("assistant_message_id", UUID.class)))
                .one()
                .switchIfEmpty(Mono.error(new TurnJournalCasConflictException()));
    }

    Mono<StoredTurnJournalEvent> insert(
            TurnJournalAppendCommand command,
            TurnJournalReservation reservation,
            String envelopeJson
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                INSERT INTO turn_journal_events(
                    event_id, journal_id, command_id, sequence, idempotency_key,
                    event_kind, session_id, branch_id, turn_id, task_id, runtime_run_id,
                    assistant_message_id, outcome, causation_native_event_id,
                    source_native_event_id, visibility, terminal, envelope_json, occurred_at
                ) VALUES (
                    :eventId, :journalId, :commandId, :sequence, :idempotencyKey,
                    :eventKind, :sessionId, :branchId, :turnId, :taskId, :runtimeRunId,
                    :assistantMessageId, :outcome, :causationNativeEventId,
                    :sourceNativeEventId, :visibility, :terminal, CAST(:envelopeJson AS JSONB),
                    :occurredAt
                )
                RETURNING event_id, journal_id, sequence, idempotency_key, event_kind,
                          session_id, branch_id, turn_id, task_id, runtime_run_id,
                          assistant_message_id, outcome, causation_native_event_id,
                          source_native_event_id, visibility, terminal,
                          envelope_json, payload_hash, occurred_at
                """)
                .bind("eventId", command.eventId())
                .bind("journalId", command.journalId())
                .bind("commandId", command.commandId())
                .bind("sequence", reservation.sequence())
                .bind("idempotencyKey", command.idempotencyKey())
                .bind("eventKind", command.kind().name())
                .bind("sessionId", command.sessionId())
                .bind("branchId", command.branchId())
                .bind("turnId", command.turnId())
                .bind("visibility", command.visibility().name())
                .bind("terminal", command.terminal())
                .bind("envelopeJson", envelopeJson)
                .bind("occurredAt", command.occurredAt());
        spec = bindNullable(spec, "taskId", reservation.taskId(), UUID.class);
        spec = bindNullable(spec, "runtimeRunId", reservation.runtimeRunId(), UUID.class);
        spec = bindNullable(spec, "assistantMessageId", command.assistantMessageId(), UUID.class);
        spec = bindNullable(spec, "outcome", command.outcome() == null ? null : command.outcome().name(), String.class);
        spec = bindNullable(spec, "causationNativeEventId", command.causationNativeEventId(), UUID.class);
        spec = bindNullable(spec, "sourceNativeEventId", command.sourceNativeEventId(), UUID.class);
        return spec.map((row, metadata) -> mapEvent(row)).one();
    }

    Flux<StoredTurnJournalEvent> eventsAfter(
            UUID journalId,
            long sequence,
            int limit,
            boolean includeInternal
    ) {
        String sql = """
                SELECT event_id, journal_id, sequence, idempotency_key, event_kind,
                       session_id, branch_id, turn_id, task_id, runtime_run_id,
                       assistant_message_id, outcome, causation_native_event_id,
                       source_native_event_id, visibility, terminal,
                       envelope_json, payload_hash, occurred_at
                  FROM turn_journal_events
                 WHERE journal_id = :journalId AND sequence > :sequence
                """ + (includeInternal ? "" : " AND visibility = 'PUBLIC'") + """
                 ORDER BY sequence
                 LIMIT :limit
                """;
        return databaseClient.sql(sql)
                .bind("journalId", Objects.requireNonNull(journalId, "journalId"))
                .bind("sequence", sequence)
                .bind("limit", limit)
                .map((row, metadata) -> mapEvent(row))
                .all();
    }

    Mono<TurnJournalTombstone> findTombstone(UUID journalId, String ownerUserId) {
        String sql = """
                SELECT journal_id, command_id, session_id, branch_id, turn_id,
                       task_id, runtime_run_id, assistant_message_id,
                       last_sequence, terminal_outcome, retained_at, expires_at
                  FROM turn_journal_cursor_tombstones
                 WHERE journal_id = :journalId
                   AND expires_at > now()
                """ + (ownerUserId == null ? "" : " AND owner_user_id = :ownerUserId");
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("journalId", Objects.requireNonNull(journalId, "journalId"));
        if (ownerUserId != null) {
            spec = spec.bind("ownerUserId", requireText(ownerUserId, "ownerUserId"));
        }
        return spec.map((row, metadata) -> mapTombstone(row)).one();
    }

    Mono<TurnJournalEventCursor> findEventCursor(UUID eventId, String ownerUserId) {
        String sql = """
                SELECT event.journal_id, event.sequence
                  FROM turn_journal_events event
                  JOIN turn_journal_heads head ON head.journal_id = event.journal_id
                 WHERE event.event_id = :eventId
                """ + (ownerUserId == null ? "" : " AND head.owner_user_id = :ownerUserId");
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("eventId", Objects.requireNonNull(eventId, "eventId"));
        if (ownerUserId != null) {
            spec = spec.bind("ownerUserId", requireText(ownerUserId, "ownerUserId"));
        }
        return spec.map((row, metadata) -> new TurnJournalEventCursor(
                row.get("journal_id", UUID.class), require(row, "sequence", Long.class))).one();
    }

    Mono<TurnJournalEventCursor> findEventTombstone(UUID eventId, String ownerUserId) {
        String sql = """
                SELECT journal_id, sequence
                  FROM turn_journal_event_cursor_tombstones
                 WHERE event_id = :eventId
                   AND expires_at > now()
                """ + (ownerUserId == null ? "" : " AND owner_user_id = :ownerUserId");
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(sql)
                .bind("eventId", Objects.requireNonNull(eventId, "eventId"));
        if (ownerUserId != null) {
            spec = spec.bind("ownerUserId", requireText(ownerUserId, "ownerUserId"));
        }
        return spec.map((row, metadata) -> new TurnJournalEventCursor(
                row.get("journal_id", UUID.class), require(row, "sequence", Long.class))).one();
    }

    /** Deletes only terminal, fully projected journals; the database writes a 410 tombstone. */
    Mono<Long> deleteResolvedProjectedBefore(Instant cutoff, int limit) {
        if (limit < 1 || limit > 10_000) {
            throw new IllegalArgumentException("limit must be between 1 and 10000");
        }
        return databaseClient.sql("""
                WITH eligible AS (
                    SELECT journal_id
                      FROM turn_journal_heads
                     WHERE status = 'TERMINAL'
                       AND terminal_at < :cutoff
                       AND fully_projected_sequence = next_sequence - 1
                     ORDER BY terminal_at, journal_id
                     FOR UPDATE SKIP LOCKED
                     LIMIT :limit
                )
                DELETE FROM turn_journal_heads head
                 USING eligible
                 WHERE head.journal_id = eligible.journal_id
                """)
                .bind("cutoff", Objects.requireNonNull(cutoff, "cutoff"))
                .bind("limit", limit)
                .fetch().rowsUpdated();
    }

    private static TurnJournalHead mapHead(Row row) {
        String terminalOutcome = row.get("terminal_outcome", String.class);
        return new TurnJournalHead(
                row.get("journal_id", UUID.class),
                row.get("command_id", UUID.class),
                row.get("session_id", UUID.class),
                row.get("branch_id", UUID.class),
                row.get("turn_id", UUID.class),
                row.get("task_id", UUID.class),
                row.get("runtime_run_id", UUID.class),
                row.get("assistant_message_id", UUID.class),
                row.get("owner_user_id", String.class),
                row.get("status", String.class),
                require(row, "next_sequence", Long.class),
                require(row, "fully_projected_sequence", Long.class),
                terminalOutcome == null ? null : TurnOutcome.valueOf(terminalOutcome),
                require(row, "optimistic_version", Long.class));
    }

    private static StoredTurnJournalEvent mapEvent(Row row) {
        String outcome = row.get("outcome", String.class);
        Json envelope = row.get("envelope_json", Json.class);
        return new StoredTurnJournalEvent(
                row.get("event_id", UUID.class),
                row.get("journal_id", UUID.class),
                require(row, "sequence", Long.class),
                row.get("idempotency_key", String.class),
                TurnJournalAppendCommand.Kind.valueOf(row.get("event_kind", String.class)),
                row.get("session_id", UUID.class),
                row.get("branch_id", UUID.class),
                row.get("turn_id", UUID.class),
                row.get("task_id", UUID.class),
                row.get("runtime_run_id", UUID.class),
                row.get("assistant_message_id", UUID.class),
                outcome == null ? null : TurnOutcome.valueOf(outcome),
                row.get("causation_native_event_id", UUID.class),
                row.get("source_native_event_id", UUID.class),
                TurnJournalAppendCommand.Visibility.valueOf(row.get("visibility", String.class)),
                Boolean.TRUE.equals(row.get("terminal", Boolean.class)),
                envelope == null ? "{}" : envelope.asString(),
                row.get("payload_hash", String.class),
                instant(row, "occurred_at"));
    }

    private static TurnJournalTombstone mapTombstone(Row row) {
        return new TurnJournalTombstone(
                row.get("journal_id", UUID.class),
                row.get("command_id", UUID.class),
                row.get("session_id", UUID.class),
                row.get("branch_id", UUID.class),
                row.get("turn_id", UUID.class),
                row.get("task_id", UUID.class),
                row.get("runtime_run_id", UUID.class),
                row.get("assistant_message_id", UUID.class),
                require(row, "last_sequence", Long.class),
                TurnOutcome.valueOf(require(row, "terminal_outcome", String.class)),
                instant(row, "retained_at"),
                instant(row, "expires_at"));
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static String requireText(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static <T> T require(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }
}
