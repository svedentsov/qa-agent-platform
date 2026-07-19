package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.shared.llm.ModelCapability;
import reactor.core.publisher.Mono;

public interface AgentRuntimePlannerModelPort {
    Mono<AgentRuntimePlannerModelResponse> plan(String prompt, ModelCapability capability, AgentRuntimeState state);
}
