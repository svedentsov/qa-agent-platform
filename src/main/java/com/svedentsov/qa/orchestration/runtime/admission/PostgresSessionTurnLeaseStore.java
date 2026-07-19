package com.svedentsov.qa.orchestration.runtime.admission;

import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

@Repository
class PostgresSessionTurnLeaseStore implements SessionTurnLeaseStore {

    private static final String COLUMNS = """
            session_id, active_work_id, work_class, lease_status, owner_id,
            claim_token, claim_generation, claimed_at, heartbeat_at, expires_at,
            cancel_requested_at
            """;

    private final DatabaseClient databaseClient;

    PostgresSessionTurnLeaseStore(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public Mono<SessionTurnLease> acquire(
            UUID sessionId,
            UUID workId,
            RuntimeWorkClass workClass,
            String ownerId,
            UUID claimToken,
            Instant now,
            Instant expiresAt
    ) {
        requireLeaseWindow(now, expiresAt);
        return databaseClient.sql("""
                        INSERT INTO runtime_session_turn_leases (
                            session_id, active_work_id, work_class, lease_status,
                            owner_id, claim_token, claim_generation,
                            claimed_at, heartbeat_at, expires_at, created_at, updated_at
                        ) VALUES (
                            :sessionId, :workId, :workClass, 'ACTIVE',
                            :ownerId, :claimToken, 1,
                            :now, :now, :expiresAt, :now, :now
                        )
                        ON CONFLICT (session_id) DO UPDATE SET
                            active_work_id = EXCLUDED.active_work_id,
                            work_class = EXCLUDED.work_class,
                            lease_status = 'ACTIVE',
                            owner_id = EXCLUDED.owner_id,
                            claim_token = EXCLUDED.claim_token,
                            claim_generation = runtime_session_turn_leases.claim_generation + 1,
                            claimed_at = EXCLUDED.claimed_at,
                            heartbeat_at = EXCLUDED.heartbeat_at,
                            expires_at = EXCLUDED.expires_at,
                            cancel_requested_at = NULL,
                            cancel_reason = NULL,
                            updated_at = EXCLUDED.updated_at
                        WHERE runtime_session_turn_leases.lease_status IN ('IDLE', 'EXPIRED')
                           OR runtime_session_turn_leases.expires_at <= :now
                        RETURNING %s
                        """.formatted(COLUMNS))
                .bind("sessionId", Objects.requireNonNull(sessionId, "sessionId"))
                .bind("workId", Objects.requireNonNull(workId, "workId"))
                .bind("workClass", admitted(workClass).name())
                .bind("ownerId", requireText(ownerId, "ownerId"))
                .bind("claimToken", Objects.requireNonNull(claimToken, "claimToken"))
                .bind("now", offset(now))
                .bind("expiresAt", offset(expiresAt))
                .map((row, metadata) -> map(row))
                .one();
    }

    @Override
    public Mono<SessionTurnLease> renew(
            UUID sessionId,
            RuntimeLeaseFence fence,
            Instant now,
            Instant expiresAt
    ) {
        requireLeaseWindow(now, expiresAt);
        return fencedMutation("""
                UPDATE runtime_session_turn_leases
                   SET heartbeat_at = :now,
                       expires_at = :expiresAt,
                       updated_at = :now
                 WHERE session_id = :sessionId
                   AND active_work_id = :workId
                   AND owner_id = :ownerId
                   AND claim_token = :claimToken
                   AND claim_generation = :claimGeneration
                   AND lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                   AND expires_at > :now
                RETURNING %s
                """.formatted(COLUMNS), sessionId, fence, now)
                .bind("expiresAt", offset(expiresAt))
                .map((row, metadata) -> map(row))
                .one();
    }

    @Override
    public Mono<SessionTurnLease> requestCancel(
            UUID sessionId,
            RuntimeLeaseFence fence,
            Instant now,
            String reason
    ) {
        String safeReason = bounded(reason);
        DatabaseClient.GenericExecuteSpec spec = fencedMutation("""
                UPDATE runtime_session_turn_leases
                   SET lease_status = 'CANCEL_REQUESTED',
                       cancel_requested_at = COALESCE(cancel_requested_at, :now),
                       cancel_reason = CASE
                           WHEN lease_status = 'ACTIVE' THEN :reason
                           ELSE cancel_reason
                       END,
                       updated_at = :now
                 WHERE session_id = :sessionId
                   AND active_work_id = :workId
                   AND owner_id = :ownerId
                   AND claim_token = :claimToken
                   AND claim_generation = :claimGeneration
                   AND lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                   AND expires_at > :now
                   AND (lease_status = 'ACTIVE' OR cancel_reason IS NOT DISTINCT FROM :reason)
                RETURNING %s
                """.formatted(COLUMNS), sessionId, fence, now);
        spec = safeReason == null ? spec.bindNull("reason", String.class) : spec.bind("reason", safeReason);
        return spec.map((row, metadata) -> map(row)).one()
                .switchIfEmpty(Mono.defer(() -> cancellationConflict(
                        sessionId, fence, now, safeReason)));
    }

    @Override
    public Mono<Boolean> release(UUID sessionId, RuntimeLeaseFence fence, Instant now) {
        return fencedMutation("""
                UPDATE runtime_session_turn_leases
                   SET active_work_id = NULL,
                       work_class = NULL,
                       lease_status = 'IDLE',
                       owner_id = NULL,
                       claim_token = NULL,
                       claimed_at = NULL,
                       heartbeat_at = NULL,
                       expires_at = NULL,
                       cancel_requested_at = NULL,
                       cancel_reason = NULL,
                       updated_at = :now
                 WHERE session_id = :sessionId
                   AND active_work_id = :workId
                   AND owner_id = :ownerId
                   AND claim_token = :claimToken
                   AND claim_generation = :claimGeneration
                   AND lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                   AND expires_at > :now
                """, sessionId, fence, now)
                .fetch()
                .rowsUpdated()
                .map(updated -> updated != null && updated.longValue() == 1L);
    }

    @Override
    public Mono<Long> reconcileExpired(Instant now, int limit) {
        return databaseClient.sql("""
                        WITH candidates AS (
                            SELECT session_id
                              FROM runtime_session_turn_leases
                             WHERE lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                               AND expires_at <= :now
                             ORDER BY expires_at, session_id
                             FOR UPDATE SKIP LOCKED
                             LIMIT :limit
                        )
                        UPDATE runtime_session_turn_leases lease
                           SET lease_status = 'EXPIRED',
                               updated_at = :now
                          FROM candidates
                         WHERE lease.session_id = candidates.session_id
                           AND lease.lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                           AND lease.expires_at <= :now
                        """)
                .bind("now", offset(Objects.requireNonNull(now, "now")))
                .bind("limit", positiveLimit(limit))
                .fetch()
                .rowsUpdated()
                .map(Number::longValue);
    }

    @Override
    public Mono<SessionTurnLease> findActive(UUID sessionId) {
        return databaseClient.sql("""
                        SELECT %s
                          FROM runtime_session_turn_leases
                         WHERE session_id = :sessionId
                           AND lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                           AND expires_at > clock_timestamp()
                        """.formatted(COLUMNS))
                .bind("sessionId", Objects.requireNonNull(sessionId, "sessionId"))
                .map((row, metadata) -> map(row))
                .one();
    }

    private DatabaseClient.GenericExecuteSpec fencedMutation(
            String sql,
            UUID sessionId,
            RuntimeLeaseFence fence,
            Instant now
    ) {
        RuntimeLeaseFence value = Objects.requireNonNull(fence, "fence");
        return databaseClient.sql(sql)
                .bind("sessionId", Objects.requireNonNull(sessionId, "sessionId"))
                .bind("workId", value.workId())
                .bind("ownerId", value.ownerId())
                .bind("claimToken", value.claimToken())
                .bind("claimGeneration", value.generation())
                .bind("now", offset(Objects.requireNonNull(now, "now")));
    }

    private Mono<SessionTurnLease> cancellationConflict(
            UUID sessionId,
            RuntimeLeaseFence fence,
            Instant now,
            String reason
    ) {
        DatabaseClient.GenericExecuteSpec spec = fencedMutation("""
                SELECT 1 AS cancellation_conflict
                  FROM runtime_session_turn_leases
                 WHERE session_id = :sessionId
                   AND active_work_id = :workId
                   AND owner_id = :ownerId
                   AND claim_token = :claimToken
                   AND claim_generation = :claimGeneration
                   AND lease_status = 'CANCEL_REQUESTED'
                   AND expires_at > :now
                   AND cancel_reason IS DISTINCT FROM :reason
                """, sessionId, fence, now);
        spec = reason == null ? spec.bindNull("reason", String.class) : spec.bind("reason", reason);
        return spec.map((row, metadata) -> Boolean.TRUE)
                .one()
                .flatMap(ignored -> Mono.error(new RuntimeAdmissionCancellationConflictException()));
    }

    private SessionTurnLease map(Row row) {
        UUID workId = row.get("active_work_id", UUID.class);
        String ownerId = row.get("owner_id", String.class);
        UUID token = row.get("claim_token", UUID.class);
        Long generation = row.get("claim_generation", Long.class);
        return new SessionTurnLease(
                row.get("session_id", UUID.class),
                RuntimeWorkClass.valueOf(row.get("work_class", String.class)),
                new RuntimeLeaseFence(workId, ownerId, token, generation == null ? 0L : generation),
                RuntimeLeaseStatus.valueOf(row.get("lease_status", String.class)),
                instant(row, "claimed_at"),
                instant(row, "heartbeat_at"),
                instant(row, "expires_at"),
                nullableInstant(row, "cancel_requested_at")
        );
    }

    private static RuntimeWorkClass admitted(RuntimeWorkClass workClass) {
        RuntimeWorkClass value = Objects.requireNonNull(workClass, "workClass");
        return switch (value) {
            case INTERACTIVE -> value;
            case CHILD, BACKGROUND, MAINTENANCE, SYSTEM,
                 STATUS, CANCEL, INTERRUPT, HEALTH, BOUNDED_DIAGNOSTIC, APPROVE, RESUME, STEER ->
                    throw new IllegalArgumentException("Only interactive work can acquire a session lease");
        };
    }

    private static void requireLeaseWindow(Instant now, Instant expiresAt) {
        Objects.requireNonNull(now, "now");
        if (!Objects.requireNonNull(expiresAt, "expiresAt").isAfter(now)) {
            throw new IllegalArgumentException("expiresAt must be after now");
        }
    }

    private static int positiveLimit(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return limit;
    }

    private static String requireText(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty() || normalized.length() > 255) {
            throw new IllegalArgumentException(name + " must contain 1..255 characters");
        }
        return normalized;
    }

    private static String bounded(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        return normalized.length() <= 255 ? normalized : normalized.substring(0, 255);
    }

    private static OffsetDateTime offset(Instant value) {
        return Objects.requireNonNull(value, "instant").atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(Row row, String column) {
        return Objects.requireNonNull(nullableInstant(row, column), column);
    }

    private static Instant nullableInstant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
