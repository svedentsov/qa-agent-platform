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
        boolean enabled
) {}
