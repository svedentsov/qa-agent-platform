package com.svedentsov.qa.schedule.model;

public record JobExecutionResult(
    boolean success,
    String message,
    Object data,
    long durationMs,
    long attempts,
    boolean timedOut,
    String failureType
) {
    public JobExecutionResult(boolean success, String message, Object data, long durationMs) {
        this(success, message, data, durationMs, 1L, false, success ? null : "HANDLER_ERROR");
    }
}
