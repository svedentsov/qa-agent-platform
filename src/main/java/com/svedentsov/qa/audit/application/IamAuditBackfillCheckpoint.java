package com.svedentsov.qa.audit.application;

import java.util.Objects;

/**
 * Resumable checkpoint. The upper bound freezes the source snapshot across
 * invocations while {@code lastProcessed} advances through it.
 */
public record IamAuditBackfillCheckpoint(
        IamAuditBackfillPosition lastProcessed,
        IamAuditBackfillPosition upperBound
) {

    public IamAuditBackfillCheckpoint {
        Objects.requireNonNull(upperBound, "upperBound");
        if (lastProcessed != null && compare(lastProcessed, upperBound) > 0) {
            throw new IllegalArgumentException("IAM Audit backfill cursor is after its snapshot upper bound");
        }
    }

    private static int compare(IamAuditBackfillPosition left, IamAuditBackfillPosition right) {
        int occurredAt = left.occurredAt().compareTo(right.occurredAt());
        return occurredAt != 0 ? occurredAt : left.eventId().compareTo(right.eventId());
    }
}
