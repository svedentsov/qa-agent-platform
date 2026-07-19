package com.svedentsov.qa.orchestration.runtime.capability.spi;

import com.svedentsov.qa.orchestration.capability.spi.CapabilityPolicyDecision;

public record AgentRuntimeCapabilityPolicyDecision(
        boolean allowed,
        String code,
        String summary
) implements CapabilityPolicyDecision {
    public AgentRuntimeCapabilityPolicyDecision {
        code = normalized(code, allowed ? "ALLOWED" : "CAPABILITY_POLICY_DENIED");
        summary = normalized(summary, allowed ? "Capability policy allowed execution." : "Capability policy denied execution.");
    }

    public static AgentRuntimeCapabilityPolicyDecision allow() {
        return new AgentRuntimeCapabilityPolicyDecision(true, "ALLOWED", "Capability policy allowed execution.");
    }

    public static AgentRuntimeCapabilityPolicyDecision deny(String code, String summary) {
        return new AgentRuntimeCapabilityPolicyDecision(false, code, summary);
    }

    private static String normalized(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
