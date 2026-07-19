package com.svedentsov.qa.audit.application;

import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuditReconciliationCommandTest {

    @Test
    void failsClosedWhenReportContainsIntegrityViolation() {
        AuditReconciliationService service = mock(AuditReconciliationService.class);
        when(service.reconcile()).thenReturn(Mono.just(new AuditReconciliationReport(
                Instant.parse("2026-07-16T15:00:00Z"),
                10, 0, 1, 0, 0, 0, 0, Map.of("iam", 10L)
        )));
        AuditReconciliationCommand command = new AuditReconciliationCommand(service, Duration.ofSeconds(1));

        assertThatThrownBy(() -> command.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("integrity or delivery violations");
    }

    @Test
    void failsClosedWhenRuntimeExpectationProbeIsUnavailable() {
        AuditReconciliationService service = mock(AuditReconciliationService.class);
        when(service.reconcile()).thenReturn(Mono.just(new AuditReconciliationReport(
                Instant.parse("2026-07-16T15:00:00Z"),
                10, 0, 0, 0, 0, 0, 0, Map.of("iam", 10L)
        )));
        AuditReconciliationCommand command = new AuditReconciliationCommand(service, Duration.ofSeconds(1));

        assertThatThrownBy(() -> command.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("integrity or delivery violations");
    }

    @Test
    void cleanMeasuredFullBreadthIsOperationallyHealthy() {
        AuditRuntimeCompletenessSnapshot runtime = cleanRuntime();
        AuditReconciliationReport report = new AuditReconciliationReport(
                Instant.parse("2026-07-16T15:00:00Z"),
                10, 0, 0, 0, 0, 0, 0, 0,
                Map.of("iam", 10L), runtime
        );
        AuditReconciliationService service = mock(AuditReconciliationService.class);
        when(service.reconcile()).thenReturn(Mono.just(report));
        AuditReconciliationCommand command = new AuditReconciliationCommand(service, Duration.ofSeconds(1));

        assertThat(report.healthy()).isTrue();
        assertThat(report.runtimeCompleteness().breadthComplete()).isTrue();
        assertThatCode(() -> command.run(mock(ApplicationArguments.class))).doesNotThrowAnyException();
    }

    @Test
    void availableButEmptyMatureWindowDoesNotPassReconciliation() {
        AuditRuntimeCompletenessSnapshot runtime = availableRuntime(0, 0);
        AuditReconciliationReport report = new AuditReconciliationReport(
                Instant.parse("2026-07-16T15:00:00Z"),
                10, 0, 0, 0, 0, 0, 0, 0,
                Map.of("iam", 10L), runtime
        );
        AuditReconciliationService service = mock(AuditReconciliationService.class);
        when(service.reconcile()).thenReturn(Mono.just(report));
        AuditReconciliationCommand command = new AuditReconciliationCommand(service, Duration.ofSeconds(1));

        assertThat(report.healthy()).isFalse();
        assertThatThrownBy(() -> command.run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("integrity or delivery violations");
    }

    private AuditRuntimeCompletenessSnapshot cleanRuntime() {
        return availableRuntime(1, 1);
    }

    private AuditRuntimeCompletenessSnapshot availableRuntime(long expected, long actual) {
        LinkedHashMap<String, AuditRuntimeProducerCompleteness> producers = new LinkedHashMap<>();
        AuditRuntimeExpectationCoverageRegistry.producers().keySet().forEach(producerId ->
                producers.put(producerId, AuditRuntimeProducerCompleteness.empty(producerId))
        );
        producers.put("iam-transactional-producer", new AuditRuntimeProducerCompleteness(
                "iam-transactional-producer", expected, actual, 0, 0, 0, 0, 0, 0
        ));
        Instant observedAt = Instant.parse("2026-07-16T15:00:00Z");
        return new AuditRuntimeCompletenessSnapshot(
                observedAt.minusSeconds(3600), observedAt.minusSeconds(120), observedAt,
                true,
                AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size(),
                AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount(),
                producers
        );
    }
}
