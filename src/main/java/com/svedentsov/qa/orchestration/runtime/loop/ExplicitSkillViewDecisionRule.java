package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.loop.SkillViewDecisionSupport.*;

/** Ordered decision rule: explicit-skill-view. */
final class ExplicitSkillViewDecisionRule implements AgentRuntimeDecisionRule {

    @Override
    public String id() {
        return "explicit-skill-view";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        return explicitSkillView(state, state.request().query());
    }
}
