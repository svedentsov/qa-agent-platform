package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

/** One ordered, side-effect-free segment of the safety clarification rule. */
interface SafetyClarificationSegment {

    Optional<AgentRuntimeDecision> evaluate(String query);
}
