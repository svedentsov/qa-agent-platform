package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditRetentionReceiptRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;

@Service
public final class AuditRetentionRepairService {

    public static final String REQUIRED_CONFIRMATION = "PROJECT_MISSING_RETENTION_RECEIPTS";

    private final AuditRetentionReceiptRepository receiptRepository;
    private final AuditRetentionEventProjector eventProjector;
    private final AuditReconciliationService reconciliationService;
    private final AuditOperationsMetrics metrics;
    private final Clock clock;

    @Autowired
    public AuditRetentionRepairService(
            AuditRetentionReceiptRepository receiptRepository,
            AuditRetentionEventProjector eventProjector,
            AuditReconciliationService reconciliationService,
            AuditOperationsMetrics metrics
    ) {
        this(receiptRepository, eventProjector, reconciliationService, metrics, Clock.systemUTC());
    }

    AuditRetentionRepairService(
            AuditRetentionReceiptRepository receiptRepository,
            AuditRetentionEventProjector eventProjector,
            AuditReconciliationService reconciliationService,
            AuditOperationsMetrics metrics,
            Clock clock
    ) {
        this.receiptRepository = receiptRepository;
        this.eventProjector = eventProjector;
        this.reconciliationService = reconciliationService;
        this.metrics = metrics;
        this.clock = clock;
    }

    public Mono<AuditRetentionRepairReport> repair(
            long expectedMissing,
            int hardMax,
            String confirmation
    ) {
        return Mono.defer(() -> {
            if (!REQUIRED_CONFIRMATION.equals(confirmation)) {
                return Mono.error(new IllegalArgumentException(
                        "Explicit Audit retention receipt repair confirmation is required"
                ));
            }
            if (hardMax < 1 || hardMax > 500) {
                return Mono.error(new IllegalArgumentException(
                        "Audit retention receipt repair hard maximum must be between 1 and 500"
                ));
            }
            if (expectedMissing < 1 || expectedMissing > hardMax) {
                return Mono.error(new IllegalArgumentException(
                        "Expected missing receipt count must be positive and within the hard maximum"
                ));
            }

            return reconciliationService.reconcile()
                    .flatMap(before -> {
                        if (!before.safeForRetentionReceiptRepair()) {
                            return Mono.error(new IllegalStateException(
                                    "Receipt repair refused because unrelated Audit violations exist"
                            ));
                        }
                        return receiptRepository.countMissingCompletionEvents();
                    })
                    .flatMap(actualMissing -> {
                        if (actualMissing != expectedMissing) {
                            return Mono.error(new IllegalStateException(
                                    "Receipt repair expected count does not match current reconciliation"
                            ));
                        }
                        return receiptRepository.findMissingCompletionEvents(hardMax)
                                .concatMap(receipt -> eventProjector.project(receipt).thenReturn(receipt))
                                .count();
                    })
                    .flatMap(repaired -> reconciliationService.reconcile()
                            .flatMap(after -> {
                                if (!after.healthy()) {
                                    return Mono.error(new IllegalStateException(
                                            "Audit reconciliation is not healthy after receipt repair"
                                    ));
                                }
                                metrics.repaired(repaired);
                                return Mono.just(new AuditRetentionRepairReport(
                                        clock.instant(), expectedMissing, repaired,
                                        after.missingRetentionCompletionEvents()
                                ));
                            }));
        });
    }
}
