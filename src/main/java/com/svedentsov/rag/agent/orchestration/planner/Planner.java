package com.svedentsov.rag.agent.orchestration.planner;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.orchestration.model.ComputableGraph;
import reactor.core.publisher.Mono;

@FunctionalInterface
public interface Planner {
    Mono<ComputableGraph> plan(AgentContext context);
}
