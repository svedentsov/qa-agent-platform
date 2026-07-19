package com.svedentsov.qa.orchestration.runtime.workspace;

import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Описывает вложенный компонент Agent Task Workspace Route Lifecycle Service, используемый в контуре рабочих областей agent runtime.
 */
@Component
public class AgentTaskWorkspaceRouteLifecycleService {

    public boolean completed(AgentTaskWorkspaceRoute route) {
        return route != null
            && route.status() == AgentTaskWorkspaceRouteStatus.COMPLETED
            && route.steps().stream().allMatch(step -> step.status() == AgentTaskWorkspaceRouteStepStatus.COMPLETED);
    }

    public Optional<AgentTaskWorkspaceRouteStep> findStep(AgentTaskWorkspaceRoute route, String stepId) {
        if (route == null || !hasText(stepId)) {
            return Optional.empty();
        }
        return route.steps().stream()
            .filter(step -> stepId.trim().equals(step.stepId()))
            .findFirst();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
