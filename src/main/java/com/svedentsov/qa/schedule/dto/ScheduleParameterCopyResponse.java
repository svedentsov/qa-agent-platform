package com.svedentsov.qa.schedule.dto;

import java.time.Instant;

public record ScheduleParameterCopyResponse(
        Long scheduledJobId,
        String parameters,
        Instant copiedAt
) {}
