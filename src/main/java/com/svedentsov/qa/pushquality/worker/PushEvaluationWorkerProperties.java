package com.svedentsov.qa.pushquality.worker;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("app.pushquality.worker")
public record PushEvaluationWorkerProperties(
        boolean enabled,
        Duration leaseDuration,
        int maxAttempts,
        Duration retryBaseDelay,
        Duration retryMaxDelay,
        int concurrency
) {

    public PushEvaluationWorkerProperties {
        leaseDuration = leaseDuration == null ? Duration.ofMinutes(2) : leaseDuration;
        maxAttempts = maxAttempts == 0 ? 5 : maxAttempts;
        retryBaseDelay = retryBaseDelay == null ? Duration.ofSeconds(5) : retryBaseDelay;
        retryMaxDelay = retryMaxDelay == null ? Duration.ofMinutes(5) : retryMaxDelay;
        concurrency = concurrency == 0 ? 2 : concurrency;
        if (leaseDuration.compareTo(Duration.ofSeconds(5)) < 0
                || leaseDuration.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("worker leaseDuration must be between 5s and 5m");
        }
        if (maxAttempts < 1 || maxAttempts > 20) {
            throw new IllegalArgumentException("worker maxAttempts must be between 1 and 20");
        }
        if (concurrency < 1 || concurrency > 8) {
            throw new IllegalArgumentException(
                    "worker concurrency must be between 1 and 8"
            );
        }
        if (retryBaseDelay.isNegative()
                || retryBaseDelay.isZero()
                || retryMaxDelay.compareTo(retryBaseDelay) < 0
                || retryMaxDelay.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("invalid worker retry delays");
        }
    }
}
