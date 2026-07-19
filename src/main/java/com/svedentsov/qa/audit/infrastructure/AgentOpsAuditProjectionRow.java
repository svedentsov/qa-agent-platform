package com.svedentsov.qa.audit.infrastructure;

import java.time.Instant;
import java.util.UUID;

/** AgentOps source shape that intentionally excludes free-form details and legacy actor text. */
public record AgentOpsAuditProjectionRow(
        UUID id,
        UUID projectId,
        String entityType,
        UUID entityId,
        String action,
        Instant occurredAt
) {
}
