package com.svedentsov.qa.agent.registry.model;

import java.time.OffsetDateTime;
import java.util.List;

public record AgentRegistryExport(
        String schemaVersion,
        OffsetDateTime generatedAt,
        int totalAgents,
        List<AgentDefinition> agents
) {
}
