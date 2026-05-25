package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;

@Builder
public record ScenarioGenerationEstimateResponse(
        String currency,
        BigDecimal estimatedCostUsd,
        BigDecimal estimatedDurationMinutes,
        int estimatedScenarioCount,
        String riskLevel,
        List<String> warnings
) {
}
