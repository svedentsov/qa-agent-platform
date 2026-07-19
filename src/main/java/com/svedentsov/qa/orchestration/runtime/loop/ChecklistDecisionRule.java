package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.loop.ChecklistDecisionAnswers.*;

/** Ordered decision rule: checklist-answer. */
final class ChecklistDecisionRule implements AgentRuntimeDecisionRule {

    @Override
    public String id() {
        return "checklist-answer";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        return checklistAnswer(state, state.request().query());
    }
}
