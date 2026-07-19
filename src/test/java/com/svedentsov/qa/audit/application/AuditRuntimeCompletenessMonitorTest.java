package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuditRuntimeCompletenessMonitorTest {

    @Test
    void refreshPublishesKnownCompletenessForCleanMeasuredFullBreadth() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuditOperationsMetrics metrics = new AuditOperationsMetrics(registry);
        AuditRuntimeCompletenessService service = mock(AuditRuntimeCompletenessService.class);
        when(service.snapshot()).thenReturn(Mono.just(healthySnapshot()));

        AuditRuntimeCompletenessMonitor monitor = new AuditRuntimeCompletenessMonitor(service, metrics);

        StepVerifier.create(monitor.refresh()).verifyComplete();
        assertThat(registry.get("audit.source.runtime.completeness.known").gauge().value())
                .isEqualTo(1.0d);
    }

    @Test
    void refreshFailureClearsKnownCompletenessAndIncrementsFailureMetric() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        AuditOperationsMetrics metrics = new AuditOperationsMetrics(registry);
        metrics.runtimeCompleteness(healthySnapshot());
        AuditRuntimeCompletenessService service = mock(AuditRuntimeCompletenessService.class);
        when(service.snapshot()).thenReturn(Mono.error(new IllegalStateException("private")));

        AuditRuntimeCompletenessMonitor monitor = new AuditRuntimeCompletenessMonitor(service, metrics);

        StepVerifier.create(monitor.refresh())
                .expectError(IllegalStateException.class)
                .verify();
        assertThat(registry.get("audit.source.runtime.completeness.known").gauge().value())
                .isZero();
        assertThat(registry.get("audit.operations.monitor.failures").counter().count())
                .isEqualTo(1.0d);
    }

    private AuditRuntimeCompletenessSnapshot healthySnapshot() {
        Instant observedAt = Instant.parse("2026-07-16T18:00:00Z");
        LinkedHashMap<String, AuditRuntimeProducerCompleteness> producers = new LinkedHashMap<>();
        AuditRuntimeExpectationCoverageRegistry.producers().keySet().forEach(producerId ->
                producers.put(producerId, AuditRuntimeProducerCompleteness.empty(producerId))
        );
        producers.put("authentication-boundary", new AuditRuntimeProducerCompleteness(
                "authentication-boundary", 1, 1, 0, 0, 0, 0, 0, 0
        ));
        return new AuditRuntimeCompletenessSnapshot(
                observedAt.minusSeconds(3600), observedAt.minusSeconds(120), observedAt, true,
                AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size(),
                AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount(),
                Map.copyOf(producers)
        );
    }
}
