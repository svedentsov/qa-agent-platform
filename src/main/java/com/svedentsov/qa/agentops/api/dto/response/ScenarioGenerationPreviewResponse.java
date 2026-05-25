package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record ScenarioGenerationPreviewResponse(
        ScenarioGenerationEstimateResponse estimate,
        String readinessStatus,
        boolean readyToGenerate,
        List<String> warnings,
        List<String> blockers,
        List<String> contextNotes,
        String promptTemplateVersion,
        String generationConfigVersion,
        String promptPreview
) {
}
