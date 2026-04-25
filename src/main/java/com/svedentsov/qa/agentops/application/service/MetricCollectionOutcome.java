package com.svedentsov.qa.agentops.application.service;

import java.math.BigDecimal;
import java.util.Map;

public record MetricCollectionOutcome(
        Map<String, BigDecimal> metricValues,
        Map<String, CollectedMetricValue> provenanceByMetric
) {
}
