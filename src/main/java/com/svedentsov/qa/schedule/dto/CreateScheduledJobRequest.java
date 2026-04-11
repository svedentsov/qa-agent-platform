package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobTriggerType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreateScheduledJobRequest(
        @NotBlank String name,
        String description,
        @NotNull JobTriggerType triggerType,
        String cronExpression,
        Long intervalMs,
        String executeAt,
        @NotBlank String handlerClass,
        String parameters,
        Long maxRetries,
        Long timeoutMs,
        boolean enabled
) {}
