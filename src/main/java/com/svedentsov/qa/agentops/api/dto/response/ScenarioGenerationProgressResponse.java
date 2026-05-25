package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record ScenarioGenerationProgressResponse(
        UUID generationRunId,
        String status,
        int progressPercent,
        String currentStep,
        int createdScenarioCount,
        int estimatedTotalScenarioCount,
        BigDecimal estimatedCostUsd,
        String promptTemplateVersion,
        String generationConfigVersion,
        String message,
        OffsetDateTime updatedAt
) {
}
