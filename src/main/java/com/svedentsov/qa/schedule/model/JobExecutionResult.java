package com.svedentsov.qa.schedule.model;

public record JobExecutionResult(
    boolean success,
    String message,
    Object data,
    long durationMs
) {}
