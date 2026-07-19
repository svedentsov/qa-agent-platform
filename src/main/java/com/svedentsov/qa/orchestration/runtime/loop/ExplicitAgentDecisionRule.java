package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DirectAgentInvocationResolver.*;
import static com.svedentsov.qa.orchestration.runtime.loop.AgentEvidenceDecisionPolicy.*;

/** Ordered decision rule: explicit-agent. */
final class ExplicitAgentDecisionRule implements AgentRuntimeDecisionRule {

    @Override
    public String id() {
        return "explicit-agent";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        if (state == null || state.request() == null || !hasText(state.request().query())) {
            return Optional.empty();
        }
        String query = state.request().query();
        Optional<AgentRuntimeDecision> explicitDelegation = explicitDelegation(state, query);
        if (explicitDelegation.isPresent()) {
            return explicitDelegation;
        }
        return explicitAgentCall(state, query)
            .flatMap(decision -> explicitAgentPolicyDecision(state, query, decision));
    }
}
