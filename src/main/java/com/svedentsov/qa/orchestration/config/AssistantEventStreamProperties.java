package com.svedentsov.qa.orchestration.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Immutable bounded settings for the durable assistant SSE projection. */
@ConfigurationProperties(prefix = "app.assistant-event-stream")
public record AssistantEventStreamProperties(
        @DefaultValue("600") long staleAfterSeconds,
        @DefaultValue("60000") long reconcileDelayMs,
        @DefaultValue("30") int retentionDays,
        @DefaultValue("100") int retentionBatchSize
) {
    public AssistantEventStreamProperties {
        if (staleAfterSeconds < 60 || staleAfterSeconds > 86_400) {
            throw new IllegalArgumentException("assistant event stream staleAfterSeconds must be between 60 and 86400");
        }
        if (reconcileDelayMs < 1_000 || reconcileDelayMs > 3_600_000) {
            throw new IllegalArgumentException("assistant event stream reconcileDelayMs must be between 1000 and 3600000");
        }
        if (reconcileDelayMs >= staleAfterSeconds * 1_000) {
            throw new IllegalArgumentException("assistant event stream reconcile delay must be shorter than stale age");
        }
        if (retentionDays < 1 || retentionDays > 365) {
            throw new IllegalArgumentException("assistant event stream retentionDays must be between 1 and 365");
        }
        if (retentionBatchSize < 1 || retentionBatchSize > 1_000) {
            throw new IllegalArgumentException("assistant event stream retentionBatchSize must be between 1 and 1000");
        }
    }
}
