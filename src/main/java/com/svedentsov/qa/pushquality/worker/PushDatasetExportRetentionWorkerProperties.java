package com.svedentsov.qa.pushquality.worker;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Fixed bounds for retention of dataset export artifacts.
 */
@ConfigurationProperties("app.pushquality.dataset-export-retention-worker")
public record PushDatasetExportRetentionWorkerProperties(
    boolean enabled,
    Duration cleanupDelay,
    Duration initialDelay,
    int batchSize,
    Duration leaseDuration,
    int maxAttempts,
    Duration retryBaseDelay,
    Duration retryMaxDelay
) {

    public PushDatasetExportRetentionWorkerProperties {
        cleanupDelay = cleanupDelay == null
            ? Duration.ofMinutes(15)
            : cleanupDelay;
        initialDelay = initialDelay == null
            ? Duration.ofMinutes(1)
            : initialDelay;
        batchSize = batchSize == 0 ? 500 : batchSize;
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

        if (cleanupDelay.isZero()
            || cleanupDelay.isNegative()
            || cleanupDelay.compareTo(Duration.ofMinutes(15)) > 0
            || initialDelay.isNegative()
            || initialDelay.compareTo(Duration.ofMinutes(15)) > 0
            || batchSize < 1
            || batchSize > 500
            || !Duration.ofMinutes(2).equals(leaseDuration)
            || maxAttempts != 10
            || retryBaseDelay.compareTo(Duration.ofMinutes(1)) < 0
            || retryMaxDelay.compareTo(retryBaseDelay) < 0
            || retryMaxDelay.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException(
                "invalid dataset export retention worker configuration"
            );
        }
    }
}
