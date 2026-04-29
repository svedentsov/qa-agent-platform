package com.svedentsov.qa.agentops.api.dto.request;

public record SignalQualityRuleEnabledRequest(
        Boolean enabled,
        String changedBy
) {
}
