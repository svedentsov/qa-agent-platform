package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record ScenarioPackagePublishRequest(
        String targetEnvironment,
        String strategy,
        String comment,
        String actor,
        String expectedVersion,
        String idempotencyKey
) {
}
