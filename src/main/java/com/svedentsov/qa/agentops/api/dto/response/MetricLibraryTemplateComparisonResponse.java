package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record MetricLibraryTemplateComparisonResponse(
        MetricLibraryTemplateResponse leftTemplate,
        MetricLibraryTemplateResponse rightTemplate,
        List<GroupWeightDiffDto> groupWeightDiffs,
        List<String> supportedAgentTypeDiffs,
        List<String> configDiffKeys
) {

    @Builder
    public record GroupWeightDiffDto(
            String groupCode,
            double leftWeight,
            double rightWeight,
            double delta
    ) {
    }
}
