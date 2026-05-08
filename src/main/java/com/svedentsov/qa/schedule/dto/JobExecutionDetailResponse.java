package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.RetryState;

import java.time.Instant;
import java.util.List;

public record JobExecutionDetailResponse(
        Long executionId,
        Long scheduledJobId,
        String jobName,
        String handlerClass,
        JobStatus status,
        Instant scheduledAt,
        Instant startedAt,
        Instant finishedAt,
        Long durationMs,
        Long queueDelayMs,
        Long retryAttempts,
        RetryState retryState,
        Boolean timedOut,
        String triggerSource,
        String failureType,
        String errorMessage,
        String resultData,
        String stackTrace,
        String failureSignature,
        String failureClusterId,
        String ownerTeam,
        String externalService,
        String externalEndpoint,
        Instant nextRetryAt,
        Instant retryExhaustedAt,
        String environment,
        String codeVersion,
        String gitSha,
        List<ExecutionAttemptTimelineItem> attempts,
        List<JobExecutionArtifactResponse> artifacts
) {}
