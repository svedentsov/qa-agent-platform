package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillCounters;

import java.util.Objects;
import java.util.UUID;

public record LegacyFileBackfillOutcome(
        UUID fileId,
        UUID sourceId,
        UUID versionId,
        boolean versionCreated,
        int reconciledPages,
        int reconciledBindings,
        boolean quarantined,
        boolean failed,
        SourceFailureCode failureCode
) {

    public LegacyFileBackfillOutcome {
        fileId = Objects.requireNonNull(fileId, "fileId");
        if (reconciledPages < 0) {
            throw new IllegalArgumentException("reconciledPages must be non-negative");
        }
        if (reconciledBindings < 0) {
            throw new IllegalArgumentException("reconciledBindings must be non-negative");
        }
        if (quarantined && failed) {
            throw new IllegalArgumentException("outcome cannot be both quarantined and failed");
        }
        if ((quarantined || failed) != (failureCode != null)) {
            throw new IllegalArgumentException("failureCode must be present only for quarantined or failed outcomes");
        }
        if (!quarantined && !failed && (sourceId == null || versionId == null)) {
            throw new IllegalArgumentException("successful outcome requires sourceId and versionId");
        }
    }

    public LegacyFileBackfillOutcome(
            UUID fileId,
            UUID sourceId,
            UUID versionId,
            boolean versionCreated,
            int reconciledPages,
            boolean quarantined,
            boolean failed,
            SourceFailureCode failureCode
    ) {
        this(fileId, sourceId, versionId, versionCreated, reconciledPages, 0,
                quarantined, failed, failureCode);
    }

    public static LegacyFileBackfillOutcome failed(UUID fileId) {
        return new LegacyFileBackfillOutcome(
                fileId, null, null, false, 0, 0, false, true, SourceFailureCode.EXTRACTION_FAILED
        );
    }

    public SourceBackfillCounters counterDelta() {
        return new SourceBackfillCounters(
                1,
                versionCreated ? 1 : 0,
                Math.addExact(reconciledPages, reconciledBindings),
                quarantined ? 1 : 0,
                failed ? 1 : 0
        );
    }
}
