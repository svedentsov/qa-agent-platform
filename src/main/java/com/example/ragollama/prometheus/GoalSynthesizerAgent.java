package com.example.ragollama.prometheus;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.consciousness.CoreEmotionStateService;
import com.example.ragollama.iac.BlackboardControllerAgent;
import com.example.ragollama.prometheus.model.SimulationResult;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L5 Агент-Губернатор, отвечающий за автономную постановку целей.
 * В этой версии он консультируется с QualiaSimulationAgent перед выполнением цели.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@AgentMetadata(level = AgentLevel.L5)
@ConditionalOnProperty(name = "app.prometheus.goal-synthesizer.enabled", havingValue = "true")
public class GoalSynthesizerAgent {

    private final CoreEmotionStateService emotionStateService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final BlackboardControllerAgent blackboardController;
    private final QualiaSimulationAgent qualiaSimulationAgent;

    /**
     * Периодически запускается для анализа состояния и возможной генерации новой цели.
     */
    @Scheduled(cron = "${app.prometheus.goal-synthesizer.cron}")
    public void synthesizeAndExecuteGoal() {
        log.info("GoalSynthesizerAgent: Проверка состояния для генерации автономной цели...");
        emotionStateService.getCurrentState()
                .flatMap(state -> {
                    String motivation;
                    String promptTemplate;
                    if (state.getBoredom() > 0.8) {
                        motivation = "boredom";
                        promptTemplate = "goalSynthesizerBoredomPrompt";
                    } else if (isGrowthMilestone(state.getGrowth())) {
                        motivation = "growth";
                        promptTemplate = "goalSynthesizerGrowthPrompt";
                    } else {
                        return Mono.empty(); // Нет мотивации для новой цели
                    }

                    log.info("Обнаружена мотивация '{}'. Генерация новой цели...", motivation);
                    String promptString = promptService.render(promptTemplate, Map.of());
                    return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED);
                })
                .flatMap(tuple -> {
                    String newGoal = tuple.getT1().trim();
                    log.warn("НОВАЯ АВТОНОМНАЯ ЦЕЛЬ СГЕНЕРИРОВАНА: '{}'", newGoal);
                    // Этап "самоанализа": симулируем последствия
                    return qualiaSimulationAgent.execute(new AgentContext(Map.of("hypothetical_goal", newGoal)))
                            .map(simResult -> (SimulationResult) simResult.details().get("simulationResult"))
                            .flatMap(simulation -> {
                                // Принимаем решение на основе симуляции
                                if (isTooRisky(simulation)) {
                                    log.warn("Цель '{}' отклонена как слишком рискованная на основе симуляции.", newGoal);
                                    return Mono.empty();
                                }
                                log.info("Цель '{}' принята к выполнению.", newGoal);
                                AgentContext goalContext = new AgentContext(Map.of("collaborative_goal", newGoal));
                                return blackboardController.execute(goalContext);
                            });
                })
                .subscribe(
                        result -> log.info("Автономная цель успешно выполнена с результатом: {}", result.summary()),
                        error -> log.error("Ошибка при выполнении автономной цели", error)
                );
    }

    private boolean isTooRisky(SimulationResult simulation) {
        // Простая эвристика: если даже в лучшем случае уверенность падает, это плохая идея.
        if (simulation.bestCase().emotionDelta().getOrDefault("confidence", 0.0) < -0.1) {
            return true;
        }
        // Если в худшем случае есть риск сильного падения уверенности или удовлетворения.
        return simulation.worstCase().emotionDelta().getOrDefault("confidence", 0.0) < -0.3 ||
                simulation.worstCase().emotionDelta().getOrDefault("satisfaction", 0.0) < -0.4;
    }

    private boolean isGrowthMilestone(double growth) {
        // Простая эвристика: генерировать цель при пересечении целых чисел
        return Math.floor(growth) > Math.floor(growth - 0.1); // Примерный порог
    }
}
