package com.svedentsov.qa.schedule.dto;

public record ExecutionEstimate(
        Long estimatedDurationMs,
        Long maxDurationMs
) {}
