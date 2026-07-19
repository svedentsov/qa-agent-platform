package com.svedentsov.qa.audit.application;

import java.time.Instant;
import java.util.Map;

public record IamAuditBackfillReport(
        Instant generatedAt,
        boolean dryRun,
        boolean exhausted,
        IamAuditBackfillPosition snapshotUpperBound,
        IamAuditBackfillCheckpoint nextCheckpoint,
        long batches,
        long scannedRows,
        long mappedEvents,
        long eligibleEvents,
        long writtenEvents,
        long skippedNativeEvents,
        long skippedExistingBackfillEvents,
        long skippedOtherExistingEvents,
        long conflictingEvents,
        long unmappableRows,
        Map<String, Long> unmappableByCode
) {

    public IamAuditBackfillReport {
        unmappableByCode = Map.copyOf(unmappableByCode == null ? Map.of() : unmappableByCode);
        if (exhausted && nextCheckpoint != null) {
            throw new IllegalArgumentException("An exhausted IAM Audit backfill must not expose a resume checkpoint");
        }
    }

    public boolean healthy() {
        return conflictingEvents == 0;
    }

    /** Exact expected count for the mapped identities in this bounded snapshot window. */
    public long expectedEvents() {
        return mappedEvents;
    }

    /** Canonical identities observed before the run or durably written by this run. */
    public long actualEvents() {
        return skippedNativeEvents
                + skippedExistingBackfillEvents
                + skippedOtherExistingEvents
                + writtenEvents;
    }

    public long missingEvents() {
        return Math.max(0L, expectedEvents() - actualEvents());
    }

    /**
     * Coverage is known only for an exhausted snapshot with no row whose expected
     * canonical identity could not be verified. Unmappable rows remain visible and
     * therefore cannot silently improve the ratio.
     */
    public boolean coverageKnown() {
        return exhausted && unmappableRows == 0;
    }

    public boolean coverageComplete() {
        return coverageKnown() && missingEvents() == 0 && conflictingEvents == 0;
    }
}
