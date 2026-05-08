package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryStrategy;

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
                handlerClass, parameters, status, createdAt, updatedAt, lastExecutionAt, retryCount, maxRetries,
                timeoutMs, enabled, null, null, null, null, null, null, null);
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
                handlerClass, parameters, status, createdAt, updatedAt, lastExecutionAt, retryCount, maxRetries,
                timeoutMs, enabled, projectId, pipelineName, null, null, null, null, null);
    }
}
