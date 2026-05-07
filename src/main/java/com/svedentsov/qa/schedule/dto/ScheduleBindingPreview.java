package com.svedentsov.qa.schedule.dto;

import java.util.UUID;

public record ScheduleBindingPreview(
        UUID projectId,
        String projectName,
        String pipelineName,
        String pipelineDescription
) {
    public static ScheduleBindingPreview empty() {
        return new ScheduleBindingPreview(null, null, null, null);
    }
}
