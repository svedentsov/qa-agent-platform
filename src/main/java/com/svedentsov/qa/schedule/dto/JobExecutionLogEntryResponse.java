package com.svedentsov.qa.schedule.dto;

import java.time.Instant;

public record JobExecutionLogEntryResponse(
        Long id,
        Long jobExecutionId,
        Instant timestamp,
        String level,
        String message,
        String source,
        Long sequenceNumber
) {}
