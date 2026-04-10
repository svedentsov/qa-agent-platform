package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.orchestration.model.ComputableGraph;
import reactor.core.publisher.Mono;

import java.util.Map;

public record ExecutionContext(
        Map<String, ComputableGraph.Node> nodeMap,
        Map<String, Mono<AgentResult>> memo,
        AgentContext initialContext
) {
}
