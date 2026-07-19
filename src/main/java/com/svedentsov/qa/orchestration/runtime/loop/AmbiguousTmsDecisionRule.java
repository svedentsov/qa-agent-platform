package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.loop.TmsOperationClarifications.*;

/** Ordered decision rule: ambiguous-tms-operation. */
final class AmbiguousTmsDecisionRule implements AgentRuntimeDecisionRule {

    @Override
    public String id() {
        return "ambiguous-tms-operation";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        return tmsAmbiguousOperationClarification(state.request().query());
    }
}
