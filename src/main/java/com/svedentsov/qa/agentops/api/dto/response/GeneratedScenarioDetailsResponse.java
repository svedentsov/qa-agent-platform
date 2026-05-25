package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record GeneratedScenarioDetailsResponse(
        GeneratedScenarioCardResponse scenario,
        List<GeneratedScenarioCardResponse.SimilarityDto> similarities,
        List<String> recommendations
) {
}
