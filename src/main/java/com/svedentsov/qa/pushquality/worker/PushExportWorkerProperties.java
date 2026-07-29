package com.svedentsov.qa.pushquality.worker;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("app.pushquality.export-worker")
public record PushExportWorkerProperties(
        boolean enabled,
        Duration leaseDuration,
        int maxAttempts,
        Duration retryBaseDelay,
        Duration retryMaxDelay
) {

    public PushExportWorkerProperties {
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
        if (leaseDuration.compareTo(Duration.ofSeconds(5)) < 0
                || leaseDuration.compareTo(Duration.ofMinutes(5)) > 0
                || maxAttempts < 1
                || maxAttempts > 20
                || retryBaseDelay.isNegative()
                || retryBaseDelay.isZero()
                || retryMaxDelay.compareTo(retryBaseDelay) < 0) {
            throw new IllegalArgumentException(
                    "invalid Push Quality export worker configuration"
            );
        }
    }
}
