package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import reactor.core.publisher.Mono;

interface AgentRuntimeRunJournal {
    Mono<AgentRuntimeState> begin(AgentRuntimeState state);
    Mono<Void> decision(AgentRuntimeCorrelationIds correlation, AgentRuntimeDecision decision, int iteration);
    Mono<AgentRuntimeObservation> observation(
            AgentRuntimeCorrelationIds correlation, AgentRuntimeDecision decision,
            AgentRuntimeObservation observation, int iteration, int nextAgentCalls);
    Mono<AgentRuntimeObservation> plannerFailure(
            AgentRuntimeCorrelationIds correlation, AgentRuntimeObservation observation, int iteration);
    Mono<AgentRuntimeResult> complete(AgentRuntimeCorrelationIds correlation, AgentRuntimeResult result);
    Mono<AgentRuntimeResult> completeAfterDeadline(AgentRuntimeCorrelationIds correlation, AgentRuntimeResult result);
}
