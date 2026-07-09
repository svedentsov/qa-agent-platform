package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import org.springframework.lang.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * Формирует изолированный контекст дочернего агента для делегированной задачи.
 */
final class AgentChildContextFactory {

    private final AgentDelegationPolicy delegationPolicy;
    private final AgentDelegationTextSanitizer textSanitizer;
    private final int maxDelegationDepth;

    AgentChildContextFactory(
            AgentDelegationPolicy delegationPolicy,
            AgentDelegationTextSanitizer textSanitizer,
            int maxDelegationDepth
    ) {
        this.delegationPolicy = delegationPolicy;
        this.textSanitizer = textSanitizer;
        this.maxDelegationDepth = maxDelegationDepth;
    }

    AgentContext create(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID parentExecutionId,
            UUID childExecutionId,
            boolean approvalSatisfied,
            @Nullable String approvalId
    ) {
        Map<String, Object> payload = AgentChildContextPayload.from(
                decision,
                state,
                parentExecutionId,
                childExecutionId,
                textSanitizer.sanitizedSubtask(decision, state),
                maxDelegationDepth,
                delegationPolicy.childContextMetadata(),
                approvalSatisfied,
                approvalId
        ).toMap();
        return new AgentContext(childExecutionId, state == null || state.context() == null ? null : state.context().traceId(), payload);
    }
}
