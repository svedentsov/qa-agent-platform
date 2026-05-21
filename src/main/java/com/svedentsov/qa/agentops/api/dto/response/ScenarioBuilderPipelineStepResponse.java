package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScenarioBuilderPipelineStepResponse(
        UUID id,
        UUID runId,
        String stepKey,
        int order,
        String title,
        String description,
        String status,
        String colorToken,
        String badge,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        Long durationMs,
        Map<String, Object> metrics,
        List<String> expectedEventTypes,
        List<String> actualEventTypes,
        List<String> missingEventTypes,
        boolean required,
        String missingReason,
        String errorMessage
) {
}
