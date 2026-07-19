package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditRetentionReceiptRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditRetentionRepairServiceTest {

    @Test
    void repairsOnlyExactExpectedReceiptsAndRequiresCleanUnrelatedIntegrityState() {
        AuditRetentionReceiptRepository receipts = mock(AuditRetentionReceiptRepository.class);
        AuditRetentionEventProjector projector = mock(AuditRetentionEventProjector.class);
        AuditReconciliationService reconciliation = mock(AuditReconciliationService.class);
        AuditOperationsMetrics metrics = new AuditOperationsMetrics(new SimpleMeterRegistry());
        AuditRetentionRepairService service = new AuditRetentionRepairService(
                receipts, projector, reconciliation, metrics
        );
        AuditRetentionPurgeReceipt receipt = receipt();
        when(reconciliation.reconcile()).thenReturn(
                Mono.just(report(1, 0)),
                Mono.just(report(0, 0))
        );
        when(receipts.countMissingCompletionEvents()).thenReturn(Mono.just(1L));
        when(receipts.findMissingCompletionEvents(10)).thenReturn(Flux.just(receipt));
        when(projector.project(receipt)).thenReturn(Mono.empty());

        StepVerifier.create(service.repair(
                        1, 10, AuditRetentionRepairService.REQUIRED_CONFIRMATION
                ))
                .assertNext(report -> {
                    assertThat(report.repaired()).isEqualTo(1);
                    assertThat(report.remainingMissing()).isZero();
                })
                .verifyComplete();

        verify(projector).project(receipt);
    }

    @Test
    void refusesRepairWhenHashMismatchExists() {
        AuditRetentionReceiptRepository receipts = mock(AuditRetentionReceiptRepository.class);
        AuditRetentionEventProjector projector = mock(AuditRetentionEventProjector.class);
        AuditReconciliationService reconciliation = mock(AuditReconciliationService.class);
        when(reconciliation.reconcile()).thenReturn(Mono.just(report(1, 1)));
        AuditRetentionRepairService service = new AuditRetentionRepairService(
                receipts, projector, reconciliation,
                new AuditOperationsMetrics(new SimpleMeterRegistry())
        );

        StepVerifier.create(service.repair(
                        1, 10, AuditRetentionRepairService.REQUIRED_CONFIRMATION
                ))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("unrelated"))
                .verify();

        verify(receipts, never()).findMissingCompletionEvents(10);
        verify(projector, never()).project(org.mockito.ArgumentMatchers.any());
    }

    private AuditRetentionPurgeReceipt receipt() {
        return new AuditRetentionPurgeReceipt(
                UUID.randomUUID(), UUID.randomUUID(), "SYSTEM_OPERATION", 1,
                Instant.parse("2026-07-01T00:00:00Z"), 1, "d".repeat(64),
                "security-operations", Instant.parse("2026-07-16T00:00:00Z")
        );
    }

    private AuditReconciliationReport report(long missing, long integrityMismatches) {
        return new AuditReconciliationReport(
                Instant.parse("2026-07-16T00:00:00Z"),
                10, 0, integrityMismatches, 0, 0, 0, 0, missing, Map.of(),
                runtimeForRetention(missing)
        );
    }

    private AuditRuntimeCompletenessSnapshot runtimeForRetention(long missing) {
        LinkedHashMap<String, AuditRuntimeProducerCompleteness> producers = new LinkedHashMap<>();
        AuditRuntimeExpectationCoverageRegistry.producers().keySet().forEach(producerId ->
                producers.put(producerId, AuditRuntimeProducerCompleteness.empty(producerId))
        );
        producers.put("iam-transactional-producer", new AuditRuntimeProducerCompleteness(
                "iam-transactional-producer", 1, 1, 0, 0, 0, 0, 0, 0
        ));
        producers.put(
                "audit-retention-receipt-projector",
                new AuditRuntimeProducerCompleteness(
                        "audit-retention-receipt-projector", 1, missing == 0 ? 1 : 0,
                        missing, 0, 0, 0, 0, missing == 0 ? 0 : 120
                )
        );
        Instant observedAt = Instant.parse("2026-07-16T00:00:00Z");
        return new AuditRuntimeCompletenessSnapshot(
                observedAt.minusSeconds(3600), observedAt.minusSeconds(120), observedAt,
                true,
                AuditRuntimeExpectationCoverageRegistry.instrumentedEventTypes().size(),
                AuditRuntimeExpectationCoverageRegistry.catalogEventTypeCount(),
                producers
        );
    }
}
