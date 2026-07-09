package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRagService;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import reactor.core.publisher.Mono;

/**
 * Исполняет возможность {@code CALL_RAG}.
 *
 * <p>Executor оставляет всю доменную RAG-логику в {@link AgentRuntimeRagService},
 * а из общего фасада выполнения убирает прямую зависимость от RAG-ветки.</p>
 */
final class AgentRuntimeRagCapabilityExecutor {

    private final AgentRuntimeRagService ragService;

    AgentRuntimeRagCapabilityExecutor(AgentRuntimeRagService ragService) {
        this.ragService = ragService;
    }

    Mono<AgentRuntimeObservation> execute(AgentRuntimeDecision decision, AgentRuntimeState state) {
        return ragService.retrieve(decision, state);
    }
}
