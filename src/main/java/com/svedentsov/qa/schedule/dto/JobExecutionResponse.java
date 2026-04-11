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
        String resultData
) {}
