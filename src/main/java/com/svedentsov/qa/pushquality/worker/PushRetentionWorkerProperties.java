package com.svedentsov.qa.pushquality.worker;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Bounded execution policy for the durable Push Quality retention queue.
 */
@ConfigurationProperties("app.pushquality.retention-worker")
public record PushRetentionWorkerProperties(
        boolean enabled,
        Duration cleanupDelay,
        Duration initialDelay,
        int batchSize,
        int artifactPageSize,
        Duration leaseDuration,
        int maxAttempts,
        Duration retryBaseDelay,
        Duration retryMaxDelay,
        Duration orphanGrace
) {

    public PushRetentionWorkerProperties {
        cleanupDelay = cleanupDelay == null
                ? Duration.ofMinutes(15)
                : cleanupDelay;
        initialDelay = initialDelay == null
                ? Duration.ofMinutes(1)
                : initialDelay;
        batchSize = batchSize == 0 ? 500 : batchSize;
        artifactPageSize = artifactPageSize == 0
                ? 500
                : artifactPageSize;
        leaseDuration = leaseDuration == null
                ? Duration.ofMinutes(2)
                : leaseDuration;
        maxAttempts = maxAttempts == 0 ? 10 : maxAttempts;
        retryBaseDelay = retryBaseDelay == null
                ? Duration.ofMinutes(1)
                : retryBaseDelay;
        retryMaxDelay = retryMaxDelay == null
                ? Duration.ofHours(1)
                : retryMaxDelay;
        orphanGrace = orphanGrace == null
                ? Duration.ofHours(24)
                : orphanGrace;

        if (cleanupDelay.isZero()
                || cleanupDelay.isNegative()
                || cleanupDelay.compareTo(Duration.ofMinutes(15)) > 0) {
            throw new IllegalArgumentException(
                    "retention cleanupDelay must be within (0, 15m]"
            );
        }
        if (initialDelay.isNegative()
                || initialDelay.compareTo(Duration.ofMinutes(15)) > 0) {
            throw new IllegalArgumentException(
                    "retention initialDelay must be within [0, 15m]"
            );
        }
        if (batchSize < 1 || batchSize > 500) {
            throw new IllegalArgumentException(
                    "retention batchSize must be within [1, 500]"
            );
        }
        if (artifactPageSize < 1 || artifactPageSize > 500) {
            throw new IllegalArgumentException(
                    "retention artifactPageSize must be within [1, 500]"
            );
        }
        if (leaseDuration.compareTo(Duration.ofSeconds(5)) < 0
                || leaseDuration.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException(
                    "retention leaseDuration must be between 5s and 5m"
            );
        }
        if (maxAttempts < 1 || maxAttempts > 50) {
            throw new IllegalArgumentException(
                    "retention maxAttempts must be within [1, 50]"
            );
        }
        if (retryBaseDelay.isZero()
                || retryBaseDelay.isNegative()
                || retryMaxDelay.compareTo(retryBaseDelay) < 0
                || retryMaxDelay.compareTo(Duration.ofHours(24)) > 0) {
            throw new IllegalArgumentException(
                    "invalid retention retry delays"
            );
        }
        if (orphanGrace.compareTo(Duration.ofMinutes(15)) < 0
                || orphanGrace.compareTo(Duration.ofDays(7)) > 0) {
            throw new IllegalArgumentException(
                    "retention orphanGrace must be between 15m and 7d"
            );
        }
    }
}
