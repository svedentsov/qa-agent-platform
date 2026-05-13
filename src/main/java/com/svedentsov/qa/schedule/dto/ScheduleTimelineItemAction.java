package com.svedentsov.qa.schedule.dto;

public record ScheduleTimelineItemAction(
        String id,
        String label,
        boolean enabled,
        String reason
) {
}
