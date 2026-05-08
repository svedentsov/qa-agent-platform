package com.svedentsov.qa.schedule.model;

import java.util.List;

public record JobExecutionResult(
        boolean success,
        String message,
        Object data,
        long durationMs,
        long attempts,
        boolean timedOut,
        String failureType,
        List<String> warnings
) {
    public JobExecutionResult {
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public JobExecutionResult(boolean success, String message, Object data, long durationMs) {
        this(success, message, data, durationMs, 1L, false, success ? null : "HANDLER_ERROR", List.of());
    }

    public JobExecutionResult(boolean success,
                              String message,
                              Object data,
                              long durationMs,
                              long attempts,
                              boolean timedOut,
                              String failureType) {
        this(success, message, data, durationMs, attempts, timedOut, failureType, List.of());
    }
}
