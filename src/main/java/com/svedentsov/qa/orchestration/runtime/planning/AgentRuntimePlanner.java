package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.execution.CapabilityExecutionEngine;
import reactor.core.publisher.Mono;

/**
 * Контракт выбора следующего шага агентской среды.
 *
 * <p>Планировщик получает полный снимок текущего хода: исходный запрос,
 * контекст, доступный каталог возможностей и уже полученные наблюдения.
 * На выходе он должен вернуть одно решение для цикла агентской среды: выполнить
 * возможность, запросить подтверждение, завершить ответом или уйти в
 * контролируемый резервный сценарий. Реализации не выполняют побочные эффекты напрямую:
 * все действия проходят через {@link CapabilityExecutionEngine}.</p>
 */
public interface AgentRuntimePlanner {

    /**
     * Выбирает следующее действие для текущего состояния агентского режима.
     *
     * @param state состояние цикла агентской среды на текущей итерации
     * @return решение, которое можно безопасно передать исполнителю возможностей
     */
    Mono<AgentRuntimeDecision> decide(AgentRuntimeState state);
}

