package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record AgentOpsAlertDryRunRequest(
        UUID projectId,
        UUID modelVersionId,
        UUID scorecardId,
        UUID runId,
        String agentName
) {
}
