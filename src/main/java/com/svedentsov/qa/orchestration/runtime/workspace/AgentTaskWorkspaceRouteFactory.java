package com.svedentsov.qa.orchestration.runtime.workspace;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Agent Task Workspace Route Factory, используемый в контуре рабочих областей agent runtime.
 */
@Component
public class AgentTaskWorkspaceRouteFactory {

    private final AgentRuntimeIntentClassifier intentClassifier;
    private final AgentTaskWorkspaceRouteCatalog routeCatalog;

    @Autowired
    public AgentTaskWorkspaceRouteFactory(
            AgentRuntimeIntentClassifier intentClassifier,
            AgentTaskWorkspaceRouteCatalog routeCatalog
    ) {
        this.intentClassifier = intentClassifier == null ? new AgentRuntimeIntentClassifier() : intentClassifier;
        this.routeCatalog = routeCatalog == null ? new AgentTaskWorkspaceRouteCatalog() : routeCatalog;
    }

    public AgentTaskWorkspaceRouteFactory() {
        this(new AgentRuntimeIntentClassifier(), new AgentTaskWorkspaceRouteCatalog());
    }

    public AgentTaskWorkspaceRoute recommend(
            AgentTaskWorkspace workspace,
            AgentTaskRuntimeProfileSnapshot profile,
            Map<String, Object> worktreeLifecycle,
            Instant now
    ) {
        UUID routeId = workspace == null || workspace.getAgentRouteId() == null ? UUID.randomUUID() : workspace.getAgentRouteId();
        Instant frozenAt = now == null ? Instant.now() : now;
        AgentRuntimeIntentClassification intent = intentClassifier.classify(workspace == null ? null : workspace.getTaskTitle());
        AgentTaskWorkspaceRouteDescriptor descriptor = routeCatalog.describe(intent, profile);
        List<RouteStepSpec> specs = descriptor.steps();
        String primaryAgent = specs.isEmpty() ? "autonomous-developer" : specs.get(0).agentId();
        Map<String, Object> environment = environment(workspace, profile, worktreeLifecycle);
        environment.put("intent", intentMap(intent));
        List<AgentTaskWorkspaceRouteStep> steps = new ArrayList<>();
        for (RouteStepSpec spec : specs) {
            steps.add(step(workspace, profile, routeId, spec, AgentTaskWorkspaceRouteStepStatus.PENDING));
        }
        return new AgentTaskWorkspaceRoute(
                routeId,
                workspace == null ? null : workspace.getId(),
                null,
                AgentTaskWorkspaceRouteStatus.RECOMMENDED,
                descriptor.title(),
                descriptor.summary(),
                intent.reasonRu(),
                descriptor.confidence(),
                primaryAgent,
                descriptor.outcome(),
                steps,
                descriptor.alternatives(),
                completionGate(intent),
                environment,
                frozenAt,
                null,
                null
        );
    }

    private AgentTaskWorkspaceRouteStep step(
            AgentTaskWorkspace workspace,
            AgentTaskRuntimeProfileSnapshot profile,
            UUID routeId,
            RouteStepSpec spec,
            AgentTaskWorkspaceRouteStepStatus status
    ) {
        String runtimeModeId = profile == null ? "" : profile.runtimeModeId();
        String fingerprint = profile == null ? "" : profile.fingerprint();
        Map<String, Object> capabilitySnapshot = new LinkedHashMap<>();
        capabilitySnapshot.put("runtimeModeId", runtimeModeId);
        capabilitySnapshot.put("runtimeModeFingerprint", fingerprint);
        capabilitySnapshot.put("allowedByProfile", profile == null || profile.allowedAgentIds().contains(spec.agentId()));
        capabilitySnapshot.put("allowedAgentIds", profile == null ? List.of() : profile.allowedAgentIds());
        capabilitySnapshot.put("allowedCapabilityTypes", profile == null ? List.of() : profile.allowedCapabilityTypes());
        capabilitySnapshot.put("approval", profile == null ? Map.of() : profile.approval());
        capabilitySnapshot.put("testing", profile == null ? Map.of() : profile.testing());

        Map<String, Object> workerScope = new LinkedHashMap<>();
        workerScope.put("workspaceId", workspace == null || workspace.getId() == null ? "" : workspace.getId().toString());
        workerScope.put("routeId", routeId == null ? "" : routeId.toString());
        workerScope.put("routeStepId", spec.stepId());
        workerScope.put("assignedAgentId", spec.agentId());
        workerScope.put("worktreePath", workspace == null ? "" : workspace.getWorktreePath());
        workerScope.put("ownershipGate", "WORKSPACE_RUN_STEP_AGENT");
        workerScope.put("language", "ru");

        return new AgentTaskWorkspaceRouteStep(
                spec.stepId(),
                spec.parentStepId(),
                spec.agentId(),
                spec.role(),
                status,
                spec.displayName(),
                spec.reason(),
                workspace == null ? "" : workspace.getWorktreePath(),
                runtimeModeId,
                fingerprint,
                capabilitySnapshot,
                workerScope,
                spec.expectedArtifacts(),
                spec.requiredChecks(),
                Map.of()
        );
    }

    private Map<String, Object> environment(
            AgentTaskWorkspace workspace,
            AgentTaskRuntimeProfileSnapshot profile,
            Map<String, Object> worktreeLifecycle
    ) {
        Map<String, Object> environment = new LinkedHashMap<>();
        environment.put("repoRoot", workspace == null ? "" : workspace.getRepoRoot());
        environment.put("worktreePath", workspace == null ? "" : workspace.getWorktreePath());
        environment.put("baseRef", workspace == null ? "" : workspace.getBaseRef());
        environment.put("branchName", workspace == null ? "" : workspace.getBranchName());
        environment.put("runtimeModeId", profile == null ? "" : profile.runtimeModeId());
        environment.put("runtimeModeFingerprint", profile == null ? "" : profile.fingerprint());
        environment.put("language", "ru");
        environment.put("worktreeLifecycle", worktreeLifecycle == null ? Map.of() : worktreeLifecycle);
        return environment;
    }

    private Map<String, Object> completionGate(AgentRuntimeIntentClassification intent) {
        Map<String, Object> gate = new LinkedHashMap<>();
        gate.put("requiresRouteCompletion", true);
        gate.put("requiresRouteArtifacts", true);
        gate.put("requiresChecks", true);
        gate.put("requiresCodexBrowserUiProof", true);
        gate.put("requiresRetestAfterDefect", true);
        gate.put("intent", intent.routeKey());
        gate.put("taskDomain", intent.taskDomain().name());
        gate.put("riskLevel", intent.riskLevel());
        gate.put("reasonRu", intent.reasonRu());
        return gate;
    }

    private Map<String, Object> intentMap(AgentRuntimeIntentClassification intent) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("intentType", intent.intentType().name());
        value.put("taskDomain", intent.taskDomain().name());
        value.put("riskLevel", intent.riskLevel());
        value.put("routeKey", intent.routeKey());
        value.put("reasonRu", intent.reasonRu());
        return value;
    }
}
