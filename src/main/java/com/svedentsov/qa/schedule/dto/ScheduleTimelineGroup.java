package com.svedentsov.qa.schedule.dto;

import java.util.List;

public record ScheduleTimelineGroup(
        String id,
        String label,
        String targetType,
        int totalJobs,
        int totalItems,
        List<ScheduleTimelineItem> items
) {
    public ScheduleTimelineGroup {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
