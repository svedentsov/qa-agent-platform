package com.svedentsov.qa.schedule.dto;

import java.time.Instant;

public record ScheduledJobSummaryResponse(
        JobScheduleOverview job,
        RetryPolicyView retryPolicy,
        LastExecutionView lastExecution,
        NextExecutionView nextExecution,
        JobActionAvailability actions,
        Instant generatedAt
) {}
