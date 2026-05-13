package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.List;

public record ScheduleTimelineInterval(
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant intervalStart,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant intervalEnd,
        String localStart,
        String localEnd,
        int totalItems,
        int conflictCount,
        String severity,
        List<String> itemIds
) {
    public ScheduleTimelineInterval {
        itemIds = itemIds == null ? List.of() : List.copyOf(itemIds);
    }
}
