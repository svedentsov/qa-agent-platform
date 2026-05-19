package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Builder
public record AgentOpsAbExperimentRequest(
        UUID projectId,
        String code,
        String name,
        String description,
        String experimentType,
        String scenarioName,
        String environment,
        String packageCode,
        String agentName,
        String agentLevel,
        String language,
        String modelName,
        BigDecimal temperature,
        OffsetDateTime periodStart,
        OffsetDateTime periodEnd,
        String ownerName,
        String baselineLabel,
        String baselineVersionLabel,
        String baselinePromptContent,
        String variantLabel,
        String variantVersionLabel,
        String variantPromptContent,
        Map<String, Object> summary,
        String createdBy
) {
}
