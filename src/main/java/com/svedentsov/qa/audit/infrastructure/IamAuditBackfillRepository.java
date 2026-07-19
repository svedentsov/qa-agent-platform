package com.svedentsov.qa.audit.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.IamAuditBackfillPosition;
import com.svedentsov.qa.audit.application.IamLegacyAuditRow;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

/** Read-only keyset adapter for the legacy IAM Audit source. */
@Repository
public class IamAuditBackfillRepository {

    private static final TypeReference<Map<String, Object>> METADATA_TYPE = new TypeReference<>() { };

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    public IamAuditBackfillRepository(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this.databaseClient = databaseClient;
        this.objectMapper = objectMapper;
    }

    public Mono<IamAuditBackfillPosition> highWatermark() {
        return databaseClient.sql("""
                        SELECT occurred_at, id
                          FROM iam_security_audit_events
                         ORDER BY occurred_at DESC, id DESC
                         LIMIT 1
                        """)
                .map((row, metadata) -> position(row))
                .one();
    }

    public Flux<IamLegacyAuditRow> loadBatch(
            IamAuditBackfillPosition after,
            IamAuditBackfillPosition upperBound,
            int batchSize
    ) {
        String afterPredicate = after == null
                ? ""
                : " AND (occurred_at, id) > (:afterOccurredAt, :afterEventId) ";
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        SELECT id, occurred_at, event_type, outcome,
                               actor_user_id, actor_username, actor_type,
                               target_type, target_id, correlation_id, remote_address,
                               metadata::text AS metadata_json
                          FROM iam_security_audit_events
                         WHERE (occurred_at, id) <= (:upperOccurredAt, :upperEventId)
                        """ + afterPredicate + """
                         ORDER BY occurred_at, id
                         LIMIT :batchSize
                        """)
                .bind("upperOccurredAt", upperBound.occurredAt().atOffset(ZoneOffset.UTC))
                .bind("upperEventId", upperBound.eventId())
                .bind("batchSize", batchSize);
        if (after != null) {
            spec = spec.bind("afterOccurredAt", after.occurredAt().atOffset(ZoneOffset.UTC))
                    .bind("afterEventId", after.eventId());
        }
        return spec.map((row, metadata) -> legacyRow(row)).all();
    }

    public Mono<AuditProvenance> findExistingProvenance(UUID legacyEventId, long sequence) {
        return databaseClient.sql("""
                        SELECT provenance
                          FROM audit_events
                         WHERE source_system = 'iam'
                           AND source_record_type = 'iam_security_audit_events'
                           AND source_record_id = :sourceRecordId
                           AND source_sequence = :sourceSequence
                        """)
                .bind("sourceRecordId", legacyEventId.toString())
                .bind("sourceSequence", sequence)
                .map((row, metadata) -> AuditProvenance.valueOf(row.get("provenance", String.class)))
                .one();
    }

    private IamAuditBackfillPosition position(Row row) {
        OffsetDateTime occurredAt = row.get("occurred_at", OffsetDateTime.class);
        UUID id = row.get("id", UUID.class);
        if (occurredAt == null || id == null) {
            throw new IllegalStateException("Legacy IAM Audit keyset row is incomplete");
        }
        return new IamAuditBackfillPosition(occurredAt.toInstant(), id);
    }

    private IamLegacyAuditRow legacyRow(Row row) {
        IamAuditBackfillPosition position = position(row);
        return new IamLegacyAuditRow(
                position.eventId(),
                position.occurredAt(),
                row.get("event_type", String.class),
                row.get("outcome", String.class),
                row.get("actor_user_id", UUID.class),
                row.get("actor_username", String.class),
                row.get("actor_type", String.class),
                row.get("target_type", String.class),
                row.get("target_id", UUID.class),
                row.get("correlation_id", String.class),
                row.get("remote_address", String.class),
                metadata(row.get("metadata_json", String.class))
        );
    }

    private Map<String, Object> metadata(String json) {
        try {
            return json == null ? Map.of() : objectMapper.readValue(json, METADATA_TYPE);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to decode legacy IAM Audit metadata", exception);
        }
    }
}
