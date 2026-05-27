package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record ScenarioPackageReviewerDecisionRequest(
        String status,
        String comment,
        String actor,
        String expectedVersion
) {
}
