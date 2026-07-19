package com.svedentsov.qa.audit.application;

import java.time.Instant;
import java.util.Map;

public record AuditReconciliationReport(
        Instant generatedAt,
        long totalEvents,
        long duplicateSourceIdentities,
        long integrityMismatches,
        long publishedOutboxWithoutEvent,
        long claimableOutbox,
        long processingOutbox,
        long quarantinedOutbox,
        long missingRetentionCompletionEvents,
        Map<String, Long> eventsBySource,
        AuditRuntimeCompletenessSnapshot runtimeCompleteness
) {

    public AuditReconciliationReport {
        eventsBySource = Map.copyOf(eventsBySource == null ? Map.of() : eventsBySource);
        runtimeCompleteness = runtimeCompleteness == null
                ? AuditRuntimeCompletenessSnapshot.unavailable(generatedAt)
                : runtimeCompleteness;
    }

    public boolean healthy() {
        return runtimeCompleteness.probeAvailable()
                && runtimeCompleteness.breadthComplete()
                && runtimeCompleteness.expectedEvents() > 0
                && duplicateSourceIdentities == 0
                && integrityMismatches == 0
                && publishedOutboxWithoutEvent == 0
                && quarantinedOutbox == 0
                && missingRetentionCompletionEvents == 0
                && !runtimeCompleteness.hasMeasuredViolation();
    }

    /** Receipt repair is allowed only when the missing self-event is the sole hard violation. */
    public boolean safeForRetentionReceiptRepair() {
        return runtimeCompleteness.probeAvailable()
                && runtimeCompleteness.breadthComplete()
                && duplicateSourceIdentities == 0
                && integrityMismatches == 0
                && publishedOutboxWithoutEvent == 0
                && quarantinedOutbox == 0
                && !runtimeCompleteness.hasMeasuredViolationExcept(
                        "audit-retention-receipt-projector"
                );
    }

    /** Compatibility constructor for callers created before runtime expectation evidence existed. */
    public AuditReconciliationReport(
            Instant generatedAt,
            long totalEvents,
            long duplicateSourceIdentities,
            long integrityMismatches,
            long publishedOutboxWithoutEvent,
            long claimableOutbox,
            long processingOutbox,
            long quarantinedOutbox,
            long missingRetentionCompletionEvents,
            Map<String, Long> eventsBySource
    ) {
        this(generatedAt, totalEvents, duplicateSourceIdentities, integrityMismatches,
                publishedOutboxWithoutEvent, claimableOutbox, processingOutbox,
                quarantinedOutbox, missingRetentionCompletionEvents, eventsBySource,
                AuditRuntimeCompletenessSnapshot.unavailable(generatedAt));
    }

    /** Compatibility constructor for callers created before retention receipts existed. */
    public AuditReconciliationReport(
            Instant generatedAt,
            long totalEvents,
            long duplicateSourceIdentities,
            long integrityMismatches,
            long publishedOutboxWithoutEvent,
            long claimableOutbox,
            long processingOutbox,
            long quarantinedOutbox,
            Map<String, Long> eventsBySource
    ) {
        this(generatedAt, totalEvents, duplicateSourceIdentities, integrityMismatches,
                publishedOutboxWithoutEvent, claimableOutbox, processingOutbox,
                quarantinedOutbox, 0L, eventsBySource,
                AuditRuntimeCompletenessSnapshot.unavailable(generatedAt));
    }
}
