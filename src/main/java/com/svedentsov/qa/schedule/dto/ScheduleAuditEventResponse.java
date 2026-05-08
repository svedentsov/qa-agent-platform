package com.svedentsov.qa.schedule.dto;

import java.time.Instant;

public record ScheduleAuditEventResponse(
        Long id,
        Long scheduledJobId,
        Long jobExecutionId,
        String action,
        String actor,
        String source,
        String message,
        String metadata,
        Instant createdAt
) {}
