package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;

import java.time.Instant;

public record ScheduleMappingExecution(
        Long executionId,
        JobStatus status,
        Instant startedAt,
        Instant finishedAt,
        Long durationMs,
        String triggerSource,
        String errorMessage
) {
}
