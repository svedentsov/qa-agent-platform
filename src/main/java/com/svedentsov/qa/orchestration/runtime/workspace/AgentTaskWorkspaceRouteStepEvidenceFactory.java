package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Task Workspace Route Step Evidence Factory, используемый в контуре рабочих областей agent runtime.
 */
@Component
public class AgentTaskWorkspaceRouteStepEvidenceFactory {

    public Map<String, Object> started(
            AgentTaskWorkspaceRouteStep step,
            AgentTaskWorkspace workspace,
            UUID runId,
            Instant recordedAt
    ) {
        return evidence(step, workspace, runId, "Шаг запущен", recordedAt);
    }

    public Map<String, Object> completed(
            AgentTaskWorkspaceRouteStep step,
            AgentTaskWorkspace workspace,
            UUID runId,
            Instant recordedAt
    ) {
        return evidence(step, workspace, runId, "Шаг завершен и записал ожидаемые артефакты", recordedAt);
    }

    private Map<String, Object> evidence(
            AgentTaskWorkspaceRouteStep step,
            AgentTaskWorkspace workspace,
            UUID runId,
            String summary,
            Instant recordedAt
    ) {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("summary", summary);
        evidence.put("runId", runId == null ? "" : runId.toString());
        evidence.put("workspaceId", workspace == null || workspace.getId() == null ? "" : workspace.getId().toString());
        evidence.put("routeStepId", step.stepId());
        evidence.put("assignedAgentId", AgentRuntimeRedactor.redactText(step.agentId()));
        evidence.put("expectedArtifacts", step.expectedArtifacts());
        evidence.put("recordedAt", (recordedAt == null ? Instant.now() : recordedAt).toString());
        return evidence;
    }
}
