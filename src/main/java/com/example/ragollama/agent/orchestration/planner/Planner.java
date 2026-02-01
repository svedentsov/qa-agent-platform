package com.example.ragollama.agent.orchestration.planner;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import reactor.core.publisher.Mono;

@FunctionalInterface
public interface Planner {
    Mono<ComputableGraph> plan(AgentContext context);
}
