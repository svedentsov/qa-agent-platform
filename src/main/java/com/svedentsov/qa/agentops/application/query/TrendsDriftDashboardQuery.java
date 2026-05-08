package com.svedentsov.qa.agentops.application.query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TrendsDriftDashboardQuery(
        UUID projectId,
        UUID modelVersionId,
        Instant start,
        Instant end,
        Instant compareStart,
        Instant compareEnd,
        String agentName,
        String agentLevel,
        List<String> metricCodes,
        String severity,
        String status,
        String groupBy,
        String interval,
        String selectedMetricCode,
        String selectedAgentName,
        String sortBy,
        String sortDirection,
        int offset,
        int limit
) {
}
