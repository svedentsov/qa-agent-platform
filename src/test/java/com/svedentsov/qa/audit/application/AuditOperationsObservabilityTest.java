package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuditOperationsObservabilityTest {

    @Test
    void exposesOnlyAggregateUntaggedMetersAndFailsHealthOnHardViolation() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuditOperationsMetrics metrics = new AuditOperationsMetrics(registry);
        AuditOperationsSnapshot snapshot = new AuditOperationsSnapshot(12, 1, 2, 3, 4, 30);
        metrics.update(snapshot);
        metrics.retentionCompleted(5);
        metrics.retentionFailed();
        metrics.monitoringFailed();
        metrics.repaired(2);

        assertThat(registry.get("audit.retention.backlog").gauge().value()).isEqualTo(12);
        assertThat(registry.get("audit.reconciliation.integrity.mismatches").gauge().value())
                .isEqualTo(1);
        assertThat(registry.getMeters())
                .allSatisfy(meter -> assertThat(meter.getId().getTags()).isEmpty());

        AuditOperationsHealthIndicator indicator = new AuditOperationsHealthIndicator(
                () -> Mono.just(snapshot)
        );
        StepVerifier.create(indicator.health())
                .assertNext(health -> {
                    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
                    assertThat(health.getDetails()).containsEntry("retentionBacklog", 12L)
                            .containsEntry("integrityMismatches", 1L)
                            .doesNotContainKeys("eventId", "actorId", "requestId", "remoteAddress");
                })
                .verifyComplete();
    }

    @Test
    void healthFailureUsesStableCodeWithoutExceptionText() {
        AuditOperationsHealthIndicator indicator = new AuditOperationsHealthIndicator(
                () -> Mono.error(new IllegalStateException("password=must-not-leak"))
        );

        StepVerifier.create(indicator.health())
                .assertNext(health -> {
                    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
                    assertThat(health.getDetails())
                            .containsEntry("code", "AUDIT_OPERATIONS_MONITOR_UNAVAILABLE");
                    assertThat(health.toString()).doesNotContain("password", "must-not-leak");
                })
                .verifyComplete();
    }

    @Test
    void iamRuntimeWindowMetricsExposeOnlyAggregateExpectedActualCounts() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuditIamRuntimeCoverageMetrics metrics = new AuditIamRuntimeCoverageMetrics(registry);
        metrics.update(new IamAuditBackfillReport(
                java.time.Instant.parse("2026-07-16T12:00:00Z"), true, true,
                null, null, 1, 2, 2, 1, 0,
                1, 0, 0, 0, 0, java.util.Map.of()
        ));

        assertThat(registry.get("audit.source.runtime.iam.window.expected").gauge().value())
                .isEqualTo(2);
        assertThat(registry.get("audit.source.runtime.iam.window.actual").gauge().value())
                .isEqualTo(1);
        assertThat(registry.get("audit.source.runtime.iam.window.missing").gauge().value())
                .isEqualTo(1);
        assertThat(registry.get("audit.source.runtime.iam.window.known").gauge().value())
                .isEqualTo(1);
        assertThat(registry.getMeters())
                .allSatisfy(meter -> assertThat(meter.getId().getTags()).isEmpty());
    }

    @Test
    void runtimeCompletenessGaugeBecomesKnownOnlyForCleanMeasuredFullBreadth() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuditOperationsMetrics metrics = new AuditOperationsMetrics(registry);

        metrics.runtimeCompleteness(runtimeSnapshot(true, false));

        assertThat(registry.get("audit.source.runtime.completeness.known").gauge().value())
                .isEqualTo(1.0d);

        metrics.runtimeCompleteness(runtimeSnapshot(false, false));
        assertThat(registry.get("audit.source.runtime.completeness.known").gauge().value())
                .isZero();

        metrics.runtimeCompleteness(runtimeSnapshot(true, true));
        assertThat(registry.get("audit.source.runtime.completeness.known").gauge().value())
                .isZero();

        metrics.runtimeCompleteness(AuditRuntimeCompletenessSnapshot.unavailable(
                Instant.parse("2026-07-16T18:00:00Z")
        ));
        assertThat(registry.get("audit.source.runtime.completeness.known").gauge().value())
                .isZero();
    }

    private AuditRuntimeCompletenessSnapshot runtimeSnapshot(
            boolean fullBreadth,
            boolean missing
    ) {
        Instant observedAt = Instant.parse("2026-07-16T18:00:00Z");
        LinkedHashMap<String, AuditRuntimeProducerCompleteness> producers = new LinkedHashMap<>();
        AuditRuntimeExpectationCoverageRegistry.producers().keySet().forEach(producerId ->
                producers.put(producerId, AuditRuntimeProducerCompleteness.empty(producerId))
        );
        producers.put("authentication-boundary", new AuditRuntimeProducerCompleteness(
                "authentication-boundary", 1, missing ? 0 : 1, missing ? 1 : 0,
                0, 0, 0, 0, missing ? 30 : 0
        ));
        return new AuditRuntimeCompletenessSnapshot(
                observedAt.minusSeconds(3600), observedAt.minusSeconds(120), observedAt, true,
                fullBreadth
                        ? AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size()
                        : AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size() - 1,
                AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount(),
                Map.copyOf(producers)
        );
    }
}
