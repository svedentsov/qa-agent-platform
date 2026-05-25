package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record ScenarioBulkStatusUpdateResponse(
        int requested,
        int updated,
        List<GeneratedScenarioCardResponse> items
) {
}
