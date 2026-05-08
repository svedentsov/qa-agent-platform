package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.RetryState;

import java.time.Instant;

public record JobExecutionHistoryRow(
        Long executionId,
        Long scheduledJobId,
        JobStatus status,
        Instant startedAt,
        Instant finishedAt,
        Long durationMs,
        Long retryAttempts,
        RetryState retryState,
        String triggerSource,
        String resultData,
        String errorMessage,
        String failureType,
        Boolean timedOut,
        Long artifactCount
) {}
