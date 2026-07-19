package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.time.Duration;
import java.util.Objects;

/** Centralizes bounded lifetimes and redacted payload sizes for process-boundary packets. */
final class ContextPacketLimitPolicy {

    private final AgentWorkflowProperties properties;

    ContextPacketLimitPolicy(AgentWorkflowProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    Duration delegationTtl() {
        return Duration.ofSeconds(ttlSeconds());
    }

    Duration approvalTtl() {
        return Duration.ofSeconds(ttlSeconds());
    }

    Duration recoveryTtl() {
        int configured = properties.getSignedContextPacketRecoveryTtlSeconds();
        return Duration.ofSeconds(Math.max(ttlSeconds(), Math.min(604_800, Math.max(60, configured))));
    }

    int maxEvidence() {
        return Math.max(0, Math.min(64, properties.getSignedContextPacketMaxEvidence()));
    }

    String boundedExcerpt(String value) {
        String safe = AgentRuntimeRedactor.redactText(value);
        if (safe == null || safe.isBlank()) {
            safe = "[authorized evidence redacted]";
        }
        int limit = Math.max(64, properties.getSignedContextPacketMaxExcerptChars());
        return safe.length() <= limit ? safe : safe.substring(0, limit);
    }

    String boundedDeliverable(String value) {
        String safe = AgentRuntimeRedactor.redactText(value);
        if (safe == null || safe.isBlank()) {
            safe = "delegated runtime task";
        }
        int limit = Math.max(256, properties.getSignedContextPacketMaxExcerptChars() * 2);
        return safe.length() <= limit ? safe : safe.substring(0, limit);
    }

    private int ttlSeconds() {
        return Math.max(60, Math.min(86_400, properties.getSignedContextPacketTtlSeconds()));
    }
}
