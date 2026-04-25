package com.svedentsov.qa.agentops.application.service;

import java.math.BigDecimal;
import java.util.Map;

public record CollectedMetricValue(
        String metricCode,
        BigDecimal value,
        String collectorType,
        BigDecimal sourceConfidence,
        String missingDataReason,
        Map<String, Object> provenance
) {

    public static CollectedMetricValue missing(String metricCode, String collectorType, String reason, Map<String, Object> provenance) {
        return new CollectedMetricValue(metricCode, null, collectorType, null, reason, provenance);
    }

    public boolean hasValue() {
        return value != null;
    }
}
