package com.svedentsov.qa.orchestration.runtime.admission;

import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
class PostgresCapacityPermitStore implements CapacityPermitStore {

    private static final String GLOBAL_SCOPE_KEY = "deployment";
    private static final String COLUMNS = """
            work_id, work_class, owner_id, claim_token, claim_generation,
            lease_status, claimed_at, heartbeat_at, expires_at, cancel_requested_at
            """;

    private static final Comparator<BucketSpec> STABLE_BUCKET_ORDER = Comparator
            .comparing((BucketSpec bucket) -> bucket.scopeType().name())
            .thenComparing(BucketSpec::scopeKey)
            .thenComparing(bucket -> bucket.workClass().name());

    private final DatabaseClient databaseClient;

    PostgresCapacityPermitStore(DatabaseClient databaseClient) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
    }

    @Override
    public Mono<AcquireResult> acquire(AcquireCommand command) {
        AcquireCommand value = Objects.requireNonNull(command, "command");
        admitted(value.workClass());
        List<BucketSpec> requestedBuckets = requestedBuckets(value);

        return Flux.fromIterable(requestedBuckets)
                .concatMap(this::createAndLockBucket)
                .collectList()
                .flatMap(lockedBuckets -> policyMismatch(lockedBuckets)
                        .<Mono<AcquireResult>>map(reason -> Mono.just(new AcquireResult.Rejected(reason)))
                        .orElseGet(() -> acquireAfterBucketLocks(value, lockedBuckets)));
    }

    private Mono<AcquireResult> acquireAfterBucketLocks(
            AcquireCommand command,
            List<LockedBucket> lockedBuckets
    ) {
        return loadExisting(command.workId())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> {
                    if (existing.isPresent()) {
                        ExistingAdmission row = existing.orElseThrow();
                        if (row.workClass() != command.workClass()) {
                            return Mono.just(new AcquireResult.Rejected(
                                    RuntimeAdmissionRejectionReason.CAPACITY_POLICY_MISMATCH));
                        }
                        if (row.status() == RuntimeLeaseStatus.ACTIVE
                                || row.status() == RuntimeLeaseStatus.CANCEL_REQUESTED) {
                            if (row.expiresAt().isAfter(command.now())) {
                                return Mono.just(new AcquireResult.Rejected(
                                        RuntimeAdmissionRejectionReason.WORK_ALREADY_ACTIVE));
                            }
                        }
                    }
                    return firstFullBucket(lockedBuckets, command.now())
                            .flatMap(full -> full
                                    .<Mono<AcquireResult>>map(bucket -> Mono.just(new AcquireResult.Rejected(
                                            rejectionFor(bucket.scopeType()))))
                                    .orElseGet(() -> reserveAndAllocate(command, lockedBuckets)));
                });
    }

    private Mono<AcquireResult> reserveAndAllocate(
            AcquireCommand command,
            List<LockedBucket> lockedBuckets
    ) {
        return reserveAdmission(command)
                .flatMap(permit -> databaseClient.sql("""
                                DELETE FROM runtime_capacity_allocations
                                 WHERE work_id = :workId
                                """)
                        .bind("workId", command.workId())
                        .fetch()
                        .rowsUpdated()
                        .thenMany(Flux.fromIterable(lockedBuckets)
                                .concatMap(bucket -> insertAllocation(command.workId(), bucket, command.now())))
                        .then(Mono.just((AcquireResult) new AcquireResult.Granted(permit))))
                .switchIfEmpty(Mono.just(new AcquireResult.Rejected(
                        RuntimeAdmissionRejectionReason.WORK_ALREADY_ACTIVE)));
    }

    private Mono<LockedBucket> createAndLockBucket(BucketSpec bucket) {
        return databaseClient.sql("""
                        INSERT INTO runtime_capacity_buckets (
                            scope_type, scope_key, work_class, capacity_limit, created_at, updated_at
                        ) VALUES (
                            :scopeType, :scopeKey, :workClass, :capacityLimit, :now, :now
                        )
                        ON CONFLICT (scope_type, scope_key, work_class) DO NOTHING
                        """)
                .bind("scopeType", bucket.scopeType().name())
                .bind("scopeKey", bucket.scopeKey())
                .bind("workClass", bucket.workClass().name())
                .bind("capacityLimit", bucket.requestedLimit())
                .bind("now", offset(bucket.now()))
                .fetch()
                .rowsUpdated()
                .then(databaseClient.sql("""
                                SELECT scope_type, scope_key, work_class, capacity_limit
                                  FROM runtime_capacity_buckets
                                 WHERE scope_type = :scopeType
                                   AND scope_key = :scopeKey
                                   AND work_class = :workClass
                                 FOR UPDATE
                                """)
                        .bind("scopeType", bucket.scopeType().name())
                        .bind("scopeKey", bucket.scopeKey())
                        .bind("workClass", bucket.workClass().name())
                        .map((row, metadata) -> new LockedBucket(
                                ScopeType.valueOf(row.get("scope_type", String.class)),
                                row.get("scope_key", String.class),
                                RuntimeWorkClass.valueOf(row.get("work_class", String.class)),
                                requireInteger(row, "capacity_limit"),
                                bucket.requestedLimit()))
                        .one());
    }

    private Mono<Optional<LockedBucket>> firstFullBucket(List<LockedBucket> buckets, Instant now) {
        return Flux.fromIterable(buckets)
                .concatMap(bucket -> activeCount(bucket, now)
                        .filter(count -> count >= bucket.persistedLimit())
                        .map(ignored -> bucket))
                .next()
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
    }

    private Mono<Long> activeCount(LockedBucket bucket, Instant now) {
        return databaseClient.sql("""
                        SELECT count(*) AS active_count
                          FROM runtime_capacity_allocations allocation
                          JOIN runtime_capacity_admissions admission
                            ON admission.work_id = allocation.work_id
                           AND admission.work_class = allocation.work_class
                         WHERE allocation.scope_type = :scopeType
                           AND allocation.scope_key = :scopeKey
                           AND allocation.work_class = :workClass
                           AND admission.lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                           AND admission.expires_at > :now
                        """)
                .bind("scopeType", bucket.scopeType().name())
                .bind("scopeKey", bucket.scopeKey())
                .bind("workClass", bucket.workClass().name())
                .bind("now", offset(now))
                .map((row, metadata) -> {
                    Long count = row.get("active_count", Long.class);
                    return count == null ? 0L : count;
                })
                .one();
    }

    private Mono<CapacityPermit> reserveAdmission(AcquireCommand command) {
        return databaseClient.sql("""
                        INSERT INTO runtime_capacity_admissions (
                            work_id, work_class, owner_id, claim_token, claim_generation,
                            lease_status, claimed_at, heartbeat_at, expires_at, created_at, updated_at
                        ) VALUES (
                            :workId, :workClass, :ownerId, :claimToken, 1,
                            'ACTIVE', :now, :now, :expiresAt, :now, :now
                        )
                        ON CONFLICT (work_id) DO UPDATE SET
                            owner_id = EXCLUDED.owner_id,
                            claim_token = EXCLUDED.claim_token,
                            claim_generation = runtime_capacity_admissions.claim_generation + 1,
                            lease_status = 'ACTIVE',
                            claimed_at = EXCLUDED.claimed_at,
                            heartbeat_at = EXCLUDED.heartbeat_at,
                            expires_at = EXCLUDED.expires_at,
                            cancel_requested_at = NULL,
                            cancel_reason = NULL,
                            updated_at = EXCLUDED.updated_at
                        WHERE runtime_capacity_admissions.work_class = EXCLUDED.work_class
                          AND (
                              runtime_capacity_admissions.lease_status IN ('RELEASED', 'EXPIRED')
                              OR runtime_capacity_admissions.expires_at <= :now
                          )
                        RETURNING %s
                        """.formatted(COLUMNS))
                .bind("workId", command.workId())
                .bind("workClass", command.workClass().name())
                .bind("ownerId", command.ownerId())
                .bind("claimToken", command.claimToken())
                .bind("now", offset(command.now()))
                .bind("expiresAt", offset(command.expiresAt()))
                .map((row, metadata) -> map(row))
                .one();
    }

    private Mono<Long> insertAllocation(UUID workId, LockedBucket bucket, Instant now) {
        return databaseClient.sql("""
                        INSERT INTO runtime_capacity_allocations (
                            work_id, scope_type, scope_key, work_class, created_at
                        ) VALUES (
                            :workId, :scopeType, :scopeKey, :workClass, :now
                        )
                        """)
                .bind("workId", workId)
                .bind("scopeType", bucket.scopeType().name())
                .bind("scopeKey", bucket.scopeKey())
                .bind("workClass", bucket.workClass().name())
                .bind("now", offset(now))
                .fetch()
                .rowsUpdated()
                .map(Number::longValue);
    }

    private Mono<ExistingAdmission> loadExisting(UUID workId) {
        return databaseClient.sql("""
                        SELECT work_class, lease_status, expires_at
                          FROM runtime_capacity_admissions
                         WHERE work_id = :workId
                         FOR UPDATE
                        """)
                .bind("workId", workId)
                .map((row, metadata) -> new ExistingAdmission(
                        RuntimeWorkClass.valueOf(row.get("work_class", String.class)),
                        RuntimeLeaseStatus.valueOf(row.get("lease_status", String.class)),
                        instant(row, "expires_at")))
                .one();
    }

    @Override
    public Mono<CapacityPermit> renew(RuntimeLeaseFence fence, Instant now, Instant expiresAt) {
        requireLeaseWindow(now, expiresAt);
        return fencedMutation("""
                UPDATE runtime_capacity_admissions
                   SET heartbeat_at = :now,
                       expires_at = :expiresAt,
                       updated_at = :now
                 WHERE work_id = :workId
                   AND owner_id = :ownerId
                   AND claim_token = :claimToken
                   AND claim_generation = :claimGeneration
                   AND lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                   AND expires_at > :now
                RETURNING %s
                """.formatted(COLUMNS), fence, now)
                .bind("expiresAt", offset(expiresAt))
                .map((row, metadata) -> map(row))
                .one();
    }

    @Override
    public Mono<CapacityPermit> requestCancel(RuntimeLeaseFence fence, Instant now, String reason) {
        String safeReason = bounded(reason);
        DatabaseClient.GenericExecuteSpec spec = fencedMutation("""
                UPDATE runtime_capacity_admissions
                   SET lease_status = 'CANCEL_REQUESTED',
                       cancel_requested_at = COALESCE(cancel_requested_at, :now),
                       cancel_reason = CASE
                           WHEN lease_status = 'ACTIVE' THEN :reason
                           ELSE cancel_reason
                       END,
                       updated_at = :now
                 WHERE work_id = :workId
                   AND owner_id = :ownerId
                   AND claim_token = :claimToken
                   AND claim_generation = :claimGeneration
                   AND lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                   AND expires_at > :now
                   AND (lease_status = 'ACTIVE' OR cancel_reason IS NOT DISTINCT FROM :reason)
                RETURNING %s
                """.formatted(COLUMNS), fence, now);
        spec = safeReason == null ? spec.bindNull("reason", String.class) : spec.bind("reason", safeReason);
        return spec.map((row, metadata) -> map(row)).one()
                .switchIfEmpty(Mono.defer(() -> cancellationConflict(fence, now, safeReason)));
    }

    @Override
    public Mono<Boolean> release(RuntimeLeaseFence fence, Instant now) {
        return fencedMutation("""
                UPDATE runtime_capacity_admissions
                   SET lease_status = 'RELEASED',
                       updated_at = :now
                 WHERE work_id = :workId
                   AND owner_id = :ownerId
                   AND claim_token = :claimToken
                   AND claim_generation = :claimGeneration
                   AND lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                   AND expires_at > :now
                """, fence, now)
                .fetch()
                .rowsUpdated()
                .map(updated -> updated != null && updated.longValue() == 1L);
    }

    @Override
    public Mono<Boolean> expireIfElapsed(RuntimeLeaseFence fence, Instant now) {
        return fencedMutation("""
                UPDATE runtime_capacity_admissions
                   SET lease_status = 'EXPIRED',
                       updated_at = :now
                 WHERE work_id = :workId
                   AND owner_id = :ownerId
                   AND claim_token = :claimToken
                   AND claim_generation = :claimGeneration
                   AND lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                   AND expires_at <= :now
                """, fence, now)
                .fetch()
                .rowsUpdated()
                .map(updated -> updated != null && updated.longValue() == 1L);
    }

    @Override
    public Mono<Long> reconcileExpired(Instant now, int limit) {
        return databaseClient.sql("""
                        WITH candidates AS (
                            SELECT work_id
                              FROM runtime_capacity_admissions
                             WHERE lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                               AND expires_at <= :now
                             ORDER BY expires_at, work_id
                             FOR UPDATE SKIP LOCKED
                             LIMIT :limit
                        )
                        UPDATE runtime_capacity_admissions admission
                           SET lease_status = 'EXPIRED',
                               updated_at = :now
                          FROM candidates
                         WHERE admission.work_id = candidates.work_id
                           AND admission.lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                           AND admission.expires_at <= :now
                        """)
                .bind("now", offset(Objects.requireNonNull(now, "now")))
                .bind("limit", positiveLimit(limit))
                .fetch()
                .rowsUpdated()
                .map(Number::longValue);
    }

    @Override
    public Mono<CapacityPermit> findActive(UUID workId) {
        return databaseClient.sql("""
                        SELECT %s
                          FROM runtime_capacity_admissions
                         WHERE work_id = :workId
                           AND lease_status IN ('ACTIVE', 'CANCEL_REQUESTED')
                        """.formatted(COLUMNS))
                .bind("workId", Objects.requireNonNull(workId, "workId"))
                .map((row, metadata) -> map(row))
                .one();
    }

    private DatabaseClient.GenericExecuteSpec fencedMutation(
            String sql,
            RuntimeLeaseFence fence,
            Instant now
    ) {
        RuntimeLeaseFence value = Objects.requireNonNull(fence, "fence");
        return databaseClient.sql(sql)
                .bind("workId", value.workId())
                .bind("ownerId", value.ownerId())
                .bind("claimToken", value.claimToken())
                .bind("claimGeneration", value.generation())
                .bind("now", offset(Objects.requireNonNull(now, "now")));
    }

    private Mono<CapacityPermit> cancellationConflict(
            RuntimeLeaseFence fence,
            Instant now,
            String reason
    ) {
        DatabaseClient.GenericExecuteSpec spec = fencedMutation("""
                SELECT 1 AS cancellation_conflict
                  FROM runtime_capacity_admissions
                 WHERE work_id = :workId
                   AND owner_id = :ownerId
                   AND claim_token = :claimToken
                   AND claim_generation = :claimGeneration
                   AND lease_status = 'CANCEL_REQUESTED'
                   AND expires_at > :now
                   AND cancel_reason IS DISTINCT FROM :reason
                """, fence, now);
        spec = reason == null ? spec.bindNull("reason", String.class) : spec.bind("reason", reason);
        return spec.map((row, metadata) -> Boolean.TRUE)
                .one()
                .flatMap(ignored -> Mono.error(new RuntimeAdmissionCancellationConflictException()));
    }

    private CapacityPermit map(Row row) {
        Long generation = row.get("claim_generation", Long.class);
        return new CapacityPermit(
                RuntimeWorkClass.valueOf(row.get("work_class", String.class)),
                new RuntimeLeaseFence(
                        row.get("work_id", UUID.class),
                        row.get("owner_id", String.class),
                        row.get("claim_token", UUID.class),
                        generation == null ? 0L : generation),
                RuntimeLeaseStatus.valueOf(row.get("lease_status", String.class)),
                instant(row, "claimed_at"),
                instant(row, "heartbeat_at"),
                instant(row, "expires_at"),
                nullableInstant(row, "cancel_requested_at"));
    }

    private static List<BucketSpec> requestedBuckets(AcquireCommand command) {
        List<BucketSpec> buckets = new ArrayList<>(2);
        buckets.add(new BucketSpec(
                ScopeType.GLOBAL,
                GLOBAL_SCOPE_KEY,
                command.workClass(),
                command.globalLimit(),
                command.now()));
        if (command.scope() != null) {
            buckets.add(new BucketSpec(
                    ScopeType.valueOf(command.scope().type().name()),
                    command.scope().key(),
                    command.workClass(),
                    command.scopedLimit(),
                    command.now()));
        }
        buckets.sort(STABLE_BUCKET_ORDER);
        return List.copyOf(buckets);
    }

    private static Optional<RuntimeAdmissionRejectionReason> policyMismatch(List<LockedBucket> buckets) {
        return buckets.stream()
                .filter(bucket -> bucket.persistedLimit() != bucket.requestedLimit())
                .findFirst()
                .map(ignored -> RuntimeAdmissionRejectionReason.CAPACITY_POLICY_MISMATCH);
    }

    private static RuntimeAdmissionRejectionReason rejectionFor(ScopeType scopeType) {
        return switch (scopeType) {
            case GLOBAL -> RuntimeAdmissionRejectionReason.GLOBAL_CAPACITY_EXCEEDED;
            case TENANT -> RuntimeAdmissionRejectionReason.TENANT_CAPACITY_EXCEEDED;
            case PRINCIPAL -> RuntimeAdmissionRejectionReason.PRINCIPAL_CAPACITY_EXCEEDED;
        };
    }

    private static RuntimeWorkClass admitted(RuntimeWorkClass workClass) {
        RuntimeWorkClass value = Objects.requireNonNull(workClass, "workClass");
        return switch (value) {
            case INTERACTIVE, CHILD, BACKGROUND, MAINTENANCE, SYSTEM -> value;
            case STATUS, CANCEL, INTERRUPT, HEALTH, BOUNDED_DIAGNOSTIC, APPROVE, RESUME, STEER ->
                    throw new IllegalArgumentException("Bypass work class cannot acquire capacity");
        };
    }

    private static void requireLeaseWindow(Instant now, Instant expiresAt) {
        Objects.requireNonNull(now, "now");
        if (!Objects.requireNonNull(expiresAt, "expiresAt").isAfter(now)) {
            throw new IllegalArgumentException("expiresAt must be after now");
        }
    }

    private static int requireInteger(Row row, String column) {
        Integer value = row.get(column, Integer.class);
        return Objects.requireNonNull(value, column);
    }

    private static int positiveLimit(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return limit;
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

    private enum ScopeType {
        GLOBAL,
        TENANT,
        PRINCIPAL
    }

    private record BucketSpec(
            ScopeType scopeType,
            String scopeKey,
            RuntimeWorkClass workClass,
            int requestedLimit,
            Instant now
    ) {
    }

    private record LockedBucket(
            ScopeType scopeType,
            String scopeKey,
            RuntimeWorkClass workClass,
            int persistedLimit,
            int requestedLimit
    ) {
    }

    private record ExistingAdmission(
            RuntimeWorkClass workClass,
            RuntimeLeaseStatus status,
            Instant expiresAt
    ) {
    }
}
