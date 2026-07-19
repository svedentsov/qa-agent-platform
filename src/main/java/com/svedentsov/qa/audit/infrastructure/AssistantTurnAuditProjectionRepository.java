package com.svedentsov.qa.audit.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** Finds terminal assistant failures that do not yet have a canonical Audit projection. */
@Repository
public class AssistantTurnAuditProjectionRepository {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    public AssistantTurnAuditProjectionRepository(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this.databaseClient = databaseClient;
        this.objectMapper = objectMapper;
    }

    public Flux<AssistantTurnAuditProjectionRow> findUnprojected(int limit) {
        if (limit < 1 || limit > 500) {
            return Flux.error(new IllegalArgumentException(
                    "Assistant turn Audit projection limit must be between 1 and 500"
            ));
        }
        return databaseClient.sql("""
                        SELECT journal.event_id,
                               journal.stream_id,
                               stream.command_id,
                               stream.session_id,
                               journal.sequence AS journal_sequence,
                               stream.owner_user_id,
                               journal.provenance,
                               journal.envelope_json #>> '{payload,outcome}' AS assistant_outcome,
                               journal.envelope_json #>> '{payload,error,code}' AS error_code,
                               journal.envelope_json #>> '{payload,error,safeMessage}' AS safe_message,
                               journal.envelope_json #>> '{payload,error,diagnosticReference}' AS diagnostic_reference,
                               journal.technical_diagnostics::text AS technical_diagnostics,
                               COALESCE(
                                   (journal.envelope_json ->> 'occurredAt')::timestamptz,
                                   journal.created_at
                               ) AS occurred_at
                          FROM assistant_turn_event_journal journal
                          JOIN assistant_event_streams stream
                            ON stream.stream_id = journal.stream_id
                         WHERE journal.event_type = 'failed'
                           AND journal.terminal = TRUE
                           AND NOT EXISTS (
                               SELECT 1
                                 FROM audit_events projected
                                WHERE projected.source_system = 'assistant-runtime'
                                  AND projected.source_record_type = 'assistant_turn_event_journal'
                                  AND projected.source_record_id = journal.event_id::text
                                  AND projected.source_sequence = 0
                           )
                         ORDER BY journal.created_at, journal.event_id
                         LIMIT :limit
                        """)
                .bind("limit", limit)
                .map((row, metadata) -> new AssistantTurnAuditProjectionRow(
                        row.get("event_id", UUID.class),
                        row.get("stream_id", UUID.class),
                        row.get("command_id", UUID.class),
                        row.get("session_id", UUID.class),
                        number(row.get("journal_sequence", Number.class)),
                        row.get("owner_user_id", String.class),
                        row.get("provenance", String.class),
                        row.get("assistant_outcome", String.class),
                        row.get("error_code", String.class),
                        row.get("safe_message", String.class),
                        row.get("diagnostic_reference", String.class),
                        parseMap(row.get("technical_diagnostics", String.class)),
                        row.get("occurred_at", OffsetDateTime.class).toInstant()
                ))
                .all();
    }

    private Map<String, Object> parseMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, MAP_TYPE);
        } catch (Exception error) {
            throw new IllegalStateException("assistant technical diagnostics JSON is invalid", error);
        }
    }

    private static long number(Number value) {
        return value == null ? 0L : value.longValue();
    }
}
