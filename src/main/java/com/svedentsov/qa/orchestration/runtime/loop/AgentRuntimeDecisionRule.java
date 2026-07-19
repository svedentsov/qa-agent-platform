package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

interface AgentRuntimeDecisionRule {

    String id();

    Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state);
}
