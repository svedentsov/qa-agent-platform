package com.svedentsov.qa.orchestration.conversation.projection;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

@Repository
class ConversationProjectionRepository {

    private static final String LEASE_EXHAUSTED = "PROJECTION_LEASE_EXHAUSTED";

    private final DatabaseClient databaseClient;
    private final OrchestrationIdSource idSource;

    public ConversationProjectionRepository(DatabaseClient databaseClient) {
        this(databaseClient, new SystemOrchestrationIdSource());
    }

    @Autowired
    public ConversationProjectionRepository(
            DatabaseClient databaseClient,
            OrchestrationIdSource idSource
    ) {
        this.databaseClient = databaseClient;
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    public Mono<ConversationProjectionEvent> enqueue(ConversationProjectionDraft draft) {
        ConversationProjectionDraft event = Objects.requireNonNull(draft, "draft");
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                INSERT INTO conversation_projection_outbox (
                    event_id, event_key, event_type, schema_version,
                    session_id, branch_id, turn_id, user_message_id, assistant_message_id, task_id,
                    payload_json, available_at, max_attempts
                ) VALUES (
                    :eventId, :eventKey, :eventType, 1,
                    :sessionId, :branchId, :turnId, :userMessageId, :assistantMessageId, :taskId,
                    CAST(:payloadJson AS jsonb), :availableAt, :maxAttempts
                )
                ON CONFLICT (event_key) DO UPDATE
                    SET event_key = conversation_projection_outbox.event_key
                WHERE conversation_projection_outbox.event_type = EXCLUDED.event_type
                  AND conversation_projection_outbox.session_id = EXCLUDED.session_id
                  AND conversation_projection_outbox.branch_id = EXCLUDED.branch_id
                  AND conversation_projection_outbox.turn_id = EXCLUDED.turn_id
                  AND conversation_projection_outbox.user_message_id = EXCLUDED.user_message_id
                  AND conversation_projection_outbox.assistant_message_id IS NOT DISTINCT FROM EXCLUDED.assistant_message_id
                  AND conversation_projection_outbox.task_id IS NOT DISTINCT FROM EXCLUDED.task_id
                RETURNING *
                """)
                .bind("eventId", idSource.next("conversation-projection-event"))
                .bind("eventKey", event.eventKey())
                .bind("eventType", event.eventType().name())
                .bind("sessionId", event.sessionId())
                .bind("branchId", event.branchId())
                .bind("turnId", event.turnId())
                .bind("userMessageId", event.userMessageId())
                .bind("payloadJson", event.payloadJson())
                .bind("availableAt", event.availableAt())
                .bind("maxAttempts", event.maxAttempts());
        spec = bindNullable(spec, "assistantMessageId", event.assistantMessageId(), UUID.class);
        spec = bindNullable(spec, "taskId", event.taskId(), UUID.class);
        return spec.map((row, metadata) -> mapEvent(row)).one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Projection event key is already bound to different coordinates: " + event.eventKey())));
    }

    public Mono<ConversationProjectionEvent> findByEventKey(String eventKey) {
        String key = requireText(eventKey, "eventKey");
        return databaseClient.sql("SELECT * FROM conversation_projection_outbox WHERE event_key = :eventKey")
                .bind("eventKey", key)
                .map((row, metadata) -> mapEvent(row))
                .one();
    }

    public Mono<ConversationProjectionEvent> claimNext(String workerId, Instant now, Duration leaseDuration) {
        String worker = requireText(workerId, "workerId");
        Instant claimedAt = Objects.requireNonNull(now, "now");
        Duration lease = requirePositive(leaseDuration, "leaseDuration");
        UUID claimToken = idSource.next("conversation-projection-outbox-claim");
        return databaseClient.sql("""
                WITH exhausted AS (
                    UPDATE conversation_projection_outbox
                    SET status = 'DEAD_LETTER',
                        claimed_by = NULL,
                        claim_token = NULL,
                        claimed_at = NULL,
                        lease_expires_at = NULL,
                        last_error_code = :exhaustedCode,
                        last_error_message = 'Projection claim lease expired after maximum attempts.',
                        updated_at = :now,
                        published_at = NULL,
                        dead_lettered_at = :now,
                        optimistic_version = optimistic_version + 1
                    WHERE status = 'CLAIMED'
                      AND lease_expires_at <= :now
                      AND attempt_count >= max_attempts
                    RETURNING event_id
                ), candidate AS (
                    SELECT event_id
                    FROM conversation_projection_outbox
                    WHERE attempt_count < max_attempts
                      AND (
                          (status IN ('PENDING', 'RETRY_WAIT') AND available_at <= :now)
                          OR (status = 'CLAIMED' AND lease_expires_at <= :now)
                      )
                    ORDER BY available_at, created_at, event_id
                    FOR UPDATE SKIP LOCKED
                    LIMIT 1
                )
                UPDATE conversation_projection_outbox AS outbox
                SET status = 'CLAIMED',
                    claimed_by = :workerId,
                    claim_token = :claimToken,
                    claimed_at = :now,
                    lease_expires_at = :leaseExpiresAt,
                    attempt_count = outbox.attempt_count + 1,
                    updated_at = :now,
                    published_at = NULL,
                    dead_lettered_at = NULL,
                    optimistic_version = outbox.optimistic_version + 1
                FROM candidate
                WHERE outbox.event_id = candidate.event_id
                RETURNING outbox.*
                """)
                .bind("exhaustedCode", LEASE_EXHAUSTED)
                .bind("now", claimedAt)
                .bind("workerId", worker)
                .bind("claimToken", claimToken)
                .bind("leaseExpiresAt", claimedAt.plus(lease))
                .map((row, metadata) -> mapEvent(row))
                .one();
    }

    public Mono<Boolean> acknowledge(
            UUID eventId,
            UUID claimToken,
            long expectedOptimisticVersion,
            Instant now
    ) {
        validateClaim(eventId, claimToken, expectedOptimisticVersion);
        Instant completedAt = Objects.requireNonNull(now, "now");
        return databaseClient.sql("""
                UPDATE conversation_projection_outbox
                SET status = 'PUBLISHED',
                    claimed_by = NULL,
                    claim_token = NULL,
                    claimed_at = NULL,
                    lease_expires_at = NULL,
                    updated_at = :now,
                    published_at = :now,
                    dead_lettered_at = NULL,
                    optimistic_version = optimistic_version + 1
                WHERE event_id = :eventId
                  AND status = 'CLAIMED'
                  AND claim_token = :claimToken
                  AND optimistic_version = :expectedVersion
                  AND lease_expires_at > :now
                """)
                .bind("now", completedAt)
                .bind("eventId", eventId)
                .bind("claimToken", claimToken)
                .bind("expectedVersion", expectedOptimisticVersion)
                .fetch()
                .rowsUpdated()
                .map(rows -> rows == 1);
    }

    public Mono<ConversationProjectionEvent> retryOrDeadLetter(
            UUID eventId,
            UUID claimToken,
            long expectedOptimisticVersion,
            Instant nextAvailableAt,
            String errorCode,
            String errorMessage,
            Instant now
    ) {
        validateClaim(eventId, claimToken, expectedOptimisticVersion);
        Instant failedAt = Objects.requireNonNull(now, "now");
        Instant retryAt = Objects.requireNonNull(nextAvailableAt, "nextAvailableAt");
        if (retryAt.isBefore(failedAt)) {
            throw new IllegalArgumentException("nextAvailableAt must not be before now");
        }
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                UPDATE conversation_projection_outbox
                SET status = CASE WHEN attempt_count >= max_attempts THEN 'DEAD_LETTER' ELSE 'RETRY_WAIT' END,
                    available_at = CASE WHEN attempt_count >= max_attempts THEN available_at ELSE :nextAvailableAt END,
                    claimed_by = NULL,
                    claim_token = NULL,
                    claimed_at = NULL,
                    lease_expires_at = NULL,
                    last_error_code = :errorCode,
                    last_error_message = :errorMessage,
                    updated_at = :now,
                    published_at = NULL,
                    dead_lettered_at = CASE WHEN attempt_count >= max_attempts THEN :now ELSE NULL END,
                    optimistic_version = optimistic_version + 1
                WHERE event_id = :eventId
                  AND status = 'CLAIMED'
                  AND claim_token = :claimToken
                  AND optimistic_version = :expectedVersion
                  AND lease_expires_at > :now
                RETURNING *
                """)
                .bind("nextAvailableAt", retryAt)
                .bind("errorCode", requireText(errorCode, "errorCode"))
                .bind("now", failedAt)
                .bind("eventId", eventId)
                .bind("claimToken", claimToken)
                .bind("expectedVersion", expectedOptimisticVersion);
        spec = bindNullable(spec, "errorMessage", truncate(errorMessage, 1000), String.class);
        return spec.map((row, metadata) -> mapEvent(row)).one();
    }

    public Mono<ConversationProjectionInboxClaim> claimConsumer(
            UUID eventId,
            String consumerName,
            Instant now,
            Duration leaseDuration
    ) {
        UUID id = Objects.requireNonNull(eventId, "eventId");
        String consumer = requireText(consumerName, "consumerName");
        Instant claimedAt = Objects.requireNonNull(now, "now");
        Duration lease = requirePositive(leaseDuration, "leaseDuration");
        UUID claimToken = idSource.next("conversation-projection-inbox-claim");
        return databaseClient.sql("""
                INSERT INTO conversation_projection_inbox (
                    event_id, consumer_name, status, claim_token, claimed_at, lease_expires_at
                ) VALUES (
                    :eventId, :consumerName, 'PROCESSING', :claimToken, :now, :leaseExpiresAt
                )
                ON CONFLICT (event_id, consumer_name) DO UPDATE
                SET claim_token = EXCLUDED.claim_token,
                    claimed_at = EXCLUDED.claimed_at,
                    lease_expires_at = EXCLUDED.lease_expires_at,
                    attempt_count = conversation_projection_inbox.attempt_count + 1,
                    updated_at = :now
                WHERE conversation_projection_inbox.status = 'PROCESSING'
                  AND conversation_projection_inbox.lease_expires_at <= :now
                RETURNING event_id, consumer_name, claim_token, claimed_at, lease_expires_at, attempt_count
                """)
                .bind("eventId", id)
                .bind("consumerName", consumer)
                .bind("claimToken", claimToken)
                .bind("now", claimedAt)
                .bind("leaseExpiresAt", claimedAt.plus(lease))
                .map((row, metadata) -> new ConversationProjectionInboxClaim(
                        row.get("event_id", UUID.class),
                        row.get("consumer_name", String.class),
                        row.get("claim_token", UUID.class),
                        instant(row, "claimed_at"),
                        instant(row, "lease_expires_at"),
                        row.get("attempt_count", Integer.class)))
                .one();
    }

    /**
     * Renews the outbox and inbox claims under the same fencing coordinates.
     *
     * <p>The two rows are locked and renewed by one statement so a slow projection consumer cannot
     * extend only half of its ownership. Heartbeats deliberately do not increment the outbox
     * optimistic version: terminal settlement still uses the version captured by the original
     * claim, while the claim tokens fence every stale worker.</p>
     */
    public Mono<Boolean> renewClaims(
            ConversationProjectionEvent event,
            ConversationProjectionInboxClaim inboxClaim,
            Instant now,
            Duration leaseDuration
    ) {
        ConversationProjectionEvent outbox = Objects.requireNonNull(event, "event");
        ConversationProjectionInboxClaim inbox = Objects.requireNonNull(inboxClaim, "inboxClaim");
        Instant heartbeatAt = Objects.requireNonNull(now, "now");
        Duration lease = requirePositive(leaseDuration, "leaseDuration");
        if (outbox.status() != ConversationProjectionStatus.CLAIMED
                || !Objects.equals(outbox.eventId(), inbox.eventId())) {
            return Mono.just(false);
        }
        return databaseClient.sql("""
                WITH eligible AS (
                    SELECT outbox.event_id
                    FROM conversation_projection_outbox outbox
                    JOIN conversation_projection_inbox inbox
                      ON inbox.event_id = outbox.event_id
                    WHERE outbox.event_id = :eventId
                      AND outbox.status = 'CLAIMED'
                      AND outbox.claim_token = :outboxClaimToken
                      AND outbox.optimistic_version = :expectedVersion
                      AND outbox.lease_expires_at > :now
                      AND inbox.consumer_name = :consumerName
                      AND inbox.status = 'PROCESSING'
                      AND inbox.claim_token = :inboxClaimToken
                      AND inbox.lease_expires_at > :now
                    FOR UPDATE OF outbox, inbox
                ), renewed_outbox AS (
                    UPDATE conversation_projection_outbox outbox
                    SET lease_expires_at = :leaseExpiresAt,
                        updated_at = :now
                    FROM eligible
                    WHERE outbox.event_id = eligible.event_id
                    RETURNING outbox.event_id
                )
                UPDATE conversation_projection_inbox inbox
                SET lease_expires_at = :leaseExpiresAt,
                    updated_at = :now
                FROM renewed_outbox
                WHERE inbox.event_id = renewed_outbox.event_id
                  AND inbox.consumer_name = :consumerName
                  AND inbox.status = 'PROCESSING'
                  AND inbox.claim_token = :inboxClaimToken
                """)
                .bind("eventId", outbox.eventId())
                .bind("outboxClaimToken", outbox.claimToken())
                .bind("expectedVersion", outbox.optimisticVersion())
                .bind("consumerName", inbox.consumerName())
                .bind("inboxClaimToken", inbox.claimToken())
                .bind("now", heartbeatAt)
                .bind("leaseExpiresAt", heartbeatAt.plus(lease))
                .fetch()
                .rowsUpdated()
                .map(rows -> rows == 1);
    }

    public Mono<Boolean> completeConsumer(ConversationProjectionInboxClaim claim, Instant now) {
        ConversationProjectionInboxClaim inboxClaim = Objects.requireNonNull(claim, "claim");
        Instant completedAt = Objects.requireNonNull(now, "now");
        return databaseClient.sql("""
                UPDATE conversation_projection_inbox
                SET status = 'COMPLETED',
                    claim_token = NULL,
                    claimed_at = NULL,
                    lease_expires_at = NULL,
                    completed_at = :now,
                    updated_at = :now
                WHERE event_id = :eventId
                  AND consumer_name = :consumerName
                  AND status = 'PROCESSING'
                  AND claim_token = :claimToken
                  AND lease_expires_at > :now
                """)
                .bind("now", completedAt)
                .bind("eventId", inboxClaim.eventId())
                .bind("consumerName", inboxClaim.consumerName())
                .bind("claimToken", inboxClaim.claimToken())
                .fetch()
                .rowsUpdated()
                .map(rows -> rows == 1);
    }

    public Mono<Boolean> consumerCompleted(UUID eventId, String consumerName) {
        return databaseClient.sql("""
                SELECT EXISTS (
                    SELECT 1
                    FROM conversation_projection_inbox
                    WHERE event_id = :eventId
                      AND consumer_name = :consumerName
                      AND status = 'COMPLETED'
                ) AS completed
                """)
                .bind("eventId", Objects.requireNonNull(eventId, "eventId"))
                .bind("consumerName", requireText(consumerName, "consumerName"))
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("completed", Boolean.class)))
                .one();
    }

    public Mono<Boolean> releaseConsumer(ConversationProjectionInboxClaim claim, Instant now) {
        ConversationProjectionInboxClaim inboxClaim = Objects.requireNonNull(claim, "claim");
        Instant releasedAt = Objects.requireNonNull(now, "now");
        return databaseClient.sql("""
                UPDATE conversation_projection_inbox
                SET lease_expires_at = CASE
                        WHEN :now > claimed_at THEN :now
                        ELSE claimed_at + INTERVAL '1 microsecond'
                    END,
                    updated_at = :now
                WHERE event_id = :eventId
                  AND consumer_name = :consumerName
                  AND status = 'PROCESSING'
                  AND claim_token = :claimToken
                  AND lease_expires_at > :now
                """)
                .bind("now", releasedAt)
                .bind("eventId", inboxClaim.eventId())
                .bind("consumerName", inboxClaim.consumerName())
                .bind("claimToken", inboxClaim.claimToken())
                .fetch()
                .rowsUpdated()
                .map(rows -> rows == 1);
    }

    private ConversationProjectionEvent mapEvent(Row row) {
        Json payload = row.get("payload_json", Json.class);
        return new ConversationProjectionEvent(
                row.get("event_id", UUID.class),
                row.get("event_key", String.class),
                ConversationProjectionEventType.valueOf(row.get("event_type", String.class)),
                row.get("schema_version", Integer.class),
                row.get("session_id", UUID.class),
                row.get("branch_id", UUID.class),
                row.get("turn_id", UUID.class),
                row.get("user_message_id", UUID.class),
                row.get("assistant_message_id", UUID.class),
                row.get("task_id", UUID.class),
                payload == null ? "{}" : payload.asString(),
                ConversationProjectionStatus.valueOf(row.get("status", String.class)),
                instant(row, "available_at"),
                row.get("claimed_by", String.class),
                row.get("claim_token", UUID.class),
                instant(row, "claimed_at"),
                instant(row, "lease_expires_at"),
                row.get("attempt_count", Integer.class),
                row.get("max_attempts", Integer.class),
                row.get("last_error_code", String.class),
                row.get("last_error_message", String.class),
                instant(row, "created_at"),
                instant(row, "updated_at"),
                instant(row, "published_at"),
                instant(row, "dead_lettered_at"),
                row.get("optimistic_version", Long.class));
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static void validateClaim(UUID eventId, UUID claimToken, long expectedOptimisticVersion) {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(claimToken, "claimToken");
        if (expectedOptimisticVersion < 0) {
            throw new IllegalArgumentException("expectedOptimisticVersion must be non-negative");
        }
    }

    private static Duration requirePositive(Duration value, String name) {
        Duration duration = Objects.requireNonNull(value, name);
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return duration;
    }

    private static String requireText(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength);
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
