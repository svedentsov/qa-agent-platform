package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record WeightRebalanceRequest(
        String scope,
        UUID groupId,
        String strategy,
        String updatedBy
) {
}
