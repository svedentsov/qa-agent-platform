package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.RetryState;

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
        Double cost,
        String stackTrace,
        String failureSignature,
        String failureClusterId,
        String ownerTeam,
        String externalService,
        String externalEndpoint,
        Instant nextRetryAt,
        RetryState retryState,
        Instant retryExhaustedAt,
        String environment,
        String codeVersion,
        String gitSha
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
                null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null);
    }

    public JobExecutionResponse(Long id,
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
                                Double cost,
                                String stackTrace,
                                String failureSignature,
                                String failureClusterId,
                                String ownerTeam,
                                String externalService,
                                String externalEndpoint,
                                Instant nextRetryAt,
                                RetryState retryState,
                                Instant retryExhaustedAt) {
        this(id, scheduledJobId, status, startedAt, finishedAt, durationMs, errorMessage, resultData,
                scheduledAt, queueDelayMs, retryAttempts, timedOut, failureType, handlerClass, triggerSource, cost,
                stackTrace, failureSignature, failureClusterId, ownerTeam, externalService, externalEndpoint,
                nextRetryAt, retryState, retryExhaustedAt, null, null, null);
    }
}
