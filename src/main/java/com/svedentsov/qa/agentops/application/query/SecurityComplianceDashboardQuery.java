package com.svedentsov.qa.agentops.application.query;

import java.time.Instant;
import java.util.UUID;

public record SecurityComplianceDashboardQuery(
        UUID projectId,
        UUID modelVersionId,
        Instant start,
        Instant end,
        Instant compareStart,
        Instant compareEnd,
        String environment,
        String agentLevel,
        String agentName,
        int limit
) {
}
