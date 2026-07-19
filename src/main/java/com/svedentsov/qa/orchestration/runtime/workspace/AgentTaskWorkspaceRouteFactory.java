package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.route.CompletionGate;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RouteDefinition;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RouteDefinitionHasher;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RouteDefinitionSnapshot;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RouteStepDefinition;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCatalog;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteDefinitionValidator;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Замораживает проверяемое определение маршрута в снимок рабочей области.
 *
 * <p>Фабрика не запускает агентов. Даже проверенное определение остаётся планом до появления
 * отдельного исполнителя с квитанциями каждого шага.</p>
 */
@Component
public class AgentTaskWorkspaceRouteFactory {

    private final AgentRuntimeIntentClassifier intentClassifier;
    private final AgentTaskWorkspaceRouteCatalog legacyRouteCatalog;
    private final WorkspaceRouteCatalog routeCatalog;
    private final WorkspaceRouteDefinitionValidator routeValidator;
    private final RouteDefinitionHasher definitionHasher;

    @Autowired
    public AgentTaskWorkspaceRouteFactory(
        AgentRuntimeIntentClassifier intentClassifier,
        AgentTaskWorkspaceRouteCatalog legacyRouteCatalog,
        WorkspaceRouteCatalog routeCatalog,
        WorkspaceRouteDefinitionValidator routeValidator,
        RouteDefinitionHasher definitionHasher
    ) {
        this.intentClassifier = intentClassifier == null ? new AgentRuntimeIntentClassifier() : intentClassifier;
        this.legacyRouteCatalog = legacyRouteCatalog == null ? new AgentTaskWorkspaceRouteCatalog() : legacyRouteCatalog;
        this.routeCatalog = routeCatalog == null ? new WorkspaceRouteCatalog() : routeCatalog;
        this.routeValidator = routeValidator == null ? new WorkspaceRouteDefinitionValidator() : routeValidator;
        this.definitionHasher = definitionHasher == null ? new RouteDefinitionHasher() : definitionHasher;
    }

    /** Переходный конструктор для существующих модульных проверок. */
    public AgentTaskWorkspaceRouteFactory(
        AgentRuntimeIntentClassifier intentClassifier,
        AgentTaskWorkspaceRouteCatalog legacyRouteCatalog
    ) {
        this(
            intentClassifier,
            legacyRouteCatalog,
            new WorkspaceRouteCatalog(),
            new WorkspaceRouteDefinitionValidator(),
            new RouteDefinitionHasher()
        );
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
        UUID routeId = workspace == null || workspace.getAgentRouteId() == null
            ? UUID.randomUUID()
            : workspace.getAgentRouteId();
        Instant frozenAt = now == null ? Instant.now() : now;
        AgentRuntimeIntentClassification intent = intentClassifier.classify(workspace == null ? null : workspace.getTaskTitle());
        if (!intent.requiresRoute()) {
            return noExecutionRoute(routeId, workspace, profile, worktreeLifecycle, frozenAt, intent);
        }
        if (intent.journey() == null) {
            return legacyPlan(routeId, workspace, profile, worktreeLifecycle, frozenAt, intent);
        }
        return typedPlan(routeId, workspace, profile, worktreeLifecycle, frozenAt, intent);
    }

    private AgentTaskWorkspaceRoute typedPlan(
        UUID routeId,
        AgentTaskWorkspace workspace,
        AgentTaskRuntimeProfileSnapshot profile,
        Map<String, Object> worktreeLifecycle,
        Instant frozenAt,
        AgentRuntimeIntentClassification intent
    ) {
        RouteDefinition definition = routeCatalog.required(intent.journey());
        routeValidator.validateDefinition(definition);
        List<String> profileViolations = routeValidator.profileViolations(definition, profile);
        boolean profileCompatible = profileViolations.isEmpty();
        AgentTaskWorkspaceRouteStepStatus stepStatus = profileCompatible
            ? AgentTaskWorkspaceRouteStepStatus.PENDING
            : AgentTaskWorkspaceRouteStepStatus.BLOCKED;
        List<AgentTaskWorkspaceRouteStep> steps = definition.steps().stream()
            .map(step -> step(workspace, profile, routeId, step, stepStatus))
            .toList();
        RouteDefinitionSnapshot snapshot = RouteDefinitionSnapshot.verified(definition, definitionHasher);
        Map<String, Object> environment = environment(workspace, profile, worktreeLifecycle);
        environment.put("intent", intentMap(intent));
        environment.put("routeDefinition", definitionMap(snapshot));
        environment.put("profileCompatible", profileCompatible);
        environment.put("profileViolations", profileViolations);
        return new AgentTaskWorkspaceRoute(
            routeId,
            workspace == null ? null : workspace.getId(),
            null,
            profileCompatible ? AgentTaskWorkspaceRouteStatus.RECOMMENDED : AgentTaskWorkspaceRouteStatus.BLOCKED,
            definition.title(),
            definition.summary(),
            profileCompatible ? intent.reasonRu() : "Маршрут заблокирован профилем: " + String.join(", ", profileViolations),
            definition.confidence(),
            definition.steps().getFirst().agentId(),
            definition.outcome(),
            steps,
            definition.alternatives(),
            completionGate(intent, definition.completionGate(), profileCompatible, true),
            environment,
            frozenAt,
            null,
            null,
            snapshot
        );
    }

    private AgentTaskWorkspaceRoute legacyPlan(
        UUID routeId,
        AgentTaskWorkspace workspace,
        AgentTaskRuntimeProfileSnapshot profile,
        Map<String, Object> worktreeLifecycle,
        Instant frozenAt,
        AgentRuntimeIntentClassification intent
    ) {
        AgentTaskWorkspaceRouteDescriptor descriptor = legacyRouteCatalog.describe(intent, profile);
        List<AgentTaskWorkspaceRouteStep> steps = new ArrayList<>();
        for (RouteStepSpec spec : descriptor.steps()) {
            steps.add(step(workspace, profile, routeId, spec, AgentTaskWorkspaceRouteStepStatus.PENDING));
        }
        RouteDefinitionSnapshot snapshot = RouteDefinitionSnapshot.legacyUnverified(intent.routeKey());
        Map<String, Object> environment = environment(workspace, profile, worktreeLifecycle);
        environment.put("intent", intentMap(intent));
        environment.put("routeDefinition", definitionMap(snapshot));
        environment.put("legacyAdapter", true);
        return new AgentTaskWorkspaceRoute(
            routeId,
            workspace == null ? null : workspace.getId(),
            null,
            AgentTaskWorkspaceRouteStatus.RECOMMENDED,
            descriptor.title(),
            descriptor.summary(),
            intent.reasonRu(),
            descriptor.confidence(),
            steps.isEmpty() ? "" : steps.getFirst().agentId(),
            descriptor.outcome(),
            steps,
            descriptor.alternatives(),
            completionGate(intent, null, false, false),
            environment,
            frozenAt,
            null,
            null,
            snapshot
        );
    }

    private AgentTaskWorkspaceRoute noExecutionRoute(
        UUID routeId,
        AgentTaskWorkspace workspace,
        AgentTaskRuntimeProfileSnapshot profile,
        Map<String, Object> worktreeLifecycle,
        Instant frozenAt,
        AgentRuntimeIntentClassification intent
    ) {
        RouteDefinitionSnapshot snapshot = RouteDefinitionSnapshot.notApplicable();
        Map<String, Object> environment = environment(workspace, profile, worktreeLifecycle);
        environment.put("intent", intentMap(intent));
        environment.put("routeDefinition", definitionMap(snapshot));
        return new AgentTaskWorkspaceRoute(
            routeId,
            workspace == null ? null : workspace.getId(),
            null,
            AgentTaskWorkspaceRouteStatus.RECOMMENDED,
            "Исполнительный маршрут не требуется",
            "Запрос остаётся обычным ответом: шаги агентов и внешние действия не назначены.",
            intent.reasonRu(),
            1.0,
            "",
            RouteOutcomeDescriptor.empty(),
            List.of(),
            List.of(),
            completionGate(intent, null, false, false),
            environment,
            frozenAt,
            null,
            null,
            snapshot
        );
    }

    private AgentTaskWorkspaceRouteStep step(
        AgentTaskWorkspace workspace,
        AgentTaskRuntimeProfileSnapshot profile,
        UUID routeId,
        RouteStepDefinition definition,
        AgentTaskWorkspaceRouteStepStatus status
    ) {
        Map<String, Object> capabilitySnapshot = capabilitySnapshot(profile);
        capabilitySnapshot.put("requiredCapabilities", definition.requiredCapabilities().stream()
            .map(this::capabilityMap)
            .toList());
        capabilitySnapshot.put("allowedByProfile", status != AgentTaskWorkspaceRouteStepStatus.BLOCKED);
        return step(
            workspace,
            profile,
            routeId,
            definition.stepId(),
            definition.parentStepId(),
            definition.agentId(),
            definition.role(),
            status,
            definition.displayName(),
            definition.reasonRu(),
            definition.producedEvidence().stream().map(evidence -> evidence.id()).toList(),
            definition.producedEvidence().stream().map(evidence -> evidence.id()).toList(),
            capabilitySnapshot
        );
    }

    private AgentTaskWorkspaceRouteStep step(
        AgentTaskWorkspace workspace,
        AgentTaskRuntimeProfileSnapshot profile,
        UUID routeId,
        RouteStepSpec spec,
        AgentTaskWorkspaceRouteStepStatus status
    ) {
        Map<String, Object> capabilitySnapshot = capabilitySnapshot(profile);
        capabilitySnapshot.put("allowedByProfile", profile == null || profile.allowedAgentIds().contains(spec.agentId()));
        capabilitySnapshot.put("legacyUnverified", true);
        return step(
            workspace, profile, routeId, spec.stepId(), spec.parentStepId(), spec.agentId(), spec.role(), status,
            spec.displayName(), spec.reason(), spec.expectedArtifacts(), spec.requiredChecks(), capabilitySnapshot
        );
    }

    private AgentTaskWorkspaceRouteStep step(
        AgentTaskWorkspace workspace,
        AgentTaskRuntimeProfileSnapshot profile,
        UUID routeId,
        String stepId,
        String parentStepId,
        String agentId,
        AgentTaskWorkspaceRouteRole role,
        AgentTaskWorkspaceRouteStepStatus status,
        String displayName,
        String reason,
        List<String> expectedArtifacts,
        List<String> requiredChecks,
        Map<String, Object> capabilitySnapshot
    ) {
        Map<String, Object> workerScope = new LinkedHashMap<>();
        workerScope.put("workspaceId", workspace == null || workspace.getId() == null ? "" : workspace.getId().toString());
        workerScope.put("routeId", routeId == null ? "" : routeId.toString());
        workerScope.put("routeStepId", stepId);
        workerScope.put("assignedAgentId", agentId);
        workerScope.put("worktreePath", workspace == null ? "" : workspace.getWorktreePath());
        workerScope.put("ownershipGate", "WORKSPACE_RUN_STEP_AGENT");
        workerScope.put("language", "ru");
        return new AgentTaskWorkspaceRouteStep(
            stepId,
            parentStepId,
            agentId,
            role,
            status,
            displayName,
            reason,
            workspace == null ? "" : workspace.getWorktreePath(),
            profile == null ? "" : profile.runtimeModeId(),
            profile == null ? "" : profile.fingerprint(),
            capabilitySnapshot,
            workerScope,
            expectedArtifacts,
            requiredChecks,
            Map.of()
        );
    }

    private Map<String, Object> capabilitySnapshot(AgentTaskRuntimeProfileSnapshot profile) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("runtimeModeId", profile == null ? "" : profile.runtimeModeId());
        value.put("runtimeModeFingerprint", profile == null ? "" : profile.fingerprint());
        value.put("allowedAgentIds", profile == null ? List.of() : profile.allowedAgentIds());
        value.put("allowedCapabilityTypes", profile == null ? List.of() : profile.allowedCapabilityTypes());
        value.put("approval", profile == null ? Map.of() : profile.approval());
        value.put("testing", profile == null ? Map.of() : profile.testing());
        return value;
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

    private Map<String, Object> completionGate(
        AgentRuntimeIntentClassification intent,
        CompletionGate typedGate,
        boolean profileCompatible,
        boolean typedDefinition
    ) {
        Map<String, Object> gate = new LinkedHashMap<>();
        boolean routeRequired = intent.requiresRoute();
        gate.put("requiresRouteCompletion", routeRequired);
        gate.put("requiresRouteArtifacts", routeRequired);
        gate.put("requiresChecks", routeRequired);
        gate.put(
            "requiresCodexBrowserUiProof",
            routeRequired && intent.journey() == WorkspaceJourney.J4_EXPLORATORY_UI
        );
        gate.put("requiresRetestAfterDefect", routeRequired);
        gate.put("intent", intent.routeKey());
        gate.put("taskDomain", intent.taskDomain().name());
        gate.put("riskLevel", intent.riskLevel());
        gate.put("reasonRu", intent.reasonRu());
        gate.put("typedDefinition", typedDefinition);
        gate.put("profileCompatible", profileCompatible);
        boolean executionAllowed = routeRequired && typedDefinition && profileCompatible;
        gate.put("executionAllowed", executionAllowed);
        gate.put("executionState", executionAllowed
            ? "READY"
            : routeRequired ? "BLOCKED" : "NOT_REQUIRED");
        gate.put("executionBlockReason", executionAllowed
            ? ""
            : typedDefinition ? "PROFILE_INCOMPATIBLE" : "UNVERIFIED_OR_NOT_REQUIRED_ROUTE");
        if (typedGate != null) {
            gate.put("gateSchemaVersion", typedGate.schemaVersion());
            gate.put("requiredEvidenceIds", typedGate.requiredEvidenceIds());
            gate.put("allStepsRequired", typedGate.allStepsRequired());
            gate.put("approvalRequired", typedGate.approvalRequired());
            gate.put("executionReceiptRequired", typedGate.executionReceiptRequired());
            gate.put("failClosed", typedGate.failClosed());
        }
        return gate;
    }

    private Map<String, Object> intentMap(AgentRuntimeIntentClassification intent) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("intentType", intent.intentType().name());
        value.put("taskDomain", intent.taskDomain().name());
        value.put("riskLevel", intent.riskLevel());
        value.put("routeKey", intent.routeKey());
        value.put("journey", intent.journey() == null ? "" : intent.journey().name());
        value.put("reasonRu", intent.reasonRu());
        return value;
    }

    private Map<String, Object> definitionMap(RouteDefinitionSnapshot snapshot) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("journey", snapshot.journey() == null ? "" : snapshot.journey().name());
        value.put("schemaVersion", snapshot.schemaVersion());
        value.put("definitionId", snapshot.definitionId());
        value.put("definitionVersion", snapshot.definitionVersion());
        value.put("definitionHash", snapshot.definitionHash());
        value.put("integrity", snapshot.integrity().name());
        return value;
    }

    private Map<String, Object> capabilityMap(RequiredCapability capability) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("id", capability.id());
        value.put("version", capability.version());
        value.put("type", capability.type().name());
        value.put("externalIntegration", capability.externalIntegration());
        value.put("writeScope", capability.writeScope());
        return value;
    }
}
