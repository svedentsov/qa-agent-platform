package com.svedentsov.qa.audit.application;

import java.time.Instant;

public record AuditRetentionRepairReport(
        Instant completedAt,
        long expectedMissing,
        long repaired,
        long remainingMissing
) {
}
