package com.svedentsov.qa.pushquality.worker;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Bounded execution policy for the dedicated dataset export queue.
 */
@ConfigurationProperties("app.pushquality.dataset-export-worker")
public record PushDatasetExportWorkerProperties(
    boolean enabled,
    Duration pollDelay,
    Duration initialDelay,
    int batchSize,
    Duration leaseDuration,
    int maxAttempts,
    Duration retryBaseDelay,
    Duration retryMaxDelay
) {

    public PushDatasetExportWorkerProperties {
        pollDelay = pollDelay == null ? Duration.ofSeconds(1) : pollDelay;
        initialDelay = initialDelay == null
            ? Duration.ofSeconds(5)
            : initialDelay;
        batchSize = batchSize == 0 ? 25 : batchSize;
        leaseDuration = leaseDuration == null
            ? Duration.ofMinutes(2)
            : leaseDuration;
        maxAttempts = maxAttempts == 0 ? 3 : maxAttempts;
        retryBaseDelay = retryBaseDelay == null
            ? Duration.ofSeconds(5)
            : retryBaseDelay;
        retryMaxDelay = retryMaxDelay == null
            ? Duration.ofMinutes(5)
            : retryMaxDelay;

        if (pollDelay.isZero()
            || pollDelay.isNegative()
            || pollDelay.compareTo(Duration.ofMinutes(15)) > 0
            || initialDelay.isNegative()
            || initialDelay.compareTo(Duration.ofMinutes(15)) > 0
            || batchSize < 1
            || batchSize > 500
            || !Duration.ofMinutes(2).equals(leaseDuration)
            || maxAttempts < 1
            || maxAttempts > 10
            || retryBaseDelay.isZero()
            || retryBaseDelay.isNegative()
            || retryMaxDelay.compareTo(retryBaseDelay) < 0
            || retryMaxDelay.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException(
                "invalid dataset export worker configuration"
            );
        }
    }
}
