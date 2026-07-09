package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Единый контракт выполнения одной возможности агентского runtime.
 *
 * <p>Интерфейс отделяет маршрутизацию решения планировщика от конкретной реализации
 * вызова возможности. Это позволяет добавлять новые исполнители маленькими проверяемыми
 * срезами, не раздувая {@link CapabilityExecutionEngine} бизнес-логикой отдельных
 * возможностей.</p>
 */
@FunctionalInterface
interface RuntimeCapabilityExecutor {

    /**
     * Выполняет решение планировщика и возвращает наблюдение для следующего шага runtime.
     *
     * @param decision решение планировщика с типом, целью и аргументами вызова
     * @param state текущее состояние агентского runtime
     * @param taskId идентификатор текущего runtime-задачи
     * @return наблюдение выполнения, пригодное для trace, UI и следующего шага планировщика
     */
    Mono<AgentRuntimeObservation> execute(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId);
}
