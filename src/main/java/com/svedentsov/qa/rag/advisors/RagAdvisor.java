package com.svedentsov.qa.rag.advisors;

import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import reactor.core.publisher.Mono;

@FunctionalInterface
public interface RagAdvisor {
    Mono<RagFlowContext> advise(RagFlowContext context);
}
