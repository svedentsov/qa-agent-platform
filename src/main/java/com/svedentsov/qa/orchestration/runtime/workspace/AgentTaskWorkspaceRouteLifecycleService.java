package com.svedentsov.qa.orchestration.runtime.workspace;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Task Workspace Route Lifecycle Service, используемый в контуре рабочих областей agent runtime.
 */
@Component
public class AgentTaskWorkspaceRouteLifecycleService {

    private final AgentTaskWorkspaceRouteStepEvidenceFactory stepEvidenceFactory;

    @Autowired
    public AgentTaskWorkspaceRouteLifecycleService(AgentTaskWorkspaceRouteStepEvidenceFactory stepEvidenceFactory) {
        this.stepEvidenceFactory = stepEvidenceFactory == null
                ? new AgentTaskWorkspaceRouteStepEvidenceFactory()
                : stepEvidenceFactory;
    }

    public AgentTaskWorkspaceRoute start(
            AgentTaskWorkspaceRoute route,
            AgentTaskWorkspace workspace,
            UUID runId,
            Instant startedAt
    ) {
        Instant now = startedAt == null ? Instant.now() : startedAt;
        List<AgentTaskWorkspaceRouteStep> steps = route.steps().stream()
                .map(step -> step.withStatus(
                        AgentTaskWorkspaceRouteStepStatus.RUNNING,
                        stepEvidenceFactory.started(step, workspace, runId, now)
                ))
                .toList();
        return route.withRun(runId, AgentTaskWorkspaceRouteStatus.RUNNING, steps, now, null);
    }

    public AgentTaskWorkspaceRoute complete(
            AgentTaskWorkspaceRoute route,
            AgentTaskWorkspace workspace,
            UUID runId,
            Instant finishedAt
    ) {
        Instant now = finishedAt == null ? Instant.now() : finishedAt;
        List<AgentTaskWorkspaceRouteStep> steps = route.steps().stream()
                .map(step -> step.withStatus(
                        AgentTaskWorkspaceRouteStepStatus.COMPLETED,
                        stepEvidenceFactory.completed(step, workspace, runId, now)
                ))
                .toList();
        return route.withRun(runId, AgentTaskWorkspaceRouteStatus.COMPLETED, steps, route.startedAt(), now);
    }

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
