package com.svedentsov.qa.agent.orchestration.planner;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import reactor.core.publisher.Mono;

@FunctionalInterface
public interface Planner {
    Mono<ComputableGraph> plan(AgentContext context);
}
