package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionWorkerSettings;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.agent-workflow.source-ingestion-worker")
public class SourceIngestionWorkerProperties implements SourceIngestionWorkerSettings {

    private boolean enabled = false;
    private String workerId;
    private long pollDelayMs = 1_000L;
    private Duration leaseTtl = Duration.ofMinutes(5);
    private Duration heartbeatInterval = Duration.ofSeconds(30);
    private Duration baseRetryDelay = Duration.ofSeconds(2);
    private Duration maxRetryDelay = Duration.ofMinutes(5);

    @Override
    public void validate() {
        if (pollDelayMs < 100L) {
            throw new IllegalArgumentException("source ingestion pollDelayMs must be at least 100");
        }
        requirePositive(leaseTtl, "leaseTtl");
        requirePositive(heartbeatInterval, "heartbeatInterval");
        requirePositive(baseRetryDelay, "baseRetryDelay");
        requirePositive(maxRetryDelay, "maxRetryDelay");
        if (!heartbeatInterval.minus(leaseTtl).isNegative()) {
            throw new IllegalArgumentException("heartbeatInterval must be shorter than leaseTtl");
        }
        if (maxRetryDelay.compareTo(baseRetryDelay) < 0) {
            throw new IllegalArgumentException("maxRetryDelay must not be shorter than baseRetryDelay");
        }
        if (workerId != null && workerId.trim().length() > 255) {
            throw new IllegalArgumentException("workerId must be at most 255 characters");
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
