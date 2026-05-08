package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.RetryStrategy;

import java.util.List;

public record RetryPolicyView(
        Long maxRetries,
        Long maxAttempts,
        RetryStrategy strategy,
        Long initialDelayMs,
        Double multiplier,
        Long maxDelayMs,
        List<Long> delaySequenceMs,
        String humanDescription
) {}
