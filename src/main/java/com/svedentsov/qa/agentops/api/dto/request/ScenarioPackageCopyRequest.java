package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record ScenarioPackageCopyRequest(
        String code,
        String name,
        String owner,
        String actor
) {
}
