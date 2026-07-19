package com.svedentsov.qa.orchestration.runtime.bootstrap;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeBudget;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

public record AgentRuntimeBootstrapState(AgentRuntimeState state, AgentRuntimeBudget budget, AgentRuntimeDeadline deadline) {
}
