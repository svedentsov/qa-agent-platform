package com.svedentsov.qa.agentops.application.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record MetricCollectionContext(
        UUID runId,
        UUID modelVersionId,
        UUID projectId,
        String agentName,
        Instant periodStart,
        Instant periodEnd,
        Map<String, BigDecimal> currentValues
) {
}
