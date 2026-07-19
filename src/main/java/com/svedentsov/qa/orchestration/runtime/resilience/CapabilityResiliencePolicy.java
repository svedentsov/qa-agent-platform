package com.svedentsov.qa.orchestration.runtime.resilience;

import java.time.Duration;

/** Immutable, validated policy used by the execution middleware. */
record CapabilityResiliencePolicy(
        String id,
        CapabilityResilienceProperties.Operation operation,
        Duration timeout,
        int maxAttempts,
        Duration retryDelay,
        Duration maxRetryDelay,
        CapabilityResilienceProperties.IdempotencyRequirement idempotencyRequirement,
        int maxConcurrentCalls,
        int rateLimit,
        Duration rateWindow
) {

    Duration retryDelayAfter(int completedAttempt) {
        long initialMillis = retryDelay.toMillis();
        long maximumMillis = maxRetryDelay.toMillis();
        int exponent = Math.max(0, Math.min(30, completedAttempt - 1));
        long multiplier = 1L << exponent;
        long calculated;
        try {
            calculated = Math.multiplyExact(initialMillis, multiplier);
        } catch (ArithmeticException ignored) {
            calculated = maximumMillis;
        }
        return Duration.ofMillis(Math.min(maximumMillis, calculated));
    }

    boolean write() {
        return operation == CapabilityResilienceProperties.Operation.WRITE;
    }
}
