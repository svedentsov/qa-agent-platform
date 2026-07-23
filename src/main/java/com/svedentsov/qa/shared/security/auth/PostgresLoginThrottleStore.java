package com.svedentsov.qa.shared.security.auth;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Repository
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
class PostgresLoginThrottleStore implements LoginThrottleStore {

    private final DatabaseClient database;
    private final TransactionalOperator transactions;

    PostgresLoginThrottleStore(
            DatabaseClient database,
            ReactiveTransactionManager transactionManager
    ) {
        this.database = database;
        this.transactions = TransactionalOperator.create(transactionManager);
    }

    @Override
    public Mono<Decision> consumeIpRequest(
            String addressHash,
            long capacity,
            Duration refill,
            Duration entryTtl,
            long maxTrackedKeys,
            int cleanupBatchSize,
            Instant now
    ) {
        return loadForUpdate(IP_REQUEST, addressHash)
                .flatMap(state -> updateRateState(
                        state, capacity, refill, entryTtl, now
                ))
                .switchIfEmpty(Mono.defer(() -> lockCapacityAndPurge(now, cleanupBatchSize)
                        .flatMap(tracked -> loadForUpdate(IP_REQUEST, addressHash)
                                .flatMap(state -> updateRateState(
                                        state, capacity, refill, entryTtl, now
                                ))
                                .switchIfEmpty(Mono.defer(() -> {
                                    if (tracked >= maxTrackedKeys) {
                                        return Mono.error(new LoginThrottleStorageCapacityException());
                                    }
                                    return insertRateState(
                                            addressHash, capacity, entryTtl, now
                                    ).thenReturn(Decision.allowed());
                                })))))
                .as(transactions::transactional);
    }

    @Override
    public Mono<Decision> checkFailureLock(
            String usernameHash,
            String userIpHash,
            Instant now
    ) {
        return database.sql("""
                        SELECT max(blocked_until) AS blocked_until
                          FROM auth_login_throttle_states
                         WHERE expires_at > :now
                           AND blocked_until > :now
                           AND (
                                (scope = 'USERNAME_FAILURE' AND subject_hash = :usernameHash)
                                OR
                                (scope = 'USER_IP_FAILURE' AND subject_hash = :userIpHash)
                           )
                        """)
                .bind("now", utc(now))
                .bind("usernameHash", usernameHash)
                .bind("userIpHash", userIpHash)
                .map((row, metadata) -> {
                    OffsetDateTime blockedUntil = row.get("blocked_until", OffsetDateTime.class);
                    if (blockedUntil == null) {
                        return Decision.allowed();
                    }
                    return Decision.rejected(ceilSeconds(
                            Duration.between(now, blockedUntil.toInstant())
                    ));
                })
                .one()
                .defaultIfEmpty(Decision.allowed());
    }

    @Override
    public Mono<Void> recordFailure(
            String usernameHash,
            String userIpHash,
            FailurePolicy policy,
            Instant now
    ) {
        return upsertFailureState(
                        USERNAME_FAILURE,
                        usernameHash,
                        usernameHash,
                        policy.usernameThreshold(),
                        policy.usernameResetAfter(),
                        policy,
                        now
                )
                .then(upsertFailureState(
                        USER_IP_FAILURE,
                        userIpHash,
                        usernameHash,
                        policy.userIpThreshold(),
                        policy.userIpResetAfter(),
                        policy,
                        now
                ))
                .as(transactions::transactional);
    }

    @Override
    public Mono<Long> resetFailures(String usernameHash) {
        return database.sql("""
                        DELETE FROM auth_login_throttle_states
                         WHERE username_hash = :usernameHash
                           AND scope IN ('USERNAME_FAILURE', 'USER_IP_FAILURE')
                        """)
                .bind("usernameHash", usernameHash)
                .fetch()
                .rowsUpdated();
    }

    @Override
    public Mono<Long> purgeExpired(Instant now, int batchSize) {
        return database.sql("""
                        DELETE FROM auth_login_throttle_states
                         WHERE ctid IN (
                               SELECT ctid
                                 FROM auth_login_throttle_states
                                WHERE expires_at <= :now
                                ORDER BY expires_at
                                LIMIT :batchSize
                         )
                        """)
                .bind("now", utc(now))
                .bind("batchSize", Math.max(1, batchSize))
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> upsertFailureState(
            String scope,
            String subjectHash,
            String usernameHash,
            long threshold,
            Duration resetAfter,
            FailurePolicy policy,
            Instant now
    ) {
        return loadForUpdate(scope, subjectHash)
                .flatMap(state -> updateFailureState(
                        state, usernameHash, threshold, resetAfter, policy, now
                ).thenReturn(Boolean.TRUE))
                .switchIfEmpty(Mono.defer(() -> lockCapacityAndPurge(
                                now, policy.cleanupBatchSize()
                        )
                        .flatMap(tracked -> loadForUpdate(scope, subjectHash)
                                .flatMap(state -> updateFailureState(
                                        state, usernameHash, threshold, resetAfter, policy, now
                                ).thenReturn(Boolean.TRUE))
                                .switchIfEmpty(Mono.defer(() -> {
                                    if (tracked >= policy.maxTrackedKeys()) {
                                        return Mono.error(new LoginThrottleStorageCapacityException());
                                    }
                                    return insertFailureState(
                                            scope, subjectHash, usernameHash,
                                            threshold, policy, now
                                    ).thenReturn(Boolean.TRUE);
                                }))))).then();
    }

    private Mono<Void> insertFailureState(
            String scope,
            String subjectHash,
            String usernameHash,
            long threshold,
            FailurePolicy policy,
            Instant now
    ) {
        long failures = 1;
        Instant blockedUntil = failures >= threshold
                ? now.plus(policy.lockout(failures, threshold))
                : null;
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        INSERT INTO auth_login_throttle_states (
                            scope, subject_hash, username_hash,
                            failure_count, last_failure_at, blocked_until,
                            created_at, updated_at, expires_at
                        ) VALUES (
                            :scope, :subjectHash, :usernameHash,
                            :failureCount, :lastFailureAt, :blockedUntil,
                            :now, :now, :expiresAt
                        )
                        """)
                .bind("scope", scope)
                .bind("subjectHash", subjectHash)
                .bind("usernameHash", usernameHash)
                .bind("failureCount", failures)
                .bind("lastFailureAt", utc(now))
                .bind("now", utc(now))
                .bind("expiresAt", utc(policy.expiry(now, blockedUntil)));
        spec = bindInstant(spec, "blockedUntil", blockedUntil);
        return spec.fetch().rowsUpdated().then();
    }

    private Mono<Void> updateFailureState(
            State state,
            String usernameHash,
            long threshold,
            Duration resetAfter,
            FailurePolicy policy,
            Instant now
    ) {
        boolean reset = state.lastFailureAt() == null
                || !state.lastFailureAt().plus(resetAfter).isAfter(now);
        long failures = reset ? 1 : Math.addExact(state.failureCount(), 1);
        Instant blockedUntil = failures >= threshold
                ? now.plus(policy.lockout(failures, threshold))
                : null;
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        UPDATE auth_login_throttle_states
                           SET username_hash = :usernameHash,
                               failure_count = :failureCount,
                               last_failure_at = :lastFailureAt,
                               blocked_until = :blockedUntil,
                               updated_at = :now,
                               expires_at = :expiresAt
                         WHERE scope = :scope
                           AND subject_hash = :subjectHash
                        """)
                .bind("usernameHash", usernameHash)
                .bind("failureCount", failures)
                .bind("lastFailureAt", utc(now))
                .bind("now", utc(now))
                .bind("expiresAt", utc(policy.expiry(now, blockedUntil)))
                .bind("scope", state.scope())
                .bind("subjectHash", state.subjectHash());
        spec = bindInstant(spec, "blockedUntil", blockedUntil);
        return spec.fetch().rowsUpdated().then();
    }

    private Mono<Decision> updateRateState(
            State state,
            long capacity,
            Duration refill,
            Duration entryTtl,
            Instant now
    ) {
        double elapsedNanos = Math.max(0.0d,
                Duration.between(state.lastRefillAt(), now).toNanos());
        double refillNanos = Math.max(1.0d, refill.toNanos());
        double available = Math.min(capacity,
                state.tokenBalance() + elapsedNanos * capacity / refillNanos);
        boolean permitted = available >= 1.0d;
        double remaining = permitted ? available - 1.0d : available;
        long retryAfter = permitted
                ? 0
                : ceilSeconds(Duration.ofNanos((long) Math.ceil(
                        (1.0d - available) * refillNanos / capacity
                )));
        return database.sql("""
                        UPDATE auth_login_throttle_states
                           SET token_balance = :tokenBalance,
                               last_refill_at = :now,
                               updated_at = :now,
                               expires_at = :expiresAt
                         WHERE scope = 'IP_REQUEST'
                           AND subject_hash = :subjectHash
                        """)
                .bind("tokenBalance", remaining)
                .bind("now", utc(now))
                .bind("expiresAt", utc(now.plus(entryTtl)))
                .bind("subjectHash", state.subjectHash())
                .fetch()
                .rowsUpdated()
                .thenReturn(permitted ? Decision.allowed() : Decision.rejected(retryAfter));
    }

    private Mono<Void> insertRateState(
            String addressHash,
            long capacity,
            Duration entryTtl,
            Instant now
    ) {
        return database.sql("""
                        INSERT INTO auth_login_throttle_states (
                            scope, subject_hash, token_balance, last_refill_at,
                            created_at, updated_at, expires_at
                        ) VALUES (
                            'IP_REQUEST', :subjectHash, :tokenBalance, :now,
                            :now, :now, :expiresAt
                        )
                        """)
                .bind("subjectHash", addressHash)
                .bind("tokenBalance", capacity - 1.0d)
                .bind("now", utc(now))
                .bind("expiresAt", utc(now.plus(entryTtl)))
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Long> lockCapacityAndPurge(Instant now, int cleanupBatchSize) {
        return database.sql("""
                        SELECT tracked_keys
                          FROM auth_login_throttle_capacity
                         WHERE id = 1
                         FOR UPDATE
                        """)
                .map((row, metadata) -> row.get("tracked_keys", Long.class))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Login throttle capacity guard is missing"
                )))
                .then(purgeExpired(now, cleanupBatchSize))
                .then(database.sql("""
                                SELECT tracked_keys
                                  FROM auth_login_throttle_capacity
                                 WHERE id = 1
                                """)
                        .map((row, metadata) -> row.get("tracked_keys", Long.class))
                        .one())
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Login throttle capacity guard is missing"
                )));
    }

    private Mono<State> loadForUpdate(String scope, String subjectHash) {
        return database.sql("""
                        SELECT scope, subject_hash, token_balance, last_refill_at,
                               failure_count, last_failure_at
                          FROM auth_login_throttle_states
                         WHERE scope = :scope
                           AND subject_hash = :subjectHash
                         FOR UPDATE
                        """)
                .bind("scope", scope)
                .bind("subjectHash", subjectHash)
                .map((row, metadata) -> new State(
                        row.get("scope", String.class),
                        trimmed(row.get("subject_hash", String.class)),
                        value(row.get("token_balance", Double.class)),
                        instant(row.get("last_refill_at", OffsetDateTime.class)),
                        value(row.get("failure_count", Long.class)),
                        instant(row.get("last_failure_at", OffsetDateTime.class))
                ))
                .one();
    }

    private static DatabaseClient.GenericExecuteSpec bindInstant(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            Instant value
    ) {
        return value == null
                ? spec.bindNull(name, OffsetDateTime.class)
                : spec.bind(name, utc(value));
    }

    private static OffsetDateTime utc(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static String trimmed(String value) {
        return value == null ? null : value.trim();
    }

    private static double value(Double value) {
        return value == null ? 0.0d : value;
    }

    private static long value(Long value) {
        return value == null ? 0L : value;
    }

    private static long ceilSeconds(Duration duration) {
        long seconds = duration.toSeconds();
        return Math.max(1, seconds + (duration.minusSeconds(seconds).isZero() ? 0 : 1));
    }

    private record State(
            String scope,
            String subjectHash,
            double tokenBalance,
            Instant lastRefillAt,
            long failureCount,
            Instant lastFailureAt
    ) {
    }
}
