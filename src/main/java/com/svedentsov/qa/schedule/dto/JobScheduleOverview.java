package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;

import java.time.Instant;
import java.util.UUID;

public record JobScheduleOverview(
        Long id,
        String name,
        String description,
        JobTriggerType triggerType,
        String cronExpression,
        String cronDescription,
        Long intervalMs,
        Instant executeAt,
        String timeZone,
        String handlerClass,
        String parameters,
        ScheduledExecutionMode executionMode,
        String deterministicHandlerClass,
        String deterministicParameters,
        String gateHandlerClass,
        String gateParameters,
        JobStatus status,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt,
        Instant lastExecutionAt,
        Instant nextExecutionAt,
        Long timeoutMs,
        UUID projectId,
        String pipelineName
) {}
