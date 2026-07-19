package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Проверяет решение planner относительно эффективного режима перед исполнением.
 *
 * <p>Enforcer является runtime-границей безопасности: provider schema и catalog уже
 * скрывают запрещенные действия до вызова модели, но выход LLM все равно считается
 * недоверенным. Поэтому каждое решение повторно проверяется перед executor-слоем,
 * включая resume после approval.</p>
 */
public class AgentRuntimeModePolicyEnforcer {

    private final AgentWorkflowProperties workflowProperties;
    private final AgentRuntimeModeMetrics runtimeModeMetrics;

    public AgentRuntimeModePolicyEnforcer() {
        this(new AgentWorkflowProperties());
    }

    public AgentRuntimeModePolicyEnforcer(AgentWorkflowProperties workflowProperties) {
        this(workflowProperties, AgentRuntimeModeMetrics.noop());
    }

    public AgentRuntimeModePolicyEnforcer(
        AgentWorkflowProperties workflowProperties,
        AgentRuntimeModeMetrics runtimeModeMetrics
    ) {
        this.workflowProperties = workflowProperties == null ? new AgentWorkflowProperties() : workflowProperties;
        this.runtimeModeMetrics = runtimeModeMetrics == null ? AgentRuntimeModeMetrics.noop() : runtimeModeMetrics;
    }

    public Optional<AgentRuntimeObservation> validate(AgentRuntimeDecision decision, AgentRuntimeState state) {
        if (!workflowProperties.isRuntimeModesStrictEnforcement()) {
            return Optional.empty();
        }
        if (decision == null || state == null || state.catalog() == null || state.catalog().runtimeMode() == null) {
            return Optional.empty();
        }
        AgentCapabilityCatalog catalog = state.catalog();
        AgentRuntimeModeSpec mode = catalog.runtimeMode();
        if (!mode.decisions().allows(decision.type())) {
            return Optional.of(denied(decision, mode, catalog, "DECISION_TYPE_NOT_ALLOWED"));
        }
        if (decision.type() == AgentRuntimeDecisionType.DELEGATE_TASK && !mode.delegation().enabled()) {
            return Optional.of(denied(decision, mode, catalog, "DELEGATION_DISABLED"));
        }
        if (decision.type() == AgentRuntimeDecisionType.CALL_PIPELINE && !mode.capabilities().allowPipelines()) {
            return Optional.of(denied(decision, mode, catalog, "PIPELINE_NOT_ALLOWED"));
        }
        if (decision.type() == AgentRuntimeDecisionType.MEMORY_PROPOSE && !mode.mutations().allowMemoryProposals()) {
            return Optional.of(denied(decision, mode, catalog, "MEMORY_PROPOSAL_NOT_ALLOWED"));
        }
        if (decision.type() == AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE && !mode.mutations().allowSkillUpdateProposals()) {
            return Optional.of(denied(decision, mode, catalog, "SKILL_PROPOSAL_NOT_ALLOWED"));
        }
        if (requiresCatalogTarget(decision.type()) && hasText(decision.target()) && !targetInCatalog(catalog, decision.target())) {
            return Optional.of(denied(decision, mode, catalog, "TARGET_NOT_AVAILABLE_IN_MODE_CATALOG"));
        }
        return Optional.empty();
    }

    public Optional<AgentRuntimeObservation> validateApproved(
        AgentRuntimeDecision decision,
        AgentRuntimeState state
    ) {
        if (workflowProperties.isRuntimeModesStrictEnforcement()
            && (state == null || state.catalog() == null || state.catalog().runtimeMode() == null)) {
            return Optional.of(new AgentRuntimeObservation(
                decision == null || decision.type() == null ? "APPROVAL_RESUME" : decision.type().name(),
                AgentRuntimeObservation.Status.FAILURE,
                "Подтвержденное действие заблокировано: отсутствует серверная привязка runtime-mode.",
                Map.of(
                    "status", "DENIED_BY_MODE",
                    "reason", "APPROVAL_RUNTIME_MODE_BINDING_MISSING",
                    "approvalResume", true
                )
            ));
        }
        return validate(decision, state);
    }

    private AgentRuntimeObservation denied(
        AgentRuntimeDecision decision,
        AgentRuntimeModeSpec mode,
        AgentCapabilityCatalog catalog,
        String reason
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", "DENIED_BY_MODE");
        details.put("reason", reason);
        details.put("modeId", mode.id());
        details.put("modeFingerprint", catalog.toolsetSnapshot() == null ? "" : catalog.toolsetSnapshot().runtimeModeFingerprint());
        details.put("decisionType", decision.type().name());
        details.put("target", decision.target());
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        if (arguments.booleanValue("terminalAnswer")) {
            details.put("terminalAnswer", true);
            details.put("terminalAnswerReason", AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                arguments.stringValue("terminalFailureReason"),
                "DENIED_BY_MODE"
            ));
        }
        runtimeModeMetrics.recordDenied(mode, decision.type(), reason);
        return new AgentRuntimeObservation(
            decision.type().name(),
            AgentRuntimeObservation.Status.FAILURE,
            "Действие заблокировано режимом агентской среды: " + mode.id() + ".",
            details
        );
    }

    private boolean targetInCatalog(AgentCapabilityCatalog catalog, String target) {
        return catalog.allCapabilities().stream()
            .map(AgentCapability::name)
            .anyMatch(target::equals);
    }

    private boolean requiresCatalogTarget(AgentRuntimeDecisionType type) {
        return type == AgentRuntimeDecisionType.CALL_AGENT
            || type == AgentRuntimeDecisionType.DELEGATE_TASK
            || type == AgentRuntimeDecisionType.CALL_PIPELINE
            || type == AgentRuntimeDecisionType.SKILL_VIEW
            || type == AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE
            || type == AgentRuntimeDecisionType.CAPABILITY_DESCRIBE;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
