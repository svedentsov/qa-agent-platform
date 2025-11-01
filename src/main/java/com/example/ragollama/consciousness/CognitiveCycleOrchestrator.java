package com.example.ragollama.consciousness;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.consciousness.model.SystemStateEvent;
import com.example.ragollama.optimization.SelfCorrectingPlannerService;
import com.example.ragollama.optimization.WorkflowExecutionService;
import com.example.ragollama.prometheus.QualiaSimulationAgent;
import com.example.ragollama.prometheus.model.SimulationResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * L6-оркестратор, управляющий полным когнитивным циклом системы.
 */
@Slf4j
@Component("cognitiveCycleOrchestrator")
@RequiredArgsConstructor
@AgentMetadata(level = AgentLevel.L6)
@ConditionalOnProperty(name = "app.consciousness.scheduler.enabled", havingValue = "true", matchIfMissing = false)
public class CognitiveCycleOrchestrator {

    private final BeliefStateMonitor beliefMonitor;
    private final GoalFormulatorAgent goalFormulator;
    private final QualiaSimulationAgent simulationAgent;
    private final SelfCorrectingPlannerService selfCorrectingPlanner;
    private final WorkflowExecutionService workflowExecutor;
    private final CoreEmotionStateService emotionStateService;
    private final SystemStateBroadcaster broadcaster;

    /**
     * Запускает полный когнитивный цикл по расписанию, определенному в `application.yml`.
     */
    @Scheduled(cron = "${app.consciousness.scheduler.cron}")
    public void runCognitiveCycle() {
        log.info("L6 Cognitive Cycle: Запуск...");

        beliefMonitor.getCurrentBeliefs()
                .doOnNext(beliefs -> broadcaster.publish(new SystemStateEvent.EmotionStateUpdated(beliefs.emotionState())))
                .flatMap(goalFormulator::formulateGoals)
                .flatMap(potentialGoals -> {
                    if (potentialGoals.isEmpty()) {
                        log.info("L6 Cognitive Cycle: Новых целей не сформулировано.");
                        emotionStateService.recordEvent(CoreEmotionStateService.EmotionEvent.AGENT_SUCCESS).subscribe();
                        return Mono.empty();
                    }

                    return Flux.fromIterable(potentialGoals)
                            .flatMap(goal -> simulationAgent.execute(new AgentContext(Map.of("hypothetical_goal", goal.goal())))
                                    .map(result -> (SimulationResult) result.details().get("simulationResult"))
                                    .map(simResult -> new ScoredGoal(goal, calculateGoalScore(simResult)))
                            )
                            .collectList()
                            .flatMap(scoredGoals -> {
                                scoredGoals.sort(Comparator.comparing(ScoredGoal::score).reversed());
                                ScoredGoal bestGoal = scoredGoals.get(0);

                                final UUID goalLifecycleId = UUID.randomUUID();

                                log.warn("L6 Cognitive Cycle: Выбрана цель '{}' [ID: {}]", bestGoal.goal().goal(), goalLifecycleId);

                                broadcaster.publish(new SystemStateEvent.GoalIntentionFormed(
                                        goalLifecycleId,
                                        bestGoal.goal().goal(),
                                        bestGoal.goal().justification()
                                ));

                                Map<String, Object> executionContext = new HashMap<>(bestGoal.goal().context());
                                executionContext.put("goalLifecycleId", goalLifecycleId);

                                return selfCorrectingPlanner.createWorkflow(bestGoal.goal().goal(), executionContext)
                                        .flatMap(workflow -> workflowExecutor.executeWorkflow(workflow, new AgentContext(executionContext), goalLifecycleId));
                            });
                })
                .subscribe(
                        (List<AgentResult> results) -> log.info("L6 Cognitive Cycle: Автономная цель успешно выполнена. Результатов: {}", results.size()),
                        error -> {
                            log.error("L6 Cognitive Cycle: Критическая ошибка в цикле.", error);
                            emotionStateService.recordEvent(CoreEmotionStateService.EmotionEvent.AGENT_FAILURE, "CognitiveCycleOrchestrator", Map.of("error", error.getMessage())).subscribe();
                        }
                );
    }

    private double calculateGoalScore(SimulationResult simResult) {
        if (simResult == null || simResult.bestCase() == null) return 0.0;
        return simResult.bestCase().emotionDelta().getOrDefault("growth", 0.0) +
                simResult.bestCase().emotionDelta().getOrDefault("satisfaction", 0.0);
    }

    private record ScoredGoal(GoalFormulatorAgent.PotentialGoal goal, double score) {
    }
}
