package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioSelectionRunRequest(
        UUID projectId,
        String agentId,
        List<UUID> scenarioIds,
        UUID modelVersionId,
        String environment,
        String language,
        String modelName,
        BigDecimal temperature,
        String createdBy
) {
}
