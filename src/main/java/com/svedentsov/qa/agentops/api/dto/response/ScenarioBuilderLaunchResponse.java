package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record ScenarioBuilderLaunchResponse(
        UUID draftId,
        UUID runId,
        String status,
        UUID scorecardId,
        String runDetailPath,
        String inspectorUrl,
        String dashboardUrl,
        List<ScenarioBuilderPipelineStepResponse> steps,
        List<ScenarioBuilderPipelineStepResponse> plannedSteps,
        ScenarioBuilderRunDiagnosticsResponse.QualityGateDto qualityGate,
        ScenarioBuilderRunDiagnosticsResponse diagnostics
) {
}
