package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;

public record ScheduleTimelineResourceUtilization(
        String id,
        String name,
        String type,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant bucketStart,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant bucketEnd,
        Double utilizationPercent,
        int activeItems,
        int capacity,
        boolean estimated,
        String severity
) {
}
