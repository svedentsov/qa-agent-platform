package com.svedentsov.qa.agentops.api.dto.request;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record SignalQualityRuleUpsertRequest(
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
        List<String> metricCodes,
        Boolean enabled,
        String changedBy
) {
}
