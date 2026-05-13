package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.List;

public record ScheduleTimelineConflict(
        String id,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant conflictAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant startAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant endAt,
        String reason,
        String severity,
        String handlerClass,
        String targetKey,
        List<Long> scheduledJobIds,
        List<String> scheduleNames,
        Double estimatedLoad,
        String recommendation
) {
    public ScheduleTimelineConflict {
        scheduledJobIds = scheduledJobIds == null ? List.of() : List.copyOf(scheduledJobIds);
        scheduleNames = scheduleNames == null ? List.of() : List.copyOf(scheduleNames);
    }
}
