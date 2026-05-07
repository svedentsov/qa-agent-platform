package com.svedentsov.qa.schedule.dto;

public record ScheduleWarning(
        String code,
        String severity,
        String title,
        String message,
        String reason,
        String evidence,
        String recommendation
) {
    public ScheduleWarning(String code, String severity, String message) {
        this(code, severity, code, message, null, null, null);
    }
}
