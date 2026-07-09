package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;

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
        ScheduledExecutionMode executionMode,
        String deterministicHandlerClass,
        String deterministicParameters,
        String gateHandlerClass,
        String gateParameters,
        Long maxRetries,
        Long timeoutMs,
        boolean enabled,
        String projectId,
        String pipelineName,
        ScheduleTargetType targetType,
        String targetName,
        ScheduleMappingLevel mappingLevel,
        String owner,
        String parameterSchemaId,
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
                parameters, null, null, null, null, null, maxRetries, timeoutMs, enabled, null, null, null, null, null, null, null,
                null, null, null, null, null);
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
                parameters, null, null, null, null, null, maxRetries, timeoutMs, enabled, projectId, pipelineName, null, null, null, null, null,
                null, null, null, null, null);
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
                                     String pipelineName,
                                     ScheduleTargetType targetType,
                                     String targetName,
                                     ScheduleMappingLevel mappingLevel,
                                     String owner,
                                     String parameterSchemaId) {
        this(name, description, triggerType, cronExpression, intervalMs, executeAt, timeZone, handlerClass,
                parameters, null, null, null, null, null, maxRetries, timeoutMs, enabled, projectId, pipelineName, targetType, targetName,
                mappingLevel, owner, parameterSchemaId, null, null, null, null, null);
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
                                     String pipelineName,
                                     RetryStrategy retryStrategy,
                                     Long retryInitialDelayMs,
                                     Double retryMultiplier,
                                     Long retryMaxDelayMs,
                                     String retryDelaySequence) {
        this(name, description, triggerType, cronExpression, intervalMs, executeAt, timeZone, handlerClass,
                parameters, null, null, null, null, null, maxRetries, timeoutMs, enabled, projectId, pipelineName, null, null, null, null, null,
                retryStrategy, retryInitialDelayMs, retryMultiplier, retryMaxDelayMs, retryDelaySequence);
    }
}
