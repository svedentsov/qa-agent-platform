package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;

import java.time.Instant;

public record ExecutionAttemptTimelineItem(
        Long attemptNumber,
        boolean primaryAttempt,
        JobStatus status,
        Instant startedAt,
        Instant finishedAt,
        Long durationMs,
        String errorMessage,
        String failureType,
        Boolean timedOut
) {}
