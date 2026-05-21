package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioBuilderRuntimeIntegrityAuditResponse(
        UUID projectId,
        int requestedLimit,
        int runCount,
        int passedCount,
        int warningCount,
        int failedCount,
        BigDecimal averageTraceCompletenessPercent,
        String diagnosticSql,
        List<ScenarioBuilderRunDiagnosticsResponse> runs
) {
}
