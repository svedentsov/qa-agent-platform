package com.svedentsov.qa.orchestration.runtime.workspace;

import java.util.List;

/**
 * Хранит компактный набор данных Agent Task Workspace Route Descriptor, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentTaskWorkspaceRouteDescriptor(
        String title,
        String summary,
        double confidence,
        List<RouteStepSpec> steps,
        List<AgentTaskWorkspaceRouteAlternative> alternatives,
        RouteOutcomeDescriptor outcome
) {
    public AgentTaskWorkspaceRouteDescriptor {
        title = title == null ? "" : title;
        summary = summary == null ? "" : summary;
        steps = List.copyOf(steps == null ? List.of() : steps);
        alternatives = List.copyOf(alternatives == null ? List.of() : alternatives);
        outcome = outcome == null ? RouteOutcomeDescriptor.empty() : outcome;
    }
}