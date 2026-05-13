package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.List;

public record ScheduleTimelineResponse(
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant windowStart,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant windowEnd,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant generatedAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant now,
        String timeZone,
        int bucketMinutes,
        List<ScheduleTimelineGroup> groups,
        List<ScheduleTimelineInterval> intervals,
        List<ScheduleTimelineConflict> conflicts,
        List<ScheduleTimelineResourceUtilization> resourceUtilization,
        ScheduleTimelineFilterOptions filters,
        ScheduleTimelineSummary summary
) {
    public ScheduleTimelineResponse {
        groups = groups == null ? List.of() : List.copyOf(groups);
        intervals = intervals == null ? List.of() : List.copyOf(intervals);
        conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        resourceUtilization = resourceUtilization == null ? List.of() : List.copyOf(resourceUtilization);
    }
}
