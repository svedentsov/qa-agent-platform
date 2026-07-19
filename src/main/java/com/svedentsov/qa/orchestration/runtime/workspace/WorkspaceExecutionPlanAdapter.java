package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoard;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.execution.WorkspaceExecutionSnapshotHasher;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RouteDefinitionIntegrity;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Authority;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.ContextReference;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Converts the frozen user-visible route into the exact durable execution contract. */
@Component
public final class WorkspaceExecutionPlanAdapter {

    public WorkspaceExecutionContracts.StartCommand command(
            AgentTaskWorkspace workspace,
            AgentTaskBoard board,
            AgentTaskWorkspaceRoute route,
            String actor
    ) {
        return command(workspace, board, route, actor, null);
    }

    public WorkspaceExecutionContracts.StartCommand command(
            AgentTaskWorkspace workspace,
            AgentTaskBoard board,
            AgentTaskWorkspaceRoute route,
            String actor,
            Authority journeyAuthority
    ) {
        requireBound(workspace, board, route);
        String idempotencyKey = "workspace-route:" + route.routeId();
        UUID runId = stableId(workspace.getId(), idempotencyKey, "run");
        Map<String, UUID> stepIds = new LinkedHashMap<>();
        for (AgentTaskWorkspaceRouteStep step : route.steps()) {
            if (step == null || step.stepId() == null || step.stepId().isBlank()
                    || stepIds.put(step.stepId(), stableId(runId, step.stepId(), "step")) != null) {
                throw new IllegalArgumentException("Workspace route step identities must be present and unique");
            }
        }
        List<WorkspaceExecutionContracts.StepPlan> plans = new ArrayList<>();
        for (AgentTaskWorkspaceRouteStep step : route.steps()) {
            plans.add(stepPlan(
                    workspace, board, route, runId, step, stepIds, journeyAuthority));
        }
        var definition = route.definition();
        var routeBinding = new WorkspaceExecutionContracts.RouteBinding(
                route.routeId(),
                definition.journey(),
                definition.schemaVersion(),
                definition.definitionId(),
                definition.definitionVersion(),
                definition.definitionHash(),
                WorkspaceExecutionSnapshotHasher.sha256(workspace.getAgentRouteJson())
        );
        var profileBinding = new WorkspaceExecutionContracts.FrozenProfileBinding(
                workspace.getRuntimeModeId(),
                workspace.getRuntimeModeFingerprint(),
                WorkspaceExecutionSnapshotHasher.sha256(workspace.getRuntimeProfileJson())
        );
        return new WorkspaceExecutionContracts.StartCommand(
                runId,
                workspace.getId(),
                idempotencyKey,
                new WorkspaceExecutionContracts.Scope(
                        board.getTenantId(), board.getProjectId(), board.getSessionId()),
                requiredText(actor, "actor"),
                null,
                new WorkspaceExecutionContracts.RunPlan(routeBinding, profileBinding, plans)
        );
    }

    private WorkspaceExecutionContracts.StepPlan stepPlan(
            AgentTaskWorkspace workspace,
            AgentTaskBoard board,
            AgentTaskWorkspaceRoute route,
            UUID runId,
            AgentTaskWorkspaceRouteStep step,
            Map<String, UUID> stepIds,
            Authority journeyAuthority
    ) {
        RequiredCapabilitySnapshot capability = capability(step);
        UUID stepId = stepIds.get(step.stepId());
        List<UUID> dependencies = step.parentStepId() == null || step.parentStepId().isBlank()
                ? List.of()
                : List.of(requiredStepId(stepIds, step.parentStepId()));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("query", structuredQuery(step));
        input.put("task", requiredText(step.displayName(), "step displayName"));
        input.put("workspaceTenantId", requiredText(board.getTenantId(), "board tenantId"));
        input.put("workspaceProjectId", board.getProjectId().toString());
        input.put("sessionId", board.getSessionId().toString());
        input.put("taskWorkspaceId", workspace.getId().toString());
        input.put("taskWorkspacePath", requiredText(workspace.getWorktreePath(), "worktreePath"));
        input.put("taskWorkspaceRuntimeModeId", workspace.getRuntimeModeId());
        input.put("taskWorkspaceRuntimeModeFingerprint", workspace.getRuntimeModeFingerprint());
        input.put("routeId", route.routeId().toString());
        input.put("routeStepId", step.stepId());
        input.put("assignedAgentId", step.agentId());
        input.put("agentMentions", List.of(Map.of(
                "id", step.agentId(),
                "name", step.agentId(),
                "description", "Проверенный исполнитель шага рабочего маршрута",
                "skills", List.of(),
                "skillIds", List.of(),
                "custom", false
        )));
        input.put("workspaceCapabilityId", capability.id());
        input.put("workspaceCapabilityVersion", capability.version());
        input.put("workspaceCapabilityType", capability.type().name());
        input.put("runId", runId.toString());
        input.put("expectedArtifacts", step.expectedArtifacts());
        input.put("requiredChecks", step.requiredChecks());
        if (journeyAuthority != null) {
            input.put("workspaceJourneyAuthority", authorityMap(journeyAuthority));
        }
        return new WorkspaceExecutionContracts.StepPlan(
                stepId,
                stableId(runId, step.stepId(), "task"),
                step.stepId(),
                dependencies,
                capability.id(),
                capability.version(),
                capability.type(),
                step.agentId(),
                "TASK_WORKER",
                input,
                "workspace-step-" + stepId
        );
    }

    private Map<String, Object> authorityMap(Authority authority) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "workspace-journey-authority-v1");
        result.put("scopeHash", authority.scopeHash());
        result.put("planHash", authority.planHash());
        result.put("bindingHash", authority.bindingHash());
        result.put("contextReferences", authority.contextReferences().stream()
                .map(this::contextReferenceMap)
                .toList());
        return Map.copyOf(result);
    }

    private Map<String, Object> contextReferenceMap(ContextReference reference) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("kind", reference.kind());
        result.put("artifactRef", reference.artifactRef());
        result.put("artifactId", reference.artifactId().toString());
        result.put("artifactType", reference.artifactType());
        result.put("schemaVersion", reference.schemaVersion());
        result.put("contentHash", reference.contentHash());
        result.put("evidenceId", reference.evidenceId().toString());
        result.put("evidenceSource", reference.evidenceSource());
        result.put("verifiedAt", reference.verifiedAt().toString());
        return Map.copyOf(result);
    }

    private String structuredQuery(AgentTaskWorkspaceRouteStep step) {
        String reason = requiredText(step.reason(), "step reason");
        if (step.expectedArtifacts().isEmpty()) {
            throw new IllegalArgumentException("Workspace route step must require at least one typed artifact");
        }
        String artifacts = String.join(", ", step.expectedArtifacts());
        String checks = String.join(", ", step.requiredChecks());
        return reason + "\n\n"
                + "Верни только JSON-объект без Markdown. Обязательная форма: "
                + "{\"summary\":\"...\",\"artifacts\":{\"<тип>\":<данные>},\"checks\":{\"<проверка>\":<результат>}}. "
                + "Обязательные типы результатов: [" + artifacts + "]. "
                + "Обязательные проверки: [" + checks + "]. "
                + "Не сообщай об успехе, если обязательный результат или проверка не были реально получены.";
    }

    private RequiredCapabilitySnapshot capability(AgentTaskWorkspaceRouteStep step) {
        Object raw = step.capabilitySnapshot().get("requiredCapabilities");
        if (!(raw instanceof List<?> capabilities) || capabilities.size() != 1
                || !(capabilities.getFirst() instanceof Map<?, ?> capability)) {
            throw new IllegalArgumentException("Workspace route step must bind exactly one typed capability");
        }
        String id = requiredText(value(capability.get("id")), "capability id");
        String version = requiredText(value(capability.get("version")), "capability version");
        AgentCapabilityType type;
        try {
            type = AgentCapabilityType.valueOf(requiredText(
                    value(capability.get("type")), "capability type"));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Workspace route capability type is unsupported", error);
        }
        if (!Boolean.TRUE.equals(step.capabilitySnapshot().get("allowedByProfile"))) {
            throw new IllegalArgumentException("Workspace route capability is blocked by the frozen profile");
        }
        return new RequiredCapabilitySnapshot(id, version, type);
    }

    private void requireBound(
            AgentTaskWorkspace workspace,
            AgentTaskBoard board,
            AgentTaskWorkspaceRoute route
    ) {
        if (workspace == null || workspace.getId() == null || board == null || board.getId() == null
                || route == null || route.routeId() == null || route.definition() == null) {
            throw new IllegalArgumentException("Workspace, board and frozen route are required");
        }
        if (!board.getId().equals(workspace.getTaskBoardId())) {
            throw new IllegalArgumentException("Workspace task board does not match the loaded board");
        }
        if (!workspace.getId().equals(route.workspaceId())
                || !route.routeId().equals(workspace.getAgentRouteId())) {
            throw new IllegalArgumentException("Workspace route identity does not match its owner");
        }
        if (route.status() != AgentTaskWorkspaceRouteStatus.RECOMMENDED
                && route.status() != AgentTaskWorkspaceRouteStatus.FROZEN) {
            throw new IllegalArgumentException("Workspace route is not ready for execution");
        }
        if (route.definition().integrity() != RouteDefinitionIntegrity.VERIFIED
                || route.definition().journey() == null
                || route.steps().isEmpty()) {
            throw new IllegalArgumentException("Only a non-empty verified typed route can be executed");
        }
        if (!"FROZEN".equals(workspace.getRuntimeProfileStatus())) {
            throw new IllegalArgumentException("Workspace runtime profile is not frozen");
        }
        requiredText(board.getTenantId(), "board tenantId");
        if (board.getProjectId() == null || board.getSessionId() == null) {
            throw new IllegalArgumentException("Task board project and session scope are required");
        }
    }

    private UUID requiredStepId(Map<String, UUID> stepIds, String key) {
        UUID value = stepIds.get(key);
        if (value == null) {
            throw new IllegalArgumentException("Workspace route parent step is missing: " + key);
        }
        return value;
    }

    private UUID stableId(UUID namespace, String value, String kind) {
        return UUID.nameUUIDFromBytes((namespace + "\u0000" + kind + "\u0000" + value)
                .getBytes(StandardCharsets.UTF_8));
    }

    private String requiredText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private String value(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private record RequiredCapabilitySnapshot(
            String id,
            String version,
            AgentCapabilityType type
    ) {
    }
}
