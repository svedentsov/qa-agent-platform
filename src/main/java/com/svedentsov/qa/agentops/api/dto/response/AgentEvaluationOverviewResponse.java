package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record AgentEvaluationOverviewResponse(
        SummaryDto summary,
        List<AgentRowDto> agents,
        PageMetaDto pageMeta
) {

    @Builder
    public record SummaryDto(
            int totalAgents,
            int passCount,
            int warnCount,
            int failCount,
            int blockedCount
    ) {
    }

    @Builder
    public record AgentRowDto(
            UUID scorecardId,
            UUID runId,
            UUID projectId,
            String agentName,
            String agentLevel,
            BigDecimal score,
            String verdict,
            OffsetDateTime lastCalculatedAt
    ) {
    }

    @Builder
    public record PageMetaDto(
            int offset,
            int limit,
            int returned,
            boolean hasMore
    ) {
    }
}
