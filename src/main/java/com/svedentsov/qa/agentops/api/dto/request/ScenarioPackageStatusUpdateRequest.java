package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record ScenarioPackageStatusUpdateRequest(
        String lifecycleStatus,
        String approvalStatus,
        String reasonCode,
        String comment,
        String actor
) {
}
