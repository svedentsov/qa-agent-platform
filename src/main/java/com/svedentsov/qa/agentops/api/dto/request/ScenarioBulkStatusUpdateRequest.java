package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioBulkStatusUpdateRequest(
        List<UUID> scenarioIds,
        String lifecycleStatus,
        String manualApprovalStatus
) {
}
