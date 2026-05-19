package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record AgentOpsAbExperimentRunRequest(
        String requestedBy,
        Boolean forceRecalculate
) {
}
