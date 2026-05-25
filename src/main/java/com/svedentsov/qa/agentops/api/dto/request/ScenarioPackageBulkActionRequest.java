package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioPackageBulkActionRequest(
        List<UUID> packageIds,
        String action,
        String lifecycleStatus,
        String approvalStatus,
        String owner,
        String reasonCode,
        String comment,
        String actor
) {
}
