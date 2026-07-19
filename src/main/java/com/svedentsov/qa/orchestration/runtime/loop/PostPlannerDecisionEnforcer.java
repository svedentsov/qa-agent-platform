package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import java.util.*;

import static com.svedentsov.qa.orchestration.runtime.loop.TmsEvidencePolicy.*;

/** Applies fail-closed post-planner safety checks without parsing commands. */
final class PostPlannerDecisionEnforcer {

    AgentRuntimeDecision enforce(AgentRuntimeDecision decision, AgentRuntimeState state) {
        if (decision == null || decision.type() != AgentRuntimeDecisionType.FINAL_ANSWER) {
            return decision;
        }
        if (!requiresTmsTitleEvidence(state) || hasTmsEvidenceObservation(state)) {
            return decision;
        }

        AgentRuntimeDecision tmsDecision = tmsTitleEvidenceDecision(
            state,
            "The user asked for TMS test-case names, so a final answer requires read-only TMS evidence first.",
            "FINAL_ANSWER_REQUIRES_TMS_EVIDENCE"
        );
        Map<String, Object> arguments = new LinkedHashMap<>(
            AgentRuntimeDecisionArgumentsSnapshot.from(tmsDecision).values()
        );
        arguments.put("originalDecisionType", decision.type().name());
        return new AgentRuntimeDecision(
            tmsDecision.type(),
            tmsDecision.target(),
            arguments,
            tmsDecision.rationale(),
            decision.providerUsage()
        );
    }
}
