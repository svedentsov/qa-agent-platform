package com.svedentsov.qa.iam.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

@Repository
public class IamAuditRepository {

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    public IamAuditRepository(DatabaseClient databaseClient, ObjectMapper objectMapper) {
        this.databaseClient = databaseClient;
        this.objectMapper = objectMapper;
    }

    public Mono<Void> append(IamAuditEvent event) {
        return appendReturningId(event).then();
    }

    public Mono<UUID> appendReturningId(IamAuditEvent event) {
        String serializedMetadata = metadata(event.metadata());
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO iam_security_audit_events (
                            occurred_at, event_type, outcome, actor_user_id, actor_username,
                            actor_type, target_type, target_id, target_identifier, reason,
                            correlation_id, remote_address, metadata
                        ) VALUES (
                            :occurredAt, :eventType, :outcome, :actorUserId, :actorUsername,
                            :actorType, :targetType, :targetId, :targetIdentifier, :reason,
                            :correlationId, :remoteAddress, CAST(:metadata AS jsonb)
                        )
                        RETURNING id
                        """)
                .bind("occurredAt", event.occurredAt().atOffset(ZoneOffset.UTC))
                .bind("eventType", event.eventType())
                .bind("outcome", event.outcome())
                .bind("actorType", event.actorType())
                .bind("metadata", serializedMetadata);
        spec = bindNullable(spec, "actorUserId", event.actorUserId(), UUID.class);
        spec = bindNullable(spec, "actorUsername", event.actorUsername(), String.class);
        spec = bindNullable(spec, "targetType", event.targetType(), String.class);
        spec = bindNullable(spec, "targetId", event.targetId(), UUID.class);
        spec = bindNullable(spec, "targetIdentifier", event.targetIdentifier(), String.class);
        spec = bindNullable(spec, "reason", event.reason(), String.class);
        spec = bindNullable(spec, "correlationId", event.correlationId(), String.class);
        spec = bindNullable(spec, "remoteAddress", event.remoteAddress(), String.class);
        return spec.map((row, metadata) -> row.get("id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException("IAM audit insert returned no id")));
    }

    public Mono<Long> countOlderThan(Instant cutoff) {
        return databaseClient.sql("""
                        SELECT count(*) AS backlog
                        FROM iam_security_audit_events
                        WHERE occurred_at < :cutoff
                        """)
                .bind("cutoff", cutoff.atOffset(ZoneOffset.UTC))
                .map((row, metadata) -> {
                    Long value = row.get("backlog", Long.class);
                    return value == null ? 0L : value;
                })
                .one()
                .defaultIfEmpty(0L);
    }

    private String metadata(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize IAM audit metadata", exception);
        }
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
