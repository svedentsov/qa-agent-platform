package com.svedentsov.qa.orchestration.runtime.workspace;

import java.util.List;

/**
 * Хранит компактный набор данных Route Step Spec, передаваемый внутри контура рабочих областей agent runtime.
 */
record RouteStepSpec(
        String stepId,
        String parentStepId,
        String agentId,
        AgentTaskWorkspaceRouteRole role,
        String displayName,
        String reason,
        List<String> expectedArtifacts,
        List<String> requiredChecks
) {
    RouteStepSpec {
        expectedArtifacts = List.copyOf(expectedArtifacts == null ? List.of() : expectedArtifacts);
        requiredChecks = List.copyOf(requiredChecks == null ? List.of() : requiredChecks);
    }
}