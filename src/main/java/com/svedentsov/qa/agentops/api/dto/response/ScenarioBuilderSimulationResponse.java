package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record ScenarioBuilderSimulationResponse(
        ScenarioBuilderDraftResponse.ValidationDto validation,
        ScenarioBuilderPreviewResponse preview,
        ScenarioBuilderEstimateResponse estimate,
        List<ScenarioBuilderPipelineStepResponse> plannedSteps,
        List<String> blockingReasons,
        List<String> warnings,
        boolean launchReady
) {
}
