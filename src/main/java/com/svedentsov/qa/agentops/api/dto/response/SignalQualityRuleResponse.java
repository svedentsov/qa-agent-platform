package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record SignalQualityRuleResponse(
        UUID id,
        String code,
        String name,
        String description,
        String signalCode,
        String conditionType,
        Map<String, Object> conditionConfig,
        String severity,
        String action,
        String domain,
        UUID groupId,
        String groupCode,
        String groupName,
        List<String> metricCodes,
        boolean enabled,
        OffsetDateTime lastTriggeredAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String changedBy
) {
}
