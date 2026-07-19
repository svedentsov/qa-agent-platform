package com.svedentsov.qa.orchestration.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.file.Path;

/** Immutable settings for durable runtime artifacts. Production binding is fail-closed. */
@ConfigurationProperties(prefix = "app.agent-workflow.artifact-store")
public record AgentArtifactStoreProperties(
        @DefaultValue("") String path,
        @DefaultValue("30") long retentionDays,
        @DefaultValue("0 23 4 * * *") String cleanupCron
) {
    public AgentArtifactStoreProperties {
        path = path == null ? "" : path.trim();
        cleanupCron = cleanupCron == null ? "" : cleanupCron.trim();
        if (path.isBlank()) {
            throw new IllegalArgumentException(
                    "artifact path is required and must point to durable shared storage");
        }
        Path configured = Path.of(path).toAbsolutePath().normalize();
        Path temporary = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
        if (configured.startsWith(temporary)) {
            throw new IllegalArgumentException(
                    "artifact path must not use the process temporary directory");
        }
        if (retentionDays < 1 || retentionDays > 3_650) {
            throw new IllegalArgumentException("artifact retentionDays must be between 1 and 3650");
        }
        if (cleanupCron.isBlank()) {
            throw new IllegalArgumentException("artifact cleanupCron is required");
        }
    }
}
