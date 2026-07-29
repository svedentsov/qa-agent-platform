package com.svedentsov.qa.pushquality.worker;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("app.pushquality.agentops-publication-worker")
public record PushAgentOpsPublicationWorkerProperties(
        boolean enabled,
        Duration leaseDuration,
        int maxAttempts,
        Duration retryDelay
) {

    public PushAgentOpsPublicationWorkerProperties {
        leaseDuration = leaseDuration == null
                ? Duration.ofMinutes(2)
                : leaseDuration;
        maxAttempts = maxAttempts == 0 ? 5 : maxAttempts;
        retryDelay = retryDelay == null
                ? Duration.ofSeconds(10)
                : retryDelay;
        if (leaseDuration.compareTo(Duration.ofSeconds(5)) < 0
                || leaseDuration.compareTo(Duration.ofMinutes(5)) > 0
                || maxAttempts < 1
                || maxAttempts > 20
                || retryDelay.isNegative()
                || retryDelay.isZero()
                || retryDelay.compareTo(Duration.ofMinutes(30)) > 0) {
            throw new IllegalArgumentException(
                    "invalid Push AgentOps worker configuration"
            );
        }
    }
}
