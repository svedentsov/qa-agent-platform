package com.svedentsov.rag.rag.advisors;

import com.svedentsov.rag.rag.pipeline.RagFlowContext;
import reactor.core.publisher.Mono;

@FunctionalInterface
public interface RagAdvisor {
    Mono<RagFlowContext> advise(RagFlowContext context);
}
