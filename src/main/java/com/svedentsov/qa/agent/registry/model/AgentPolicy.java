package com.svedentsov.qa.agent.registry.model;

import java.util.List;

public record AgentPolicy(
        boolean requiresApproval,
        String riskLevel,
        List<String> permissions,
        List<String> readScopes,
        List<String> writeScopes,
        List<String> externalIntegrations
) {
    public static AgentPolicy none() {
        return new AgentPolicy(false, "LOW", List.of(), List.of(), List.of(), List.of());
    }
}
