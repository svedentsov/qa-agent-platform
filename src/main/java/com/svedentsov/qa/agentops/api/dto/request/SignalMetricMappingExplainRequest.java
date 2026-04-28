package com.svedentsov.qa.agentops.api.dto.request;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public record SignalMetricMappingExplainRequest(
        UUID modelVersionId,
        UUID projectId,
        UUID runId,
        String agentName,
        String agentLevel,
        Map<String, BigDecimal> signalValues,
        Map<String, BigDecimal> metricValues
) {
}
