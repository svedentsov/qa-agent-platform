package com.example.ragollama.rag.pipeline;

import reactor.core.publisher.Mono;

@FunctionalInterface
public interface RagPipelineStep {
    Mono<RagFlowContext> process(RagFlowContext context);
}
