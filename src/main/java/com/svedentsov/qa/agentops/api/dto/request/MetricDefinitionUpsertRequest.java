package com.svedentsov.qa.agentops.api.dto.request;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record MetricDefinitionUpsertRequest(
        String code,
        String name,
        String shortName,
        String description,
        String whatMeasures,
        UUID groupId,
        String groupCode,
        String unit,
        String valueType,
        String direction,
        String defaultAggregation,
        String sourceType,
        String signalSource,
        String formula,
        Map<String, Object> formulaConfig,
        String normalization,
        BigDecimal passThreshold,
        BigDecimal warnThreshold,
        BigDecimal failThreshold,
        Boolean defaultHardGate,
        String status,
        String owner,
        List<String> tags,
        List<String> domains,
        List<String> profiles,
        List<Map<String, Object>> examples,
        BigDecimal sourceConfidence,
        String changedBy,
        Boolean active
) {
}
