package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;

public record ScheduleFailureActionResponse(
        String action,
        String status,
        String message,
        Long executionId,
        Long scheduledJobId,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant updatedAt
) {}
