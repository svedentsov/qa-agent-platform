package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.List;
import java.util.Map;

/**
 * Хранит компактный набор данных Agent Task Workspace Route Step, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentTaskWorkspaceRouteStep(
        String stepId,
        String parentStepId,
        String agentId,
        AgentTaskWorkspaceRouteRole role,
        AgentTaskWorkspaceRouteStepStatus status,
        String displayName,
        String reason,
        String workingDirectory,
        String runtimeModeId,
        String runtimeModeFingerprint,
        Map<String, Object> capabilitySnapshot,
        Map<String, Object> workerScope,
        List<String> expectedArtifacts,
        List<String> requiredChecks,
        Map<String, Object> evidence
) {
    public AgentTaskWorkspaceRouteStep {
        capabilitySnapshot = AgentRuntimeImmutableMaps.copyNestedNullableValues(capabilitySnapshot);
        workerScope = AgentRuntimeImmutableMaps.copyNestedNullableValues(workerScope);
        expectedArtifacts = List.copyOf(expectedArtifacts == null ? List.of() : expectedArtifacts);
        requiredChecks = List.copyOf(requiredChecks == null ? List.of() : requiredChecks);
        evidence = AgentRuntimeImmutableMaps.copyNestedNullableValues(evidence);
    }

    public AgentTaskWorkspaceRouteStep withStatus(
            AgentTaskWorkspaceRouteStepStatus next,
            Map<String, Object> nextEvidence
    ) {
        return new AgentTaskWorkspaceRouteStep(
                stepId,
                parentStepId,
                agentId,
                role,
                next,
                displayName,
                reason,
                workingDirectory,
                runtimeModeId,
                runtimeModeFingerprint,
                capabilitySnapshot,
                workerScope,
                expectedArtifacts,
                requiredChecks,
                nextEvidence
        );
    }
}
