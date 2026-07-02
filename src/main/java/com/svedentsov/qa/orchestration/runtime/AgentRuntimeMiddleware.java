package com.svedentsov.qa.orchestration.runtime;

import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Точка расширения вокруг выполнения возможности внутри агентской среды.
 *
 * <p>Middleware может добавлять аудит, ограничения, метрики или controlled refusal,
 * не меняя конкретные классы-исполнители. Контракт должен возвращать
 * {@link AgentRuntimeObservation}, чтобы loop получил обычное наблюдение и не
 * обходил конвейер трассы и редактирования чувствительных данных.</p>
 */
public interface AgentRuntimeMiddleware {

    default String name() {
        return getClass().getSimpleName();
    }

    default Mono<AgentRuntimeObservation> aroundCapabilityCall(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            RuntimeCapabilityExecution next
    ) {
        return next.execute();
    }

    @FunctionalInterface
    interface RuntimeCapabilityExecution {
        Mono<AgentRuntimeObservation> execute();
    }
}
