package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryStrategy;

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
        String pipelineName,
        RetryStrategy retryStrategy,
        Long retryInitialDelayMs,
        Double retryMultiplier,
        Long retryMaxDelayMs,
        String retryDelaySequence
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
                parameters, maxRetries, timeoutMs, enabled, null, null, null, null, null, null, null);
    }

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
                                     boolean enabled,
                                     String projectId,
                                     String pipelineName) {
        this(name, description, triggerType, cronExpression, intervalMs, executeAt, timeZone, handlerClass,
                parameters, maxRetries, timeoutMs, enabled, projectId, pipelineName, null, null, null, null, null);
    }
}
