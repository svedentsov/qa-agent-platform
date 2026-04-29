package com.svedentsov.qa.schedule.dto;

import java.time.Instant;

public record ScheduledRunPreview(
        int ordinal,
        Instant scheduledAt,
        String localDateTime
) {}
