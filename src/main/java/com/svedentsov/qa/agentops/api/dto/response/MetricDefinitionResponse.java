package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record MetricDefinitionResponse(
        UUID id,
        String code,
        String name,
        String shortName,
        String description,
        String whatMeasures,
        UUID groupId,
        String groupCode,
        String groupName,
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
        boolean defaultHardGate,
        String status,
        String owner,
        List<String> tags,
        List<String> domains,
        List<String> profiles,
        List<Map<String, Object>> examples,
        BigDecimal sourceConfidence,
        OffsetDateTime lastMeasuredAt,
        String changedBy,
        boolean active,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
