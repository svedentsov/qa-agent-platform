package com.svedentsov.qa.audit.application;

import java.time.Instant;
import java.util.UUID;

/** Immutable native receipt used to reconstruct the canonical aggregate self-event. */
public record AuditRetentionPurgeReceipt(
        UUID runId,
        UUID manifestId,
        String retentionClass,
        long policyVersion,
        Instant cutoffAt,
        int deletedCount,
        String manifestDigest,
        String executedBy,
        Instant executedAt
) {
}
