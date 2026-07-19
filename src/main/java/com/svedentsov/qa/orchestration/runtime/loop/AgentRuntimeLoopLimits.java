package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeBudget;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDelegationDepth;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

/** Shared budget predicates used identically by fresh and recovered execution. */
final class AgentRuntimeLoopLimits {
    private AgentRuntimeLoopLimits() {
    }

    static int maxIterations(AgentRuntimeState state, AgentWorkflowProperties properties) {
        AgentRuntimeBudget budget = budget(state);
        return budget == null ? properties.getRuntimeMaxIterations() : budget.maxIterations();
    }

    static int maxAgentCalls(AgentRuntimeState state, AgentWorkflowProperties properties) {
        AgentRuntimeBudget budget = budget(state);
        return budget == null ? properties.getRuntimeMaxAgentCalls() : budget.maxCapabilityCalls();
    }

    static boolean countsAsCapabilityCall(AgentRuntimeDecisionType type) {
        return type == AgentRuntimeDecisionType.CALL_AGENT
                || type == AgentRuntimeDecisionType.DELEGATE_TASK
                || type == AgentRuntimeDecisionType.CALL_PIPELINE
                || type == AgentRuntimeDecisionType.DETERMINISTIC_COMMAND
                || type == AgentRuntimeDecisionType.CALL_RAG
                || type == AgentRuntimeDecisionType.SESSION_SEARCH
                || type == AgentRuntimeDecisionType.SKILL_VIEW
                || type == AgentRuntimeDecisionType.MEMORY_PROPOSE
                || type == AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE;
    }

    static boolean delegated(AgentRuntimeState state) {
        return AgentRuntimeDelegationDepth.isDelegatedRuntime(state);
    }

    private static AgentRuntimeBudget budget(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return null;
        }
        Object raw = state.context().payload().get(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY);
        return raw instanceof AgentRuntimeBudget budget ? budget : null;
    }
}
