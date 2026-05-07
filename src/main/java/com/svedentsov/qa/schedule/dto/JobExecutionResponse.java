package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;

import java.time.Instant;

public record JobExecutionResponse(
        Long id,
        Long scheduledJobId,
        JobStatus status,
        Instant startedAt,
        Instant finishedAt,
        Long durationMs,
        String errorMessage,
        String resultData,
        Instant scheduledAt,
        Long queueDelayMs,
        Long retryAttempts,
        Boolean timedOut,
        String failureType,
        String handlerClass,
        String triggerSource,
        Double cost
) {
    public JobExecutionResponse(Long id,
                                Long scheduledJobId,
                                JobStatus status,
                                Instant startedAt,
                                Instant finishedAt,
                                Long durationMs,
                                String errorMessage,
                                String resultData) {
        this(id, scheduledJobId, status, startedAt, finishedAt, durationMs, errorMessage, resultData,
                null, null, null, null, null, null, null, null);
    }
}
