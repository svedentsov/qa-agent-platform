package com.svedentsov.qa.schedule.dto;

public record ScheduleWarning(
        String code,
        String severity,
        String message
) {}
