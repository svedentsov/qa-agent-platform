package com.example.ragollama.rag.advisors;

import com.example.ragollama.rag.pipeline.RagFlowContext;
import reactor.core.publisher.Mono;

@FunctionalInterface
public interface RagAdvisor {
    Mono<RagFlowContext> advise(RagFlowContext context);
}
