package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioPackageBulkActionResponse(
        int requested,
        int updated,
        List<UUID> packageIds,
        String action
) {
}
