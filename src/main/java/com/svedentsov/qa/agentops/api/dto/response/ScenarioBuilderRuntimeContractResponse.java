package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;

@Builder
public record ScenarioBuilderRuntimeContractResponse(
        String version,
        List<EventTypeDto> eventTypes,
        List<PipelineStepMappingDto> pipelineMapping
) {
    @Builder
    public record EventTypeDto(
            String code,
            String label,
            String description,
            boolean terminal,
            boolean failure
    ) {
    }

    @Builder
    public record PipelineStepMappingDto(
            String stepKey,
            int order,
            String title,
            List<String> expectedEventTypes,
            List<String> optionalEventTypes,
            boolean required,
            String missingStatus,
            String missingReason
    ) {
    }
}
