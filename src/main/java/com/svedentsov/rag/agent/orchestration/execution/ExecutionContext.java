package com.svedentsov.rag.agent.orchestration.execution;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.orchestration.model.ComputableGraph;
import reactor.core.publisher.Mono;

import java.util.Map;

public record ExecutionContext(
        Map<String, ComputableGraph.Node> nodeMap,
        Map<String, Mono<AgentResult>> memo,
        AgentContext initialContext
) {
}
