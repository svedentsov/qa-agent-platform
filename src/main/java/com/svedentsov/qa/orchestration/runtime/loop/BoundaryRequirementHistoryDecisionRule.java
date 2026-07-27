package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

/** Gives verified boundary-requirement follow-ups precedence over generic command and clarification rules. */
final class BoundaryRequirementHistoryDecisionRule implements AgentRuntimeDecisionRule {

    @Override
    public String id() {
        return "boundary-requirement-history";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        return BoundaryRequirementHistoryAnswers.answer(
            state.request().history(),
            state.request().query()
        ).map(AgentRuntimeDecision::finalAnswer);
    }
}
