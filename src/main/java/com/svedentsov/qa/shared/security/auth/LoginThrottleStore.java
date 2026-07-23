package com.svedentsov.qa.shared.security.auth;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;

interface LoginThrottleStore {

    String IP_REQUEST = "IP_REQUEST";
    String USERNAME_FAILURE = "USERNAME_FAILURE";
    String USER_IP_FAILURE = "USER_IP_FAILURE";

    Mono<Decision> consumeIpRequest(
            String addressHash,
            long capacity,
            Duration refill,
            Duration entryTtl,
            long maxTrackedKeys,
            int cleanupBatchSize,
            Instant now
    );

    Mono<Decision> checkFailureLock(
            String usernameHash,
            String userIpHash,
            Instant now
    );

    Mono<Void> recordFailure(
            String usernameHash,
            String userIpHash,
            FailurePolicy policy,
            Instant now
    );

    Mono<Long> resetFailures(String usernameHash);

    Mono<Long> purgeExpired(Instant now, int batchSize);

    record Decision(boolean permitted, long retryAfterSeconds) {

        static Decision allowed() {
            return new Decision(true, 0);
        }

        static Decision rejected(long retryAfterSeconds) {
            return new Decision(false, Math.max(1, retryAfterSeconds));
        }
    }

    record FailurePolicy(
            long usernameThreshold,
            Duration usernameResetAfter,
            long userIpThreshold,
            Duration userIpResetAfter,
            Duration initialLockout,
            Duration maxLockout,
            Duration entryTtl,
            long maxTrackedKeys,
            int cleanupBatchSize
    ) {

        Duration lockout(long failureCount, long threshold) {
            long exponent = Math.max(0, Math.min(30, failureCount - threshold));
            long initialMillis = Math.max(1, initialLockout.toMillis());
            long maximumMillis = Math.max(initialMillis, maxLockout.toMillis());
            long factor = 1L << exponent;
            long penaltyMillis = initialMillis > Long.MAX_VALUE / factor
                    ? maximumMillis
                    : Math.min(maximumMillis, initialMillis * factor);
            return Duration.ofMillis(penaltyMillis);
        }

        Instant expiry(Instant now, Instant blockedUntil) {
            Instant ttlExpiry = now.plus(entryTtl);
            return blockedUntil != null && blockedUntil.isAfter(ttlExpiry)
                    ? blockedUntil.plusSeconds(1)
                    : ttlExpiry;
        }
    }
}
