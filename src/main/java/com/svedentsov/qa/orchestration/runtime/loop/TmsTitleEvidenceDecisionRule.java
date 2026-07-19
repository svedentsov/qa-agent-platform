package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.loop.TmsEvidencePolicy.*;

/** Ordered decision rule: tms-title-evidence. */
final class TmsTitleEvidenceDecisionRule implements AgentRuntimeDecisionRule {

    @Override
    public String id() {
        return "tms-title-evidence";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        if (!requiresTmsTitleEvidence(state)) {
            return Optional.empty();
        }
        return Optional.of(tmsTitleEvidenceDecision(
            state,
            "TMS title lookup should use read-only evidence before model planning.",
            "TMS_TITLE_LOOKUP_BEFORE_MODEL_PLANNING"
        ));
    }
}
