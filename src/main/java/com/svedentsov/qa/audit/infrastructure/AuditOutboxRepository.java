package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.domain.AuditEventEnvelope;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

@Repository
public class AuditOutboxRepository {

    private final DatabaseClient databaseClient;
    private final AuditEventFactory eventFactory;

    public AuditOutboxRepository(DatabaseClient databaseClient, AuditEventFactory eventFactory) {
        this.databaseClient = databaseClient;
        this.eventFactory = eventFactory;
    }

    public Mono<Void> enqueue(AuditEventEnvelope event) {
        String payload = eventFactory.serialize(event);
        return databaseClient.sql("""
                        INSERT INTO audit_event_outbox (event_id, event_type, payload_json)
                        VALUES (:eventId, :eventType, CAST(:payload AS jsonb))
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .bind("eventId", event.eventId())
                .bind("eventType", event.eventType())
                .bind("payload", payload)
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1L
                        ? Mono.empty()
                        : verifyIdempotentReplay(event, payload));
    }

    public Flux<AuditOutboxRecord> claimBatch(String owner, int limit, Duration lease) {
        if (owner == null || owner.isBlank() || owner.length() > 120) {
            return Flux.error(new IllegalArgumentException("A bounded outbox lease owner is required"));
        }
        if (limit < 1 || limit > 500) {
            return Flux.error(new IllegalArgumentException("Outbox claim limit must be between 1 and 500"));
        }
        long leaseSeconds = Math.max(1L, Math.min(300L, lease.toSeconds()));
        return databaseClient.sql("""
                        WITH candidates AS (
                            SELECT outbox_id
                              FROM audit_event_outbox
                             WHERE (status IN ('PENDING', 'RETRY') AND available_at <= now())
                                OR (status = 'PROCESSING' AND lease_until < now())
                             ORDER BY available_at, created_at, outbox_id
                             LIMIT :limit
                             FOR UPDATE SKIP LOCKED
                        )
                        UPDATE audit_event_outbox outbox
                           SET status = 'PROCESSING',
                               attempt_count = outbox.attempt_count + 1,
                               claim_token = gen_random_uuid(),
                               lease_owner = :owner,
                               lease_until = now() + make_interval(secs => :leaseSeconds),
                               last_error_code = NULL
                          FROM candidates
                         WHERE outbox.outbox_id = candidates.outbox_id
                        RETURNING outbox.outbox_id, outbox.event_id, outbox.event_type,
                                  outbox.payload_json::text AS payload_json,
                                  outbox.attempt_count, outbox.claim_token
                        """)
                .bind("limit", limit)
                .bind("owner", owner.trim())
                .bind("leaseSeconds", Math.toIntExact(leaseSeconds))
                .map((row, metadata) -> new AuditOutboxRecord(
                        row.get("outbox_id", UUID.class),
                        row.get("event_id", UUID.class),
                        row.get("event_type", String.class),
                        row.get("payload_json", String.class),
                        number(row.get("attempt_count", Number.class)),
                        row.get("claim_token", UUID.class)
                ))
                .all();
    }

    public Mono<Boolean> markPublished(AuditOutboxRecord record) {
        return databaseClient.sql("""
                        UPDATE audit_event_outbox
                           SET status = 'PUBLISHED', published_at = now(),
                               claim_token = NULL, lease_owner = NULL, lease_until = NULL
                         WHERE outbox_id = :outboxId
                           AND status = 'PROCESSING'
                           AND claim_token = :claimToken
                        """)
                .bind("outboxId", record.outboxId())
                .bind("claimToken", record.claimToken())
                .fetch().rowsUpdated()
                .map(updated -> updated == 1L);
    }

    public Mono<Boolean> markFailed(
            AuditOutboxRecord record,
            String errorCode,
            Instant retryAt,
            boolean quarantine
    ) {
        String safeErrorCode = safeErrorCode(errorCode);
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        UPDATE audit_event_outbox
                           SET status = :status,
                               available_at = :availableAt,
                               last_error_code = :errorCode,
                               quarantined_at = CASE WHEN :quarantine THEN now() ELSE NULL END,
                               claim_token = NULL, lease_owner = NULL, lease_until = NULL
                         WHERE outbox_id = :outboxId
                           AND status = 'PROCESSING'
                           AND claim_token = :claimToken
                        """)
                .bind("status", quarantine ? "QUARANTINED" : "RETRY")
                .bind("availableAt", retryAt.atOffset(ZoneOffset.UTC))
                .bind("errorCode", safeErrorCode)
                .bind("quarantine", quarantine)
                .bind("outboxId", record.outboxId())
                .bind("claimToken", record.claimToken());
        return spec.fetch().rowsUpdated().map(updated -> updated == 1L);
    }

    public Mono<Boolean> replayQuarantined(UUID outboxId, String operatorId) {
        if (outboxId == null) {
            return Mono.error(new IllegalArgumentException("A quarantined outbox id is required"));
        }
        String safeOperator = boundedOperator(operatorId);
        return databaseClient.sql("""
                        UPDATE audit_event_outbox
                           SET status = 'RETRY',
                               attempt_count = 0,
                               available_at = now(),
                               claim_token = NULL,
                               lease_owner = NULL,
                               lease_until = NULL,
                               replay_count = replay_count + 1,
                               last_replayed_at = now(),
                               last_replayed_by = :operatorId
                         WHERE outbox_id = :outboxId
                           AND status = 'QUARANTINED'
                        """)
                .bind("operatorId", safeOperator)
                .bind("outboxId", outboxId)
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1L);
    }

    public Mono<AuditOutboxHealthSnapshot> healthSnapshot() {
        return databaseClient.sql("""
                        SELECT
                            count(*) FILTER (
                                WHERE (status IN ('PENDING', 'RETRY') AND available_at <= now())
                                   OR (status = 'PROCESSING' AND lease_until < now())
                            ) AS claimable,
                            count(*) FILTER (WHERE status = 'PROCESSING') AS processing,
                            count(*) FILTER (WHERE status = 'QUARANTINED') AS quarantined,
                            COALESCE(EXTRACT(EPOCH FROM (
                                now() - min(created_at) FILTER (
                                    WHERE status IN ('PENDING', 'RETRY') AND available_at <= now()
                                )
                            )), 0) AS oldest_age_seconds
                          FROM audit_event_outbox
                        """)
                .map((row, metadata) -> new AuditOutboxHealthSnapshot(
                        longNumber(row.get("claimable", Number.class)),
                        longNumber(row.get("processing", Number.class)),
                        longNumber(row.get("quarantined", Number.class)),
                        Math.max(0L, longNumber(row.get("oldest_age_seconds", Number.class)))
                ))
                .one()
                .defaultIfEmpty(new AuditOutboxHealthSnapshot(0, 0, 0, 0));
    }

    private Mono<Void> verifyIdempotentReplay(AuditEventEnvelope event, String payload) {
        return databaseClient.sql("""
                        SELECT EXISTS (
                            SELECT 1
                              FROM audit_event_outbox
                             WHERE event_id = :eventId
                               AND event_type = :eventType
                               AND payload_json = CAST(:payload AS jsonb)
                        ) AS identical
                        """)
                .bind("eventId", event.eventId())
                .bind("eventType", event.eventType())
                .bind("payload", payload)
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("identical", Boolean.class)))
                .one()
                .flatMap(identical -> identical
                        ? Mono.empty()
                        : Mono.error(new AuditOutboxConflictException(
                                "Audit outbox event id was reused with different canonical content"
                        )));
    }

    private int number(Number value) {
        return value == null ? 0 : value.intValue();
    }

    private long longNumber(Number value) {
        return value == null ? 0L : value.longValue();
    }

    private String safeErrorCode(String value) {
        String normalized = value == null ? "AUDIT_OUTBOX_FAILURE" : value.replaceAll("[^A-Za-z0-9_.-]", "_");
        return normalized.substring(0, Math.min(120, normalized.length()));
    }

    private String boundedOperator(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("A stable replay operator id is required");
        }
        String normalized = value.trim();
        if (normalized.length() > 200 || normalized.contains("\n") || normalized.contains("\r")) {
            throw new IllegalArgumentException("Replay operator id is invalid");
        }
        return normalized;
    }
}
