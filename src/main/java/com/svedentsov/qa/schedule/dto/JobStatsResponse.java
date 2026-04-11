package com.svedentsov.qa.schedule.dto;

public record JobStatsResponse(
        long totalJobs,
        long enabledJobs,
        long runningJobs,
        long completedToday,
        long failedToday
) {}
