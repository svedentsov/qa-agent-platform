package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;

@Builder
public record ScenarioBuilderEstimateResponse(
        String currency,
        BigDecimal estimatedCostUsd,
        long inputTokens,
        long outputTokens,
        BigDecimal inputTokensCostUsd,
        BigDecimal outputTokensCostUsd,
        BigDecimal artifactStorageMb,
        BigDecimal artifactStorageCostUsd,
        BigDecimal otherOperationsCostUsd,
        int totalDurationMinutes,
        int dataPreparationMinutes,
        int agentExecutionMinutes,
        int validationMinutes,
        int otherOperationsMinutes,
        List<RiskDto> risks
) {

    @Builder
    public record RiskDto(
            String code,
            String title,
            String severity,
            String description
    ) {
    }
}
