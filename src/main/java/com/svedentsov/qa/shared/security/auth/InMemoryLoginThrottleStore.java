package com.svedentsov.qa.shared.security.auth;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Deterministic bounded store for isolated slice/unit tests. Normal application
 * contexts provide {@link PostgresLoginThrottleStore}; this fallback is never a
 * production topology mechanism.
 */
final class InMemoryLoginThrottleStore implements LoginThrottleStore {

    private final Object monitor = new Object();
    private final Map<Key, State> states = new HashMap<>();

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
        return Mono.fromSupplier(() -> {
            synchronized (monitor) {
                purgeExpiredLocked(now, cleanupBatchSize);
                Key key = new Key(IP_REQUEST, addressHash);
                State state = states.get(key);
                if (state == null) {
                    reserve(maxTrackedKeys, 1);
                    states.put(key, State.rate(capacity - 1.0d, now, now.plus(entryTtl)));
                    return Decision.allowed();
                }

                double elapsedNanos = Math.max(0.0d,
                        Duration.between(state.lastRefillAt, now).toNanos());
                double refillNanos = Math.max(1.0d, refill.toNanos());
                double available = Math.min(capacity,
                        state.tokenBalance + elapsedNanos * capacity / refillNanos);
                state.lastRefillAt = now;
                state.expiresAt = now.plus(entryTtl);
                if (available >= 1.0d) {
                    state.tokenBalance = available - 1.0d;
                    return Decision.allowed();
                }
                state.tokenBalance = available;
                double missing = 1.0d - available;
                long waitNanos = (long) Math.ceil(missing * refillNanos / capacity);
                return Decision.rejected(ceilSeconds(waitNanos));
            }
        });
    }

    @Override
    public Mono<Decision> checkFailureLock(
            String usernameHash,
            String userIpHash,
            Instant now
    ) {
        return Mono.fromSupplier(() -> {
            synchronized (monitor) {
                purgeExpiredLocked(now, Integer.MAX_VALUE);
                Instant blockedUntil = later(
                        blockedUntil(USERNAME_FAILURE, usernameHash, now),
                        blockedUntil(USER_IP_FAILURE, userIpHash, now)
                );
                return blockedUntil == null
                        ? Decision.allowed()
                        : Decision.rejected(ceilSeconds(Duration.between(now, blockedUntil).toNanos()));
            }
        });
    }

    @Override
    public Mono<Void> recordFailure(
            String usernameHash,
            String userIpHash,
            FailurePolicy policy,
            Instant now
    ) {
        return Mono.fromRunnable(() -> {
            synchronized (monitor) {
                purgeExpiredLocked(now, policy.cleanupBatchSize());
                int missing = (states.containsKey(new Key(USERNAME_FAILURE, usernameHash)) ? 0 : 1)
                        + (states.containsKey(new Key(USER_IP_FAILURE, userIpHash)) ? 0 : 1);
                reserve(policy.maxTrackedKeys(), missing);
                recordOne(
                        USERNAME_FAILURE, usernameHash, usernameHash,
                        policy.usernameThreshold(), policy.usernameResetAfter(), policy, now
                );
                recordOne(
                        USER_IP_FAILURE, userIpHash, usernameHash,
                        policy.userIpThreshold(), policy.userIpResetAfter(), policy, now
                );
            }
        });
    }

    @Override
    public Mono<Long> resetFailures(String usernameHash) {
        return Mono.fromSupplier(() -> {
            synchronized (monitor) {
                long removed = 0;
                Iterator<Map.Entry<Key, State>> iterator = states.entrySet().iterator();
                while (iterator.hasNext()) {
                    Map.Entry<Key, State> entry = iterator.next();
                    if (usernameHash.equals(entry.getValue().usernameHash)) {
                        iterator.remove();
                        removed++;
                    }
                }
                return removed;
            }
        });
    }

    @Override
    public Mono<Long> purgeExpired(Instant now, int batchSize) {
        return Mono.fromSupplier(() -> {
            synchronized (monitor) {
                return purgeExpiredLocked(now, batchSize);
            }
        });
    }

    private void recordOne(
            String scope,
            String subjectHash,
            String usernameHash,
            long threshold,
            Duration resetAfter,
            FailurePolicy policy,
            Instant now
    ) {
        Key key = new Key(scope, subjectHash);
        State state = states.get(key);
        long failures = 1;
        if (state != null && state.lastFailureAt != null
                && state.lastFailureAt.plus(resetAfter).isAfter(now)) {
            failures = state.failureCount + 1;
        }
        Instant blockedUntil = failures >= threshold
                ? now.plus(policy.lockout(failures, threshold))
                : null;
        if (state == null) {
            states.put(key, State.failure(
                    usernameHash, failures, now, blockedUntil,
                    policy.expiry(now, blockedUntil)
            ));
            return;
        }
        state.usernameHash = usernameHash;
        state.failureCount = failures;
        state.lastFailureAt = now;
        state.blockedUntil = blockedUntil;
        state.expiresAt = policy.expiry(now, blockedUntil);
    }

    private Instant blockedUntil(String scope, String subjectHash, Instant now) {
        State state = states.get(new Key(scope, subjectHash));
        return state != null && state.blockedUntil != null && state.blockedUntil.isAfter(now)
                ? state.blockedUntil
                : null;
    }

    private void reserve(long maximum, int missing) {
        if (missing > 0 && states.size() + missing > maximum) {
            throw new LoginThrottleStorageCapacityException();
        }
    }

    private long purgeExpiredLocked(Instant now, int batchSize) {
        int remaining = Math.max(1, batchSize);
        long removed = 0;
        Iterator<Map.Entry<Key, State>> iterator = states.entrySet().iterator();
        while (iterator.hasNext() && remaining > 0) {
            if (!iterator.next().getValue().expiresAt.isAfter(now)) {
                iterator.remove();
                removed++;
                remaining--;
            }
        }
        return removed;
    }

    private static Instant later(Instant first, Instant second) {
        if (first == null) return second;
        if (second == null) return first;
        return first.isAfter(second) ? first : second;
    }

    private static long ceilSeconds(long nanos) {
        if (nanos <= 0) return 1;
        return Math.max(1, (nanos + 999_999_999L) / 1_000_000_000L);
    }

    private record Key(String scope, String subjectHash) {
    }

    private static final class State {
        private String usernameHash;
        private double tokenBalance;
        private Instant lastRefillAt;
        private long failureCount;
        private Instant lastFailureAt;
        private Instant blockedUntil;
        private Instant expiresAt;

        static State rate(double tokens, Instant lastRefillAt, Instant expiresAt) {
            State state = new State();
            state.tokenBalance = tokens;
            state.lastRefillAt = lastRefillAt;
            state.expiresAt = expiresAt;
            return state;
        }

        static State failure(
                String usernameHash,
                long failureCount,
                Instant lastFailureAt,
                Instant blockedUntil,
                Instant expiresAt
        ) {
            State state = new State();
            state.usernameHash = usernameHash;
            state.failureCount = failureCount;
            state.lastFailureAt = lastFailureAt;
            state.blockedUntil = blockedUntil;
            state.expiresAt = expiresAt;
            return state;
        }
    }
}
