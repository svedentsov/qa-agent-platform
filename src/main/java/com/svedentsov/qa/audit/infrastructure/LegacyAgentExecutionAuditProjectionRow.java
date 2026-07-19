package com.svedentsov.qa.audit.infrastructure;

import java.time.Instant;
import java.util.UUID;

public record LegacyAgentExecutionAuditProjectionRow(
        UUID id,
        String agentName,
        UUID executionId,
        UUID projectId,
        UUID testCaseId,
        String status,
        Instant startedAt,
        Instant completedAt,
        Instant createdAt
) {
}
