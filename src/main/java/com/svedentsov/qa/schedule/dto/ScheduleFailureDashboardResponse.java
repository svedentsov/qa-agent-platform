package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.RetryState;

import java.time.Instant;
import java.util.List;

public record ScheduleFailureDashboardResponse(
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant windowStart,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant windowEnd,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant generatedAt,
        List<FailureKpi> kpis,
        List<FailedScheduledJobRow> rows,
        ScheduledJobFailureDetail selectedFailure,
        PageMeta page
) {
    public record FailureKpi(
            String id,
            String title,
            Double value,
            String unit,
            Double delta,
            String direction,
            String severity,
            String dataQuality,
            String hint
    ) {}

    public record FailedScheduledJobRow(
            Long executionId,
            Long scheduledJobId,
            String jobName,
            String handlerClass,
            JobStatus status,
            String failureType,
            String lastError,
            Long retryAttempts,
            Long maxRetries,
            boolean retryExhausted,
            RetryState retryState,
            Long timeoutMs,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant nextRetryAt,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant nextExecutionAt,
            String ownerTeam,
            String failureClusterId,
            String severity,
            List<FailureAction> availableActions
    ) {}

    public record ScheduledJobFailureDetail(
            Long executionId,
            Long scheduledJobId,
            String jobName,
            String handlerClass,
            JobStatus status,
            String failureType,
            String lastError,
            String errorMessage,
            String stackTrace,
            String resultData,
            String failureClusterId,
            String failureSignature,
            String externalService,
            String externalEndpoint,
            String ownerTeam,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant firstSeenAt,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant lastSeenAt,
            long frequency,
            long similarFailuresCount,
            Long retryAttempts,
            Long maxRetries,
            boolean retryExhausted,
            RetryState retryState,
            Long timeoutMs,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant nextRetryAt,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant retryExhaustedAt,
            List<RetryHistoryItem> retryHistory,
            List<RelatedExecution> relatedExecutions,
            List<FailureAction> availableActions
    ) {}

    public record RetryHistoryItem(
            Long attemptNumber,
            JobStatus status,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant startedAt,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant finishedAt,
            Long durationMs,
            String errorMessage,
            String failureType,
            Boolean timedOut
    ) {}

    public record RelatedExecution(
            Long executionId,
            Long scheduledJobId,
            String jobName,
            JobStatus status,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            Instant startedAt,
            String failureType,
            String errorMessage
    ) {}

    public record FailureAction(
            String id,
            String label,
            boolean enabled,
            String reason
    ) {}

    public record PageMeta(
            long totalRows,
            int limit,
            int offset
    ) {}
}
