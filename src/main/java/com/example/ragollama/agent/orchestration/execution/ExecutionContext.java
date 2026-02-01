package com.example.ragollama.agent.orchestration.execution;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.orchestration.model.ComputableGraph;
import reactor.core.publisher.Mono;

import java.util.Map;

public record ExecutionContext(
        Map<String, ComputableGraph.Node> nodeMap,
        Map<String, Mono<AgentResult>> memo,
        AgentContext initialContext
) {
}
