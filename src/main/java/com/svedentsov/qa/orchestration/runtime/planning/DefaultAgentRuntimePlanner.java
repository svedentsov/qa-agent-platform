package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Контролируемый резервный планировщик агентской среды.
 *
 * <p>Класс больше не выбирает capability по текстовым эвристикам. Он нужен как
 * совместимый bean для случаев, где старые зависимости еще ожидают planner, но
 * его решение всегда означает controlled stop без локального action
 * selection.</p>
 */
@Service
public class DefaultAgentRuntimePlanner implements AgentRuntimePlanner {

    public DefaultAgentRuntimePlanner() {
    }

    @Override
    public Mono<AgentRuntimeDecision> decide(AgentRuntimeState state) {
        if (state == null || state.request() == null) {
            return Mono.just(AgentRuntimeDecision.controlledStop("Состояние агентского режима неполное."));
        }
        return Mono.just(AgentRuntimeDecision.controlledStop(
                "Локальный резервный planner не выбирает действие; требуется model-native planning или контролируемый runtime-ответ."
        ));
    }
}

