package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;

/**
 * Хранит компактный набор данных Agent Runtime Intent Classification, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentRuntimeIntentClassification(
    AgentRuntimeIntentType intentType,
    AgentRuntimeTaskDomain taskDomain,
    String riskLevel,
    String routeKey,
    String reasonRu,
    WorkspaceJourney journey
) {
    public AgentRuntimeIntentClassification(
        AgentRuntimeIntentType intentType,
        AgentRuntimeTaskDomain taskDomain,
        String riskLevel,
        String routeKey,
        String reasonRu
    ) {
        this(
            intentType,
            taskDomain,
            riskLevel,
            routeKey,
            reasonRu,
            WorkspaceJourney.fromRouteKey(routeKey).orElse(null)
        );
    }

    public boolean requiresRoute() {
        return intentType == AgentRuntimeIntentType.ROUTE_REQUIRED;
    }
}
