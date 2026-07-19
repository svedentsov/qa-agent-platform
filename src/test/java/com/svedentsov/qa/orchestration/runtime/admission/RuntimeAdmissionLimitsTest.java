package com.svedentsov.qa.orchestration.runtime.admission;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.reactive.TransactionalOperator;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class RuntimeAdmissionLimitsTest {

    @Test
    void acceptsDocumentedPropertyBoundaries() {
        assertThat(RuntimeAdmissionLimits.uniform(Duration.ofSeconds(1), 1, 1).leaseDuration())
                .isEqualTo(Duration.ofSeconds(1));
        assertThat(RuntimeAdmissionLimits.uniform(
                Duration.ofHours(1),
                RuntimeAdmissionLimits.MAX_CAPACITY_LIMIT,
                RuntimeAdmissionLimits.MAX_CAPACITY_LIMIT).leaseDuration())
                .isEqualTo(Duration.ofHours(1));
    }

    @Test
    void rejectsUnsafeLeaseAndCapacityProperties() {
        assertThatThrownBy(() -> RuntimeAdmissionLimits.uniform(Duration.ofMillis(999), 1, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("leaseDuration");
        assertThatThrownBy(() -> RuntimeAdmissionLimits.uniform(Duration.ofHours(1).plusNanos(1), 1, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("leaseDuration");
        assertThatThrownBy(() -> RuntimeAdmissionLimits.uniform(Duration.ofMinutes(1), 0, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("globalLimits");
        assertThatThrownBy(() -> RuntimeAdmissionLimits.uniform(
                Duration.ofMinutes(1),
                1,
                RuntimeAdmissionLimits.MAX_CAPACITY_LIMIT + 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("scopedLimits");
    }

    @Test
    void heartbeatIsAlwaysStrictlyBeforeLeaseExpiry() {
        RuntimeAdmissionLimits limits = RuntimeAdmissionLimits.uniform(Duration.ofSeconds(1), 1, 1);
        RuntimeAdmissionService service = new RuntimeAdmissionService(
                mock(SessionTurnLeaseStore.class),
                mock(CapacityPermitStore.class),
                new RuntimeAdmissionPolicy(),
                mock(TransactionalOperator.class),
                limits,
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.fixedTime(),
                com.svedentsov.qa.orchestration.support.DeterministicOrchestrationSources.sequentialIds());

        assertThat(service.recommendedHeartbeatInterval())
                .isPositive()
                .isLessThan(limits.leaseDuration());
    }
}
