package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioGenerationRequest(
        UUID projectId,
        String agentId,
        String goal,
        String domainCode,
        String domainName,
        List<UUID> knowledgeSourceIds,
        List<String> checkTypes,
        String generationLevel,
        Integer scenarioCount,
        BigDecimal creativity,
        String language,
        UUID presetId,
        String feedback,
        Boolean reviewMode,
        Boolean qualityGateEnabled,
        Boolean dryRun,
        BigDecimal maxCostUsd,
        Boolean includePromptPreview,
        String createdBy
) {
}
