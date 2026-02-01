package com.example.ragollama.agent;

import reactor.core.publisher.Mono;

public interface QaAgent {
    String getName();
    String getDescription();
    boolean canHandle(AgentContext context);
    Mono<AgentResult> execute(AgentContext context);
    default boolean requiresApproval() {
        return false;
    }
}
