package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;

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
        String pipelineName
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
                timeoutMs, enabled, null, null);
    }
}
