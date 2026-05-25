package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record ScenarioStatusUpdateRequest(
        String lifecycleStatus,
        String manualApprovalStatus,
        String comment,
        String reviewerId
) {
}
