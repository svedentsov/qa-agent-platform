package com.svedentsov.qa.orchestration.stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantEventPayload;
import com.svedentsov.qa.assistant.contract.AssistantTurnOutcome;
import com.svedentsov.qa.assistant.contract.TurnEventEnvelope;
import lombok.RequiredArgsConstructor;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.time.Duration;

@Repository
@RequiredArgsConstructor
public class AssistantEventJournalRepository {

    private final DatabaseClient databaseClient;
    private final TransactionalOperator transactionalOperator;
    private final ObjectMapper objectMapper;
    private final OrchestrationIdSource idSource;
    private final OrchestrationTimeSource timeSource;

    /**
     * Resolves session ownership without distinguishing a missing session from a foreign one.
     * The stream admission boundary deliberately consumes only this boolean so callers cannot
     * turn FK failures or different HTTP statuses into a session-enumeration oracle.
     */
    public Mono<Boolean> isSessionOwnedBy(UUID sessionId, String ownerUsername) {
        if (sessionId == null || ownerUsername == null || ownerUsername.isBlank()) {
            return Mono.just(false);
        }
        return databaseClient.sql("""
                SELECT EXISTS (
                    SELECT 1
                      FROM chat_sessions
                     WHERE session_id = :sessionId
                       AND user_name = :ownerUsername
                ) AS owned
                """)
                .bind("sessionId", sessionId)
                .bind("ownerUsername", ownerUsername.trim())
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("owned", Boolean.class)))
                .one()
                .defaultIfEmpty(false);
    }

    public Mono<AssistantStreamRegistration> createOrLoad(
            UUID streamId, UUID commandId, UUID sessionId, String ownerUserId, String requestFingerprint
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                INSERT INTO assistant_event_streams
                    (stream_id, command_id, session_id, owner_user_id, request_fingerprint)
                VALUES (:streamId, :commandId, :sessionId, :ownerUserId, :requestFingerprint)
                ON CONFLICT (command_id) DO UPDATE
                   SET command_id = EXCLUDED.command_id
                 WHERE assistant_event_streams.owner_user_id = EXCLUDED.owner_user_id
                   AND assistant_event_streams.session_id IS NOT DISTINCT FROM EXCLUDED.session_id
                   AND assistant_event_streams.request_fingerprint = EXCLUDED.request_fingerprint
             RETURNING stream_id, command_id
                """)
                .bind("streamId", streamId)
                .bind("commandId", commandId)
                .bind("ownerUserId", ownerUserId)
                .bind("requestFingerprint", requestFingerprint);
        spec = sessionId == null ? spec.bindNull("sessionId", UUID.class) : spec.bind("sessionId", sessionId);
        return spec.map((row, metadata) -> {
                    UUID resolvedStreamId = row.get("stream_id", UUID.class);
                    UUID resolvedCommandId = row.get("command_id", UUID.class);
                    AssistantStreamCursor cursor = new AssistantStreamCursor(
                            resolvedStreamId, resolvedCommandId, -1, false
                    );
                    return new AssistantStreamRegistration(cursor, streamId.equals(resolvedStreamId));
                })
                .one();
    }

    public Mono<AssistantStreamCursor> create(
            UUID streamId, UUID commandId, UUID sessionId, String ownerUserId, String requestFingerprint
    ) {
        return createOrLoad(streamId, commandId, sessionId, ownerUserId, requestFingerprint)
                .filter(AssistantStreamRegistration::created)
                .map(AssistantStreamRegistration::cursor)
                .switchIfEmpty(Mono.error(new IllegalStateException("assistant stream was not created")));
    }

    public Mono<AssistantJournalEvent> append(
            AssistantStreamCursor cursor,
            UUID sessionId,
            String provenance,
            String eventType,
            AssistantEventPayload payload,
            boolean terminal,
            AssistantTurnOutcome outcome
    ) {
        return append(cursor, sessionId, provenance, eventType, payload, terminal, outcome, Map.of());
    }

    public Mono<AssistantJournalEvent> append(
            AssistantStreamCursor cursor,
            UUID sessionId,
            String provenance,
            String eventType,
            AssistantEventPayload payload,
            boolean terminal,
            AssistantTurnOutcome outcome,
            Map<String, Object> technicalDiagnostics
    ) {
        UUID eventId = idSource.next("assistant-event");
        String diagnosticsJson;
        try {
            diagnosticsJson = technicalDiagnostics == null || technicalDiagnostics.isEmpty()
                    ? null
                    : objectMapper.writeValueAsString(technicalDiagnostics);
        } catch (Exception error) {
            return Mono.error(new IllegalStateException("assistant diagnostics serialization failed", error));
        }
        Mono<AssistantJournalEvent> operation = databaseClient.sql("""
                        UPDATE assistant_event_streams
                           SET next_sequence = next_sequence + 1,
                               updated_at = NOW(),
                               status = CASE WHEN :terminal THEN :terminalStatus ELSE status END,
                               terminal_at = CASE WHEN :terminal THEN NOW() ELSE terminal_at END
                         WHERE stream_id = :streamId
                           AND status = 'RUNNING'
                     RETURNING next_sequence - 1 AS sequence
                        """)
                .bind("terminal", terminal)
                .bind("terminalStatus", terminalStatus(outcome))
                .bind("streamId", cursor.streamId())
                .map((row, metadata) -> row.get("sequence", Long.class))
                .one()
                .switchIfEmpty(Mono.error(new AssistantStreamNotWritableException()))
                .flatMap(sequence -> {
                    TurnEventEnvelope envelope = new TurnEventEnvelope(
                            TurnEventEnvelope.CURRENT_SCHEMA_VERSION, eventId, sequence,
                            cursor.streamId(), sessionId, cursor.commandId(), provenance,
                            eventType, timeSource.now(), payload
                    );
                    String json;
                    try {
                        json = objectMapper.writeValueAsString(envelope);
                    } catch (Exception error) {
                        return Mono.error(new IllegalStateException("assistant event serialization failed", error));
                    }
                    DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                                    INSERT INTO assistant_turn_event_journal
                                        (event_id, stream_id, sequence, schema_version, event_type, provenance,
                                         envelope_json, technical_diagnostics, terminal)
                                    VALUES (:eventId, :streamId, :sequence, 1, :eventType, :provenance,
                                            CAST(:envelope AS JSONB), CAST(:technicalDiagnostics AS JSONB), :terminal)
                                    """)
                            .bind("eventId", eventId)
                            .bind("streamId", cursor.streamId())
                            .bind("sequence", sequence)
                            .bind("eventType", eventType)
                            .bind("provenance", provenance)
                            .bind("envelope", json)
                            .bind("terminal", terminal);
                    DatabaseClient.GenericExecuteSpec insert = diagnosticsJson == null
                            ? spec.bindNull("technicalDiagnostics", String.class)
                            : spec.bind("technicalDiagnostics", diagnosticsJson);
                    return insert
                            .fetch().rowsUpdated()
                            .filter(count -> count == 1)
                            .switchIfEmpty(Mono.error(new IllegalStateException("assistant event was not appended")))
                            .thenReturn(new AssistantJournalEvent(eventId, cursor.streamId(), sequence, eventType, json, terminal));
                });
        return operation.as(transactionalOperator::transactional);
    }

    public Mono<AssistantStreamCursor> cursor(UUID eventId, String ownerUserId, UUID expectedSessionId) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                SELECT stream.stream_id, stream.command_id, event.sequence, event.terminal
                  FROM assistant_turn_event_journal event
                  JOIN assistant_event_streams stream ON stream.stream_id = event.stream_id
                 WHERE event.event_id = :eventId
                   AND stream.owner_user_id = :ownerUserId
                   AND ((:sessionId IS NULL AND stream.session_id IS NULL) OR stream.session_id = :sessionId)
                """)
                .bind("eventId", eventId)
                .bind("ownerUserId", ownerUserId);
        spec = expectedSessionId == null ? spec.bindNull("sessionId", UUID.class) : spec.bind("sessionId", expectedSessionId);
        return spec.map((row, metadata) -> new AssistantStreamCursor(
                row.get("stream_id", UUID.class), row.get("command_id", UUID.class),
                row.get("sequence", Long.class), Boolean.TRUE.equals(row.get("terminal", Boolean.class))
        )).one();
    }

    public Flux<AssistantJournalEvent> after(UUID streamId, long sequence) {
        return databaseClient.sql("""
                SELECT event_id, stream_id, sequence, event_type, envelope_json::text AS envelope_json, terminal
                  FROM assistant_turn_event_journal
                 WHERE stream_id = :streamId AND sequence > :sequence
                 ORDER BY sequence
                """)
                .bind("streamId", streamId)
                .bind("sequence", sequence)
                .map((row, metadata) -> new AssistantJournalEvent(
                        row.get("event_id", UUID.class), row.get("stream_id", UUID.class),
                        row.get("sequence", Long.class), row.get("event_type", String.class),
                        row.get("envelope_json", String.class), Boolean.TRUE.equals(row.get("terminal", Boolean.class))
                )).all();
    }

    public Mono<AssistantStreamCursor> findByCommand(UUID commandId) {
        return databaseClient.sql("""
                SELECT stream_id, command_id, next_sequence - 1 AS sequence,
                       status NOT IN ('RUNNING', 'PENDING_APPROVAL', 'RESUME_PENDING') AS terminal
                  FROM assistant_event_streams
                 WHERE command_id = :commandId
                """)
                .bind("commandId", commandId)
                .map((row, metadata) -> new AssistantStreamCursor(
                        row.get("stream_id", UUID.class),
                        row.get("command_id", UUID.class),
                        row.get("sequence", Long.class),
                        Boolean.TRUE.equals(row.get("terminal", Boolean.class))
                ))
                .one();
    }

    public Mono<AssistantStreamCursor> findOwnedByCommand(
            UUID commandId,
            String ownerUserId,
            UUID expectedSessionId
    ) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                SELECT stream_id, command_id, next_sequence - 1 AS sequence,
                       status NOT IN ('RUNNING', 'PENDING_APPROVAL', 'RESUME_PENDING') AS terminal
                  FROM assistant_event_streams
                 WHERE command_id = :commandId
                   AND owner_user_id = :ownerUserId
                   AND ((:sessionId IS NULL AND session_id IS NULL) OR session_id = :sessionId)
                """)
                .bind("commandId", commandId)
                .bind("ownerUserId", ownerUserId);
        spec = expectedSessionId == null
                ? spec.bindNull("sessionId", UUID.class)
                : spec.bind("sessionId", expectedSessionId);
        return spec.map((row, metadata) -> new AssistantStreamCursor(
                        row.get("stream_id", UUID.class),
                        row.get("command_id", UUID.class),
                        row.get("sequence", Long.class),
                        Boolean.TRUE.equals(row.get("terminal", Boolean.class))
                ))
                .one();
    }

    public Mono<Boolean> hasEventType(UUID streamId, String eventType) {
        return databaseClient.sql("""
                SELECT EXISTS (
                    SELECT 1
                      FROM assistant_turn_event_journal
                     WHERE stream_id = :streamId
                       AND event_type = :eventType
                ) AS present
                """)
                .bind("streamId", streamId)
                .bind("eventType", eventType)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("present", Boolean.class)))
                .one()
                .defaultIfEmpty(false);
    }

    public Mono<Boolean> isTerminal(UUID streamId) {
        return databaseClient.sql("""
                SELECT status NOT IN ('RUNNING', 'PENDING_APPROVAL', 'RESUME_PENDING') AS terminal
                  FROM assistant_event_streams
                 WHERE stream_id = :streamId
                """)
                .bind("streamId", streamId)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("terminal", Boolean.class)))
                .one()
                .defaultIfEmpty(false);
    }

    public Mono<Boolean> isCancelled(UUID streamId) {
        return databaseClient.sql("""
                SELECT status = 'CANCELLED' AS cancelled
                  FROM assistant_event_streams
                 WHERE stream_id = :streamId
                """)
                .bind("streamId", streamId)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("cancelled", Boolean.class)))
                .one()
                .defaultIfEmpty(false);
    }

    public Flux<AssistantStreamCursor> stale(Duration age) {
        long seconds = Math.max(60, age == null ? 600 : age.toSeconds());
        return databaseClient.sql("""
                SELECT stream_id, command_id, next_sequence - 1 AS sequence
                  FROM assistant_event_streams
                 WHERE status = 'RUNNING'
                   AND updated_at < NOW() - (:seconds * INTERVAL '1 second')
                 ORDER BY updated_at
                 LIMIT 100
                """)
                .bind("seconds", seconds)
                .map((row, metadata) -> new AssistantStreamCursor(
                        row.get("stream_id", UUID.class), row.get("command_id", UUID.class),
                        row.get("sequence", Long.class), false
                )).all();
    }

    /**
     * Removes only terminal wire-projection rows whose canonical journal has already passed
     * retention and left an owner/session-scoped tombstone. Active or merely old streams are
     * deliberately ineligible.
     */
    public Mono<Long> deleteCanonicallyRetainedBefore(Instant cutoff, int limit) {
        Instant retainedBefore = java.util.Objects.requireNonNull(cutoff, "cutoff");
        if (limit < 1 || limit > 1_000) {
            throw new IllegalArgumentException("assistant stream retention limit must be between 1 and 1000");
        }
        return databaseClient.sql("""
                WITH candidates AS (
                    SELECT stream.stream_id
                      FROM assistant_event_streams stream
                      JOIN turn_journal_cursor_tombstones tombstone
                        ON tombstone.command_id = stream.command_id
                       AND tombstone.owner_user_id = stream.owner_user_id
                       AND tombstone.session_id = stream.session_id
                     WHERE stream.terminal_at < :cutoff
                       AND stream.status NOT IN ('RUNNING', 'PENDING_APPROVAL', 'RESUME_PENDING')
                     ORDER BY stream.terminal_at, stream.stream_id
                     FOR UPDATE OF stream SKIP LOCKED
                     LIMIT :limit
                ), deleted AS (
                    DELETE FROM assistant_event_streams stream
                     USING candidates
                     WHERE stream.stream_id = candidates.stream_id
                     RETURNING stream.stream_id
                )
                SELECT COUNT(*) AS deleted_count FROM deleted
                """)
                .bind("cutoff", retainedBefore)
                .bind("limit", limit)
                .map((row, metadata) -> row.get("deleted_count", Long.class))
                .one()
                .defaultIfEmpty(0L);
    }

    private String terminalStatus(AssistantTurnOutcome outcome) {
        return (outcome == null ? AssistantTurnOutcome.FAILED : outcome).name();
    }
}

record AssistantStreamRegistration(AssistantStreamCursor cursor, boolean created) {
}
