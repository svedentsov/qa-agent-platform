package com.svedentsov.qa.orchestration.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Immutable settings for the PostgreSQL-backed durable runtime artifact store. */
@ConfigurationProperties(prefix = "app.agent-workflow.artifact-store")
public record AgentArtifactStoreProperties(
        @DefaultValue("30") long retentionDays,
        @DefaultValue("0 23 4 * * *") String cleanupCron,
        @DefaultValue("30") long databaseTimeoutSeconds
) {
    public AgentArtifactStoreProperties {
        cleanupCron = cleanupCron == null ? "" : cleanupCron.trim();
        if (retentionDays < 1 || retentionDays > 3_650) {
            throw new IllegalArgumentException("artifact retentionDays must be between 1 and 3650");
        }
        if (cleanupCron.isBlank()) {
            throw new IllegalArgumentException("artifact cleanupCron is required");
        }
        if (databaseTimeoutSeconds < 1 || databaseTimeoutSeconds > 300) {
            throw new IllegalArgumentException(
                    "artifact databaseTimeoutSeconds must be between 1 and 300");
        }
    }
}
