package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RouteDefinitionSnapshot;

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
    Instant finishedAt,
    RouteDefinitionSnapshot definition
) {
    public AgentTaskWorkspaceRoute {
        outcome = outcome == null ? RouteOutcomeDescriptor.empty() : outcome;
        steps = List.copyOf(steps == null ? List.of() : steps);
        alternatives = List.copyOf(alternatives == null ? List.of() : alternatives);
        completionGate = AgentRuntimeImmutableMaps.copyNestedNullableValues(completionGate);
        environment = AgentRuntimeImmutableMaps.copyNestedNullableValues(environment);
        definition = definition == null ? RouteDefinitionSnapshot.legacyUnverified("unknown") : definition;
    }

    /**
     * Переходный конструктор для старых вызовов. Такой снимок нельзя исполнять.
     */
    public AgentTaskWorkspaceRoute(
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
        this(
            routeId, workspaceId, runId, status, title, summary, recommendationReason, confidence,
            primaryAgentId, outcome, steps, alternatives, completionGate, environment,
            frozenAt, startedAt, finishedAt, RouteDefinitionSnapshot.legacyUnverified("legacy-constructor")
        );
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
            nextFinishedAt,
            definition
        );
    }
}
