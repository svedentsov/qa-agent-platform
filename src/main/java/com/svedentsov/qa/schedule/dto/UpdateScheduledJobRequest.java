package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;

public record UpdateScheduledJobRequest(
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
        Boolean enabled,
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
}
