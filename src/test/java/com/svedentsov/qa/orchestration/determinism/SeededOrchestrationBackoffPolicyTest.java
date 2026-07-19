package com.svedentsov.qa.orchestration.determinism;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class SeededOrchestrationBackoffPolicyTest {

    private final SeededOrchestrationBackoffPolicy policy = new SeededOrchestrationBackoffPolicy();

    @Test
    void isDeterministicBoundedAndAttemptSensitive() {
        Duration first = policy.delay(Duration.ofSeconds(2), Duration.ofMinutes(1), 3, "event-1");
        assertThat(policy.delay(Duration.ofSeconds(2), Duration.ofMinutes(1), 3, "event-1"))
                .isEqualTo(first);
        assertThat(first).isBetween(Duration.ofMillis(7_200), Duration.ofMillis(8_800));
        assertThat(policy.delay(Duration.ofSeconds(2), Duration.ofSeconds(5), 30, "event-1"))
                .isPositive().isLessThanOrEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void invalidDurationsAndAttemptsUsePositiveSafeDefaults() {
        assertThat(policy.delay(null, null, -10, null))
                .isPositive().isLessThanOrEqualTo(Duration.ofSeconds(1));
        assertThat(policy.delay(Duration.ZERO, Duration.ofSeconds(-1), 0, "zero"))
                .isPositive().isLessThanOrEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void multiplicationOverflowSaturatesAtMaximum() {
        Duration maximum = Duration.ofMillis(Long.MAX_VALUE);
        assertThat(policy.delay(Duration.ofMillis(Long.MAX_VALUE / 2), maximum, 31, "overflow"))
                .isPositive().isLessThanOrEqualTo(maximum);
    }
}
