package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduleValidationStatus;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;

import java.time.Instant;
import java.util.UUID;

public record ScheduledJobResponse(
        Long id,
        String name,
        String description,
        JobTriggerType triggerType,
        String cronExpression,
        Long intervalMs,
        Instant executeAt,
        String timeZone,
        Instant nextExecutionAt,
        String handlerClass,
        String parameters,
        ScheduledExecutionMode executionMode,
        String deterministicHandlerClass,
        String deterministicParameters,
        String gateHandlerClass,
        String gateParameters,
        JobStatus status,
        Instant createdAt,
        Instant updatedAt,
        Instant lastExecutionAt,
        Long retryCount,
        Long maxRetries,
        Long timeoutMs,
        boolean enabled,
        UUID projectId,
        String pipelineName,
        ScheduleTargetType targetType,
        String targetName,
        ScheduleMappingLevel mappingLevel,
        String owner,
        String parameterSchemaId,
        Instant lastValidationAt,
        ScheduleValidationStatus lastValidationStatus,
        String lastValidationMessage,
        RetryStrategy retryStrategy,
        Long retryInitialDelayMs,
        Double retryMultiplier,
        Long retryMaxDelayMs,
        String retryDelaySequence
) {
    public ScheduledJobResponse(Long id,
                                String name,
                                String description,
                                JobTriggerType triggerType,
                                String cronExpression,
                                Long intervalMs,
                                Instant executeAt,
                                String timeZone,
                                Instant nextExecutionAt,
                                String handlerClass,
                                String parameters,
                                JobStatus status,
                                Instant createdAt,
                                Instant updatedAt,
                                Instant lastExecutionAt,
                                Long retryCount,
                                Long maxRetries,
                                Long timeoutMs,
                                boolean enabled) {
        this(id, name, description, triggerType, cronExpression, intervalMs, executeAt, timeZone, nextExecutionAt,
                handlerClass, parameters, null, null, null, null, null, status, createdAt, updatedAt, lastExecutionAt, retryCount, maxRetries,
                timeoutMs, enabled, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null);
    }

    public ScheduledJobResponse(Long id,
                                String name,
                                String description,
                                JobTriggerType triggerType,
                                String cronExpression,
                                Long intervalMs,
                                Instant executeAt,
                                String timeZone,
                                Instant nextExecutionAt,
                                String handlerClass,
                                String parameters,
                                JobStatus status,
                                Instant createdAt,
                                Instant updatedAt,
                                Instant lastExecutionAt,
                                Long retryCount,
                                Long maxRetries,
                                Long timeoutMs,
                                boolean enabled,
                                UUID projectId,
                                String pipelineName) {
        this(id, name, description, triggerType, cronExpression, intervalMs, executeAt, timeZone, nextExecutionAt,
                handlerClass, parameters, null, null, null, null, null, status, createdAt, updatedAt, lastExecutionAt, retryCount, maxRetries,
                timeoutMs, enabled, projectId, pipelineName, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
    }
}
