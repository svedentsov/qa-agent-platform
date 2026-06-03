package com.svedentsov.qa.agent.registry.model;

import java.util.Map;

public record AgentContract(
        String contractId,
        String schemaVersion,
        Map<String, Object> inputSchema,
        Map<String, Object> outputSchema
) {
    public static AgentContract defaultFor(String agentName) {
        return new AgentContract(
                agentName + "@context-v1",
                "https://json-schema.org/draft/2020-12/schema",
                Map.of(
                        "type", "object",
                        "additionalProperties", true,
                        "description", "AgentContext payload accepted by " + agentName
                ),
                Map.of(
                        "type", "object",
                        "required", java.util.List.of("agentName", "status", "summary", "details"),
                        "properties", Map.of(
                                "agentName", Map.of("type", "string"),
                                "status", Map.of("type", "string", "enum", java.util.List.of("SUCCESS", "FAILURE", "PENDING")),
                                "summary", Map.of("type", "string"),
                                "details", Map.of("type", "object", "additionalProperties", true)
                        )
                )
        );
    }
}
