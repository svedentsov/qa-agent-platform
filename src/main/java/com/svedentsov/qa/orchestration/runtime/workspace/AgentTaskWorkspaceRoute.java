package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Хранит компактный набор данных Agent Task Workspace Route, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentTaskWorkspaceRoute(
        UUID routeId,
        UUID workspaceId,
        UUID runId,
        AgentTaskWorkspaceRouteStatus status,
        String title,
        String summary,
        String recommendationReason,
        double confidence,
        String primaryAgentId,
        RouteOutcomeDescriptor outcome,
        List<AgentTaskWorkspaceRouteStep> steps,
        List<AgentTaskWorkspaceRouteAlternative> alternatives,
        Map<String, Object> completionGate,
        Map<String, Object> environment,
        Instant frozenAt,
        Instant startedAt,
        Instant finishedAt
) {
    public AgentTaskWorkspaceRoute {
        outcome = outcome == null ? RouteOutcomeDescriptor.empty() : outcome;
        steps = List.copyOf(steps == null ? List.of() : steps);
        alternatives = List.copyOf(alternatives == null ? List.of() : alternatives);
        completionGate = AgentRuntimeImmutableMaps.copyNestedNullableValues(completionGate);
        environment = AgentRuntimeImmutableMaps.copyNestedNullableValues(environment);
    }

    public AgentTaskWorkspaceRoute withRun(
            UUID nextRunId,
            AgentTaskWorkspaceRouteStatus nextStatus,
            List<AgentTaskWorkspaceRouteStep> nextSteps,
            Instant nextStartedAt,
            Instant nextFinishedAt
    ) {
        return new AgentTaskWorkspaceRoute(
                routeId,
                workspaceId,
                nextRunId,
                nextStatus,
                title,
                summary,
                recommendationReason,
                confidence,
                primaryAgentId,
                outcome,
                nextSteps,
                alternatives,
                completionGate,
                environment,
                frozenAt,
                nextStartedAt,
                nextFinishedAt
        );
    }
}
