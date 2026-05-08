package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.RetryState;

import java.time.Instant;

public record LastExecutionView(
        Long executionId,
        JobStatus status,
        Instant startedAt,
        Instant finishedAt,
        Long durationMs,
        Long retryAttempts,
        RetryState retryState,
        String triggerSource,
        String failureType,
        String errorMessage,
        String resultData,
        String environment,
        String codeVersion,
        String gitSha,
        Long artifactCount
) {}
