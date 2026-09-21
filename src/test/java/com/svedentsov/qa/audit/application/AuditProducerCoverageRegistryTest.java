package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventCatalog;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuditProducerCoverageRegistryTest {

    @Test
    void coversEveryCatalogEventWithProducerOwnerAndAcceptanceEvidence() {
        assertThat(AuditProducerCoverageRegistry.complete()).isTrue();
        assertThat(AuditProducerCoverageRegistry.missingEventTypes()).isEmpty();
        assertThat(AuditProducerCoverageRegistry.unexpectedEventTypes()).isEmpty();
        assertThat(AuditProducerCoverageRegistry.entries()).hasSize(AuditEventCatalog.eventTypes().size());
        assertThat(AuditProducerCoverageRegistry.entries().keySet())
                .containsExactlyInAnyOrderElementsOf(AuditEventCatalog.eventTypes());
        assertThat(AuditProducerCoverageRegistry.entries().values())
                .allSatisfy(coverage -> {
                    assertThat(coverage.producerId()).isNotBlank();
                    assertThat(coverage.ownerRole()).isNotBlank();
                    assertThat(coverage.acceptanceEvidence()).isNotEmpty().allMatch(value -> !value.isBlank());
                });
    }

    @Test
    void pushQualityEventsHaveOneAccountableBoundary() {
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
                .forEach(eventType -> assertThat(
                        AuditProducerCoverageRegistry.entries().get(eventType)
                ).satisfies(coverage -> {
                    assertThat(coverage.producerId()).isEqualTo("pushquality-boundary");
                    assertThat(coverage.ownerRole()).isEqualTo("Push Quality");
                    assertThat(coverage.acceptanceEvidence()).contains("PCQG-E1-14");
                }));
    }
}
