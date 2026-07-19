package com.svedentsov.qa.orchestration.runtime.delegation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.InitializingBean;

import java.time.Duration;

@Component
@ConfigurationProperties(prefix = "app.agent-runtime.delegation")
public class DurableDelegationProperties implements InitializingBean {

    private boolean enabled;
    private String workerId = "delegation-disabled";
    private Duration leaseDuration = Duration.ofSeconds(30);
    private Duration heartbeatInterval = Duration.ofSeconds(8);
    private Duration pollInterval = Duration.ofSeconds(1);
    private Duration reentryPollInterval = Duration.ofSeconds(1);
    private Duration reentryRetryDelay = Duration.ofSeconds(5);
    private int maxAttempts = 8;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getWorkerId() {
        return workerId;
    }

    public void setWorkerId(String workerId) {
        if (workerId != null && !workerId.isBlank()) {
            String normalized = workerId.trim();
            if (normalized.length() > 120) {
                throw new IllegalArgumentException("workerId must not exceed 120 characters");
            }
            this.workerId = normalized;
        }
    }

    public Duration getLeaseDuration() {
        return leaseDuration;
    }

    public void setLeaseDuration(Duration leaseDuration) {
        this.leaseDuration = positive(leaseDuration, "leaseDuration");
    }

    public Duration getHeartbeatInterval() {
        return heartbeatInterval;
    }

    public void setHeartbeatInterval(Duration heartbeatInterval) {
        this.heartbeatInterval = positive(heartbeatInterval, "heartbeatInterval");
    }

    public Duration getPollInterval() {
        return pollInterval;
    }

    public void setPollInterval(Duration pollInterval) {
        this.pollInterval = positive(pollInterval, "pollInterval");
    }

    public Duration getReentryPollInterval() {
        return reentryPollInterval;
    }

    public void setReentryPollInterval(Duration reentryPollInterval) {
        this.reentryPollInterval = positive(reentryPollInterval, "reentryPollInterval");
    }

    public Duration getReentryRetryDelay() {
        return reentryRetryDelay;
    }

    public void setReentryRetryDelay(Duration reentryRetryDelay) {
        this.reentryRetryDelay = positive(reentryRetryDelay, "reentryRetryDelay");
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        if (maxAttempts < 1 || maxAttempts > 100) {
            throw new IllegalArgumentException("maxAttempts must be between 1 and 100");
        }
        this.maxAttempts = maxAttempts;
    }

    private static Duration positive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    @Override
    public void afterPropertiesSet() {
        bounded(leaseDuration, Duration.ofSeconds(1), Duration.ofMinutes(10), "leaseDuration");
        bounded(heartbeatInterval, Duration.ofMillis(100), Duration.ofMinutes(5), "heartbeatInterval");
        bounded(pollInterval, Duration.ofMillis(100), Duration.ofMinutes(1), "pollInterval");
        bounded(reentryPollInterval, Duration.ofMillis(100), Duration.ofMinutes(1), "reentryPollInterval");
        bounded(reentryRetryDelay, Duration.ofMillis(100), Duration.ofHours(1), "reentryRetryDelay");
        if (!heartbeatInterval.minus(leaseDuration).isNegative()) {
            throw new IllegalArgumentException("heartbeatInterval must be shorter than leaseDuration");
        }
        if (workerId == null || workerId.isBlank() || workerId.length() > 120) {
            throw new IllegalArgumentException("workerId must be non-blank and at most 120 characters");
        }
        if (enabled && "delegation-disabled".equals(workerId)) {
            throw new IllegalArgumentException(
                    "workerId must be explicitly configured when durable delegation is enabled");
        }
    }

    private static void bounded(Duration value, Duration min, Duration max, String name) {
        if (value.compareTo(min) < 0 || value.compareTo(max) > 0) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
    }
}
