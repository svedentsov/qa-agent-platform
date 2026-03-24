package com.svedentsov.rag.agent.autonomy;

import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentOrchestratorService;
import com.svedentsov.rag.agent.AgentResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AutonomousGoalExecutor {

    private final AgentOrchestratorService orchestratorService;

    public Mono<List<AgentResult>> executeGoal(String goal, AgentContext initialContext) {
        log.info("Автономный исполнитель получил новую цель: '{}'", goal);

        // Вся сложная логика делегирована унифицированному оркестратору
        return orchestratorService.invokeWorkflow(goal, initialContext)
                .doOnSuccess(results -> log.info("Автономная цель '{}' успешно выполнена. Результатов: {}", goal, results.size()))
                .doOnError(error -> log.error("Ошибка при выполнении автономной цели '{}'", goal, error));
    }
}
