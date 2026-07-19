package com.svedentsov.qa.audit.application;

import java.time.Instant;
import java.util.UUID;

/** Aggregate-only dry-run result. Exact event ids remain inside the restricted DB boundary. */
public record AuditRetentionManifest(
        UUID manifestId,
        String retentionClass,
        long policyVersion,
        Instant cutoffAt,
        int candidateCount,
        String manifestDigest,
        Instant createdAt,
        Instant expiresAt
) {
}
