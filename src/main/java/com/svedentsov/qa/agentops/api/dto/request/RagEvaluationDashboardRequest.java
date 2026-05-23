package com.svedentsov.qa.agentops.api.dto.request;

import java.time.Instant;
import java.util.UUID;

public record RagEvaluationDashboardRequest(
        UUID projectId,
        String agentName,
        UUID modelVersionId,
        String environment,
        String scenarioPackageCode,
        String segment,
        Instant start,
        Instant end,
        Instant compareStart,
        Instant compareEnd,
        UUID selectedRunId,
        String selectedMetricCode,
        String selectedScenarioCode
) {
}
