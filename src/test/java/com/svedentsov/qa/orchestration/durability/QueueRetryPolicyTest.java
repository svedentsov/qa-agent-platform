package com.svedentsov.qa.orchestration.durability;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueueRetryPolicyTest {

    private final QueueRetryPolicy policy = new QueueRetryPolicy(
            Duration.ofMillis(100),
            Duration.ofSeconds(10));

    @Test
    void failureClassAndAttemptMatrixIsExhaustive() {
        Instant failedAt = Instant.parse("2026-07-11T12:00:00Z");
        int maxAttempts = 8;
        for (QueueRetryPolicy.FailureClass failure : QueueRetryPolicy.FailureClass.values()) {
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                QueueRetryPolicy.Decision decision = policy.decide(
                        failure,
                        attempt,
                        maxAttempts,
                        failedAt,
                        "FAILURE");
                String actual = switch (decision) {
                    case QueueRetryPolicy.Decision.Retry ignored -> "RETRY";
                    case QueueRetryPolicy.Decision.DeadLetter ignored -> "DEAD_LETTER";
                    case QueueRetryPolicy.Decision.Reconcile ignored -> "RECONCILE";
                };
                String expected = switch (failure) {
                    case TRANSIENT -> attempt < maxAttempts ? "RETRY" : "DEAD_LETTER";
                    case PERMANENT, INTEGRITY_FAILURE -> "DEAD_LETTER";
                    case AMBIGUOUS_EFFECT, LEASE_LOST -> "RECONCILE";
                };
                assertThat(actual).as("%s attempt %s", failure, attempt).isEqualTo(expected);
            }
        }
    }

    @Test
    void permanentFailureIsAlwaysFinalEvenOnFirstAttempt() {
        QueueRetryPolicy.Decision decision = policy.decide(
                QueueRetryPolicy.FailureClass.PERMANENT,
                1,
                100,
                Instant.EPOCH,
                "INVALID_PAYLOAD");

        assertThat(decision).isEqualTo(new QueueRetryPolicy.Decision.DeadLetter(
                1,
                QueueRetryPolicy.FailureClass.PERMANENT,
                "INVALID_PAYLOAD"));
    }

    @Test
    void exponentialDelayIsPositiveMonotonicAndCappedForLargeAttemptDomain() {
        Duration previous = Duration.ZERO;
        for (int attempt = 1; attempt <= 10_000; attempt++) {
            Duration delay = policy.retryDelayAfter(attempt);
            assertThat(delay).isPositive();
            assertThat(delay).isGreaterThanOrEqualTo(previous);
            assertThat(delay).isLessThanOrEqualTo(Duration.ofSeconds(10));
            previous = delay;
        }
        assertThat(previous).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    void retryDecisionCarriesTheNextAttemptAndExactDelay() {
        Instant failedAt = Instant.parse("2026-07-11T12:00:00Z");
        QueueRetryPolicy.Decision decision = policy.decide(
                QueueRetryPolicy.FailureClass.TRANSIENT,
                3,
                5,
                failedAt,
                "TEMPORARY");

        assertThat(decision).isEqualTo(new QueueRetryPolicy.Decision.Retry(
                failedAt.plusMillis(400),
                4,
                Duration.ofMillis(400),
                "TEMPORARY"));
    }

    @Test
    void negativeOrZeroDelayAndInvalidAttemptsAreRejected() {
        assertThatThrownBy(() -> new QueueRetryPolicy(Duration.ZERO, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QueueRetryPolicy(
                Duration.ofSeconds(-1),
                Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QueueRetryPolicy(
                Duration.ofSeconds(2),
                Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> policy.retryDelayAfter(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> policy.decide(
                QueueRetryPolicy.FailureClass.TRANSIENT,
                0,
                3,
                Instant.EPOCH,
                "TEMPORARY"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> policy.decide(
                QueueRetryPolicy.FailureClass.TRANSIENT,
                4,
                3,
                Instant.EPOCH,
                "TEMPORARY"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new QueueRetryPolicy.Decision.Retry(
                Instant.EPOCH,
                2,
                Duration.ofNanos(-1),
                "TEMPORARY"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
