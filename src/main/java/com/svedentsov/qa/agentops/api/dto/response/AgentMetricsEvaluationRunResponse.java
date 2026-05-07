package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record AgentMetricsEvaluationRunResponse(
        int requestedAgents,
        int createdRuns,
        int skippedAgents,
        int failedAgents,
        List<RunItemDto> items
) {

    @Builder
    public record RunItemDto(
            String agentName,
            String agentLevel,
            String status,
            String reason,
            String runId,
            String scorecardId
    ) {
    }
}

