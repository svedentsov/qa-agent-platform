package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/** Aggregate-only metrics. This class deliberately creates no dynamic tags. */
@Component
public final class AuditOperationsMetrics {

    private final Counter retentionCompleted;
    private final Counter retentionDeletedEvents;
    private final Counter retentionFailures;
    private final Counter monitoringFailures;
    private final Counter reconciliationRepairs;
    private final AtomicLong retentionBacklog = new AtomicLong();
    private final AtomicLong integrityMismatches = new AtomicLong();
    private final AtomicLong missingRetentionCompletionEvents = new AtomicLong();
    private final AtomicLong quarantinedOutbox = new AtomicLong();
    private final AtomicLong claimableOutbox = new AtomicLong();
    private final AtomicLong oldestClaimableAgeSeconds = new AtomicLong();
    private final AtomicLong sourceContractCoveragePermille = new AtomicLong();
    private final AtomicLong sourceRuntimeCompletenessKnown = new AtomicLong();

    public AuditOperationsMetrics(MeterRegistry registry) {
        retentionCompleted = registry.counter("audit.retention.completed");
        retentionDeletedEvents = registry.counter("audit.retention.deleted.events");
        retentionFailures = registry.counter("audit.retention.failures");
        monitoringFailures = registry.counter("audit.operations.monitor.failures");
        reconciliationRepairs = registry.counter("audit.reconciliation.repairs");
        registry.gauge("audit.retention.backlog", retentionBacklog, AtomicLong::doubleValue);
        registry.gauge("audit.reconciliation.integrity.mismatches", integrityMismatches,
                AtomicLong::doubleValue);
        registry.gauge("audit.retention.receipts.missing", missingRetentionCompletionEvents,
                AtomicLong::doubleValue);
        registry.gauge("audit.operations.outbox.quarantined", quarantinedOutbox,
                AtomicLong::doubleValue);
        registry.gauge("audit.operations.outbox.claimable", claimableOutbox,
                AtomicLong::doubleValue);
        registry.gauge("audit.operations.outbox.oldest.age.seconds", oldestClaimableAgeSeconds,
                AtomicLong::doubleValue);
        sourceContractCoveragePermille.set(AuditProducerCoverageRegistry.complete() ? 1000L : 0L);
        registry.gauge("audit.source.contract.coverage.ratio", sourceContractCoveragePermille,
                value -> value.doubleValue() / 1000.0d);
        registry.gauge("audit.source.runtime.completeness.known", sourceRuntimeCompletenessKnown,
                AtomicLong::doubleValue);
    }

    public void update(AuditOperationsSnapshot snapshot) {
        retentionBacklog.set(snapshot.retentionBacklog());
        integrityMismatches.set(snapshot.integrityMismatches());
        missingRetentionCompletionEvents.set(snapshot.missingRetentionCompletionEvents());
        quarantinedOutbox.set(snapshot.quarantinedOutbox());
        claimableOutbox.set(snapshot.claimableOutbox());
        oldestClaimableAgeSeconds.set(snapshot.oldestClaimableAgeSeconds());
    }

    public void runtimeCompleteness(AuditRuntimeCompletenessSnapshot snapshot) {
        boolean known = snapshot != null
                && snapshot.probeAvailable()
                && snapshot.breadthComplete()
                && snapshot.expectedEvents() > 0
                && !snapshot.hasMeasuredViolation();
        sourceRuntimeCompletenessKnown.set(known ? 1L : 0L);
    }

    public void retentionCompleted(long deletedEvents) {
        retentionCompleted.increment();
        retentionDeletedEvents.increment(Math.max(0L, deletedEvents));
    }

    public void retentionFailed() {
        retentionFailures.increment();
    }

    public void monitoringFailed() {
        monitoringFailures.increment();
    }

    public void repaired(long count) {
        reconciliationRepairs.increment(Math.max(0L, count));
    }
}
