package com.svedentsov.qa.orchestration.runtime.workspace;

import java.util.List;

/**
 * Хранит компактный набор данных Agent Task Workspace Route Alternative, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentTaskWorkspaceRouteAlternative(
        String routeKey,
        String label,
        String reason,
        List<String> agentIds
) {
    public AgentTaskWorkspaceRouteAlternative {
        agentIds = List.copyOf(agentIds == null ? List.of() : agentIds);
    }
}
