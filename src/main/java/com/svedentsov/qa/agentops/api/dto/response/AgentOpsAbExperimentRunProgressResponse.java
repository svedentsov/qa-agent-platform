package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record AgentOpsAbExperimentRunProgressResponse(
        UUID experimentId,
        UUID runId,
        String status,
        BigDecimal progressPercent,
        OffsetDateTime startedAt,
        OffsetDateTime completedAt,
        String errorMessage,
        List<StepDto> steps
) {

    @Builder
    public record StepDto(
            String stepKey,
            int order,
            String title,
            String description,
            String status,
            BigDecimal progressPercent,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt
    ) {
    }
}
