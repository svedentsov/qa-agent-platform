package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.UUID;

@Builder
public record ScenarioSelectionRunResponse(
        UUID runId,
        String status,
        UUID scorecardId,
        String inspectorUrl,
        String dashboardUrl,
        int scenarioCount
) {
}
