package com.svedentsov.qa.schedule.dto;

import java.time.Instant;

public record NextExecutionView(
        Instant scheduledAt,
        String localDateTime,
        String timeZone,
        Long dueInMs
) {}
