package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobTriggerType;

public record CreateScheduledJobRequest(
        String name,
        String description,
        JobTriggerType triggerType,
        String cronExpression,
        Long intervalMs,
        String executeAt,
        String timeZone,
        String handlerClass,
        String parameters,
        Long maxRetries,
        Long timeoutMs,
        boolean enabled,
        String projectId,
        String pipelineName
) {
    public CreateScheduledJobRequest(String name,
                                     String description,
                                     JobTriggerType triggerType,
                                     String cronExpression,
                                     Long intervalMs,
                                     String executeAt,
                                     String timeZone,
                                     String handlerClass,
                                     String parameters,
                                     Long maxRetries,
                                     Long timeoutMs,
                                     boolean enabled) {
        this(name, description, triggerType, cronExpression, intervalMs, executeAt, timeZone, handlerClass,
                parameters, maxRetries, timeoutMs, enabled, null, null);
    }
}
