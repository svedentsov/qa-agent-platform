package com.svedentsov.qa.orchestration.durability;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Deterministic retry/dead-letter policy; jitter remains an adapter concern. */
public final class QueueRetryPolicy {

    private final Duration baseDelay;
    private final Duration maxDelay;

    public QueueRetryPolicy(Duration baseDelay, Duration maxDelay) {
        this.baseDelay = requirePositive(baseDelay, "baseDelay");
        this.maxDelay = requirePositive(maxDelay, "maxDelay");
        if (this.maxDelay.compareTo(this.baseDelay) < 0) {
            throw new IllegalArgumentException("maxDelay must not be shorter than baseDelay");
        }
    }

    public Decision decide(
            FailureClass failureClass,
            int attemptCount,
            int maxAttempts,
            Instant failedAt,
            String reasonCode
    ) {
        FailureClass failure = Objects.requireNonNull(failureClass, "failureClass");
        Instant observedAt = Objects.requireNonNull(failedAt, "failedAt");
        String reason = requireText(reasonCode, "reasonCode");
        validateAttempts(attemptCount, maxAttempts);
        return switch (failure) {
            case PERMANENT, INTEGRITY_FAILURE ->
                    new Decision.DeadLetter(attemptCount, failure, reason);
            case AMBIGUOUS_EFFECT, LEASE_LOST ->
                    new Decision.Reconcile(attemptCount, failure, reason);
            case TRANSIENT -> attemptCount >= maxAttempts
                    ? new Decision.DeadLetter(attemptCount, failure, reason)
                    : retry(attemptCount, observedAt, reason);
        };
    }

    /** Exponential delay after a completed attempt, monotonically capped at {@code maxDelay}. */
    public Duration retryDelayAfter(int completedAttempt) {
        if (completedAttempt < 1) {
            throw new IllegalArgumentException("completedAttempt must be at least one");
        }
        Duration delay = baseDelay;
        for (int exponent = 1; exponent < completedAttempt; exponent++) {
            if (delay.compareTo(maxDelay.dividedBy(2)) > 0) {
                return maxDelay;
            }
            delay = delay.multipliedBy(2);
            if (delay.compareTo(maxDelay) >= 0) {
                return maxDelay;
            }
        }
        return delay;
    }

    private Decision.Retry retry(int attemptCount, Instant failedAt, String reasonCode) {
        Duration delay = retryDelayAfter(attemptCount);
        try {
            return new Decision.Retry(
                    failedAt.plus(delay),
                    attemptCount + 1,
                    delay,
                    reasonCode);
        } catch (DateTimeException error) {
            throw new IllegalArgumentException("retryAt exceeds the supported instant range", error);
        }
    }

    private static void validateAttempts(int attemptCount, int maxAttempts) {
        if (attemptCount < 1) {
            throw new IllegalArgumentException("attemptCount must be at least one");
        }
        if (maxAttempts < 1 || attemptCount > maxAttempts) {
            throw new IllegalArgumentException("attemptCount must not exceed positive maxAttempts");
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

    public enum FailureClass {
        TRANSIENT,
        PERMANENT,
        AMBIGUOUS_EFFECT,
        LEASE_LOST,
        INTEGRITY_FAILURE
    }

    public sealed interface Decision {

        record Retry(
                Instant retryAt,
                int nextAttempt,
                Duration delay,
                String reasonCode
        ) implements Decision {
            public Retry {
                retryAt = Objects.requireNonNull(retryAt, "retryAt");
                delay = requirePositive(delay, "delay");
                reasonCode = requireText(reasonCode, "reasonCode");
                if (nextAttempt < 2) {
                    throw new IllegalArgumentException("nextAttempt must be at least two");
                }
            }
        }

        record DeadLetter(
                int finalAttempt,
                FailureClass failureClass,
                String reasonCode
        ) implements Decision {
            public DeadLetter {
                failureClass = Objects.requireNonNull(failureClass, "failureClass");
                reasonCode = requireText(reasonCode, "reasonCode");
                if (finalAttempt < 1) {
                    throw new IllegalArgumentException("finalAttempt must be at least one");
                }
            }
        }

        record Reconcile(
                int observedAttempt,
                FailureClass failureClass,
                String reasonCode
        ) implements Decision {
            public Reconcile {
                failureClass = Objects.requireNonNull(failureClass, "failureClass");
                reasonCode = requireText(reasonCode, "reasonCode");
                if (observedAttempt < 1) {
                    throw new IllegalArgumentException("observedAttempt must be at least one");
                }
            }
        }
    }
}
