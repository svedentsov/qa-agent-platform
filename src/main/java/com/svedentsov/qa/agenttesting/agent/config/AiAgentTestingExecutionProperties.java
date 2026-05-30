package com.svedentsov.qa.agenttesting.agent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "app.ai-agent-testing.execution")
public record AiAgentTestingExecutionProperties(
        Integer maxParallelSkills,
        Duration skillTimeout,
        Integer maxRetryAttempts,
        Duration retryBackoff,
        Boolean sequentialContextEnrichment,
        Integer sequentialHistoryLimit,
        Integer adaptiveCandidateLimit
) {

    public AiAgentTestingExecutionProperties {
        maxParallelSkills = maxParallelSkills == null ? 4 : Math.max(1, maxParallelSkills);
        skillTimeout = skillTimeout == null ? Duration.ofSeconds(12) : skillTimeout;
        maxRetryAttempts = maxRetryAttempts == null ? 2 : Math.max(1, maxRetryAttempts);
        retryBackoff = retryBackoff == null ? Duration.ofMillis(200) : retryBackoff;
        sequentialContextEnrichment = sequentialContextEnrichment == null || sequentialContextEnrichment;
        sequentialHistoryLimit = sequentialHistoryLimit == null ? 12 : Math.max(1, sequentialHistoryLimit);
        adaptiveCandidateLimit = adaptiveCandidateLimit == null ? 20 : Math.max(1, adaptiveCandidateLimit);
    }

    public int maxParallelSkillsOrDefault() {
        return maxParallelSkills;
    }

    public int maxRetryAttemptsOrDefault() {
        return maxRetryAttempts;
    }

    public int sequentialHistoryLimitOrDefault() {
        return sequentialHistoryLimit;
    }

    public int adaptiveCandidateLimitOrDefault() {
        return adaptiveCandidateLimit;
    }
}
