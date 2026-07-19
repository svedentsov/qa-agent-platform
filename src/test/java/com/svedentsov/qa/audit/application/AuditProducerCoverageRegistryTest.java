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
}
