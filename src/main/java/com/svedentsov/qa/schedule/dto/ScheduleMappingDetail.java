package com.svedentsov.qa.schedule.dto;

import java.util.List;

public record ScheduleMappingDetail(
        ScheduleMappingRow mapping,
        ScheduledJobHandlerDescriptor handlerContract,
        String jsonSchema,
        String samplePayload,
        List<String> requiredInputs,
        List<String> missingInputs,
        List<RelatedScheduleMapping> relatedSchedules,
        List<ScheduleMappingExecution> recentExecutions
) {
    public ScheduleMappingDetail {
        requiredInputs = requiredInputs == null ? List.of() : List.copyOf(requiredInputs);
        missingInputs = missingInputs == null ? List.of() : List.copyOf(missingInputs);
        relatedSchedules = relatedSchedules == null ? List.of() : List.copyOf(relatedSchedules);
        recentExecutions = recentExecutions == null ? List.of() : List.copyOf(recentExecutions);
    }
}
