package com.svedentsov.qa.schedule.dto;

import java.time.Instant;

public record ScheduledRunPreview(
        int ordinal,
        Instant scheduledAt,
        String localDateTime,
        String localDate,
        String localTime,
        String dayOfWeek,
        String timeZone
) {
    public ScheduledRunPreview(int ordinal, Instant scheduledAt, String localDateTime) {
        this(ordinal, scheduledAt, localDateTime, null, null, null, null);
    }
}
