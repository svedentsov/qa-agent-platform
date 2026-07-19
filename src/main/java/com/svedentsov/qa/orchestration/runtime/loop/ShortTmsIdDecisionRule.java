package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.loop.ShortTmsIdClarification.*;

/** Ordered decision rule: short-tms-id. */
final class ShortTmsIdDecisionRule implements AgentRuntimeDecisionRule {

    @Override
    public String id() {
        return "short-tms-id";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        return shortTmsIdClarification(state, state.request().query());
    }
}
