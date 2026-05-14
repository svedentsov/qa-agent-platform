package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobTriggerType;

public record RescheduleJobRequest(
        JobTriggerType triggerType,
        String cronExpression,
        Long intervalMs,
        String executeAt,
        String timeZone,
        Boolean enabled
) {
}
