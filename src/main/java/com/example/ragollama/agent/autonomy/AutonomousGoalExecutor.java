package com.example.ragollama.agent.autonomy;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.optimization.WorkflowExecutionService;
import com.example.ragollama.optimization.WorkflowPlannerAgent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * Сервис-фасад, предоставляющий единую точку входа для запуска
 * автономных, высокоуровневых задач.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutonomousGoalExecutor {

    private final WorkflowPlannerAgent plannerAgent;
    private final WorkflowExecutionService executionService;

    /**
     * Принимает высокоуровневую цель, планирует и асинхронно выполняет ее.
     *
     * @param goal           Задача на естественном языке от L5-агента.
     * @param initialContext Начальный контекст с данными для выполнения.
     * @return {@link Mono} со списком финальных результатов.
     */
    public Mono<List<AgentResult>> executeGoal(String goal, AgentContext initialContext) {
        log.info("Автономный исполнитель получил новую цель: '{}'", goal);
        final UUID executionId = UUID.randomUUID(); // Генерируем ID для этого выполнения

        return plannerAgent.createWorkflow(goal, initialContext.payload())
                .flatMap(workflow -> executionService.executeWorkflow(workflow, initialContext, executionId))
                .doOnSuccess((List<AgentResult> results) -> log.info("Автономная цель '{}' успешно выполнена. Результатов: {}", goal, results.size()))
                .doOnError(error -> log.error("Ошибка при выполнении автономной цели '{}'", goal, error));
    }
}
