package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;

public record ScheduleResourcePoolResponse(
        Long id,
        String code,
        String name,
        String type,
        int capacityUnits,
        Double warningThresholdPercent,
        Double criticalThresholdPercent,
        boolean enabled,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant createdAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant updatedAt
) {
}
