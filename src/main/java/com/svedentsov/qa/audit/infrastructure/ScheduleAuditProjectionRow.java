package com.svedentsov.qa.audit.infrastructure;

import java.time.Instant;

/** Privacy-minimal schedule audit row; message and legacy metadata are deliberately excluded. */
public record ScheduleAuditProjectionRow(
        long id,
        long scheduledJobId,
        Long jobExecutionId,
        String action,
        String source,
        Instant occurredAt
) {
}
