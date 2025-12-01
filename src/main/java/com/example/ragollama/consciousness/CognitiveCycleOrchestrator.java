package com.example.ragollama.consciousness;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.consciousness.model.SystemStateEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Планировщик автоматического обслуживания системы.
 */
@Slf4j
@Component("systemMaintenanceOrchestrator")
@RequiredArgsConstructor
@AgentMetadata(level = AgentLevel.L6)
@ConditionalOnProperty(name = "app.consciousness.scheduler.enabled", havingValue = "true", matchIfMissing = false)
public class CognitiveCycleOrchestrator {

    private final BeliefStateMonitor stateMonitor;
    private final GoalFormulatorAgent ruleBasedGoalFormulator;
    private final AgentOrchestratorService orchestratorService;
    private final SystemStateBroadcaster broadcaster;

    @Scheduled(cron = "${app.consciousness.scheduler.cron}")
    public void runMaintenanceCycle() {
        log.info("Запуск цикла автоматического обслуживания...");
        stateMonitor.getCurrentBeliefs()
                .flatMap(ruleBasedGoalFormulator::formulateGoals)
                .flatMap(goals -> {
                    if (goals.isEmpty()) {
                        log.debug("Метрики в норме. Действий не требуется.");
                        return Mono.empty();
                    }
                    log.info("Сформировано {} задач на обслуживание.", goals.size());
                    return Flux.fromIterable(goals)
                            .flatMap(goal -> {
                                UUID executionId = UUID.randomUUID();
                                log.info("Запуск автоматической задачи: '{}'", goal.goal());
                                broadcaster.publish(new SystemStateEvent.GoalIntentionFormed(
                                        executionId,
                                        goal.goal(),
                                        "Auto-remediation: " + goal.justification()
                                ));
                                Map<String, Object> ctx = new HashMap<>(goal.context());
                                ctx.put("executionId", executionId);
                                // Запускаем выполнение без лишних симуляций
                                return orchestratorService.invokeWorkflow(goal.goal(), new AgentContext(ctx))
                                        .onErrorResume(e -> {
                                            log.error("Ошибка при выполнении авто-задачи '{}'", goal.goal(), e);
                                            return Mono.empty();
                                        });
                            })
                            .then();
                })
                .subscribe();
    }
}
