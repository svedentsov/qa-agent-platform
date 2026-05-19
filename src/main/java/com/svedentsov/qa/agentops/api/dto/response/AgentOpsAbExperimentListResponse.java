package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record AgentOpsAbExperimentListResponse(
        List<ItemDto> items,
        int total
) {

    @Builder
    public record ItemDto(
            UUID id,
            UUID projectId,
            String code,
            String name,
            String description,
            String experimentType,
            String scenarioName,
            String status,
            String environment,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String ownerName,
            BigDecimal confidence,
            UUID currentRunId,
            UUID winningVariantId,
            OffsetDateTime updatedAt
    ) {
    }
}
