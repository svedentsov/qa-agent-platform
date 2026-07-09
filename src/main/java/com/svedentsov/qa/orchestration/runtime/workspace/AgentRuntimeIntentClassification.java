package com.svedentsov.qa.orchestration.runtime.workspace;

/**
 * Хранит компактный набор данных Agent Runtime Intent Classification, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentRuntimeIntentClassification(
        AgentRuntimeIntentType intentType,
        AgentRuntimeTaskDomain taskDomain,
        String riskLevel,
        String routeKey,
        String reasonRu
) {
    public boolean requiresRoute() {
        return intentType == AgentRuntimeIntentType.ROUTE_REQUIRED;
    }
}
