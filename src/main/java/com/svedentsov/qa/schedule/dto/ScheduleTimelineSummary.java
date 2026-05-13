package com.svedentsov.qa.schedule.dto;

public record ScheduleTimelineSummary(
        int totalJobs,
        int enabledJobs,
        int totalItems,
        int conflictCount,
        int warningCount,
        int criticalCount
) {
}
