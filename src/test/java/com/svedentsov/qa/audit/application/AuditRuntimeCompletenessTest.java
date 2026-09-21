package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuditRuntimeCompletenessTest {

    private static final Instant NOW = Instant.parse("2026-07-16T18:00:00Z");

    @Test
    void registryDeclaresIndependentlyInstrumentedFullCatalogBreadth() {
        assertThat(AuditRuntimeExpectationCoverageRegistry.producers()).hasSize(12);
        assertThat(AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes()).hasSize(75);
        assertThat(AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount()).isEqualTo(75);
        assertThat(AuditRuntimeExpectationCoverageRegistry.complete()).isTrue();
        assertThat(AuditRuntimeExpectationCoverageRegistry.producers())
                .containsEntry(
                        "pushquality-boundary",
                        new AuditRuntimeExpectationCoverageRegistry.InstrumentedProducer(
                                "pushquality-boundary",
                                "pushquality",
                                "producer-runtime:pushquality",
                                java.util.Set.of(
                                        "pushquality.upload.completed",
                                        "pushquality.preflight.completed",
                                        "pushquality.preflight.failed",
                                        "pushquality.evaluation.started",
                                        "pushquality.corrected_run.admitted",
                                        "pushquality.row_evaluation.started",
                                        "pushquality.row_evaluation.retry_requested",
                                        "pushquality.row_evaluation.cancelled",
                                        "pushquality.row_evaluation.completed",
                                        "pushquality.row_evaluation.failed",
                                        "pushquality.export.requested",
                                        "pushquality.export.completed",
                                        "pushquality.evaluator_feedback.created",
                                        "pushquality.evaluator_feedback.superseded",
                                        "pushquality.dataset.created",
                                        "pushquality.dataset.updated",
                                        "pushquality.dataset.archived",
                                        "pushquality.dataset.restored",
                                        "pushquality.dataset.deleted",
                                        "pushquality.dataset.item.created",
                                        "pushquality.dataset.item.updated",
                                        "pushquality.dataset.item.archived",
                                        "pushquality.dataset.item.restored",
                                        "pushquality.dataset.item.deleted",
                                        "pushquality.dataset.item.labeled",
                                        "pushquality.dataset.item.reviewed",
                                        "pushquality.dataset.item.adjudicated",
                                        "pushquality.dataset.ready.published",
                                        "pushquality.dataset.revision.created"
                                )
                        )
                );
        assertThat(AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes())
                .contains(
                        "access.user.created",
                        "system.scheduler.job_failed",
                        "audit.retention.completed",
                        "audit.export.requested",
                        "audit.export.completed",
                        "audit.export.failed",
                        "audit.export.downloaded",
                        "agent.run.requested",
                        "agent.run.started",
                        "agent.run.completed",
                        "agent.run.cancelled",
                        "agent.run.failed",
                        "agent.run.timed_out",
                        "agent.delegation.started",
                        "agent.delegation.completed",
                        "agent.delegation.failed",
                        "agent.approval.requested",
                        "agent.approval.approved",
                        "agent.approval.rejected",
                        "agent.side_effect.completed",
                        "agent.side_effect.failed",
                        "assistant.turn.failed",
                        "auth.login.succeeded",
                        "authorization.request.denied",
                        "system.settings.updated",
                        "integration.delivery.completed",
                        "audit.event.sensitive_viewed",
                        "access.project.membership_granted",
                        "access.project.membership_revoked",
                        "pushquality.upload.completed",
                        "pushquality.preflight.completed",
                        "pushquality.preflight.failed",
                        "pushquality.evaluation.started",
                        "pushquality.corrected_run.admitted",
                        "pushquality.row_evaluation.started",
                        "pushquality.row_evaluation.retry_requested",
                        "pushquality.row_evaluation.cancelled",
                        "pushquality.row_evaluation.completed",
                        "pushquality.row_evaluation.failed",
                        "pushquality.export.requested",
                        "pushquality.export.completed",
                        "pushquality.evaluator_feedback.created",
                        "pushquality.evaluator_feedback.superseded",
                        "pushquality.dataset.created",
                        "pushquality.dataset.updated",
                        "pushquality.dataset.archived",
                        "pushquality.dataset.restored",
                        "pushquality.dataset.deleted",
                        "pushquality.dataset.item.created",
                        "pushquality.dataset.item.updated",
                        "pushquality.dataset.item.archived",
                        "pushquality.dataset.item.restored",
                        "pushquality.dataset.item.deleted",
                        "pushquality.dataset.item.labeled",
                        "pushquality.dataset.item.reviewed",
                        "pushquality.dataset.item.adjudicated",
                        "pushquality.dataset.ready.published",
                        "pushquality.dataset.revision.created"
                );
    }

    @Test
    void snapshotAggregatesDisjointClassificationsWithCompleteBreadth() {
        AuditRuntimeCompletenessSnapshot snapshot = violatingSnapshot();

        assertThat(snapshot.expectedEvents()).isEqualTo(5);
        assertThat(snapshot.actualEvents()).isEqualTo(1);
        assertThat(snapshot.missingEvents()).isEqualTo(1);
        assertThat(snapshot.duplicateEvents()).isEqualTo(1);
        assertThat(snapshot.eventTypeMismatches()).isEqualTo(1);
        assertThat(snapshot.integrityMismatches()).isEqualTo(1);
        assertThat(snapshot.pendingExpectations()).isEqualTo(1);
        assertThat(snapshot.oldestViolationAgeSeconds()).isEqualTo(70);
        assertThat(snapshot.hasMeasuredViolation()).isTrue();
        assertThat(snapshot.breadthComplete()).isTrue();
    }

    @Test
    void metricsUseOnlyClosedSourceClassLabelsAndNeverSourceIdentifiers() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        AuditRuntimeCompletenessMetrics metrics = new AuditRuntimeCompletenessMetrics(registry);

        metrics.update(violatingSnapshot());

        assertThat(registry.get("audit.source.runtime.instrumented.probe.available")
                .gauge().value()).isEqualTo(1.0d);
        assertThat(aggregateGauge(
                registry, "audit.source.runtime.instrumented.window.expected"
        ).value()).isEqualTo(5.0d);
        assertThat(registry.find("audit.source.runtime.instrumented.window.expected")
                .gauges()).hasSize(13);
        assertThat(registry.get("audit.source.runtime.instrumented.window.missing")
                .tag("source_class", "iam").gauge().value()).isEqualTo(1.0d);
        assertThat(registry.get("audit.source.runtime.instrumented.window.integrity.mismatches")
                .tag("source_class", "scheduler").gauge().value()).isEqualTo(1.0d);
        assertThat(registry.get("audit.source.runtime.instrumented.coverage.ratio")
                .gauge().value()).isEqualTo(1.0d);

        assertThat(registry.getMeters().stream()
                .filter(meter -> meter.getId().getName().startsWith("audit.source.runtime"))
                .flatMap(meter -> meter.getId().getTags().stream())
                .map(tag -> tag.getKey() + "=" + tag.getValue()))
                .allMatch(tag -> tag.matches(
                        "source_class=(all|iam|scheduler|retention|export|agent|assistant|authentication|authorization|settings|integration|sensitive-view|pushquality)"
                ));

        metrics.unavailable();

        assertThat(registry.get("audit.source.runtime.instrumented.probe.available")
                .gauge().value()).isZero();
        assertThat(aggregateGauge(
                registry, "audit.source.runtime.instrumented.window.expected"
        ).value()).isZero();
    }

    private Gauge aggregateGauge(PrometheusMeterRegistry registry, String name) {
        return registry.get(name).tag("source_class", "all").gauge();
    }

    private AuditRuntimeCompletenessSnapshot violatingSnapshot() {
        LinkedHashMap<String, AuditRuntimeProducerCompleteness> producers = new LinkedHashMap<>();
        AuditRuntimeExpectationCoverageRegistry.producers().keySet().forEach(producerId ->
                producers.put(producerId, AuditRuntimeProducerCompleteness.empty(producerId))
        );
        producers.put("iam-transactional-producer", new AuditRuntimeProducerCompleteness(
                "iam-transactional-producer", 3, 1, 1, 1, 0, 0, 0, 50
        ));
        producers.put("schedule-projection", new AuditRuntimeProducerCompleteness(
                "schedule-projection", 2, 0, 0, 0, 1, 1, 0, 70
        ));
        producers.put("audit-retention-receipt-projector", new AuditRuntimeProducerCompleteness(
                "audit-retention-receipt-projector", 0, 0, 0, 0, 0, 0, 1, 0
        ));
        return new AuditRuntimeCompletenessSnapshot(
                NOW.minusSeconds(3600), NOW.minusSeconds(120), NOW, true,
                AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size(),
                AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount(),
                Map.copyOf(producers)
        );
    }
}
