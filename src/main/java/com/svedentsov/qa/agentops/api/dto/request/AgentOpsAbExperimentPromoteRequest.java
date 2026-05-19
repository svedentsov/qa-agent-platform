package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record AgentOpsAbExperimentPromoteRequest(
        UUID variantId,
        String requestedBy,
        String comment
) {
}
