package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record ScenarioGenerationRunResponse(
        UUID generationRunId,
        String status,
        int progressPercent,
        int scenarioCountGenerated,
        BigDecimal estimatedCostUsd,
        int estimatedPromptTokens,
        int estimatedCompletionTokens,
        String promptTemplateVersion,
        String generationConfigVersion,
        boolean dryRun,
        String catalogUrl,
        String message,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt
) {
}
