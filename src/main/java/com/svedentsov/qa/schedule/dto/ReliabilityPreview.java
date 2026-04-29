package com.svedentsov.qa.schedule.dto;

public record ReliabilityPreview(
        Long maxRetries,
        Long timeoutMs,
        boolean enabled
) {}
