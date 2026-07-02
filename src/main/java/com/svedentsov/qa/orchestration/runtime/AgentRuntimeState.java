package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;

import java.util.List;

/**
 * Неизменяемый снимок состояния цикла агентской среды на конкретной итерации.
 *
 * <p>Состояние объединяет исходный запрос, контекст агентской среды, доступный каталог
 * возможностей, уже полученные наблюдения и номер итерации. Новая итерация
 * должна создаваться новым экземпляром, чтобы трасса/повтор оставались
 * воспроизводимыми.</p>
 */
public record AgentRuntimeState(
        UniversalRequest request,
        AgentContext context,
        AgentCapabilityCatalog catalog,
        List<AgentRuntimeObservation> observations,
        int iteration
) {

    public AgentRuntimeState {
        observations = List.copyOf(observations == null ? List.of() : observations);
    }
}
