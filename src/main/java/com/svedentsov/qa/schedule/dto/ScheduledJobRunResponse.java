package com.svedentsov.qa.schedule.dto;

public record ScheduledJobRunResponse(
        ScheduledJobResponse job,
        JobExecutionResponse execution
) {}
